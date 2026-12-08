import * as THREE from 'three'
import { OrbitControls } from 'three/examples/jsm/controls/OrbitControls.js'
import { RoomEnvironment } from 'three/examples/jsm/environments/RoomEnvironment.js'
import { CSS2DRenderer, CSS2DObject } from 'three/examples/jsm/renderers/CSS2DRenderer.js'
import { createBuildingGltfLoader } from './gltfLoaderFactory'
import {
  DEFAULT_VIEWER_CONFIG,
  mergeZoneStatuses,
  normalizeViewerConfig,
  parseHexColorInt,
  resolveZonePinVisibility
} from './buildingModelConfig'
import {
  applyZoneStatusesToModel,
  disposeThreeObject,
  prepareBuildingModel,
  updateZonePulse
} from './buildingModelStyler'

/**
 * 独立三维建筑分层展示引擎（由 viewer.json 配置驱动，纯 ES Class，不依赖 Vue 响应式）
 */
export class BuildingViewerEngine {
  constructor(container, options = {}) {
    if (!container) {
      throw new Error('BuildingViewerEngine requires a valid DOM container')
    }
    this.container = container
    this.glbUrl = options.glbUrl
    this.dracoDecoderPath = options.dracoDecoderPath
    this.viewerConfig = normalizeViewerConfig(options.viewerConfig || DEFAULT_VIEWER_CONFIG)
    this.zoneStatuses = mergeZoneStatuses(this.viewerConfig, options.zoneStatuses)

    this.onProgress = typeof options.onProgress === 'function' ? options.onProgress : null
    this.onLoaded = typeof options.onLoaded === 'function' ? options.onLoaded : null
    this.onError = typeof options.onError === 'function' ? options.onError : null
    this.onStateChange = typeof options.onStateChange === 'function' ? options.onStateChange : null
    this.onSelectZone = typeof options.onSelectZone === 'function' ? options.onSelectZone : null

    this._disposed = false
    this._rafId = 0
    this._indexed = null
    this._gltfBundle = null
    this._floorPins = new Map() // key -> { pin, el, cfg }
    this._zonePins = new Map() // zoneId -> [{ pin, el, cfg }]
    this._prevCollapsedMode = null

    const cfg = this.viewerConfig
    const width = Math.max(320, container.clientWidth || window.innerWidth || 1024)
    const height = Math.max(240, container.clientHeight || window.innerHeight || 720)

    this.renderer = new THREE.WebGLRenderer({ antialias: true, powerPreference: 'high-performance' })
    this.renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2))
    this.renderer.setSize(width, height)
    this.renderer.outputColorSpace = THREE.SRGBColorSpace
    this.renderer.toneMapping = THREE.ACESFilmicToneMapping
    this.renderer.toneMappingExposure = Number(cfg.scene.toneMappingExposure ?? 1.08)
    this.renderer.shadowMap.enabled = cfg.scene.shadowsEnabled !== false
    this.renderer.shadowMap.type = THREE.PCFSoftShadowMap
    this.renderer.domElement.style.display = 'block'
    this.renderer.domElement.style.width = '100%'
    this.renderer.domElement.style.height = '100%'
    container.appendChild(this.renderer.domElement)

    this.labelRenderer = new CSS2DRenderer()
    this.labelRenderer.setSize(width, height)
    this.labelRenderer.domElement.style.position = 'absolute'
    this.labelRenderer.domElement.style.top = '0'
    this.labelRenderer.domElement.style.left = '0'
    this.labelRenderer.domElement.style.pointerEvents = 'none'
    this.labelRenderer.domElement.style.zIndex = '10'
    container.appendChild(this.labelRenderer.domElement)

    this.scene = new THREE.Scene()
    const bgInt = parseHexColorInt(cfg.scene.backgroundColor, 0xdbe5f0)
    const fogInt = parseHexColorInt(cfg.scene.fogColor, bgInt)
    this.scene.background = new THREE.Color(bgInt)
    this.scene.fog = new THREE.Fog(
      fogInt,
      Number(cfg.scene.fogNear ?? 58),
      Number(cfg.scene.fogFar ?? 130)
    )

    this._pmremGenerator = new THREE.PMREMGenerator(this.renderer)
    const roomEnv = new RoomEnvironment()
    this._envRenderTarget = this._pmremGenerator.fromScene(roomEnv, 0.04)
    roomEnv.dispose()
    this.scene.environment = this._envRenderTarget.texture
    this.scene.environmentIntensity = Number(cfg.scene.environmentIntensity ?? 0.42)

    const defaultModeId = cfg.defaults.mode || cfg.displayModes[0]?.id || 'EXPLODED'
    const defaultMode = this._findMode(defaultModeId) || cfg.displayModes[0]

    this.camera = new THREE.PerspectiveCamera(
      Number(cfg.camera.fov ?? 38),
      width / height,
      Number(cfg.camera.near ?? 0.2),
      Number(cfg.camera.far ?? 260)
    )
    this.camera.position.set(...defaultMode.camera.pos)

    this.controls = new OrbitControls(this.camera, this.renderer.domElement)
    this.controls.enableDamping = cfg.controls.enableDamping !== false
    this.controls.dampingFactor = Number(cfg.controls.dampingFactor ?? 0.07)
    this.controls.minDistance = Number(cfg.controls.minDistance ?? 8)
    this.controls.maxDistance = Number(cfg.controls.maxDistance ?? 72)
    this.controls.maxPolarAngle = Number(cfg.controls.maxPolarAngle ?? Math.PI * 0.485)
    this.controls.target.set(...defaultMode.camera.target)
    this.controls.update()

    this._setupLights(cfg.lights)

    const initLayerVis = {}
    for (const l of cfg.layers) {
      initLayerVis[l.key] = defaultMode.layers[l.key] ?? l.defaultVisible !== false
    }

    this.state = {
      mode: defaultMode.id,
      targetExplode: Number(defaultMode.explode ?? 1),
      currentExplode: Number(defaultMode.explode ?? 1),
      autoExplode: false,
      autoPhase: 0,
      showAnnotations: cfg.defaults.showAnnotations !== false,
      layerVis: initLayerVis,
      camAnimating: false,
      camTargetPos: new THREE.Vector3(...defaultMode.camera.pos),
      camTargetLook: new THREE.Vector3(...defaultMode.camera.target)
    }

    this._onControlsStart = () => {
      this.state.camAnimating = false
    }
    this.controls.addEventListener('start', this._onControlsStart)

    this._resizeObserver = new ResizeObserver(() => this._handleResize())
    this._resizeObserver.observe(container)

    this._clock = new THREE.Clock()
    this._animate = this._animate.bind(this)
    this._rafId = requestAnimationFrame(this._animate)

    this._emitState()
    this._loadModel()
  }

  _setupLights(lightsCfg = []) {
    for (const l of lightsCfg) {
      if (!l || typeof l !== 'object') continue
      if (l.type === 'hemisphere') {
        const light = new THREE.HemisphereLight(
          parseHexColorInt(l.skyColor, 0xeef6ff),
          parseHexColorInt(l.groundColor, 0x7b8770),
          Number(l.intensity ?? 0.78)
        )
        this.scene.add(light)
      } else if (l.type === 'directional') {
        const light = new THREE.DirectionalLight(
          parseHexColorInt(l.color, 0xffffff),
          Number(l.intensity ?? 1.0)
        )
        const pos = Array.isArray(l.position) ? l.position : [10, 20, 10]
        light.position.set(Number(pos[0] || 0), Number(pos[1] || 0), Number(pos[2] || 0))
        if (l.castShadow) {
          light.castShadow = true
          const sz = Number(l.shadowMapSize ?? 2048)
          const b = Number(l.shadowBounds ?? 22)
          light.shadow.mapSize.set(sz, sz)
          light.shadow.camera.near = Number(l.shadowNear ?? 2)
          light.shadow.camera.far = Number(l.shadowFar ?? 90)
          light.shadow.camera.left = -b
          light.shadow.camera.right = b
          light.shadow.camera.top = b
          light.shadow.camera.bottom = -b
          light.shadow.bias = Number(l.shadowBias ?? -0.0005)
        }
        this.scene.add(light)
      } else if (l.type === 'ambient') {
        const light = new THREE.AmbientLight(
          parseHexColorInt(l.color, 0xffffff),
          Number(l.intensity ?? 0.6)
        )
        this.scene.add(light)
      }
    }
  }

  _findMode(modeId) {
    return this.viewerConfig.displayModes.find((m) => m.id === modeId) || null
  }

  _loadModel() {
    if (!this.glbUrl) {
      this.onError?.(new Error('缺少 3D 模型地址 (glbUrl)'))
      return
    }
    this._gltfBundle?.dispose()
    this._gltfBundle = createBuildingGltfLoader({ dracoDecoderPath: this.dracoDecoderPath })
    this._gltfBundle.loader.load(
      this.glbUrl,
      (gltf) => {
        if (this._disposed) {
          disposeThreeObject(gltf.scene)
          return
        }
        const root = gltf.scene
        this.scene.add(root)
        this._indexed = prepareBuildingModel(root, this.viewerConfig, { forMap: false })
        this._buildPins(root)
        this._applyExplodeOffsets(this.state.currentExplode)
        this._syncAllVisuals()
        this.onProgress?.(100)
        this.onLoaded?.()
      },
      (xhr) => {
        if (this._disposed) return
        if (xhr.total > 0) {
          const pct = Math.min(99, Math.round((xhr.loaded / xhr.total) * 100))
          this.onProgress?.(pct)
        }
      },
      (err) => {
        if (this._disposed) return
        this.onError?.(err)
      }
    )
  }

  _buildPins(root) {
    const cfg = this.viewerConfig
    for (const fp of cfg.floorPins) {
      const parentObj = this._indexed.controllers.get(fp.layerKey) || root
      const el = document.createElement('div')
      el.className = 'css2d-floor-pin'

      const bar = document.createElement('span')
      bar.className = 'tag-bar'
      bar.style.background = fp.accent || '#38bdf8'

      const textWrap = document.createElement('div')
      const titleEl = document.createElement('div')
      titleEl.className = 'tag-title'
      titleEl.textContent = fp.title || fp.key
      const subEl = document.createElement('div')
      subEl.className = 'tag-sub'
      subEl.textContent = fp.sub || ''
      textWrap.appendChild(titleEl)
      textWrap.appendChild(subEl)
      el.appendChild(bar)
      el.appendChild(textWrap)

      el.addEventListener('click', () => {
        if (!this._disposed) {
          this.setDisplayMode(fp.clickMode || 'EXPLODED', true)
        }
      })

      const pin = new CSS2DObject(el)
      pin.position.set(fp.position[0], fp.position[1], fp.position[2])
      parentObj.add(pin)
      this._floorPins.set(fp.key, { pin, el, cfg: fp })
    }

    for (const z of cfg.zones) {
      const list = []
      for (const p of z.pins || []) {
        const parentObj = this._indexed.controllers.get(p.layerKey) || root
        const el = document.createElement('div')
        el.className = 'css2d-zone-pin'

        const card = document.createElement('div')
        card.className = 'css2d-zone-card'
        const titleEl = document.createElement('div')
        titleEl.className = 'css2d-zone-title'
        titleEl.textContent = p.label || z.name
        const stEl = document.createElement('div')
        stEl.className = 'css2d-zone-status'
        card.appendChild(titleEl)
        card.appendChild(stEl)

        const stem = document.createElement('div')
        stem.className = 'css2d-zone-stem'
        const dot = document.createElement('div')
        dot.className = 'css2d-zone-dot'

        el.appendChild(card)
        el.appendChild(stem)
        el.appendChild(dot)

        el.addEventListener('click', () => {
          if (!this._disposed) {
            this.onSelectZone?.(z.id)
          }
        })

        const pin = new CSS2DObject(el)
        pin.position.set(p.position[0], p.position[1], p.position[2])
        parentObj.add(pin)
        list.push({ pin, el, card, stEl, cfg: p })
      }
      this._zonePins.set(z.id, list)
    }
  }

  _syncZonePins(zoneId) {
    const z = this.viewerConfig.zones.find((item) => item.id === zoneId)
    if (!z) return
    const stKey = this.zoneStatuses[zoneId] || z.defaultStatus || 'NORMAL'
    const stCfg = this.viewerConfig.statuses[stKey] || Object.values(this.viewerConfig.statuses)[0]
    if (!stCfg) return

    const pins = this._zonePins.get(zoneId) || []
    for (const item of pins) {
      item.el.style.color = stCfg.colorHex
      item.card.style.borderColor = stCfg.colorHex
      item.stEl.style.color = stCfg.colorHex
      item.stEl.textContent = stCfg.subtitle
      item.pin.visible = resolveZonePinVisibility(z, item.cfg, {
        showAnnotations: this.state.showAnnotations,
        statusActive: Boolean(stCfg.active),
        layerVis: this.state.layerVis,
        currentExplode: this.state.currentExplode
      })
    }
  }

  _syncAllVisuals() {
    if (!this._indexed) return
    const cfg = this.viewerConfig

    for (const layer of cfg.layers) {
      const vis = this.state.layerVis[layer.key] !== false
      const ctrl = this._indexed.controllers.get(layer.key)
      if (ctrl) ctrl.visible = vis
      const pMeshes = this._indexed.prefixMeshes.get(layer.key)
      if (pMeshes) {
        for (const m of pMeshes) m.visible = vis
      }
    }

    for (const entry of this._floorPins.values()) {
      const layerOk = this.state.layerVis[entry.cfg.layerKey] !== false
      entry.pin.visible = Boolean(this.state.showAnnotations && layerOk)
    }

    applyZoneStatusesToModel(this._indexed, cfg, this.zoneStatuses, {
      showAnnotations: this.state.showAnnotations,
      layerVis: this.state.layerVis
    })

    for (const z of cfg.zones) {
      this._syncZonePins(z.id)
    }
  }

  _applyExplodeOffsets(factor) {
    if (!this._indexed) return
    for (const layer of this.viewerConfig.layers) {
      if (!layer.explodeOffsetY) continue
      const ctrl = this._indexed.controllers.get(layer.key)
      if (ctrl) {
        ctrl.position.y = factor * Number(layer.explodeOffsetY)
      }
    }
  }

  _emitState() {
    this.onStateChange?.({
      mode: this.state.mode,
      targetExplode: this.state.targetExplode,
      explodePct: Math.round(this.state.targetExplode * 100),
      autoExplode: this.state.autoExplode,
      showAnnotations: this.state.showAnnotations,
      layerVis: { ...this.state.layerVis }
    })
  }

  setCameraPreset(modeId) {
    const mode = this._findMode(modeId) || this.viewerConfig.displayModes[0]
    if (!mode?.camera) return
    this.state.camTargetPos.set(...mode.camera.pos)
    this.state.camTargetLook.set(...mode.camera.target)
    this.state.camAnimating = true
  }

  resetCamera() {
    this.setCameraPreset(this.state.mode)
  }

  setDisplayMode(modeId, moveCamera = true) {
    const mode = this._findMode(modeId)
    if (!mode) return

    this.state.mode = mode.id
    this.state.autoExplode = false
    this.state.targetExplode = Number(mode.explode ?? 0)
    for (const l of this.viewerConfig.layers) {
      this.state.layerVis[l.key] = mode.layers[l.key] !== undefined ? Boolean(mode.layers[l.key]) : true
    }

    this._syncAllVisuals()
    if (moveCamera) {
      this.setCameraPreset(mode.id)
    }
    this._emitState()
  }

  setExplodeFactor(factor01) {
    const v = Math.max(0, Math.min(1, Number(factor01) || 0))
    this.state.autoExplode = false
    this.state.targetExplode = v

    const anyControllerHidden = this.viewerConfig.layers.some(
      (l) => l.controller && this.state.layerVis[l.key] === false
    )
    if (anyControllerHidden) {
      for (const l of this.viewerConfig.layers) {
        this.state.layerVis[l.key] = true
      }
    }

    const assembledMode = this.viewerConfig.displayModes.find((m) => m.explode === 0)
    const explodedMode = this.viewerConfig.displayModes.find((m) => m.explode > 0)
    this.state.mode =
      v < 0.05 ? assembledMode?.id || 'ASSEMBLED' : explodedMode?.id || 'EXPLODED'

    this._syncAllVisuals()
    this._emitState()
  }

  toggleAutoExplode() {
    this.state.autoExplode = !this.state.autoExplode
    if (this.state.autoExplode) {
      for (const l of this.viewerConfig.layers) {
        this.state.layerVis[l.key] = true
      }
      const explodedMode = this.viewerConfig.displayModes.find((m) => m.explode > 0) || this.viewerConfig.displayModes[0]
      this.state.mode = explodedMode.id
      this.state.autoPhase = this.state.currentExplode > 0.5 ? 0 : Math.PI
      this._syncAllVisuals()
      this.setCameraPreset(explodedMode.id)
    }
    this._emitState()
  }

  setLayerVisible(layerKey, visible) {
    if (!(layerKey in this.state.layerVis)) return
    this.state.layerVis[layerKey] = Boolean(visible)
    this._syncAllVisuals()
    this._emitState()
  }

  setShowAnnotations(show) {
    this.state.showAnnotations = Boolean(show)
    this._syncAllVisuals()
    this._emitState()
  }

  setZoneStatuses(nextStatuses) {
    this.zoneStatuses = mergeZoneStatuses(this.viewerConfig, nextStatuses)
    this._syncAllVisuals()
  }

  _handleResize() {
    if (this._disposed || !this.container) return
    const width = Math.max(320, this.container.clientWidth || window.innerWidth || 1024)
    const height = Math.max(240, this.container.clientHeight || window.innerHeight || 720)
    this.camera.aspect = width / height
    this.camera.updateProjectionMatrix()
    this.renderer.setSize(width, height)
    this.labelRenderer.setSize(width, height)
  }

  _animate() {
    if (this._disposed) return
    this._rafId = requestAnimationFrame(this._animate)

    const dt = Math.min(this._clock.getDelta(), 0.05)
    const elapsed = this._clock.elapsedTime
    const animCfg = this.viewerConfig.animation

    if (this.state.autoExplode) {
      this.state.autoPhase += dt * Number(animCfg.autoExplodeSpeed ?? 1.15)
      this.state.targetExplode = 0.5 + 0.5 * Math.cos(this.state.autoPhase)
      this._emitState()
    }

    const diff = this.state.targetExplode - this.state.currentExplode
    if (Math.abs(diff) > 0.0008) {
      this.state.currentExplode += diff * Math.min(1, dt * Number(animCfg.explodeLerpSpeed ?? 6.5))
    } else {
      this.state.currentExplode = this.state.targetExplode
    }

    this._applyExplodeOffsets(this.state.currentExplode)

    if (this._indexed) {
      const collapsedNow = this.state.currentExplode < 0.15
      if (collapsedNow !== this._prevCollapsedMode) {
        this._prevCollapsedMode = collapsedNow
        for (const z of this.viewerConfig.zones) {
          if (z.pins?.some((p) => p.role === 'collapsed')) {
            this._syncZonePins(z.id)
          }
        }
      }

      updateZonePulse(this._indexed, this.viewerConfig, this.zoneStatuses, elapsed)
    }

    if (this.state.camAnimating) {
      const k = Math.min(1, dt * Number(animCfg.cameraLerpSpeed ?? 5.0))
      this.camera.position.lerp(this.state.camTargetPos, k)
      this.controls.target.lerp(this.state.camTargetLook, k)
      if (
        this.camera.position.distanceTo(this.state.camTargetPos) < 0.08 &&
        this.controls.target.distanceTo(this.state.camTargetLook) < 0.08
      ) {
        this.state.camAnimating = false
      }
    }

    this.controls.update()
    this.renderer.render(this.scene, this.camera)
    this.labelRenderer.render(this.scene, this.camera)
  }

  dispose() {
    if (this._disposed) return
    this._disposed = true

    if (this._rafId) {
      cancelAnimationFrame(this._rafId)
      this._rafId = 0
    }
    this._resizeObserver?.disconnect()
    this.controls.removeEventListener('start', this._onControlsStart)

    for (const { pin } of this._floorPins.values()) {
      pin.parent?.remove(pin)
    }
    this._floorPins.clear()

    for (const list of this._zonePins.values()) {
      for (const { pin } of list) {
        pin.parent?.remove(pin)
      }
    }
    this._zonePins.clear()

    if (this._indexed?.root) {
      this.scene.remove(this._indexed.root)
      disposeThreeObject(this._indexed.root)
    }
    this._indexed = null

    this._gltfBundle?.dispose()
    this._gltfBundle = null

    this.controls.dispose()
    this._envRenderTarget?.dispose()
    this._pmremGenerator?.dispose()
    this.renderer.dispose()

    if (this.renderer.domElement.parentNode === this.container) {
      this.container.removeChild(this.renderer.domElement)
    }
    if (this.labelRenderer.domElement.parentNode === this.container) {
      this.container.removeChild(this.labelRenderer.domElement)
    }
  }
}

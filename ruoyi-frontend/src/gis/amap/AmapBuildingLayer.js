import * as THREE from 'three'
import { wgs84ToGcj02 } from '@/utils/coordTransform'
import { mercatorScaleAtLat } from '../core/coords'
import { isVecLike, normalizeAmapCameraParams } from '../building/buildingModelConfig'
import { DEFAULT_DRACO_DECODER_PATH, createBuildingGltfLoader } from '../building/gltfLoaderFactory'
import {
  applyZoneStatusesToModel,
  disposeClonedThreeObject,
  disposeThreeObject,
  prepareBuildingModel,
  updateZonePulse
} from '../building/buildingModelStyler'

const AMAP_SYNC_EVENTS = [
  'camerachange',
  'mapmove',
  'zoomchange',
  'dragging',
  'rotatechange',
  'pitchchange',
  'moveend',
  'zoomend',
  'resize',
  'complete'
]

/**
 * 高德 3D 地图上的 Three.js GLB 建筑实景图层
 * - 默认采用 overlay-canvas：惰性挂载独立透明 WebGL2 <canvas> 到 map.getContainer() 内
 * - 仅在相机缩放到 minAmapZoom（默认 15）以内且模型可见时，才初始化 WebGLRenderer 与 map.customCoords
 * - 兼容 TypedArray 相机参数并在每帧重新声明 customCoords 中心，防止被 Loca 2.0 覆盖
 */
export class AmapBuildingLayer {
  constructor(AMap, map, options = {}) {
    this.AMap = AMap
    this.map = map
    this.renderMode = options.renderMode === 'shared-gl' ? 'shared-gl' : 'overlay-canvas'

    this._disposed = false
    this._initFailed = false
    this._layer = null
    this._canvas = null
    this._renderer = null
    this._scene = null
    this._camera = null
    this._dracoDecoderPath = options.dracoDecoderPath || DEFAULT_DRACO_DECODER_PATH
    this._gltfBundle = null
    this._gltfCache = new Map() // url -> Promise<THREE.Group>
    this._entries = new Map() // id -> { holder, inner, spec, indexed, template, transformed }
    this._specsById = new Map() // id -> spec (按缩放层级惰性加载 GLB，避免全国视角全量下载)
    this._loadingIds = new Set()
    this._pendingSpecs = []
    this._anchorGcj = null
    this._syncToken = 0
    this._clock = new THREE.Clock()
    this._pulseRafId = 0
    this._lastViewportW = 0
    this._lastViewportH = 0
    this._lastDpr = 0
    this._raycaster = new THREE.Raycaster()
    this._ndc = new THREE.Vector2()
    this._warnedCameraOnce = false
    this._warnedRenderOnce = false
    this._loggedFirstRender = false

    this._onContextLost = (e) => {
      e?.preventDefault?.()
      console.warn('[AmapBuildingLayer] WebGL context lost on building overlay canvas')
    }

    this._onMapUpdate = () => {
      if (this._disposed) return
      if (this.renderMode === 'overlay-canvas') {
        this._renderFrame(false)
      }
      this._syncPulseSchedule()
    }

    this._bindMapEvents()
  }

  _bindMapEvents() {
    if (!this.map?.on) return
    for (const evt of AMAP_SYNC_EVENTS) {
      this.map.on(evt, this._onMapUpdate)
    }
  }

  _unbindMapEvents() {
    if (!this.map?.off) return
    for (const evt of AMAP_SYNC_EVENTS) {
      this.map.off(evt, this._onMapUpdate)
    }
  }

  _initScene() {
    if (this._scene) return
    this._scene = new THREE.Scene()
    this._camera = new THREE.PerspectiveCamera(45, 1, 1, 100000)

    // 高德 customCoords 为 Z-up 坐标系
    const ambient = new THREE.AmbientLight(0xdbeafe, 1.15)
    const hemi = new THREE.HemisphereLight(0xeef6ff, 0x334155, 0.75)
    const dir = new THREE.DirectionalLight(0xfff8eb, 1.65)
    dir.position.set(-40, -60, 120)
    const fill = new THREE.DirectionalLight(0x93c5fd, 0.55)
    fill.position.set(50, 45, 60)
    this._scene.add(ambient, hemi, dir, fill)

    for (const entry of this._entries.values()) {
      this._scene.add(entry.holder)
    }
  }

  _ensureRendererReady() {
    if (this._disposed || this._initFailed) return false
    if (this._renderer && this._scene && this._camera) return true
    if (!this.map) return false

    try {
      const canUseSharedGl =
        this.renderMode === 'shared-gl' && typeof this.AMap?.GLCustomLayer === 'function'

      if (canUseSharedGl) {
        if (!this._layer) {
          this._layer = new this.AMap.GLCustomLayer({
            zIndex: 112,
            init: (gl) => {
              try {
                this._renderer = new THREE.WebGLRenderer({
                  context: gl,
                  canvas: gl.canvas,
                  alpha: true,
                  antialias: true
                })
                this._renderer.autoClear = false
                this._renderer.outputColorSpace = THREE.SRGBColorSpace
                this._initScene()
              } catch (err) {
                this._initFailed = true
                console.warn('[AmapBuildingLayer] shared-gl 初始化失败:', err)
              }
            },
            render: () => {
              this._renderFrame(true)
            }
          })
          this.map.add(this._layer)
        }
        return Boolean(this._renderer && this._scene && this._camera)
      }

      const container = this.map.getContainer?.()
      if (!container) return false

      const canvas = document.createElement('canvas')
      canvas.className = 'amap-building-overlay-canvas'
      canvas.style.position = 'absolute'
      canvas.style.top = '0'
      canvas.style.left = '0'
      canvas.style.width = '100%'
      canvas.style.height = '100%'
      canvas.style.pointerEvents = 'none'
      canvas.style.zIndex = '105'
      canvas.style.display = 'none'
      canvas.addEventListener('webglcontextlost', this._onContextLost, false)

      container.appendChild(canvas)
      this._canvas = canvas

      this._renderer = new THREE.WebGLRenderer({
        canvas,
        alpha: true,
        antialias: true,
        powerPreference: 'high-performance'
      })
      this._renderer.setClearColor(0x000000, 0)
      this._renderer.outputColorSpace = THREE.SRGBColorSpace
      this._renderer.toneMapping = THREE.ACESFilmicToneMapping
      this._renderer.toneMappingExposure = 1.05
      this._initScene()
      return true
    } catch (err) {
      this._initFailed = true
      if (this._canvas?.parentNode) {
        this._canvas.removeEventListener('webglcontextlost', this._onContextLost, false)
        this._canvas.parentNode.removeChild(this._canvas)
      }
      this._canvas = null
      this._renderer = null
      console.warn('[AmapBuildingLayer] 建筑叠加层初始化失败，已自动跳过:', err)
      return false
    }
  }

  _getLoader(dracoDecoderPath) {
    const nextPath = dracoDecoderPath || this._dracoDecoderPath
    if (!this._gltfBundle || (dracoDecoderPath && nextPath !== this._dracoDecoderPath)) {
      this._gltfBundle?.dispose()
      this._dracoDecoderPath = nextPath
      this._gltfBundle = createBuildingGltfLoader({ dracoDecoderPath: nextPath })
    }
    return this._gltfBundle.loader
  }

  async _loadCachedTemplate(url, dracoDecoderPath) {
    if (this._gltfCache.has(url)) {
      return this._gltfCache.get(url)
    }
    const loader = this._getLoader(dracoDecoderPath)
    const p = loader.loadAsync(url).then((gltf) => gltf.scene)
    this._gltfCache.set(url, p)
    try {
      return await p
    } catch (err) {
      this._gltfCache.delete(url)
      throw err
    }
  }

  _ensureAnchor(firstSpec) {
    if (!firstSpec || !this.map?.customCoords?.setCenter) return { anchor: null, changed: false }
    const gcj = wgs84ToGcj02(firstSpec.lng, firstSpec.lat)
    const changed =
      !this._anchorGcj ||
      Math.abs(this._anchorGcj[0] - gcj[0]) > 1e-7 ||
      Math.abs(this._anchorGcj[1] - gcj[1]) > 1e-7
    this._anchorGcj = gcj
    this.map.customCoords.setCenter(gcj)
    return { anchor: this._anchorGcj, changed }
  }

  _applyTransform(holder, inner, spec) {
    if (!this.map?.customCoords?.lngLatsToCoords) return false
    const gcj = wgs84ToGcj02(spec.lng, spec.lat)
    const converted = this.map.customCoords.lngLatsToCoords([gcj])
    const pt =
      converted && converted.length > 0 && isVecLike(converted[0], 2)
        ? converted[0]
        : isVecLike(converted, 2)
          ? converted
          : [0, 0]

    const mapCfg = spec.binding?.map || {}
    const userScale = Number(mapCfg.scale ?? 1)
    const unitScale =
      spec.binding?.unitScaleMode === 'mercator' ? mercatorScaleAtLat(spec.lat) : 1

    holder.position.set(
      Number(pt[0] || 0),
      Number(pt[1] || 0),
      Number(mapCfg.altitudeOffsetM || 0)
    )
    holder.rotation.set(0, 0, -THREE.MathUtils.degToRad(Number(mapCfg.headingDeg || 0)))

    // GLB 为 Y-up，高德 customCoords 为 Z-up：内层绕 X 轴旋转 90°
    inner.rotation.set(Math.PI / 2, 0, 0)
    inner.scale.setScalar(userScale * unitScale)
    return true
  }

  async setModels(specs = []) {
    if (this._disposed) return
    const list = Array.isArray(specs) ? specs : []
    this._pendingSpecs = list
    const token = ++this._syncToken
    const nextIds = new Set(list.filter((s) => s?.id && s?.glbUrl).map((s) => s.id))

    for (const [id, entry] of Array.from(this._entries.entries())) {
      if (!nextIds.has(id)) {
        this._scene?.remove(entry.holder)
        disposeClonedThreeObject(entry.holder, entry.template)
        this._entries.delete(id)
      }
    }

    this._specsById.clear()
    this._loadingIds.clear()

    if (nextIds.size === 0) {
      if (this._canvas) {
        this._canvas.style.display = 'none'
      }
      this._stopPulseLoop()
      return
    }

    for (const spec of list) {
      if (!spec?.id || !spec?.glbUrl) continue
      this._specsById.set(spec.id, spec)
      const existing = this._entries.get(spec.id)
      if (existing && existing.spec.glbUrl === spec.glbUrl) {
        const moved =
          Math.abs(existing.spec.lng - spec.lng) > 1e-8 ||
          Math.abs(existing.spec.lat - spec.lat) > 1e-8 ||
          existing.spec.binding?.map?.scale !== spec.binding?.map?.scale ||
          existing.spec.binding?.map?.headingDeg !== spec.binding?.map?.headingDeg ||
          existing.spec.binding?.map?.altitudeOffsetM !== spec.binding?.map?.altitudeOffsetM
        if (moved) {
          existing.transformed = false
        }
        existing.spec = spec
        applyZoneStatusesToModel(existing.indexed, spec.viewerConfig, spec.zoneStatuses, {
          showAnnotations: true
        })
        continue
      }

      if (existing) {
        this._scene?.remove(existing.holder)
        disposeClonedThreeObject(existing.holder, existing.template)
        this._entries.delete(spec.id)
      }
    }

    const zoom = Number(this.map?.getZoom?.() || 0)
    this._triggerLazyLoadsForZoom(zoom, token)
    this._onMapUpdate()
  }

  _triggerLazyLoadsForZoom(zoom, token = this._syncToken) {
    if (this._disposed || this._specsById.size === 0) return
    for (const spec of this._specsById.values()) {
      if (this._entries.has(spec.id) || this._loadingIds.has(spec.id)) continue
      const minZoom = Number(spec.binding?.minAmapZoom ?? 15)
      if (zoom >= Math.max(12, minZoom - 1)) {
        this._ensureEntryLoaded(spec, token)
      }
    }
  }

  async _ensureEntryLoaded(spec, token) {
    if (!spec?.id || !spec?.glbUrl || this._disposed) return
    if (this._entries.has(spec.id) || this._loadingIds.has(spec.id)) return
    this._loadingIds.add(spec.id)
    try {
      const template = await this._loadCachedTemplate(spec.glbUrl, spec.binding?.dracoDecoderPath)
      if (this._disposed || token !== this._syncToken) return
      const latestSpec = this._specsById.get(spec.id)
      if (!latestSpec || latestSpec.glbUrl !== spec.glbUrl || this._entries.has(spec.id)) return

      const clone = template.clone(true)
      const indexed = prepareBuildingModel(clone, latestSpec.viewerConfig, {
        hidePrefixes: latestSpec.binding?.hideMeshPrefixesOnMap || ['Site_'],
        forMap: true
      })
      applyZoneStatusesToModel(indexed, latestSpec.viewerConfig, latestSpec.zoneStatuses, {
        showAnnotations: true
      })

      const holder = new THREE.Group()
      holder.name = `AmapBuilding_${latestSpec.id}`
      const inner = new THREE.Group()
      inner.add(clone)
      holder.add(inner)

      this._scene?.add(holder)
      this._entries.set(latestSpec.id, {
        holder,
        inner,
        spec: latestSpec,
        indexed,
        template,
        transformed: false
      })
      this._onMapUpdate()
    } catch (err) {
      console.warn(`[AmapBuildingLayer] 加载模型失败 (${spec.glbUrl}):`, err)
    } finally {
      this._loadingIds.delete(spec.id)
    }
  }

  setZoneStatuses(zoneStatusByBinding = {}) {
    for (const [id, spec] of this._specsById.entries()) {
      const overrides = zoneStatusByBinding?.[spec.bindingId]
      if (!overrides) continue
      this._specsById.set(id, {
        ...spec,
        zoneStatuses: {
          ...spec.zoneStatuses,
          ...overrides
        }
      })
    }
    for (const entry of this._entries.values()) {
      const overrides = zoneStatusByBinding?.[entry.spec.bindingId]
      if (!overrides) continue
      entry.spec = {
        ...entry.spec,
        zoneStatuses: {
          ...entry.spec.zoneStatuses,
          ...overrides
        }
      }
      applyZoneStatusesToModel(entry.indexed, entry.spec.viewerConfig, entry.spec.zoneStatuses, {
        showAnnotations: true
      })
    }
    this._onMapUpdate()
  }

  _extractCenterLngLat() {
    const c = this.map?.getCenter?.()
    if (!c) return null
    if (typeof c.getLng === 'function' && typeof c.getLat === 'function') {
      return [Number(c.getLng()), Number(c.getLat())]
    }
    if (isVecLike(c, 2)) {
      return [Number(c[0]), Number(c[1])]
    }
    if (Number.isFinite(Number(c.lng)) && Number.isFinite(Number(c.lat))) {
      return [Number(c.lng), Number(c.lat)]
    }
    return null
  }

  _applyFallbackCamera(height) {
    if (!this._anchorGcj || !this.map) return false
    const center = this._extractCenterLngLat()
    if (!center) return false
    const [aLng, aLat] = this._anchorGcj
    const [cLng, cLat] = center
    const res = Number(this.map.getResolution?.() || 0)
    if (!Number.isFinite(res) || res <= 0) return false

    const latCos = Math.max(0.05, Math.cos(THREE.MathUtils.degToRad(aLat)))
    const dx = (cLng - aLng) * 111320 * latCos
    const dy = (cLat - aLat) * 111320

    const fovDeg = 38
    const dist = (height * 0.5 * res) / Math.tan(THREE.MathUtils.degToRad(fovDeg * 0.5))
    const pitchRad = THREE.MathUtils.degToRad(Math.max(0, Math.min(85, Number(this.map.getPitch?.() || 0))))
    const rotRad = THREE.MathUtils.degToRad(Number(this.map.getRotation?.() || 0))
    const horiz = dist * Math.sin(pitchRad)
    const camX = dx - horiz * Math.sin(rotRad)
    const camY = dy - horiz * Math.cos(rotRad)
    const camZ = Math.max(1, dist * Math.cos(pitchRad))

    this._camera.fov = fovDeg
    this._camera.near = Math.max(0.5, dist * 0.01)
    this._camera.far = Math.max(5000, dist * 20)
    this._camera.position.set(camX, camY, camZ)
    if (pitchRad < 0.01) {
      this._camera.up.set(-Math.sin(rotRad), Math.cos(rotRad), 0)
    } else {
      this._camera.up.set(0, 0, 1)
    }
    this._camera.lookAt(dx, dy, 0)
    this._camera.updateProjectionMatrix()
    this._camera.updateMatrixWorld(true)
    return true
  }

  _syncCameraFromAmap(width, height) {
    if (this._anchorGcj && this.map?.customCoords?.setCenter) {
      this.map.customCoords.setCenter(this._anchorGcj)
    }

    const rawParams = this.map?.customCoords?.getCameraParams?.()
    const params = normalizeAmapCameraParams(rawParams)
    if (params) {
      this._camera.fov = params.fov
      this._camera.near = params.near
      this._camera.far = params.far
      this._camera.aspect = width / height
      this._camera.position.set(...params.position)
      this._camera.up.set(...params.up)
      this._camera.lookAt(...params.lookAt)
      this._camera.updateProjectionMatrix()
      this._camera.updateMatrixWorld(true)
      return { ok: true, usedFallback: false }
    }

    if (!this._warnedCameraOnce) {
      this._warnedCameraOnce = true
      console.warn('[AmapBuildingLayer] customCoords.getCameraParams unavailable/invalid:', rawParams)
    }

    this._camera.aspect = width / height
    const fallbackOk = this._applyFallbackCamera(height)
    return { ok: fallbackOk, usedFallback: true }
  }

  _renderFrame(isSharedGl) {
    if (this._disposed || !this.map || this._initFailed) return
    try {
      const zoom = Number(this.map.getZoom?.() || 0)
      this._triggerLazyLoadsForZoom(zoom)
      const elapsed = this._clock.getElapsedTime()
      let firstVisibleEntry = null

      for (const entry of this._entries.values()) {
        const minZoom = Number(entry.spec.binding?.minAmapZoom ?? 15)
        const vis = zoom >= minZoom
        entry.holder.visible = vis
        if (vis) {
          if (!firstVisibleEntry) firstVisibleEntry = entry
          if (entry.spec.binding?.animateOnMap) {
            updateZonePulse(entry.indexed, entry.spec.viewerConfig, entry.spec.zoneStatuses, elapsed)
          }
        }
      }

      if (!firstVisibleEntry) {
        if (!isSharedGl && this._canvas) {
          this._canvas.style.display = 'none'
          this._renderer?.clear?.()
        }
        this._stopPulseLoop()
        return
      }

      if (!this._ensureRendererReady()) {
        return
      }
      if (!this._renderer || !this._scene || !this._camera) return

      const { anchor, changed: anchorChanged } = this._ensureAnchor(firstVisibleEntry.spec)
      if (!anchor) return

      for (const entry of this._entries.values()) {
        if (anchorChanged || !entry.transformed) {
          entry.transformed = this._applyTransform(entry.holder, entry.inner, entry.spec)
        }
      }

      const size = this.map.getSize?.()
      const container = this.map.getContainer?.()
      const width = Number(size?.width || size?.getWidth?.() || container?.clientWidth || 0)
      const height = Number(size?.height || size?.getHeight?.() || container?.clientHeight || 0)
      if (!Number.isFinite(width) || !Number.isFinite(height) || width <= 0 || height <= 0) {
        return
      }

      if (!isSharedGl && this._canvas) {
        if (this._canvas.style.display !== 'block') {
          this._canvas.style.display = 'block'
        }
        const dpr = Math.min(2, (typeof window !== 'undefined' ? window.devicePixelRatio : 1) || 1)
        if (width !== this._lastViewportW || height !== this._lastViewportH || dpr !== this._lastDpr) {
          this._lastViewportW = width
          this._lastViewportH = height
          this._lastDpr = dpr
          this._renderer.setPixelRatio(dpr)
          this._renderer.setSize(width, height, false)
          this._canvas.style.width = `${width}px`
          this._canvas.style.height = `${height}px`
        }
      }

      const camSync = this._syncCameraFromAmap(width, height)
      if (!camSync.ok) {
        return
      }

      if (isSharedGl) {
        this._renderer.resetState()
      } else {
        this._renderer.clear()
      }
      this._renderer.render(this._scene, this._camera)

      if (!this._loggedFirstRender) {
        this._loggedFirstRender = true
        console.info('[AmapBuildingLayer] rendered on AMap', {
          zoom,
          usedFallback: camSync.usedFallback,
          width,
          height,
          entries: this._entries.size,
          anchor: this._anchorGcj,
          camPos: this._camera.position.toArray()
        })
      }
    } catch (err) {
      if (!this._warnedRenderOnce) {
        this._warnedRenderOnce = true
        console.warn('[AmapBuildingLayer] render frame skipped:', err)
      }
    }
  }

  _hasVisiblePulse() {
    if (!this.map || this._entries.size === 0 || this._initFailed) return false
    const zoom = Number(this.map.getZoom?.() || 0)
    const elapsed = this._clock.elapsedTime
    for (const entry of this._entries.values()) {
      const minZoom = Number(entry.spec.binding?.minAmapZoom ?? 15)
      if (zoom < minZoom || !entry.spec.binding?.animateOnMap) continue
      if (updateZonePulse(entry.indexed, entry.spec.viewerConfig, entry.spec.zoneStatuses, elapsed)) {
        return true
      }
    }
    return false
  }

  _syncPulseSchedule() {
    if (this._disposed || (typeof document !== 'undefined' && document.hidden)) {
      this._stopPulseLoop()
      return
    }
    if (this._hasVisiblePulse()) {
      if (!this._pulseRafId) {
        const tick = () => {
          this._pulseRafId = 0
          if (this._disposed || (typeof document !== 'undefined' && document.hidden)) return
          if (!this._hasVisiblePulse()) return
          if (this.renderMode === 'shared-gl') {
            this.map?.render?.()
          } else {
            this._renderFrame(false)
          }
          this._pulseRafId = requestAnimationFrame(tick)
        }
        this._pulseRafId = requestAnimationFrame(tick)
      }
    } else {
      this._stopPulseLoop()
    }
  }

  _stopPulseLoop() {
    if (this._pulseRafId) {
      cancelAnimationFrame(this._pulseRafId)
      this._pulseRafId = 0
    }
  }

  onViewportChange() {
    this._onMapUpdate()
  }

  pickAtPixel(pixelX, pixelY) {
    if (this._disposed || this._initFailed || !this.map || !this._renderer || !this._camera || this._entries.size === 0) {
      return null
    }
    try {
      const size = this.map.getSize?.()
      const container = this.map.getContainer?.()
      const width = Number(size?.width || size?.getWidth?.() || container?.clientWidth || 0)
      const height = Number(size?.height || size?.getHeight?.() || container?.clientHeight || 0)
      if (width <= 0 || height <= 0) return null
      const camSync = this._syncCameraFromAmap(width, height)
      if (!camSync.ok) return null

      const pickables = []
      const meshToEntry = new Map()
      for (const entry of this._entries.values()) {
        if (!entry.holder.visible) continue
        entry.holder.traverse((obj) => {
          if (obj.isMesh && obj.visible && !obj.userData?.__hiddenOnMap) {
            pickables.push(obj)
            meshToEntry.set(obj, entry)
          }
        })
      }
      if (pickables.length === 0) return null

      this._ndc.set((pixelX / width) * 2 - 1, -(pixelY / height) * 2 + 1)
      this._raycaster.setFromCamera(this._ndc, this._camera)
      const hits = this._raycaster.intersectObjects(pickables, false)
      if (!hits || hits.length === 0) return null

      const hitEntry = meshToEntry.get(hits[0].object)
      if (!hitEntry) return null
      return {
        type: 'building',
        bindingId: hitEntry.spec.bindingId,
        projectId: hitEntry.spec.projectId,
        modelId: hitEntry.spec.modelId
      }
    } catch {
      return null
    }
  }

  dispose() {
    if (this._disposed) return
    this._disposed = true
    this._syncToken += 1
    this._stopPulseLoop()
    this._unbindMapEvents()

    for (const entry of this._entries.values()) {
      this._scene?.remove(entry.holder)
      disposeClonedThreeObject(entry.holder, entry.template)
    }
    this._entries.clear()
    this._specsById.clear()
    this._loadingIds.clear()

    for (const promise of this._gltfCache.values()) {
      promise.then((scene) => disposeThreeObject(scene)).catch(() => {})
    }
    this._gltfCache.clear()
    this._gltfBundle?.dispose()
    this._gltfBundle = null

    if (this._layer) {
      try {
        this.map?.remove?.(this._layer)
      } catch {
        // ignore
      }
      try {
        this._layer.setMap?.(null)
      } catch {
        // ignore
      }
      this._layer = null
    }

    if (this._canvas) {
      this._canvas.removeEventListener('webglcontextlost', this._onContextLost, false)
      if (this._canvas.parentNode) {
        this._canvas.parentNode.removeChild(this._canvas)
      }
      this._canvas = null
    }

    if (this._renderer) {
      // 仅释放独立画布渲染器资源，绝不调用 forceContextLoss 以免干扰高德自身上下文
      this._renderer.dispose()
      this._renderer = null
    }
    this._scene = null
    this._camera = null
  }
}

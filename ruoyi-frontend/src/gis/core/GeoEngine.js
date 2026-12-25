import * as THREE from 'three'
import { OrbitControls } from 'three/examples/jsm/controls/OrbitControls.js'
import { CSS2DObject, CSS2DRenderer } from 'three/examples/jsm/renderers/CSS2DRenderer.js'
import { createAmapUserLocationDotHtml, ensureAmapLocationOverlayStyles } from '@/utils/amapLocationOverlay'
import { DEFAULT_ORIGIN, lngLatToWorld, worldToLngLat } from './coords'

/**
 * Three.js GIS 场景引擎核心
 * 负责 WebGLRenderer / CSS2DRenderer / Camera / OrbitControls / 按需渲染循环 / 飞行动画 / 统一拾取与内存销毁
 */
export class GeoEngine {
  constructor(container, options = {}) {
    if (!container) {
      throw new Error('GeoEngine requires a valid DOM container')
    }
    this.container = container
    this.origin = options.origin || DEFAULT_ORIGIN
    this.layers = []
    this._disposed = false
    this._rafId = 0
    this._flyAnim = null

    // 按需渲染与静止降频配置（静止时低频刷新呼吸环，切出标签页暂停渲染）
    this.demandRendering = options.demandRendering !== false
    this._dirtyFrames = 6
    this._idlePulseIntervalMs = options.idlePulseIntervalMs || 85
    this._lastRenderTime = performance.now()
    this._lastHoverPickTime = 0
    this._lastHoveredKey = null
    this._isPointerDragging = false
    this._controlsChanging = false
    this._cursorOverride = null
    this._lastCameraSig = ''
    this._userLocationObj = null

    this.onCameraMove = typeof options.onCameraMove === 'function' ? options.onCameraMove : null
    this.onHover = typeof options.onHover === 'function' ? options.onHover : null
    this.onPick = typeof options.onPick === 'function' ? options.onPick : null

    const width = Math.max(300, container.clientWidth || 800)
    const height = Math.max(240, container.clientHeight || 600)

    this.scene = new THREE.Scene()
    this.scene.background = new THREE.Color(0x040c1f)
    this.scene.fog = new THREE.FogExp2(0x040c1f, 0.000042)

    this.camera = new THREE.PerspectiveCamera(45, width / height, 1, 45000)

    this.renderer = new THREE.WebGLRenderer({
      antialias: true,
      powerPreference: 'high-performance'
    })
    this.renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2))
    this.renderer.setSize(width, height)
    this.renderer.outputColorSpace = THREE.SRGBColorSpace
    this.renderer.domElement.style.display = 'block'
    this.renderer.domElement.style.width = '100%'
    this.renderer.domElement.style.height = '100%'
    container.appendChild(this.renderer.domElement)

    this.labelRenderer = new CSS2DRenderer()
    this.labelRenderer.setSize(width, height)
    this.labelRenderer.domElement.style.position = 'absolute'
    this.labelRenderer.domElement.style.inset = '0'
    this.labelRenderer.domElement.style.pointerEvents = 'none'
    this.labelRenderer.domElement.style.overflow = 'hidden'
    container.appendChild(this.labelRenderer.domElement)

    // 灯光系统
    const ambient = new THREE.AmbientLight(0xdbeafe, 1.35)
    const hemi = new THREE.HemisphereLight(0x93c5fd, 0x06142e, 0.9)
    const dir = new THREE.DirectionalLight(0xffffff, 1.1)
    dir.position.set(1600, 2600, 1200)
    this.scene.add(ambient, hemi, dir)

    // 2.5D 地图交互控制器（左键平移地面、右键/Ctrl 旋转与调整俯仰角）
    this.controls = new OrbitControls(this.camera, this.renderer.domElement)
    this.controls.enableDamping = true
    this.controls.dampingFactor = 0.09
    this.controls.screenSpacePanning = false
    this.controls.minPolarAngle = 0.04
    this.controls.maxPolarAngle = Math.PI * 0.46
    this.controls.minDistance = Number(options.minDistance ?? 0.02)
    this.controls.maxDistance = 12000
    this.controls.mouseButtons = {
      LEFT: THREE.MOUSE.PAN,
      MIDDLE: THREE.MOUSE.DOLLY,
      RIGHT: THREE.MOUSE.ROTATE
    }

    // 初始化默认中国区域 2.5D 俯瞰视角
    const initCenter = options.initialCenter || { lng: 105.0, lat: 36.2, distance: 4500, pitchDeg: 34 }
    this.jumpTo(initCenter)

    this._raycaster = new THREE.Raycaster()
    this._pointerNdc = new THREE.Vector2()
    this._groundPlane = new THREE.Plane(new THREE.Vector3(0, 1, 0), 0)
    this._groundHitVec = new THREE.Vector3()
    this._pointerDownPos = null

    this._onControlsStart = () => {
      this._flyAnim = null
      this._controlsChanging = true
      this.requestRender(4)
    }
    this._onControlsChange = () => {
      this.requestRender(3)
    }
    this._onControlsEnd = () => {
      this._controlsChanging = false
      this.requestRender(3)
    }
    this._onPointerDown = (e) => {
      this._pointerDownPos = { x: e.clientX, y: e.clientY }
      this._isPointerDragging = true
      this.requestRender(2)
    }
    this._onPointerMove = (e) => {
      if (this._disposed || this._isPointerDragging) return
      const now = performance.now()
      if (now - this._lastHoverPickTime < 45) return
      this._lastHoverPickTime = now

      const hit = this.pickAtClientPoint(e.clientX, e.clientY)
      const hitKey = hit?.type === 'project' ? `project:${hit.project?.projectId}` : null
      this.renderer.domElement.style.cursor = this._cursorOverride || (hit ? 'pointer' : 'grab')
      if (hitKey !== this._lastHoveredKey) {
        this._lastHoveredKey = hitKey
        this.onHover?.(hit)
        this.requestRender(2)
      }
    }
    this._onPointerUp = (e) => {
      this._isPointerDragging = false
      if (!this._pointerDownPos || this._disposed) return
      const dist = Math.hypot(e.clientX - this._pointerDownPos.x, e.clientY - this._pointerDownPos.y)
      this._pointerDownPos = null
      if (dist <= 5 && e.button === 0) {
        const hit = this.pickAtClientPoint(e.clientX, e.clientY)
        this.onPick?.(hit, { clientX: e.clientX, clientY: e.clientY })
        this.requestRender(2)
      }
    }
    this._onPointerCancel = () => {
      this._isPointerDragging = false
      this._pointerDownPos = null
    }
    this._onVisibilityChange = () => {
      if (this._disposed || typeof document === 'undefined') return
      if (document.hidden) {
        if (this._rafId) {
          cancelAnimationFrame(this._rafId)
          this._rafId = 0
        }
      } else {
        this._lastRenderTime = performance.now()
        this.requestRender(4)
      }
    }

    this.controls.addEventListener('start', this._onControlsStart)
    this.controls.addEventListener('change', this._onControlsChange)
    this.controls.addEventListener('end', this._onControlsEnd)
    this.renderer.domElement.addEventListener('pointerdown', this._onPointerDown)
    this.renderer.domElement.addEventListener('pointermove', this._onPointerMove)
    this.renderer.domElement.addEventListener('pointerup', this._onPointerUp)
    this.renderer.domElement.addEventListener('pointercancel', this._onPointerCancel)
    if (typeof document !== 'undefined') {
      document.addEventListener('visibilitychange', this._onVisibilityChange)
    }

    this._resizeObserver = new ResizeObserver(() => this._handleResize())
    this._resizeObserver.observe(container)

    this._animate = this._animate.bind(this)
    this._scheduleFrame()
  }

  _scheduleFrame() {
    if (this._disposed || this._rafId) return
    if (typeof document !== 'undefined' && document.hidden) return
    this._rafId = requestAnimationFrame(this._animate)
  }

  requestRender(frames = 2) {
    if (this._disposed) return
    this._dirtyFrames = Math.max(this._dirtyFrames, Math.max(1, Number(frames) || 1))
    this._scheduleFrame()
  }

  setCursorOverride(cursor) {
    this._cursorOverride = cursor || null
    if (this.renderer?.domElement) {
      this.renderer.domElement.style.cursor = this._cursorOverride || 'grab'
    }
  }

  setUserLocation(loc) {
    if (this._userLocationObj) {
      this.scene.remove(this._userLocationObj)
      this._userLocationObj.element?.remove?.()
      this._userLocationObj = null
    }
    if (!loc || !Number.isFinite(Number(loc.lng)) || !Number.isFinite(Number(loc.lat))) {
      this.requestRender(2)
      return
    }
    ensureAmapLocationOverlayStyles()
    const el = document.createElement('div')
    el.style.pointerEvents = 'none'
    el.innerHTML = createAmapUserLocationDotHtml(
      loc.isApproximate ? '当前城市（IP 近似位置）' : '当前位置'
    )
    const obj = new CSS2DObject(el)
    const world = lngLatToWorld(Number(loc.lng), Number(loc.lat), 0, this.origin)
    obj.position.set(world.x, 1.5, world.z)
    this._userLocationObj = obj
    this.scene.add(obj)
    this.requestRender(4)
  }

  addLayer(layer) {
    if (!layer || this.layers.includes(layer)) return layer
    this.layers.push(layer)
    layer.attach(this)
    this.requestRender(4)
    return layer
  }

  removeLayer(layer) {
    const idx = this.layers.indexOf(layer)
    if (idx >= 0) {
      this.layers.splice(idx, 1)
      layer.detach()
      this.requestRender(2)
    }
  }

  jumpTo({ lng = 105.0, lat = 36.2, distance = 4500, pitchDeg = 34, azimuthRad = 0 } = {}) {
    this._flyAnim = null
    const targetWorld = lngLatToWorld(lng, lat, 0, this.origin)
    const polar = THREE.MathUtils.degToRad(Math.max(2, Math.min(75, Number(pitchDeg))))
    const d = Math.max(this.controls.minDistance, Math.min(this.controls.maxDistance, Number(distance)))
    const sph = new THREE.Spherical(d, polar, Number(azimuthRad) || 0)
    const offset = new THREE.Vector3().setFromSpherical(sph)
    this.controls.target.set(targetWorld.x, 0, targetWorld.z)
    this.camera.position.copy(this.controls.target).add(offset)
    this.controls.update()
    this.requestRender(4)
  }

  flyTo({ lng, lat, distance, pitchDeg, azimuthRad, durationMs = 700 } = {}) {
    const targetPos = lngLatToWorld(
      lng ?? this.getCenterLngLat().lng,
      lat ?? this.getCenterLngLat().lat,
      0,
      this.origin
    )
    const currOffset = this.camera.position.clone().sub(this.controls.target)
    const currDist = currOffset.length()
    const currSph = new THREE.Spherical().setFromVector3(currOffset)

    const endDist = distance != null
      ? Math.max(this.controls.minDistance, Math.min(this.controls.maxDistance, Number(distance)))
      : currDist
    const endPolar = pitchDeg != null
      ? THREE.MathUtils.degToRad(Math.max(2, Math.min(75, Number(pitchDeg))))
      : currSph.phi

    const startTheta = currSph.theta
    let endTheta = startTheta
    if (azimuthRad != null && Number.isFinite(Number(azimuthRad))) {
      const targetTheta = Number(azimuthRad)
      const diff = Math.atan2(Math.sin(targetTheta - startTheta), Math.cos(targetTheta - startTheta))
      endTheta = startTheta + diff
    }

    this._flyAnim = {
      startTime: performance.now(),
      durationMs: Math.max(180, durationMs),
      startTarget: this.controls.target.clone(),
      endTarget: new THREE.Vector3(targetPos.x, 0, targetPos.z),
      startRadius: currDist,
      endRadius: endDist,
      startPhi: currSph.phi,
      endPhi: endPolar,
      startTheta,
      endTheta
    }
    this.requestRender(4)
  }

  zoomBy(factor = 0.7, durationMs = 240) {
    const currDist = Math.max(this.controls.minDistance, this.camera.position.distanceTo(this.controls.target))
    const nextDist = Math.max(this.controls.minDistance, Math.min(this.controls.maxDistance, currDist * factor))
    this.flyTo({ distance: nextDist, durationMs })
  }

  resetNorth(durationMs = 360) {
    this.flyTo({ azimuthRad: 0, durationMs })
  }

  toggle3DView() {
    if (this.getPitchDeg() >= 20) {
      this.flyTo({ pitchDeg: 2, azimuthRad: 0, durationMs: 500 })
    } else {
      this.flyTo({ pitchDeg: 56, azimuthRad: THREE.MathUtils.degToRad(-18), durationMs: 600 })
    }
  }

  setPitchDeg(deg) {
    const clampedDeg = Math.max(2, Math.min(75, Number(deg) || 0))
    const polar = THREE.MathUtils.degToRad(clampedDeg)
    const offset = this.camera.position.clone().sub(this.controls.target)
    const sph = new THREE.Spherical().setFromVector3(offset)
    sph.phi = polar
    offset.setFromSpherical(sph)
    this.camera.position.copy(this.controls.target).add(offset)
    this.controls.update()
    this.requestRender(3)
  }

  getPitchDeg() {
    const offset = this.camera.position.clone().sub(this.controls.target)
    const sph = new THREE.Spherical().setFromVector3(offset)
    return Math.round(THREE.MathUtils.radToDeg(sph.phi))
  }

  getBearingDeg() {
    const offset = this.camera.position.clone().sub(this.controls.target)
    const sph = new THREE.Spherical().setFromVector3(offset)
    let deg = THREE.MathUtils.radToDeg(sph.theta)
    while (deg > 180) deg -= 360
    while (deg < -180) deg += 360
    return Math.round(deg)
  }

  getCenterLngLat() {
    return worldToLngLat(this.controls.target.x, 0, this.controls.target.z, this.origin)
  }

  getApproxZoom() {
    const dist = Math.max(0.02, this.camera.position.distanceTo(this.controls.target))
    // dist=4500 -> ~4.3 (全国), dist=900 -> ~6.6 (省域), dist=80 -> ~10.1 (市域), dist=8 -> ~13.4 (园区), dist=0.08 -> ~20 (建筑)
    return Math.max(2, Math.min(20, 16.4 - Math.log2(dist)))
  }

  worldToScreen(vec3) {
    const rect = this.renderer.domElement.getBoundingClientRect()
    const projected = vec3.clone().project(this.camera)
    if (projected.z > 1) return null
    return {
      x: (projected.x * 0.5 + 0.5) * rect.width,
      y: (-projected.y * 0.5 + 0.5) * rect.height
    }
  }

  pickGroundLngLatAtClientPoint(clientX, clientY) {
    const rect = this.renderer.domElement.getBoundingClientRect()
    if (rect.width <= 0 || rect.height <= 0) return null
    this._pointerNdc.x = ((clientX - rect.left) / rect.width) * 2 - 1
    this._pointerNdc.y = -((clientY - rect.top) / rect.height) * 2 + 1
    this._raycaster.setFromCamera(this._pointerNdc, this.camera)
    const hit = this._raycaster.ray.intersectPlane(this._groundPlane, this._groundHitVec)
    if (!hit) return null
    const coord = worldToLngLat(hit.x, 0, hit.z, this.origin)
    if (
      !Number.isFinite(coord.lng) ||
      !Number.isFinite(coord.lat) ||
      coord.lng < -180 ||
      coord.lng > 180 ||
      coord.lat < -85 ||
      coord.lat > 85
    ) {
      return null
    }
    return {
      lng: Math.round(coord.lng * 1000000) / 1000000,
      lat: Math.round(coord.lat * 1000000) / 1000000
    }
  }

  pickWith(clientX, clientY, handler) {
    if (typeof handler !== 'function' || this._disposed) return null
    const rect = this.renderer.domElement.getBoundingClientRect()
    if (rect.width <= 0 || rect.height <= 0) return null
    this._pointerNdc.x = ((clientX - rect.left) / rect.width) * 2 - 1
    this._pointerNdc.y = -((clientY - rect.top) / rect.height) * 2 + 1
    this._raycaster.setFromCamera(this._pointerNdc, this.camera)
    return handler(this._raycaster, this)
  }

  pickAtClientPoint(clientX, clientY) {
    const rect = this.renderer.domElement.getBoundingClientRect()
    if (rect.width <= 0 || rect.height <= 0) return null
    this._pointerNdc.x = ((clientX - rect.left) / rect.width) * 2 - 1
    this._pointerNdc.y = -((clientY - rect.top) / rect.height) * 2 + 1
    this._raycaster.setFromCamera(this._pointerNdc, this.camera)

    for (let i = this.layers.length - 1; i >= 0; i--) {
      const layer = this.layers[i]
      if (!layer.visible) continue
      const hit = layer.pick(this._raycaster, this)
      if (hit) return hit
    }
    return null
  }

  _updateFlyAnimation(now) {
    if (!this._flyAnim) return
    const anim = this._flyAnim
    const t = Math.min(1, (now - anim.startTime) / anim.durationMs)
    const ease = 1 - Math.pow(1 - t, 3)

    this.controls.target.lerpVectors(anim.startTarget, anim.endTarget, ease)
    const r = THREE.MathUtils.lerp(anim.startRadius, anim.endRadius, ease)
    const phi = THREE.MathUtils.lerp(anim.startPhi, anim.endPhi, ease)
    const theta = THREE.MathUtils.lerp(anim.startTheta, anim.endTheta, ease)
    const sph = new THREE.Spherical(r, phi, theta)
    const offset = new THREE.Vector3().setFromSpherical(sph)
    this.camera.position.copy(this.controls.target).add(offset)

    if (t >= 1) {
      this._flyAnim = null
    }
  }

  _updateNearFar() {
    const dist = Math.max(0.02, this.camera.position.distanceTo(this.controls.target))
    const nextNear = Math.max(0.0015, dist * 0.01)
    const nextFar = dist < 45 ? Math.max(120, dist * 400) : Math.max(18000, dist * 16)
    const nearRelDiff = Math.abs(this.camera.near - nextNear) / Math.max(this.camera.near, 1e-6)
    const farRelDiff = Math.abs(this.camera.far - nextFar) / Math.max(this.camera.far, 1e-6)
    if (nearRelDiff > 0.2 || farRelDiff > 0.2) {
      this.camera.near = nextNear
      this.camera.far = nextFar
      this.camera.updateProjectionMatrix()
    }
  }

  _handleResize() {
    if (this._disposed) return
    const width = Math.max(240, this.container.clientWidth || 800)
    const height = Math.max(200, this.container.clientHeight || 600)
    this.camera.aspect = width / height
    this.camera.updateProjectionMatrix()
    this.renderer.setSize(width, height)
    this.labelRenderer.setSize(width, height)
    this.requestRender(3)
  }

  _animate(now) {
    if (this._disposed) return
    this._rafId = 0
    if (typeof document !== 'undefined' && document.hidden) {
      return
    }

    const hadFly = Boolean(this._flyAnim)
    this._updateFlyAnimation(now)
    const controlsChanged = Boolean(this.controls.update())

    const anyLayerBusy = this.layers.some(
      (l) => l.visible && typeof l.isBusy === 'function' && l.isBusy()
    )
    const hasAnimated = this.layers.some(
      (l) => l.visible && typeof l.hasAnimatedMarkers === 'function' && l.hasAnimatedMarkers()
    )
    const idlePulseDue = hasAnimated && (now - this._lastRenderTime >= this._idlePulseIntervalMs)

    const shouldRender =
      !this.demandRendering ||
      hadFly ||
      controlsChanged ||
      this._controlsChanging ||
      this._isPointerDragging ||
      this._dirtyFrames > 0 ||
      anyLayerBusy ||
      idlePulseDue

    if (shouldRender) {
      const renderDt = Math.min(0.15, Math.max(0.008, (now - this._lastRenderTime) / 1000))
      this._lastRenderTime = now
      if (this._dirtyFrames > 0) {
        this._dirtyFrames -= 1
      }

      this._updateNearFar()

      for (const layer of this.layers) {
        if (layer.visible) {
          layer.update(renderDt, this.camera, this)
        }
      }

      this.renderer.render(this.scene, this.camera)
      this.labelRenderer.render(this.scene, this.camera)

      const center = this.getCenterLngLat()
      const zoom = this.getApproxZoom()
      const pitchDeg = this.getPitchDeg()
      const bearingDeg = this.getBearingDeg()
      const sig = `${center.lng.toFixed(4)}|${center.lat.toFixed(4)}|${zoom.toFixed(2)}|${pitchDeg}|${bearingDeg}`
      if (sig !== this._lastCameraSig) {
        this._lastCameraSig = sig
        this.onCameraMove?.({
          center,
          zoom,
          pitchDeg,
          bearingDeg
        })
      }
    }

    this._scheduleFrame()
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
    this.controls.removeEventListener('change', this._onControlsChange)
    this.controls.removeEventListener('end', this._onControlsEnd)
    this.renderer.domElement.removeEventListener('pointerdown', this._onPointerDown)
    this.renderer.domElement.removeEventListener('pointermove', this._onPointerMove)
    this.renderer.domElement.removeEventListener('pointerup', this._onPointerUp)
    this.renderer.domElement.removeEventListener('pointercancel', this._onPointerCancel)
    if (typeof document !== 'undefined') {
      document.removeEventListener('visibilitychange', this._onVisibilityChange)
    }

    if (this._userLocationObj) {
      this.scene.remove(this._userLocationObj)
      this._userLocationObj.element?.remove?.()
      this._userLocationObj = null
    }

    for (const layer of [...this.layers]) {
      layer.dispose()
    }
    this.layers = []

    this.controls.dispose()
    this.renderer.dispose()
    if (this.renderer.domElement.parentNode === this.container) {
      this.container.removeChild(this.renderer.domElement)
    }
    if (this.labelRenderer.domElement.parentNode === this.container) {
      this.container.removeChild(this.labelRenderer.domElement)
    }
  }
}

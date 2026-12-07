import * as THREE from 'three'
import { TilesRenderer } from '3d-tiles-renderer'
import { PriorityQueue } from '3d-tiles-renderer/core'
import {
  GeneratedSurfacePlugin,
  ImageOverlayPlugin,
  XYZTilesOverlay
} from '3d-tiles-renderer/plugins'
import { BaseLayer } from './BaseLayer'
import {
  DEFAULT_ORIGIN,
  MAX_MERCATOR,
  WORLD_UNITS_PER_METER,
  getOriginMercator,
  lngLatToWorld
} from '../core/coords'
import { resolveEffectiveBasemap, resolveTiandituLayerPair } from '../sources/tileSources'
import { createTiandituTileFetcher } from '../sources/tileFetcher'

// 中国大陆简化参考轮廓（WGS-84，仅用于离线兜底底图绘制）
const CHINA_OUTLINE_COORDS = [
  [121.6, 53.3], [126.9, 51.6], [134.8, 48.4], [130.9, 42.7], [124.4, 39.9],
  [121.6, 38.9], [117.7, 39.0], [122.4, 37.4], [119.5, 34.8], [121.9, 31.1],
  [121.4, 28.4], [119.5, 25.5], [116.7, 23.3], [114.1, 22.3], [110.4, 20.0],
  [108.0, 21.5], [104.0, 22.6], [101.2, 21.4], [97.8, 24.0], [97.5, 28.1],
  [92.0, 27.8], [88.9, 27.4], [85.2, 28.3], [79.0, 32.5], [75.0, 37.3],
  [73.5, 39.5], [76.2, 41.2], [80.3, 44.8], [86.0, 48.8], [91.0, 46.8],
  [97.0, 42.8], [104.5, 41.8], [111.8, 43.8], [117.5, 49.5], [121.6, 53.3]
]
const HAINAN_COORDS = [
  [108.7, 19.3], [110.4, 20.1], [111.0, 19.6], [110.3, 18.6], [109.5, 18.2], [108.7, 18.8], [108.7, 19.3]
]
const TAIWAN_COORDS = [
  [120.1, 23.0], [120.8, 24.5], [121.6, 25.2], [121.9, 24.6], [121.5, 23.1], [120.8, 21.9], [120.1, 23.0]
]

/**
 * 2.5D 平面瓦片底图图层
 * 在线模式使用 three.js + 3d-tiles-renderer (GeneratedSurfacePlugin + ImageOverlayPlugin + XYZTilesOverlay)
 * 无密钥或网络异常时自动支持程序化离线经纬底图兜底。
 */
export class BaseMapLayer extends BaseLayer {
  constructor(options = {}) {
    super(options.id || 'base-map-layer')
    this.origin = options.origin || DEFAULT_ORIGIN
    this.requestedMode = options.mode || 'satellite'
    this.tileSource = options.tileSource !== undefined ? options.tileSource : (options.tk || '')
    this.getAuthToken = typeof options.getAuthToken === 'function' ? options.getAuthToken : null
    this.useExternalProvinceOffline = Boolean(options.useExternalProvinceOffline)
    this.effectiveMode = resolveEffectiveBasemap(this.requestedMode, this.tileSource)
    this.onTileError = typeof options.onTileError === 'function' ? options.onTileError : null
    this.onTileRecover = typeof options.onTileRecover === 'function' ? options.onTileRecover : null
    this.onModeChange = typeof options.onModeChange === 'function' ? options.onModeChange : null

    this.group = new THREE.Group()
    this.group.name = 'GisBaseMapLayer'

    this.tiles = null
    this._tileFetcher = null
    this._overlayPlugin = null
    this._activePairSig = ''
    this._registeredCamera = null
    this._errorNotified = false
    this._consecutiveErrors = 0
    this._offlineGroup = null
    this._backdropMesh = null
    this._gridHelper = null

    this._buildBackdropAndOffline()
  }

  attach(engine) {
    super.attach(engine)
    engine.scene.add(this.group)
    this._rebuildTileRenderer()
  }

  detach() {
    if (this.engine?.scene) {
      this.engine.scene.remove(this.group)
    }
    super.detach()
  }

  setVisible(visible) {
    super.setVisible(visible)
    this.group.visible = this.visible
    this.engine?.requestRender(2)
  }

  setMode(mode, sourceOrTk = this.tileSource) {
    this.requestedMode = mode || 'satellite'
    this.tileSource = typeof sourceOrTk === 'string' ? sourceOrTk.trim() : (sourceOrTk || '')
    const nextPair = resolveTiandituLayerPair(this.requestedMode, this.tileSource)
    const nextEffective = nextPair ? nextPair.mode : 'offline'
    const nextSig = this._pairSignature(nextPair)
    if ((this.tiles || nextSig === 'offline') && nextSig === this._activePairSig && this.effectiveMode === nextEffective) {
      this.onModeChange?.(this.effectiveMode)
      return this.effectiveMode
    }
    this.effectiveMode = nextEffective
    this._errorNotified = false
    this._consecutiveErrors = 0
    this._rebuildTileRenderer()
    this.engine?.requestRender(4)
    this.onModeChange?.(this.effectiveMode)
    return this.effectiveMode
  }

  _pairSignature(pair) {
    if (!pair) return 'offline'
    return [pair.mode, pair.isProxy ? '1' : '0', pair.baseUrl, pair.labelUrl, pair.darkTint ? '1' : '0'].join('|')
  }

  _buildBackdropAndOffline() {
    // 1. 深海背景平面（避免瓦片未加载完时露黑底）
    const bgGeo = new THREE.PlaneGeometry(42000, 42000)
    const bgMat = new THREE.MeshBasicMaterial({
      color: 0x051126,
      depthWrite: false
    })
    const bgMesh = new THREE.Mesh(bgGeo, bgMat)
    bgMesh.rotation.x = -Math.PI / 2
    bgMesh.position.y = -0.6
    bgMesh.renderOrder = -2
    this._backdropMesh = bgMesh
    this.group.add(bgMesh)

    // 2. 离线兜底组：经纬网格 + 中国大陆/海南/台湾轮廓挤出面与发光边界
    const offline = new THREE.Group()
    offline.name = 'GisOfflineFallback'

    const grid = this._createGraticuleLines()
    this._gridHelper = grid
    offline.add(grid)

    if (!this.useExternalProvinceOffline) {
      const landGroup = new THREE.Group()
      for (const coords of [CHINA_OUTLINE_COORDS, HAINAN_COORDS, TAIWAN_COORDS]) {
        const { fillMesh, outlineLine } = this._createLandPolygon(coords)
        landGroup.add(fillMesh)
        landGroup.add(outlineLine)
      }
      offline.add(landGroup)
    }

    this._offlineGroup = offline
    this.group.add(offline)
  }

  _createGraticuleLines() {
    const positions = []
    for (let lng = 70; lng <= 140; lng += 5) {
      for (let lat = 15; lat < 55; lat += 2) {
        const a = lngLatToWorld(lng, lat, -200, this.origin)
        const b = lngLatToWorld(lng, lat + 2, -200, this.origin)
        positions.push(a.x, a.y, a.z, b.x, b.y, b.z)
      }
    }
    for (let lat = 15; lat <= 55; lat += 5) {
      for (let lng = 70; lng < 140; lng += 2) {
        const a = lngLatToWorld(lng, lat, -200, this.origin)
        const b = lngLatToWorld(lng + 2, lat, -200, this.origin)
        positions.push(a.x, a.y, a.z, b.x, b.y, b.z)
      }
    }
    const geo = new THREE.BufferGeometry()
    geo.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3))
    const mat = new THREE.LineBasicMaterial({
      color: 0x3b82f6,
      transparent: true,
      opacity: 0.22
    })
    return new THREE.LineSegments(geo, mat)
  }

  _createLandPolygon(coords) {
    // Shape 在 XY 平面构建后再绕 X 轴旋转 -90°，因此 y 取 -world.z
    const shape = new THREE.Shape()
    const linePts = []
    coords.forEach(([lng, lat], idx) => {
      const w = lngLatToWorld(lng, lat, 0, this.origin)
      if (idx === 0) {
        shape.moveTo(w.x, -w.z)
      } else {
        shape.lineTo(w.x, -w.z)
      }
      linePts.push(new THREE.Vector3(w.x, 0.25, w.z))
    })

    const geo = new THREE.ShapeGeometry(shape)
    const mat = new THREE.MeshBasicMaterial({
      color: 0x102a5c,
      transparent: true,
      opacity: 0.92,
      side: THREE.DoubleSide
    })
    const fillMesh = new THREE.Mesh(geo, mat)
    fillMesh.rotation.x = -Math.PI / 2
    fillMesh.position.y = 0.05

    const lineGeo = new THREE.BufferGeometry().setFromPoints(linePts)
    const lineMat = new THREE.LineBasicMaterial({
      color: 0x60a5fa,
      transparent: true,
      opacity: 0.85
    })
    const outlineLine = new THREE.Line(lineGeo, lineMat)

    return { fillMesh, outlineLine }
  }

  _rebuildTileRenderer() {
    this._disposeTilesRenderer()

    const pair = resolveTiandituLayerPair(this.requestedMode, this.tileSource)
    this.effectiveMode = pair ? pair.mode : 'offline'
    this._activePairSig = this._pairSignature(pair)

    if (this._offlineGroup) {
      this._offlineGroup.visible = !pair
    }
    if (this._backdropMesh) {
      this._backdropMesh.visible = true
    }

    if (!pair || !this.engine) {
      this.engine?.requestRender(2)
      return
    }

    const reportTileFailure = (err) => {
      if (!err || err.name === 'AbortError') return
      if (err.tileErrorKind === 'auth_error') {
        if (!this._errorNotified) {
          this._errorNotified = true
          this.onTileError?.(err)
        }
        return
      }
      this._consecutiveErrors += 1
      if (this._consecutiveErrors >= 5 && !this._errorNotified) {
        this._errorNotified = true
        this.onTileError?.(err)
      }
    }

    const tileFetcher = createTiandituTileFetcher({
      maxConcurrency: pair.isProxy ? 12 : 4,
      minIntervalMs: pair.isProxy ? 0 : 60,
      getAuthToken: this.getAuthToken,
      onTileSuccess: () => {
        this._consecutiveErrors = 0
        this.engine?.requestRender(3)
        if (this._errorNotified) {
          this._errorNotified = false
          this.onTileRecover?.()
        }
      },
      onFatalError: (err) => {
        reportTileFailure(err)
      }
    })
    this._tileFetcher = tileFetcher

    const baseOverlay = new XYZTilesOverlay({
      url: pair.baseUrl,
      levels: 18,
      tileDimension: 256,
      projection: 'EPSG:3857'
    })
    const labelOverlay = new XYZTilesOverlay({
      url: pair.labelUrl,
      levels: 18,
      tileDimension: 256,
      projection: 'EPSG:3857'
    })

    // 使用跨图层共享的优先级限流队列（底图优先于注记），代理模式支持高并发 Keep-Alive 拉取
    baseOverlay.fetch = (url, opts) => tileFetcher.fetch(url, { ...opts, priority: 0 })
    labelOverlay.fetch = (url, opts) => tileFetcher.fetch(url, { ...opts, priority: 1, optionalOverlay: true })

    const tiles = new TilesRenderer()
    const parseQueue = new PriorityQueue()
    parseQueue.maxJobs = 16
    parseQueue.priorityCallback = tiles.parseQueue.priorityCallback
    tiles.parseQueue = parseQueue
    if (tiles.downloadQueue) {
      tiles.downloadQueue.maxJobsPerOrigin = Math.max(tiles.downloadQueue.maxJobsPerOrigin || 25, 16)
    }

    const overlayPlugin = new ImageOverlayPlugin({
      overlays: [labelOverlay],
      resolution: 256,
      enableTileSplitting: false
    })
    this._overlayPlugin = overlayPlugin

    tiles.registerPlugin(
      new GeneratedSurfacePlugin({
        overlay: baseOverlay,
        projection: 'source',
        center: true,
        applyOverlayTexture: true
      })
    )
    tiles.registerPlugin(overlayPlugin)
    tiles.errorTarget = 5.5
    tiles.loadAncestors = false
    tiles.loadSiblings = false

    // 对齐 ProjectedSurface([-0.5, 0.5] XY) -> 世界坐标 (1 unit = 1 km, Y-up, -Z=北)
    const worldSpan = 2 * MAX_MERCATOR * WORLD_UNITS_PER_METER
    const originMerc = getOriginMercator(this.origin)
    tiles.group.scale.set(worldSpan, worldSpan, worldSpan)
    tiles.group.rotation.x = -Math.PI / 2
    tiles.group.position.set(
      -originMerc.x * WORLD_UNITS_PER_METER,
      0,
      originMerc.y * WORLD_UNITS_PER_METER
    )
    tiles.group.updateMatrixWorld(true)

    if (pair.darkTint) {
      tiles.addEventListener('load-model', ({ scene }) => {
        this._applyDarkVectorTheme(scene)
        this.engine?.requestRender(3)
      })
    } else {
      tiles.addEventListener('load-model', () => {
        this.engine?.requestRender(3)
      })
    }

    tiles.addEventListener('tile-visibility-change', () => {
      this.engine?.requestRender(3)
    })
    tiles.addEventListener('tiles-load-end', () => {
      this.engine?.requestRender(3)
    })
    tiles.addEventListener('needs-update', () => {
      this.engine?.requestRender(3)
    })
    tiles.addEventListener('needs-render', () => {
      this.engine?.requestRender(3)
    })

    tiles.addEventListener('load-error', (evt) => {
      const err = evt?.error
      if (!err || err.name === 'AbortError' || err.tileErrorKind) {
        return
      }
      reportTileFailure(err)
    })

    this.tiles = tiles
    this._registeredCamera = null
    this.group.add(tiles.group)
  }

  _applyDarkVectorTheme(scene) {
    scene.traverse((obj) => {
      if (!obj.isMesh || !obj.material) return
      const mat = obj.material
      if (mat.userData?.darkVecPatched) return
      const prevCompile = mat.onBeforeCompile
      mat.userData = { ...(mat.userData || {}), darkVecPatched: true }
      mat.customProgramCacheKey = () => 'tianditu-darkvec-v1'
      mat.onBeforeCompile = (shader, renderer) => {
        if (typeof prevCompile === 'function') {
          prevCompile(shader, renderer)
        }
        shader.fragmentShader = shader.fragmentShader.replace(
          '#include <map_fragment>',
          /* glsl */ `
          #include <map_fragment>
          {
            float lum = dot( diffuseColor.rgb, vec3( 0.299, 0.587, 0.114 ) );
            vec3 navyBg = vec3( 0.025, 0.082, 0.200 );
            vec3 roadGlow = vec3( 0.220, 0.540, 0.920 );
            float edge = pow( clamp( 1.0 - lum, 0.0, 1.0 ), 1.45 );
            diffuseColor.rgb = mix( navyBg, roadGlow, edge );
          }
          `
        )
      }
      mat.needsUpdate = true
    })
  }

  isBusy() {
    if (!this.visible || !this.tiles) return false
    const t = this.tiles
    const op = this._overlayPlugin
    return Boolean(
      t.isLoading ||
      this._tileFetcher?.isBusy?.() ||
      (t.stats?.queued || 0) > 0 ||
      (t.stats?.downloading || 0) > 0 ||
      (t.stats?.parsing || 0) > 0 ||
      (t.parseQueue?.currJobs || 0) > 0 ||
      (t.parseQueue?.items?.length || 0) > 0 ||
      (t.processNodeQueue?.currJobs || 0) > 0 ||
      (t.processNodeQueue?.items?.length || 0) > 0 ||
      (op?.processQueue?.currJobs || 0) > 0 ||
      (op?.processQueue?.items?.length || 0) > 0
    )
  }

  update(_dt, camera, engine) {
    if (!this.visible || !this.tiles || !camera || !engine?.renderer) return
    if (this._registeredCamera !== camera) {
      this.tiles.setCamera(camera)
      this._registeredCamera = camera
    }
    this.tiles.setResolutionFromRenderer(camera, engine.renderer)
    camera.updateMatrixWorld()
    this.tiles.group.updateMatrixWorld()
    this.tiles.update()
  }

  _disposeTilesRenderer() {
    this._activePairSig = ''
    this._overlayPlugin = null
    if (this._tileFetcher) {
      this._tileFetcher.dispose()
      this._tileFetcher = null
    }
    if (this.tiles) {
      this.group.remove(this.tiles.group)
      this.tiles.dispose()
      this.tiles = null
      this._registeredCamera = null
    }
  }

  _disposeStaticMeshes() {
    this.group.traverse((obj) => {
      if (obj.geometry) {
        obj.geometry.dispose()
      }
      if (obj.material) {
        if (Array.isArray(obj.material)) {
          obj.material.forEach((m) => m.dispose())
        } else {
          obj.material.dispose()
        }
      }
    })
  }

  dispose() {
    this._disposeTilesRenderer()
    this._disposeStaticMeshes()
    this.detach()
  }
}

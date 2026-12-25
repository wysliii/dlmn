import Supercluster from 'supercluster'
import { DEFAULT_AMAP_PLUGINS, loadAmapLocaSdk, loadAmapSdk } from '@/utils/amapLoader'
import { gcj02ToWgs84Exact, wgs84ToGcj02 } from '@/utils/coordTransform'
import { AMAP_PIN_CURSOR_CSS } from '@/utils/mapGeolocation'
import { createAmapUserLocationOverlay } from '@/utils/amapLocationOverlay'
import { amapZoomToDistanceKm, distanceKmToAmapZoom } from '@/gis/core/coords'
import { getAmapBasemapMeta } from '@/gis/sources/tileSources'
import { normalizeProvinceShortName } from '@/views/home/homeDataUtils'
import chinaProvincesGeo from '@/gis/data/chinaProvincesGeo.json'
import { AmapBuildingLayer } from './AmapBuildingLayer'
import {
  buildLocaPrismGeoJson,
  buildLocaProvinceGeoJson,
  buildLocaPulseLinkGeoJson,
  buildLocaScatterGeoJson,
  computeStatBarHeightPx,
  createPulseRingTextureDataUrl,
  dedupeRingPoints,
  estimatePillBox,
  hexToRgba,
  normalizePolygonRingsToAmapPath,
  radToDeg,
  resolveStatBarLayout,
  shiftHexColor
} from './amap3dUtils'

const SCENE_COLORS = {
  GENERAL: '#3b82f6',
  OFFICE: '#3b82f6',
  NORTH_HEATING: '#3b82f6',
  SCHOOL: '#f59e0b',
  HOSPITAL_24H: '#10b981',
  MUNICIPAL_STREETLIGHT: '#a855f7'
}

const AMAP_3D_STYLE_ID = 'amap-3d-engine-styles'

function ensureAmapMarkerStyles() {
  if (typeof document === 'undefined' || document.getElementById(AMAP_3D_STYLE_ID)) return
  const style = document.createElement('style')
  style.id = AMAP_3D_STYLE_ID
  style.textContent = `
    .amap-pin-wrap {
      position: relative;
      display: flex;
      flex-direction: column;
      align-items: center;
      cursor: pointer;
      user-select: none;
    }
    .amap-pin-label {
      margin-bottom: 5px;
      padding: 2px 8px;
      border-radius: 6px;
      background: rgba(6, 20, 46, 0.86);
      border: 1px solid rgba(96, 165, 250, 0.45);
      color: #f8fafc;
      font-size: 12px;
      font-weight: 500;
      white-space: nowrap;
      box-shadow: 0 4px 12px rgba(2, 8, 22, 0.45);
    }
    .amap-pin-label.is-selected {
      background: rgba(29, 78, 216, 0.94);
      border-color: rgba(147, 197, 253, 0.95);
      font-weight: 600;
    }
    .amap-pin-head {
      position: relative;
      width: 14px;
      height: 14px;
      border-radius: 50%;
      border: 2px solid #ffffff;
      box-shadow: 0 0 12px rgba(59, 130, 246, 0.85);
      transition: transform 0.15s ease;
    }
    .amap-pin-wrap:hover .amap-pin-head,
    .amap-pin-head.is-selected {
      transform: scale(1.28);
      border-color: #bfdbfe;
    }
    .amap-pin-pulse {
      position: absolute;
      left: 50%;
      bottom: -4px;
      width: 24px;
      height: 10px;
      border-radius: 50%;
      transform: translateX(-50%);
      border: 1.5px solid currentColor;
      opacity: 0.72;
      pointer-events: none;
    }
    .amap-stat-pill {
      display: inline-flex;
      align-items: center;
      gap: 6px;
      padding: 2px 8px;
      border-radius: 999px;
      background: rgba(6, 20, 46, 0.88);
      border: 1px solid rgba(56, 189, 248, 0.5);
      color: #f8fafc;
      font-size: 12px;
      white-space: nowrap;
      cursor: pointer;
      box-shadow: 0 4px 12px rgba(2, 8, 22, 0.5);
    }
    .amap-stat-pill.is-selected {
      background: rgba(29, 78, 216, 0.94);
      border-color: rgba(147, 197, 253, 0.95);
    }
    .amap-stat-pill .stat-val {
      font-weight: 700;
      color: #7dd3fc;
    }
    .amap-cluster-pill {
      min-width: 30px;
      height: 30px;
      padding: 0 8px;
      border-radius: 999px;
      border: 1.5px solid #bfdbfe;
      background: radial-gradient(circle at 32% 30%, #60a5fa 0%, #1d4ed8 100%);
      color: #ffffff;
      font-size: 12px;
      font-weight: 700;
      display: inline-flex;
      align-items: center;
      justify-content: center;
      cursor: pointer;
      box-shadow: 0 0 14px rgba(59, 130, 246, 0.72);
    }
  `
  document.head.appendChild(style)
}

function escapeHtml(raw) {
  return String(raw ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;')
}

function hexIntToCss(hexInt, fallback = '#2563eb') {
  const num = Number(hexInt)
  if (!Number.isFinite(num)) return fallback
  return `#${Math.max(0, Math.min(0xffffff, Math.round(num))).toString(16).padStart(6, '0')}`
}

/**
 * 基于高德 JS API 2.0 + Loca 2.0 + Canvas 2D (AMap.CustomLayer) 的真 3D 城市地图引擎
 * - 自动处理 WGS-84 <-> GCJ-02 坐标无偏映射
 * - 支持 Loca 2.0 3D 省域立体挤压墙体、WebGL 六棱柱指标柱、抛物线脉冲飞线与呼吸光环
 * - 支持原生 3D 建筑楼块与可选 3D 地形；Loca 加载异常时自动平滑降级为 Canvas 2D 渲染
 */
export class Amap3DEngine {
  constructor(container, options = {}) {
    if (!container) {
      throw new Error('Amap3DEngine requires a valid DOM container')
    }
    this.container = container
    this.amapKey = typeof options.amapKey === 'string' ? options.amapKey.trim() : ''
    this.securityJsCode = typeof options.securityJsCode === 'string' ? options.securityJsCode.trim() : ''
    this.basemap = options.basemap || 'amap_darkblue'
    this.showBuildings3D = options.showBuildings3D !== false
    this.showTerrain3D = Boolean(options.showTerrain3D)
    this.showProvinceBoundaries = options.showProvinceBoundaries !== false
    this.clusterEnabled = options.clusterEnabled !== false
    this.labelsVisible = options.labelsVisible !== false
    this.flylinesVisible = options.flylinesVisible !== false
    this.metricMode = options.metricMode || 'MARKER'
    this.initialCenter = options.initialCenter || { lng: 105.0, lat: 36.2, distance: 4500, pitchDeg: 48 }

    this.onCameraMove = typeof options.onCameraMove === 'function' ? options.onCameraMove : null
    this.onPickProject = typeof options.onPickProject === 'function' ? options.onPickProject : null
    this.onPickGround = typeof options.onPickGround === 'function' ? options.onPickGround : null
    this.onDrillDownProvince = typeof options.onDrillDownProvince === 'function' ? options.onDrillDownProvince : null
    this.onSelectClear = typeof options.onSelectClear === 'function' ? options.onSelectClear : null
    this.onPickBuilding = typeof options.onPickBuilding === 'function' ? options.onPickBuilding : null

    this.AMap = null
    this.map = null
    this._Loca = null
    this._loca = null
    this._locaReady = false
    this._locaProvinceLayer = null
    this._locaScatterLayer = null
    this._locaPrismLayer = null
    this._locaPulseLinkLayer = null
    this._pulseTextureUrl = ''

    this._disposed = false
    this._pickGroundMode = false
    this._selectedId = null
    this._activeProvince = ''
    this._hoveredProvince = ''

    this._projects = []
    this._statItems = []
    this._metricMeta = { id: 'PV_CAP', color: '#38bdf8' }
    this._flyArcs = []
    this._provinceValues = {}
    this._provinceAccentCss = '#2563eb'
    this._provinceGeoMeta = []

    this._clusterIndex = new Supercluster({
      radius: 56,
      maxZoom: 15,
      minPoints: 2
    })

    this._satLayer = null
    this._roadNetLayer = null
    this._buildingsLayer = null
    this._provincePolygons = new Map()
    this._nineDashLines = []
    this._markerOverlays = []
    this._statOverlayEntries = []
    this._flyOverlays = []
    this._buildingLayer = null
    this._userLocationOverlay = null
    this._pendingBuildingSpecs = []
    this._pendingBuildingZoneStatuses = null

    this._statCanvas = null
    this._statCustomLayer = null
    this._lastZoomBucket = -1
    this._lastPrismZoomBucket = -1
    this._flyTimer = null
    this._onVisibilityChange = null
  }

  async init() {
    ensureAmapMarkerStyles()
    const AMap = await loadAmapSdk(this.amapKey, this.securityJsCode, DEFAULT_AMAP_PLUGINS)
    if (this._disposed) return this
    this.AMap = AMap

    const initLng = Number(this.initialCenter?.lng ?? 105.0)
    const initLat = Number(this.initialCenter?.lat ?? 36.2)
    const initDist = Number(this.initialCenter?.distance ?? 4500)
    const initPitch = Math.max(0, Math.min(78, Number(this.initialCenter?.pitchDeg ?? 48)))
    const centerGcj = wgs84ToGcj02(initLng, initLat)
    const meta = getAmapBasemapMeta(this.basemap)

    const mapOpts = {
      viewMode: '3D',
      zoom: distanceKmToAmapZoom(initDist),
      center: centerGcj,
      pitch: initPitch,
      rotation: 0,
      pitchEnable: true,
      rotateEnable: true,
      buildingAnimation: true,
      showBuildingBlock: this.showBuildings3D,
      expandZoomRange: true,
      zooms: [3, 20],
      skyColor: meta.isDark ? '#07142e' : '#cfe5ff',
      features: this._buildMapFeatures()
    }
    if (this.showTerrain3D) {
      mapOpts.terrain = true
    }
    if (meta.mapStyle && meta.mapStyle !== 'amap://styles/normal') {
      mapOpts.mapStyle = meta.mapStyle
    }

    const map = new AMap.Map(this.container, mapOpts)
    this.map = map

    this._initBaseExtraLayers(meta)
    this._initProvincePolygons()
    this._bindMapEvents()

    // 3D 地形 (DEM) 与 Loca 2.0 平面投影存在冲突，仅在标准平面 3D 模式下激活 Loca 真 3D 图层
    if (!this.showTerrain3D) {
      await this._initLoca3D(centerGcj)
      if (this._disposed) return this
    }

    this._initBuildingLayer()
    this._syncProvinceStyles()
    this._syncMarkers(true)
    this._syncLocaScatter()
    this._rebuildStatBars()
    this._rebuildFlylines()
    this._emitCameraState()
    return this
  }

  async _initLoca3D(centerGcj) {
    try {
      const Loca = await loadAmapLocaSdk(this.amapKey, this.securityJsCode)
      if (!Loca || this._disposed || !this.map) return
      this._Loca = Loca

      const loca = new Loca.Container({ map: this.map })
      loca.ambLight = { intensity: 0.68, color: '#dbeafe' }
      loca.dirLight = {
        intensity: 1.05,
        color: '#ffffff',
        target: [0, 0, 0],
        position: [0.4, -0.7, 1.0]
      }
      loca.pointLight = {
        color: '#38bdf8',
        position: [centerGcj[0], centerGcj[1], 1200000],
        intensity: 1.2,
        distance: 3200000
      }

      if (typeof Loca.PolygonLayer === 'function') {
        this._locaProvinceLayer = new Loca.PolygonLayer({
          zooms: [3, 10.2],
          zIndex: 18,
          opacity: 0.9,
          shininess: 14,
          cullface: 'none',
          hasSide: true,
          depth: true,
          visible: this.showProvinceBoundaries
        })
        loca.add(this._locaProvinceLayer)
      }

      if (typeof Loca.ScatterLayer === 'function') {
        this._locaScatterLayer = new Loca.ScatterLayer({
          zooms: [3, 20],
          zIndex: 114,
          opacity: 1,
          depth: false,
          visible: false
        })
        loca.add(this._locaScatterLayer)
      }

      if (typeof Loca.PulseLinkLayer === 'function') {
        this._locaPulseLinkLayer = new Loca.PulseLinkLayer({
          zooms: [3, 15],
          zIndex: 116,
          opacity: 1,
          depth: false,
          visible: false
        })
        loca.add(this._locaPulseLinkLayer)
      }

      if (typeof Loca.PrismLayer === 'function') {
        this._locaPrismLayer = new Loca.PrismLayer({
          zooms: [3, 20],
          zIndex: 120,
          opacity: 0.94,
          shininess: 22,
          cullface: 'none',
          hasSide: true,
          depth: true,
          visible: false
        })
        loca.add(this._locaPrismLayer)
      }

      this._pulseTextureUrl = createPulseRingTextureDataUrl('#38bdf8')
      this._loca = loca
      this._locaReady = true
      loca.animate?.start?.()

      if (typeof document !== 'undefined' && !this._onVisibilityChange) {
        this._onVisibilityChange = () => {
          if (this._disposed || !this._loca?.animate) return
          try {
            if (document.hidden) {
              this._loca.animate.pause?.()
            } else {
              this._loca.animate.start?.()
            }
          } catch {
            // ignore
          }
        }
        document.addEventListener('visibilitychange', this._onVisibilityChange)
      }
    } catch (err) {
      this._locaReady = false
      this._loca = null
      console.warn('[Amap3DEngine] Loca 3D init skipped:', err)
    }
  }

  _buildMapFeatures() {
    const list = ['bg', 'road', 'point']
    if (this.showBuildings3D) {
      list.splice(2, 0, 'building')
    }
    return list
  }

  _initBaseExtraLayers(meta) {
    if (!this.AMap || !this.map) return
    const extraLayers = []
    if (typeof this.AMap.TileLayer?.Satellite === 'function') {
      this._satLayer = new this.AMap.TileLayer.Satellite({
        zIndex: 2,
        visible: Boolean(meta.isSatellite)
      })
      extraLayers.push(this._satLayer)
    }
    if (typeof this.AMap.TileLayer?.RoadNet === 'function') {
      this._roadNetLayer = new this.AMap.TileLayer.RoadNet({
        zIndex: 3,
        visible: Boolean(meta.isSatellite)
      })
      extraLayers.push(this._roadNetLayer)
    }
    if (typeof this.AMap.Buildings === 'function') {
      try {
        this._buildingsLayer = new this.AMap.Buildings({
          zooms: [15, 20],
          zIndex: 11,
          heightFactor: 1.35,
          opacity: 0.88,
          wallColor: 'rgba(30, 58, 138, 0.72)',
          roofColor: 'rgba(56, 189, 248, 0.85)',
          visible: Boolean(meta.isSatellite && this.showBuildings3D)
        })
        extraLayers.push(this._buildingsLayer)
      } catch {
        this._buildingsLayer = null
      }
    }
    if (extraLayers.length > 0) {
      this.map.add(extraLayers)
    }
  }

  _initProvincePolygons() {
    if (!this.AMap || !this.map) return
    const AMap = this.AMap
    const polyOverlays = []
    const nineDashOverlays = []

    for (const feature of chinaProvincesGeo.features || []) {
      const props = feature.properties || {}
      const geom = feature.geometry
      if (!geom) continue

      if (props.isNineDash) {
        for (const line of geom.coordinates || []) {
          const cleanLine = dedupeRingPoints(line)
          if (cleanLine.length < 2) continue
          const path = cleanLine.map(([lng, lat]) => wgs84ToGcj02(lng, lat))
          const pl = new AMap.Polyline({
            path,
            strokeColor: '#38bdf8',
            strokeWeight: 1.5,
            strokeOpacity: 0.48,
            zIndex: 4,
            bubble: true,
            visible: this.showProvinceBoundaries
          })
          this._nineDashLines.push(pl)
          nineDashOverlays.push(pl)
        }
        continue
      }

      const shortName = props.shortName || normalizeProvinceShortName(props.name || '')
      if (!shortName) continue

      const gcjPolygons = []
      for (const poly of geom.coordinates || []) {
        const ringsForPoly = []
        for (const ring of poly || []) {
          const cleanRing = dedupeRingPoints(ring)
          if (cleanRing.length >= 3) {
            ringsForPoly.push(cleanRing.map(([lng, lat]) => wgs84ToGcj02(lng, lat)))
          }
        }
        if (ringsForPoly.length > 0) {
          gcjPolygons.push(ringsForPoly)
        }
      }
      if (gcjPolygons.length === 0) continue

      const normalizedPath = normalizePolygonRingsToAmapPath(gcjPolygons)
      if (!normalizedPath) continue

      const polygon = new AMap.Polygon({
        path: normalizedPath,
        strokeColor: '#60a5fa',
        strokeWeight: 1.2,
        strokeOpacity: 0.4,
        fillColor: '#2563eb',
        fillOpacity: 0.0,
        zIndex: 3,
        bubble: true,
        cursor: 'inherit',
        visible: this.showProvinceBoundaries
      })

      polygon.on('mouseover', () => {
        if (this._pickGroundMode || this._activeProvince) return
        if (this._hoveredProvince !== shortName) {
          this._hoveredProvince = shortName
          this._syncProvinceStyles()
        }
      })
      polygon.on('mouseout', () => {
        if (this._hoveredProvince === shortName) {
          this._hoveredProvince = ''
          this._syncProvinceStyles()
        }
      })
      polygon.on('dblclick', () => {
        if (this._pickGroundMode) return
        this.onDrillDownProvince?.({
          shortName,
          name: props.name || shortName,
          center: props.center || null,
          bbox: props.bbox || null
        })
      })

      this._provincePolygons.set(shortName, {
        shortName,
        name: props.name || shortName,
        center: props.center || null,
        bbox: props.bbox || [73, 18, 135, 53],
        polygon
      })
      this._provinceGeoMeta.push({
        shortName,
        name: props.name || shortName,
        gcjPolygons
      })
      polyOverlays.push(polygon)
    }

    if (polyOverlays.length > 0 || nineDashOverlays.length > 0) {
      this.map.add([...polyOverlays, ...nineDashOverlays])
    }
  }

  _ensureStatCanvasLayer() {
    if (this._statCustomLayer || !this.AMap || !this.map) return
    if (typeof this.AMap.CustomLayer !== 'function') return
    try {
      const canvas = document.createElement('canvas')
      canvas.style.pointerEvents = 'none'
      const customLayer = new this.AMap.CustomLayer(canvas, {
        zooms: [3, 20],
        zIndex: 120,
        alwaysRender: true
      })
      customLayer.render = () => {
        this._renderStatBarsCanvas()
      }
      this._statCanvas = canvas
      this._statCustomLayer = customLayer
      this.map.add(customLayer)
    } catch (err) {
      this._statCanvas = null
      this._statCustomLayer = null
      console.warn('[Amap3DEngine] CustomLayer init skipped:', err)
    }
  }

  _computeStatBarHeightPx(item, isSelected) {
    return computeStatBarHeightPx(item, isSelected)
  }

  _bindMapEvents() {
    if (!this.map) return

    const syncAll = () => {
      this._emitCameraState()
      this._syncMarkers(false)
      this._buildingLayer?.onViewportChange?.()
      if (this.metricMode !== 'MARKER' && this._locaReady && this._locaPrismLayer) {
        const zb = Math.max(2, Math.min(18, Math.round(this.getApproxZoom())))
        if (zb !== this._lastPrismZoomBucket) {
          this._lastPrismZoomBucket = zb
          const spreadMap = this._syncLocaPrisms()
          if (spreadMap) {
            for (const entry of this._statOverlayEntries) {
              const gcj = spreadMap.get(entry.id)
              if (gcj) {
                entry.gcj = gcj
                entry.marker?.setPosition?.(gcj)
              }
            }
          }
        }
      }
      if (this.metricMode !== 'MARKER' && this._statCustomLayer) {
        this._renderStatBarsCanvas()
      }
    }
    this.map.on('moveend', syncAll)
    this.map.on('zoomend', syncAll)
    this.map.on('camerachange', () => {
      this._emitCameraState()
      if (this.metricMode !== 'MARKER' && this._statCustomLayer) {
        this._renderStatBarsCanvas()
      }
    })
    this.map.on('click', (e) => {
      if (this._pickGroundMode && e?.lnglat) {
        const gcjLng = Number(e.lnglat.getLng())
        const gcjLat = Number(e.lnglat.getLat())
        const [wgsLng, wgsLat] = gcj02ToWgs84Exact(gcjLng, gcjLat)
        this.onPickGround?.({
          lng: Math.round(wgsLng * 1000000) / 1000000,
          lat: Math.round(wgsLat * 1000000) / 1000000
        })
        return
      }
      if (!this._pickGroundMode && e?.pixel) {
        try {
          const buildingHit = this._buildingLayer?.pickAtPixel?.(e.pixel.x, e.pixel.y)
          if (buildingHit) {
            this.onPickBuilding?.(buildingHit)
            return
          }
        } catch (err) {
          console.warn('[Amap3DEngine] building pick skipped:', err)
        }
      }
      if (!this._pickGroundMode && this.metricMode !== 'MARKER' && this._locaReady && this._locaPrismLayer && e?.pixel) {
        try {
          const hit = this._locaPrismLayer.queryFeature?.([e.pixel.x, e.pixel.y])
          const hitPid = hit?.properties?.projectId
          if (hitPid != null) {
            const proj = this._projects.find((p) => p.projectId === hitPid)
            if (proj) {
              this.onPickProject?.(proj)
              return
            }
          }
        } catch {
          // ignore Loca queryFeature errors
        }
      }
      this.onSelectClear?.()
    })
  }

  _emitCameraState() {
    if (!this.onCameraMove || !this.map) return
    this.onCameraMove({
      center: this.getCenterLngLat(),
      zoom: this.getApproxZoom(),
      distance: this.getDistanceKm(),
      pitchDeg: this.getPitchDeg(),
      bearingDeg: this.getBearingDeg()
    })
  }

  getCenterLngLat() {
    if (!this.map) {
      return {
        lng: Number(this.initialCenter?.lng ?? 105.0),
        lat: Number(this.initialCenter?.lat ?? 36.2)
      }
    }
    const c = this.map.getCenter()
    const [wgsLng, wgsLat] = gcj02ToWgs84Exact(Number(c.getLng()), Number(c.getLat()))
    return { lng: wgsLng, lat: wgsLat }
  }

  getApproxZoom() {
    if (!this.map) return 4.3
    return Number(this.map.getZoom() || 4.3)
  }

  getDistanceKm() {
    return amapZoomToDistanceKm(this.getApproxZoom())
  }

  getPitchDeg() {
    if (!this.map) return Number(this.initialCenter?.pitchDeg ?? 34)
    return Math.round(Number(this.map.getPitch() || 0))
  }

  getBearingDeg() {
    if (!this.map) return 0
    return Math.round(Number(this.map.getRotation() || 0))
  }

  lngLatToScreen(wgsLng, wgsLat) {
    if (!this.map || !this.AMap) return null
    const nLng = Number(wgsLng)
    const nLat = Number(wgsLat)
    if (!Number.isFinite(nLng) || !Number.isFinite(nLat)) return null
    const [gcjLng, gcjLat] = wgs84ToGcj02(nLng, nLat)
    const pt = this.map.lngLatToContainer(new this.AMap.LngLat(gcjLng, gcjLat))
    if (!pt) return null
    return {
      x: Number(pt.getX ? pt.getX() : pt.x),
      y: Number(pt.getY ? pt.getY() : pt.y)
    }
  }

  setPickGroundMode(active) {
    this._pickGroundMode = Boolean(active)
    if (this.map?.setDefaultCursor) {
      this.map.setDefaultCursor(this._pickGroundMode ? AMAP_PIN_CURSOR_CSS : 'grab')
    }
  }

  setUserLocation(loc) {
    if (!this.map || !this.AMap) return
    if (!loc || !Number.isFinite(Number(loc.lng)) || !Number.isFinite(Number(loc.lat))) {
      this._userLocationOverlay?.clear?.()
      return
    }
    const [gcjLng, gcjLat] = wgs84ToGcj02(Number(loc.lng), Number(loc.lat))
    if (!this._userLocationOverlay) {
      this._userLocationOverlay = createAmapUserLocationOverlay(this.AMap, this.map)
    }
    this._userLocationOverlay.update({
      gcjLng,
      gcjLat,
      accuracy: loc.accuracy,
      isApproximate: Boolean(loc.isApproximate)
    })
  }

  jumpTo({ lng = 105.0, lat = 36.2, distance = 4500, pitchDeg = 48, azimuthRad = 0 } = {}) {
    if (!this.map) return
    clearTimeout(this._flyTimer)
    const gcj = wgs84ToGcj02(lng, lat)
    const zoom = distanceKmToAmapZoom(distance)
    const pitch = Math.max(0, Math.min(78, Number(pitchDeg) || 0))
    const rotDeg = radToDeg(azimuthRad)
    this.map.setZoomAndCenter(zoom, gcj, true)
    this.map.setPitch(pitch, true)
    this.map.setRotation(rotDeg, true)
    this._emitCameraState()
    this._syncMarkers(true)
    if (this.metricMode !== 'MARKER' && this._statCustomLayer) {
      this._renderStatBarsCanvas()
    }
  }

  flyTo({ lng, lat, distance, zoom, pitchDeg, azimuthRad, durationMs = 700 } = {}) {
    if (!this.map) return
    clearTimeout(this._flyTimer)
    const curr = this.getCenterLngLat()
    const targetLng = lng ?? curr.lng
    const targetLat = lat ?? curr.lat
    const gcj = wgs84ToGcj02(targetLng, targetLat)
    const explicitZoom = zoom != null && Number.isFinite(Number(zoom))
      ? Math.max(3, Math.min(20, Number(zoom)))
      : null
    const targetZoom = explicitZoom != null
      ? explicitZoom
      : (distance != null ? distanceKmToAmapZoom(distance) : this.getApproxZoom())
    const dur = Math.max(180, Number(durationMs) || 650)

    this.map.setZoomAndCenter(targetZoom, gcj, false, dur)
    if (pitchDeg != null) {
      this.map.setPitch(Math.max(0, Math.min(78, Number(pitchDeg))), false, dur)
    }
    if (azimuthRad != null && Number.isFinite(Number(azimuthRad))) {
      this.map.setRotation(radToDeg(azimuthRad), false, dur)
    }
    this._flyTimer = setTimeout(() => {
      this._emitCameraState()
      this._syncMarkers(true)
      if (this.metricMode !== 'MARKER' && this._locaReady && this._locaPrismLayer) {
        const zb = Math.max(2, Math.min(18, Math.round(this.getApproxZoom())))
        if (zb !== this._lastPrismZoomBucket) {
          this._lastPrismZoomBucket = zb
          const spreadMap = this._syncLocaPrisms()
          if (spreadMap) {
            for (const entry of this._statOverlayEntries) {
              const nextGcj = spreadMap.get(entry.id)
              if (nextGcj) {
                entry.gcj = nextGcj
                entry.marker?.setPosition?.(nextGcj)
              }
            }
          }
        }
      }
      if (this.metricMode !== 'MARKER' && this._statCustomLayer) {
        this._renderStatBarsCanvas()
      }
    }, dur + 40)
  }

  zoomBy(factor = 0.7) {
    const nextDist = Math.max(0.04, Math.min(10000, this.getDistanceKm() * Number(factor || 1)))
    this.flyTo({ distance: nextDist, durationMs: 240 })
  }

  resetNorth() {
    this.flyTo({ azimuthRad: 0, durationMs: 360 })
  }

  toggle3DView() {
    if (this.getPitchDeg() >= 20) {
      this.flyTo({ pitchDeg: 0, azimuthRad: 0, durationMs: 500 })
    } else {
      this.flyTo({
        pitchDeg: 56,
        azimuthRad: (-18 * Math.PI) / 180,
        durationMs: 600
      })
    }
  }

  setPitchDeg(deg) {
    if (!this.map) return
    this.map.setPitch(Math.max(0, Math.min(78, Number(deg) || 0)), false, 240)
    this._emitCameraState()
  }

  setBasemapStyle(mode) {
    this.basemap = mode || 'amap_darkblue'
    if (!this.map) return
    const meta = getAmapBasemapMeta(this.basemap)
    this.map.setMapStyle(meta.mapStyle)
    if (typeof this.map.setFeatures === 'function') {
      this.map.setFeatures(this._buildMapFeatures())
    }
    if (typeof this.map.setSkyColor === 'function') {
      this.map.setSkyColor(meta.isDark ? '#07142e' : '#cfe5ff')
    }
    if (this._satLayer) {
      if (meta.isSatellite) this._satLayer.show?.()
      else this._satLayer.hide?.()
    }
    if (this._roadNetLayer) {
      if (meta.isSatellite) this._roadNetLayer.show?.()
      else this._roadNetLayer.hide?.()
    }
    if (this._buildingsLayer) {
      if (meta.isSatellite && this.showBuildings3D) this._buildingsLayer.show?.()
      else this._buildingsLayer.hide?.()
    }
    this._syncProvinceStyles()
  }

  setBuildingsVisible(visible) {
    this.showBuildings3D = Boolean(visible)
    if (!this.map) return
    if (typeof this.map.setFeatures === 'function') {
      this.map.setFeatures(this._buildMapFeatures())
    }
    if (this._buildingsLayer) {
      const meta = getAmapBasemapMeta(this.basemap)
      if (meta.isSatellite && this.showBuildings3D) this._buildingsLayer.show?.()
      else this._buildingsLayer.hide?.()
    }
  }

  setProvinceVisible(visible) {
    this.showProvinceBoundaries = Boolean(visible)
    for (const pl of this._nineDashLines) {
      if (this.showProvinceBoundaries) pl.show?.()
      else pl.hide?.()
    }
    for (const entry of this._provincePolygons.values()) {
      if (this.showProvinceBoundaries) entry.polygon.show?.()
      else entry.polygon.hide?.()
    }
    this._syncLocaProvinces()
  }

  setProvinceMetricValues(valuesObj, accentHex = 0x2563eb) {
    this._provinceValues = valuesObj && typeof valuesObj === 'object' ? valuesObj : {}
    this._provinceAccentCss = hexIntToCss(accentHex, '#2563eb')
    this._syncProvinceStyles()
  }

  setActiveProvince(shortName) {
    const next = normalizeProvinceShortName(shortName)
    if (this._activeProvince === next) return
    this._activeProvince = next
    this._syncProvinceStyles()
  }

  getProvinceBounds(shortName) {
    const clean = normalizeProvinceShortName(shortName)
    const entry = this._provincePolygons.get(clean)
    if (!entry) return null
    const [minLng, minLat, maxLng, maxLat] = entry.bbox
    const centerLng = entry.center?.[0] ?? (minLng + maxLng) / 2
    const centerLat = entry.center?.[1] ?? (minLat + maxLat) / 2
    const latCos = Math.max(0.3, Math.cos((centerLat * Math.PI) / 180))
    const span = Math.max((maxLng - minLng) * latCos, maxLat - minLat)
    const distance = Math.max(220, Math.min(2600, span * 128))
    return {
      shortName: entry.shortName,
      name: entry.name,
      lng: centerLng,
      lat: centerLat,
      distance
    }
  }

  _syncLocaProvinces() {
    if (!this._locaReady || !this._Loca || !this._locaProvinceLayer) return
    try {
      if (!this.showProvinceBoundaries) {
        this._locaProvinceLayer.hide?.()
        return
      }
      const meta = getAmapBasemapMeta(this.basemap)
      const data = buildLocaProvinceGeoJson(
        this._provinceGeoMeta,
        this._activeProvince,
        this._provinceValues,
        {
          isDark: meta.isDark,
          accentHex: this._provinceAccentCss
        }
      )
      this._locaProvinceLayer.setSource(new this._Loca.GeoJSONSource({ data }))
      this._locaProvinceLayer.setStyle({
        height: (_idx, f) => Number(f?.properties?.height) || 3500,
        topColor: (_idx, f) => f?.properties?.topColor || 'rgba(15, 23, 42, 0.14)',
        sideTopColor: (_idx, f) => f?.properties?.sideTopColor || 'rgba(59, 130, 246, 0.42)',
        sideBottomColor: (_idx, f) => f?.properties?.sideBottomColor || 'rgba(15, 23, 42, 0.05)',
        altitude: 0
      })
      this._locaProvinceLayer.show?.()
    } catch {
      // ignore Loca province errors
    }
  }

  _syncProvinceStyles() {
    this._syncLocaProvinces()
    const hasLocaProv = Boolean(this._locaReady && this._locaProvinceLayer)

    let maxVal = 0
    for (const raw of Object.values(this._provinceValues)) {
      const v = Number(raw)
      if (Number.isFinite(v) && v > maxVal) maxVal = v
    }
    const safeMax = Math.max(1e-6, maxVal)

    const isDarkBasemap = getAmapBasemapMeta(this.basemap).isDark

    for (const [shortName, entry] of this._provincePolygons.entries()) {
      const val = Math.max(0, Number(this._provinceValues[shortName]) || 0)
      const ratio = val > 0 ? Math.min(1, Math.sqrt(val / safeMax)) : 0
      const isActive = this._activeProvince && this._activeProvince === shortName
      const isHovered = this._hoveredProvince && this._hoveredProvince === shortName

      let strokeColor = '#60a5fa'
      let strokeWeight = 1.1
      let strokeOpacity = 0.36
      let fillColor = this._provinceAccentCss
      let fillOpacity = hasLocaProv ? 0.001 : 0.0

      if (this._activeProvince) {
        if (isActive) {
          strokeColor = '#38bdf8'
          strokeWeight = 2.4
          strokeOpacity = 0.95
          fillColor = '#38bdf8'
          fillOpacity = hasLocaProv ? 0.001 : 0.07
        } else {
          strokeOpacity = 0.14
          fillColor = '#020816'
          fillOpacity = hasLocaProv ? 0.001 : (isDarkBasemap ? 0.3 : 0.14)
        }
      } else if (isHovered) {
        strokeColor = '#93c5fd'
        strokeWeight = 2.0
        strokeOpacity = 0.9
        fillColor = '#38bdf8'
        fillOpacity = hasLocaProv ? 0.12 : 0.18
      } else if (val > 0) {
        fillOpacity = hasLocaProv ? 0.001 : (0.07 + ratio * 0.2)
      }

      entry.polygon.setOptions({
        strokeColor,
        strokeWeight,
        strokeOpacity,
        fillColor,
        fillOpacity
      })
    }
  }

  setProjects(projects) {
    this._projects = (Array.isArray(projects) ? projects : []).filter(
      (p) =>
        Number.isFinite(Number(p?.longitude ?? p?.lng)) &&
        Number.isFinite(Number(p?.latitude ?? p?.lat))
    )
    const features = this._projects.map((p) => ({
      type: 'Feature',
      properties: { project: p },
      geometry: {
        type: 'Point',
        coordinates: [Number(p.longitude ?? p.lng), Number(p.latitude ?? p.lat)]
      }
    }))
    this._clusterIndex.load(features)
    this._syncMarkers(true)
    this._syncLocaScatter()
  }

  setMetricMode(mode) {
    const next = mode || 'MARKER'
    if (this.metricMode === next) return
    this.metricMode = next
    this._syncMarkers(true)
    this._syncLocaScatter()
    this._rebuildStatBars()
  }

  setStatBars(statItems, metricMeta = { id: 'PV_CAP', color: '#38bdf8' }) {
    this._statItems = Array.isArray(statItems) ? statItems : []
    this._metricMeta = metricMeta || { id: 'PV_CAP', color: '#38bdf8' }
    this._rebuildStatBars()
  }

  setSelectedId(projectId) {
    const next = projectId ?? null
    if (this._selectedId === next) return
    this._selectedId = next
    this._syncMarkers(true)
    this._syncLocaScatter()
    this._rebuildStatBars()
  }

  setClusterEnabled(enabled) {
    const next = Boolean(enabled)
    if (this.clusterEnabled === next) return
    this.clusterEnabled = next
    this._syncMarkers(true)
  }

  setLabelsVisible(visible) {
    const next = Boolean(visible)
    if (this.labelsVisible === next) return
    this.labelsVisible = next
    this._syncMarkers(true)
    this._rebuildStatBars()
  }

  setFlylineData({ arcs = [] } = {}) {
    this._flyArcs = Array.isArray(arcs) ? arcs : []
    this._rebuildFlylines()
  }

  _initBuildingLayer() {
    if (!this.AMap || !this.map) return
    try {
      const firstRenderMode = this._pendingBuildingSpecs[0]?.binding?.amapRenderMode || 'overlay-canvas'
      this._buildingLayer = new AmapBuildingLayer(this.AMap, this.map, {
        renderMode: firstRenderMode
      })
      if (this._pendingBuildingSpecs.length > 0) {
        this._buildingLayer.setModels(this._pendingBuildingSpecs)
      }
      if (this._pendingBuildingZoneStatuses) {
        this._buildingLayer.setZoneStatuses(this._pendingBuildingZoneStatuses)
      }
    } catch (err) {
      this._buildingLayer = null
      console.warn('[Amap3DEngine] AmapBuildingLayer init skipped:', err)
    }
  }

  setBuildingModels(specs) {
    this._pendingBuildingSpecs = Array.isArray(specs) ? specs : []
    try {
      this._buildingLayer?.setModels(this._pendingBuildingSpecs)
    } catch (err) {
      console.warn('[Amap3DEngine] setBuildingModels skipped:', err)
    }
  }

  setBuildingZoneStatuses(zoneStatusByBinding) {
    this._pendingBuildingZoneStatuses = zoneStatusByBinding || null
    try {
      this._buildingLayer?.setZoneStatuses(this._pendingBuildingZoneStatuses)
    } catch (err) {
      console.warn('[Amap3DEngine] setBuildingZoneStatuses skipped:', err)
    }
  }

  setFlylinesVisible(visible) {
    const next = Boolean(visible)
    if (this.flylinesVisible === next) return
    this.flylinesVisible = next
    if (this._locaReady && this._locaPulseLinkLayer) {
      this._syncLocaFlylines()
      return
    }
    const targetMap = this.flylinesVisible ? this.map : null
    for (const overlay of this._flyOverlays) {
      overlay.setMap(targetMap)
    }
  }

  _syncLocaScatter() {
    if (!this._locaReady || !this._Loca || !this._locaScatterLayer || !this._pulseTextureUrl) return
    try {
      if (this.metricMode !== 'MARKER' || !this._projects.length) {
        this._locaScatterLayer.hide?.()
        return
      }
      const data = buildLocaScatterGeoJson(this._projects, this._selectedId, wgs84ToGcj02)
      this._locaScatterLayer.setSource(new this._Loca.GeoJSONSource({ data }))
      this._locaScatterLayer.setStyle({
        unit: 'px',
        size: (_idx, f) => (f?.properties?.isSelected ? [76, 76] : [54, 54]),
        borderWidth: 0,
        texture: this._pulseTextureUrl,
        duration: 2000,
        animate: true,
        altitude: 0
      })
      this._locaScatterLayer.show?.()
    } catch {
      // ignore Loca scatter errors
    }
  }

  _syncLocaPrisms() {
    if (!this._locaReady || !this._Loca || !this._locaPrismLayer) return null
    try {
      if (this.metricMode === 'MARKER' || !this._statItems || this._statItems.length === 0) {
        this._locaPrismLayer.hide?.()
        return null
      }
      const zoom = this.getApproxZoom()
      this._lastPrismZoomBucket = Math.max(2, Math.min(18, Math.round(zoom)))
      const data = buildLocaPrismGeoJson(
        this._statItems,
        this._selectedId,
        this._metricMeta?.color || '#38bdf8',
        zoom,
        wgs84ToGcj02
      )
      this._locaPrismLayer.setSource(new this._Loca.GeoJSONSource({ data }))
      this._locaPrismLayer.setStyle({
        unit: 'px',
        sideNumber: 6,
        radius: (_idx, f) => Number(f?.properties?.radiusPx) || 10,
        height: (_idx, f) => Number(f?.properties?.heightPx) || 48,
        topColor: (_idx, f) => f?.properties?.topColor || '#7dd3fc',
        sideTopColor: (_idx, f) => f?.properties?.sideTopColor || '#38bdf8',
        sideBottomColor: (_idx, f) => f?.properties?.sideBottomColor || 'rgba(56, 189, 248, 0.25)',
        altitude: 0
      })
      this._locaPrismLayer.show?.()

      const spreadMap = new Map()
      for (const feat of data.features || []) {
        const fid = feat?.properties?.id
        const coords = feat?.geometry?.coordinates
        if (fid != null && Array.isArray(coords) && coords.length >= 2) {
          spreadMap.set(fid, coords)
        }
      }
      return spreadMap
    } catch {
      return null
    }
  }

  _syncLocaFlylines() {
    if (!this._locaReady || !this._Loca || !this._locaPulseLinkLayer) return false
    try {
      for (const pl of this._flyOverlays) {
        pl.setMap(null)
      }
      this._flyOverlays = []

      const data = buildLocaPulseLinkGeoJson(this._flyArcs, {
        toGcjFn: wgs84ToGcj02
      })
      if (!this.flylinesVisible || !data.features || data.features.length === 0) {
        this._locaPulseLinkLayer.hide?.()
        return true
      }

      this._locaPulseLinkLayer.setSource(new this._Loca.GeoJSONSource({ data }))
      this._locaPulseLinkLayer.setStyle({
        unit: 'px',
        lineWidth: [5.5, 2],
        height: (_idx, f) => Number(f?.properties?.arcHeightMeters) || 120000,
        maxHeightScale: 0.5,
        flowLength: 90,
        speed: 58,
        lineColors: (_idx, f) =>
          f?.properties?.hasStale
            ? ['rgba(245, 158, 11, 0.35)', 'rgba(251, 191, 36, 0.95)', '#fef08a']
            : ['rgba(56, 189, 248, 0.35)', 'rgba(56, 189, 248, 0.95)', '#e0f2fe'],
        headColor: '#ffffff',
        trailColor: 'rgba(125, 211, 252, 0.45)',
        smoothSteps: 80
      })
      this._locaPulseLinkLayer.show?.()
      return true
    } catch {
      return false
    }
  }

  _clearMarkers() {
    for (const m of this._markerOverlays) {
      m.setMap(null)
    }
    this._markerOverlays = []
  }

  _syncMarkers(force = false) {
    if (!this.map || !this.AMap) return
    if (this.metricMode !== 'MARKER') {
      this._clearMarkers()
      this._lastZoomBucket = -1
      return
    }
    const zoomBucket = Math.max(2, Math.min(18, Math.round(this.getApproxZoom())))
    if (!force && zoomBucket === this._lastZoomBucket) return
    this._lastZoomBucket = zoomBucket
    this._clearMarkers()

    const AMap = this.AMap
    let items = []
    if (this.clusterEnabled && zoomBucket < 11 && this._projects.length > 0) {
      items = this._clusterIndex.getClusters([-180, -85, 180, 85], zoomBucket)
    } else {
      items = this._projects.map((p) => ({
        type: 'Feature',
        properties: { cluster: false, project: p },
        geometry: {
          type: 'Point',
          coordinates: [Number(p.longitude ?? p.lng), Number(p.latitude ?? p.lat)]
        }
      }))
    }

    for (const item of items) {
      if (item.properties?.cluster) {
        const [wLng, wLat] = item.geometry.coordinates
        const gcj = wgs84ToGcj02(wLng, wLat)
        const count = item.properties.point_count_abbreviated || item.properties.point_count
        const clusterId = item.properties.cluster_id
        const el = document.createElement('div')
        el.className = 'amap-cluster-pill'
        el.textContent = String(count)
        el.title = `包含 ${item.properties.point_count} 个项目，点击展开`

        const marker = new AMap.Marker({
          position: gcj,
          content: el,
          anchor: 'center',
          zIndex: 135,
          map: this.map
        })
        marker.on('click', () => {
          if (this._pickGroundMode) return
          const expZoom = Math.min(16, this._clusterIndex.getClusterExpansionZoom(clusterId))
          this.flyTo({ lng: wLng, lat: wLat, distance: amapZoomToDistanceKm(expZoom), durationMs: 560 })
        })
        this._markerOverlays.push(marker)
      } else if (item.properties?.project) {
        const p = item.properties.project
        const wLng = Number(p.longitude ?? p.lng)
        const wLat = Number(p.latitude ?? p.lat)
        const gcj = wgs84ToGcj02(wLng, wLat)
        const isSelected = p.projectId === this._selectedId
        const showName = this.labelsVisible && (isSelected || zoomBucket >= 7)
        const color = isSelected ? '#93c5fd' : (SCENE_COLORS[p.sceneType] || SCENE_COLORS.GENERAL)
        const ringColor = p.hasStaleModules ? '#ef4444' : color

        const el = document.createElement('div')
        el.className = 'amap-pin-wrap'
        el.innerHTML = `
          ${showName ? `<div class="amap-pin-label${isSelected ? ' is-selected' : ''}">${escapeHtml(p.projectName || '项目')}</div>` : ''}
          <div class="amap-pin-head${isSelected ? ' is-selected' : ''}" style="background:${color};"></div>
          <div class="amap-pin-pulse" style="color:${ringColor};"></div>
        `
        const marker = new AMap.Marker({
          position: gcj,
          content: el,
          anchor: 'bottom-center',
          offset: new AMap.Pixel(0, 4),
          zIndex: isSelected ? 160 : 140,
          map: this.map
        })
        marker.on('click', () => {
          if (this._pickGroundMode) {
            this.onPickGround?.({ lng: wLng, lat: wLat })
            return
          }
          this.onPickProject?.(p)
        })
        this._markerOverlays.push(marker)
      }
    }
  }

  _clearStatLabels() {
    for (const entry of this._statOverlayEntries) {
      try {
        entry.marker?.setMap?.(null)
      } catch {
        // ignore
      }
    }
    this._statOverlayEntries = []
  }

  _renderStatBarsCanvas() {
    try {
      if (this._disposed || !this.map || !this.AMap || !this._statCanvas) return
      const canvas = this._statCanvas
      const size = this.map.getSize?.()
      const width = Number(size?.width || size?.getWidth?.() || this.container.clientWidth || 0)
      const height = Number(size?.height || size?.getHeight?.() || this.container.clientHeight || 0)
      if (!Number.isFinite(width) || !Number.isFinite(height) || width <= 0 || height <= 0) {
        return
      }

      const dpr = Math.min(2, (typeof window !== 'undefined' ? window.devicePixelRatio : 1) || 1)
      const targetW = Math.round(width * dpr)
      const targetH = Math.round(height * dpr)
      if (canvas.width !== targetW || canvas.height !== targetH) {
        canvas.width = targetW
        canvas.height = targetH
      }
      const cssW = `${width}px`
      const cssH = `${height}px`
      if (canvas.style.width !== cssW) canvas.style.width = cssW
      if (canvas.style.height !== cssH) canvas.style.height = cssH

      const ctx = canvas.getContext('2d')
      if (!ctx) return
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0)
      ctx.clearRect(0, 0, width, height)

      if (this.metricMode === 'MARKER' || !this._statOverlayEntries.length) {
        return
      }

      const pitchRad = (this.getPitchDeg() * Math.PI) / 180
      const ellipseY = Math.max(0.32, Math.cos(pitchRad) * 0.62)
      const metricColor = this._metricMeta?.color || '#38bdf8'

      const projected = []
      const entryById = new Map()
      for (const entry of this._statOverlayEntries) {
        const pt = this.map.lngLatToContainer(new this.AMap.LngLat(entry.gcj[0], entry.gcj[1]))
        if (!pt) continue
        const x = Number(pt.getX ? pt.getX() : pt.x)
        const y = Number(pt.getY ? pt.getY() : pt.y)
        if (!Number.isFinite(x) || !Number.isFinite(y)) continue
        if (x < -80 || x > width + 80 || y < -200 || y > height + 80) continue

        let pillW = entry.pillWidth
        let pillH = entry.pillHeight
        if (entry.showPill && entry.el) {
          const rectW = entry.el.offsetWidth
          const rectH = entry.el.offsetHeight
          if (rectW > 20) pillW = rectW
          if (rectH > 12) pillH = rectH
        }

        entryById.set(entry.id, entry)
        projected.push({
          id: entry.id,
          x,
          y,
          barH: entry.barH,
          isSelected: entry.isSelected,
          showPill: entry.showPill,
          labelText: entry.labelText,
          value: Number(entry.item?.value) || 0,
          pillWidth: pillW,
          pillHeight: pillH
        })
      }

      if (projected.length === 0) return

      const useLocaPrisms = Boolean(this._locaReady && this._locaPrismLayer)
      const layoutList = resolveStatBarLayout(projected, { width, height }, {
        clusterRadiusX: useLocaPrisms ? 0 : 20,
        clusterRadiusY: useLocaPrisms ? 0 : 14
      })
      const layoutById = new Map(layoutList.map((l) => [l.id, l]))

      // 按基准 Y 从后往前：Loca 就绪时跳过 Canvas 2D 伪柱体绘制，由 WebGL 六棱柱承担实体渲染
      const drawList = [...layoutList].sort((a, b) => a.barY - b.barY)
      if (!useLocaPrisms) {
        for (const lay of drawList) {
          const entry = entryById.get(lay.id)
          const isSelected = Boolean(entry?.isSelected)
          const barH = lay.barH
          const x = lay.barX
          const y = lay.barY
          const baseHex = isSelected ? '#93c5fd' : metricColor
          const hw = isSelected ? 9 : 7
          const ry = Math.max(3, hw * ellipseY)
          const topY = y - barH

          // 地面半透明光环
          ctx.save()
          ctx.beginPath()
          ctx.ellipse(x, y, hw * 1.9, ry * 1.9, 0, 0, Math.PI * 2)
          ctx.fillStyle = hexToRgba(baseHex, isSelected ? 0.34 : 0.2)
          ctx.fill()
          ctx.lineWidth = isSelected ? 1.6 : 1.1
          ctx.strokeStyle = hexToRgba(baseHex, isSelected ? 0.92 : 0.65)
          ctx.stroke()

          // 左侧立体柱面（较亮）
          const leftGrad = ctx.createLinearGradient(x - hw, topY, x, y + ry * 0.55)
          leftGrad.addColorStop(0, shiftHexColor(baseHex, 26))
          leftGrad.addColorStop(1, hexToRgba(baseHex, 0.34))
          ctx.beginPath()
          ctx.moveTo(x - hw, topY)
          ctx.lineTo(x, topY + ry * 0.55)
          ctx.lineTo(x, y + ry * 0.55)
          ctx.lineTo(x - hw, y)
          ctx.closePath()
          ctx.fillStyle = leftGrad
          ctx.fill()

          // 右侧立体柱面（微暗以体现 3D 体积感）
          const rightGrad = ctx.createLinearGradient(x, topY, x + hw, y + ry * 0.55)
          rightGrad.addColorStop(0, shiftHexColor(baseHex, -28))
          rightGrad.addColorStop(1, hexToRgba(baseHex, 0.22))
          ctx.beginPath()
          ctx.moveTo(x, topY + ry * 0.55)
          ctx.lineTo(x + hw, topY)
          ctx.lineTo(x + hw, y)
          ctx.lineTo(x, y + ry * 0.55)
          ctx.closePath()
          ctx.fillStyle = rightGrad
          ctx.fill()

          // 顶部发光椭圆端面
          ctx.beginPath()
          ctx.ellipse(x, topY, hw, ry, 0, 0, Math.PI * 2)
          ctx.fillStyle = shiftHexColor(baseHex, isSelected ? 52 : 38)
          ctx.fill()
          ctx.lineWidth = 1.2
          ctx.strokeStyle = 'rgba(255, 255, 255, 0.86)'
          ctx.stroke()
          ctx.restore()
        }
      }

      // 为避让移位的胶囊绘制发光引导线
      for (const lay of drawList) {
        if (!lay.needsLeaderLine) continue
        const entry = entryById.get(lay.id)
        const baseHex = entry?.isSelected ? '#93c5fd' : metricColor
        ctx.save()
        ctx.beginPath()
        ctx.setLineDash([4, 3])
        ctx.moveTo(lay.leaderStart.x, lay.leaderStart.y)
        ctx.lineTo(lay.leaderEnd.x, lay.leaderEnd.y)
        ctx.lineWidth = 1.25
        ctx.strokeStyle = hexToRgba(baseHex, 0.82)
        ctx.stroke()
        ctx.setLineDash([])
        ctx.beginPath()
        ctx.arc(lay.leaderStart.x, lay.leaderStart.y, 2.6, 0, Math.PI * 2)
        ctx.fillStyle = '#e0f2fe'
        ctx.fill()
        ctx.restore()
      }

      // 同步更新胶囊与透明点击热区偏移（仅在变化 >= 1px 时调用 setOffset）
      for (const entry of this._statOverlayEntries) {
        const lay = layoutById.get(entry.id)
        if (!lay || !entry.marker) continue
        const tx = entry.showPill ? lay.pillOffsetX : lay.barDx
        const ty = entry.showPill ? lay.pillOffsetY : 4
        if (Math.abs(tx - entry.lastOffsetX) >= 1 || Math.abs(ty - entry.lastOffsetY) >= 1) {
          entry.lastOffsetX = tx
          entry.lastOffsetY = ty
          entry.marker.setOffset(new this.AMap.Pixel(tx, ty))
        }
      }
    } catch {
      // 忽略单帧容器缩放或坐标系未就绪瞬态异常，防止中断高德底图渲染
    }
  }

  _rebuildStatBars() {
    this._clearStatLabels()

    if (!this.map || !this.AMap || this.metricMode === 'MARKER' || !this._statItems.length) {
      this._locaPrismLayer?.hide?.()
      this._statCustomLayer?.hide?.()
      if (this._statCanvas) {
        this._renderStatBarsCanvas()
      }
      return
    }

    const spreadMap = this._syncLocaPrisms()
    const AMap = this.AMap
    this._statItems.forEach((item, idx) => {
      const p = item.project
      if (!p) return
      const id = p.projectId != null ? String(p.projectId) : `${item.lng}:${item.lat}:${idx}`
      const gcj = spreadMap?.get(id) || wgs84ToGcj02(item.lng, item.lat)
      const isSelected = p.projectId === this._selectedId
      const showPill = this.labelsVisible && (item.isTopLabel || isSelected)
      const barH = this._computeStatBarHeightPx(item, isSelected)
      const labelText = `${p.projectName || '项目'} ${item.formattedValue || ''}`.trim()
      const est = estimatePillBox(labelText)

      const el = document.createElement('div')
      if (showPill) {
        el.className = `amap-stat-pill${isSelected ? ' is-selected' : ''}`
        el.innerHTML = `<span class="stat-name">${escapeHtml(p.projectName || '项目')}</span><span class="stat-val">${escapeHtml(item.formattedValue || '')}</span>`
      } else {
        el.style.cssText = `width:26px;height:${barH + 14}px;cursor:pointer;background:transparent;`
        el.title = `${p.projectName || '项目'}: ${item.formattedValue || ''}`
      }

      const initOffsetX = 0
      const initOffsetY = showPill ? -(barH + 10) : 4
      const marker = new AMap.Marker({
        position: gcj,
        content: el,
        anchor: 'bottom-center',
        offset: new AMap.Pixel(initOffsetX, initOffsetY),
        zIndex: isSelected ? 160 : 145,
        map: this.map
      })
      marker.on('click', () => {
        if (this._pickGroundMode) {
          this.onPickGround?.({ lng: item.lng, lat: item.lat })
          return
        }
        this.onPickProject?.(p)
      })
      this._statOverlayEntries.push({
        id,
        marker,
        el,
        gcj,
        item,
        isSelected,
        showPill,
        barH,
        labelText,
        pillWidth: est.width,
        pillHeight: est.height,
        lastOffsetX: initOffsetX,
        lastOffsetY: initOffsetY
      })
    })

    this._ensureStatCanvasLayer()
    this._statCustomLayer?.show?.()
    this._renderStatBarsCanvas()
  }

  _rebuildFlylines() {
    if (this._locaReady && this._locaPulseLinkLayer) {
      if (this._syncLocaFlylines()) {
        return
      }
    }
    for (const pl of this._flyOverlays) {
      pl.setMap(null)
    }
    this._flyOverlays = []
    if (!this.map || !this.AMap || this._flyArcs.length === 0) return

    const AMap = this.AMap
    for (const arc of this._flyArcs) {
      const fromGcj = wgs84ToGcj02(arc.from[0], arc.from[1])
      const toGcj = wgs84ToGcj02(arc.to[0], arc.to[1])
      const dx = toGcj[0] - fromGcj[0]
      const dy = toGcj[1] - fromGcj[1]
      const midLng = (fromGcj[0] + toGcj[0]) * 0.5 - dy * 0.16
      const midLat = (fromGcj[1] + toGcj[1]) * 0.5 + dx * 0.16

      const path = []
      const steps = 16
      for (let i = 0; i <= steps; i++) {
        const t = i / steps
        const u = 1 - t
        path.push([
          u * u * fromGcj[0] + 2 * u * t * midLng + t * t * toGcj[0],
          u * u * fromGcj[1] + 2 * u * t * midLat + t * t * toGcj[1]
        ])
      }

      const pl = new AMap.Polyline({
        path,
        strokeColor: arc.hasStale ? '#f59e0b' : '#38bdf8',
        strokeWeight: 2,
        strokeOpacity: 0.72,
        strokeStyle: 'dashed',
        zIndex: 110,
        map: this.flylinesVisible ? this.map : null
      })
      this._flyOverlays.push(pl)
    }
  }

  dispose() {
    if (this._disposed) return
    this._disposed = true
    clearTimeout(this._flyTimer)
    this._clearMarkers()
    this._clearStatLabels()

    if (typeof document !== 'undefined' && this._onVisibilityChange) {
      document.removeEventListener('visibilitychange', this._onVisibilityChange)
      this._onVisibilityChange = null
    }

    if (this._buildingLayer) {
      this._buildingLayer.dispose()
      this._buildingLayer = null
    }

    if (this._userLocationOverlay) {
      this._userLocationOverlay.destroy()
      this._userLocationOverlay = null
    }

    if (this._loca) {
      try {
        this._loca.animate?.stop?.()
        this._loca.destroy?.()
      } catch {
        // ignore Loca dispose errors
      }
      this._loca = null
    }
    this._Loca = null
    this._locaReady = false
    this._locaProvinceLayer = null
    this._locaScatterLayer = null
    this._locaPrismLayer = null
    this._locaPulseLinkLayer = null
    this._provinceGeoMeta = []

    const safeRemove = (overlay) => {
      if (!overlay) return
      try {
        this.map?.remove?.(overlay)
      } catch {
        // ignore
      }
      try {
        overlay.setMap?.(null)
      } catch {
        // ignore
      }
    }

    for (const pl of this._flyOverlays) {
      safeRemove(pl)
    }
    this._flyOverlays = []

    for (const pl of this._nineDashLines) {
      safeRemove(pl)
    }
    this._nineDashLines = []

    for (const entry of this._provincePolygons.values()) {
      safeRemove(entry.polygon)
    }
    this._provincePolygons.clear()

    safeRemove(this._satLayer)
    this._satLayer = null
    safeRemove(this._roadNetLayer)
    this._roadNetLayer = null
    safeRemove(this._buildingsLayer)
    this._buildingsLayer = null
    safeRemove(this._statCustomLayer)
    this._statCustomLayer = null
    this._statCanvas = null

    if (this.map) {
      this.map.destroy()
      this.map = null
    }
  }
}

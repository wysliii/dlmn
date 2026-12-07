import * as THREE from 'three'
import { BaseLayer } from './BaseLayer'
import { DEFAULT_ORIGIN, lngLatToWorld } from '../core/coords'
import { normalizeProvinceShortName } from '../../views/home/homeDataUtils'
import chinaProvincesGeo from '../data/chinaProvincesGeo.json'

const BASE_OFFLINE_NAVY = new THREE.Color(0x102a5c)
const TMP_METRIC_COLOR = new THREE.Color()

/**
 * 中国省级行政区轮廓高亮、离线政区填色与下钻聚焦图层（WGS-84）
 */
export class ProvinceBoundaryLayer extends BaseLayer {
  constructor(options = {}) {
    super(options.id || 'province-boundary-layer')
    this.origin = options.origin || DEFAULT_ORIGIN
    this.offlineMode = Boolean(options.offlineMode)

    this.group = new THREE.Group()
    this.group.name = 'GisProvinceBoundaryLayer'

    this._fillGroup = new THREE.Group()
    this._baseLinesGroup = new THREE.Group()
    this._highlightGroup = new THREE.Group()
    this.group.add(this._fillGroup, this._baseLinesGroup, this._highlightGroup)

    this._fillMeshes = []
    this._provinceEntries = new Map()
    this._projectCounts = {}
    this._metricAccentHex = 0x2563eb
    this._activeProvince = ''
    this._hoveredProvince = ''

    this._baseBorderMat = new THREE.LineBasicMaterial({
      color: 0x60a5fa,
      transparent: true,
      opacity: 0.34,
      depthWrite: false
    })
    this._nineDashMat = new THREE.LineBasicMaterial({
      color: 0x38bdf8,
      transparent: true,
      opacity: 0.52,
      depthWrite: false
    })

    this._buildFromGeoJson()
    this._refreshStyles()
  }

  attach(engine) {
    super.attach(engine)
    engine.scene.add(this.group)
    this.engine?.requestRender(2)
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

  setOfflineMode(isOffline) {
    const next = Boolean(isOffline)
    if (this.offlineMode === next) return
    this.offlineMode = next
    this._refreshStyles()
  }

  setProjectCounts(countsObj) {
    this.setMetricValues(countsObj, 0x2563eb)
  }

  setMetricValues(valuesObj, accentHex = 0x2563eb) {
    this._projectCounts = valuesObj && typeof valuesObj === 'object' ? valuesObj : {}
    this._metricAccentHex = Number.isFinite(Number(accentHex)) ? Number(accentHex) : 0x2563eb
    this._refreshStyles()
  }

  setActiveProvince(shortName) {
    const next = normalizeProvinceShortName(shortName)
    if (this._activeProvince === next) return
    this._activeProvince = next
    this._refreshStyles()
  }

  setHoveredProvince(shortName) {
    const next = normalizeProvinceShortName(shortName)
    if (this._hoveredProvince === next) return
    this._hoveredProvince = next
    this._refreshStyles()
  }

  getProvinceBounds(shortName) {
    const clean = normalizeProvinceShortName(shortName)
    const entry = this._provinceEntries.get(clean)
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

  pickProvinceAtRay(raycaster) {
    if (!this.visible || !raycaster || this._fillMeshes.length === 0) {
      return null
    }
    const hits = raycaster.intersectObjects(this._fillMeshes, false)
    if (hits.length === 0) return null
    const meta = hits[0]?.object?.userData
    if (!meta?.shortName) return null
    return {
      type: 'province',
      shortName: meta.shortName,
      name: meta.name,
      adcode: meta.adcode,
      center: meta.center,
      bbox: meta.bbox
    }
  }

  _buildFromGeoJson() {
    const allLinePositions = []
    const nineDashPositions = []

    for (const feature of chinaProvincesGeo.features || []) {
      const props = feature.properties || {}
      const geom = feature.geometry
      if (!geom) continue

      if (props.isNineDash) {
        for (const line of geom.coordinates || []) {
          for (let i = 0; i < line.length - 1; i++) {
            const a = lngLatToWorld(line[i][0], line[i][1], 0, this.origin)
            const b = lngLatToWorld(line[i + 1][0], line[i + 1][1], 0, this.origin)
            nineDashPositions.push(a.x, 0.2, a.z, b.x, 0.2, b.z)
          }
        }
        continue
      }

      const shortName = props.shortName || normalizeProvinceShortName(props.name || '')
      if (!shortName) continue

      const fillMat = new THREE.MeshBasicMaterial({
        color: 0x1e3a8a,
        transparent: true,
        opacity: 0.0,
        side: THREE.DoubleSide,
        depthWrite: false,
        polygonOffset: true,
        polygonOffsetFactor: -1,
        polygonOffsetUnits: -1
      })

      const shapes = []
      const provLinePositions = []

      for (const poly of geom.coordinates || []) {
        if (!Array.isArray(poly) || poly.length === 0) continue
        const outer = poly[0]
        if (!Array.isArray(outer) || outer.length < 3) continue

        const shape = new THREE.Shape()
        outer.forEach(([lng, lat], idx) => {
          const w = lngLatToWorld(lng, lat, 0, this.origin)
          if (idx === 0) {
            shape.moveTo(w.x, -w.z)
          } else {
            shape.lineTo(w.x, -w.z)
          }
          if (idx < outer.length - 1) {
            const nextPt = outer[idx + 1]
            const wNext = lngLatToWorld(nextPt[0], nextPt[1], 0, this.origin)
            allLinePositions.push(w.x, 0.16, w.z, wNext.x, 0.16, wNext.z)
            provLinePositions.push(w.x, 0.34, w.z, wNext.x, 0.34, wNext.z)
          }
        })

        for (let h = 1; h < poly.length; h++) {
          const holeRing = poly[h]
          if (!Array.isArray(holeRing) || holeRing.length < 3) continue
          const holePath = new THREE.Path()
          holeRing.forEach(([lng, lat], idx) => {
            const w = lngLatToWorld(lng, lat, 0, this.origin)
            if (idx === 0) {
              holePath.moveTo(w.x, -w.z)
            } else {
              holePath.lineTo(w.x, -w.z)
            }
          })
          shape.holes.push(holePath)
        }

        shapes.push(shape)
      }

      if (shapes.length === 0) {
        fillMat.dispose()
        continue
      }

      const fillGeo = new THREE.ShapeGeometry(shapes)
      const fillMesh = new THREE.Mesh(fillGeo, fillMat)
      fillMesh.rotation.x = -Math.PI / 2
      fillMesh.position.y = 0.08
      fillMesh.renderOrder = 1
      fillMesh.userData = {
        shortName,
        name: props.name || shortName,
        adcode: props.adcode || '',
        center: props.center || null,
        bbox: props.bbox || null
      }
      this._fillGroup.add(fillMesh)
      this._fillMeshes.push(fillMesh)

      const hlGeo = new THREE.BufferGeometry()
      hlGeo.setAttribute('position', new THREE.Float32BufferAttribute(provLinePositions, 3))
      const hlMat = new THREE.LineBasicMaterial({
        color: 0x7dd3fc,
        transparent: true,
        opacity: 0.95,
        depthWrite: false
      })
      const hlLine = new THREE.LineSegments(hlGeo, hlMat)
      hlLine.renderOrder = 3
      hlLine.visible = false
      this._highlightGroup.add(hlLine)

      this._provinceEntries.set(shortName, {
        shortName,
        name: props.name || shortName,
        adcode: props.adcode || '',
        center: props.center || null,
        bbox: props.bbox || [73, 18, 135, 53],
        fillMesh,
        fillMat,
        hlLine,
        hlMat
      })
    }

    if (allLinePositions.length > 0) {
      const baseGeo = new THREE.BufferGeometry()
      baseGeo.setAttribute('position', new THREE.Float32BufferAttribute(allLinePositions, 3))
      const baseLines = new THREE.LineSegments(baseGeo, this._baseBorderMat)
      baseLines.renderOrder = 2
      this._baseLinesGroup.add(baseLines)
    }

    if (nineDashPositions.length > 0) {
      const jdGeo = new THREE.BufferGeometry()
      jdGeo.setAttribute('position', new THREE.Float32BufferAttribute(nineDashPositions, 3))
      const jdLines = new THREE.LineSegments(jdGeo, this._nineDashMat)
      jdLines.renderOrder = 2
      this._baseLinesGroup.add(jdLines)
    }
  }

  _refreshStyles() {
    this._baseBorderMat.opacity = this.offlineMode ? 0.72 : 0.34
    this._nineDashMat.opacity = this.offlineMode ? 0.85 : 0.48

    const accentHex = this._metricAccentHex || 0x2563eb
    let maxVal = 0
    for (const raw of Object.values(this._projectCounts)) {
      const v = Number(raw)
      if (Number.isFinite(v) && v > maxVal) {
        maxVal = v
      }
    }
    const safeMax = Math.max(1e-6, maxVal)
    TMP_METRIC_COLOR.setHex(accentHex)

    for (const [shortName, entry] of this._provinceEntries.entries()) {
      const val = Math.max(0, Number(this._projectCounts[shortName]) || 0)
      const ratio = val > 0 ? Math.min(1, Math.sqrt(val / safeMax)) : 0
      const isActive = this._activeProvince && this._activeProvince === shortName
      const isHovered = this._hoveredProvince && this._hoveredProvince === shortName

      const mat = entry.fillMat
      if (this.offlineMode) {
        entry.fillMesh.visible = true
        if (isActive) {
          mat.color.setHex(0x1d4ed8)
          mat.opacity = 0.94
        } else if (isHovered) {
          mat.color.setHex(0x1e40af)
          mat.opacity = 0.94
        } else if (this._activeProvince) {
          mat.color.setHex(0x091632)
          mat.opacity = 0.86
        } else if (val > 0) {
          mat.color.copy(BASE_OFFLINE_NAVY).lerp(TMP_METRIC_COLOR, 0.22 + ratio * 0.35)
          mat.opacity = 0.93
        } else {
          mat.color.setHex(0x102a5c)
          mat.opacity = 0.92
        }
      } else {
        if (this._activeProvince) {
          entry.fillMesh.visible = true
          if (isActive) {
            mat.color.setHex(0x38bdf8)
            mat.opacity = 0.06
          } else {
            mat.color.setHex(0x020816)
            mat.opacity = 0.36
          }
        } else if (isHovered) {
          entry.fillMesh.visible = true
          mat.color.setHex(0x38bdf8)
          mat.opacity = 0.2
        } else if (val > 0) {
          entry.fillMesh.visible = true
          mat.color.setHex(accentHex)
          mat.opacity = 0.08 + ratio * 0.22
        } else {
          mat.opacity = 0.0
          entry.fillMesh.visible = false
        }
      }

      if (isActive) {
        entry.hlLine.visible = true
        entry.hlMat.color.setHex(0x38bdf8)
        entry.hlMat.opacity = 0.96
      } else if (isHovered) {
        entry.hlLine.visible = true
        entry.hlMat.color.setHex(0x93c5fd)
        entry.hlMat.opacity = 0.88
      } else {
        entry.hlLine.visible = false
      }
    }

    this.engine?.requestRender(2)
  }

  dispose() {
    for (const entry of this._provinceEntries.values()) {
      entry.fillMesh.geometry?.dispose()
      entry.fillMat?.dispose()
      entry.hlLine.geometry?.dispose()
      entry.hlMat?.dispose()
    }
    this._provinceEntries.clear()
    this._fillMeshes = []

    this._baseLinesGroup.traverse((obj) => {
      if (obj.geometry) obj.geometry.dispose()
    })
    this._baseBorderMat.dispose()
    this._nineDashMat.dispose()
    this.detach()
  }
}

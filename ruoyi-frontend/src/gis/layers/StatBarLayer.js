import * as THREE from 'three'
import { CSS2DObject } from 'three/examples/jsm/renderers/CSS2DRenderer.js'
import { BaseLayer } from './BaseLayer'
import { DEFAULT_ORIGIN, lngLatToWorld } from '../core/coords'

const SELECTED_COLOR = new THREE.Color(0x93c5fd)
const STALE_COLOR = new THREE.Color(0xf87171)

/**
 * P2 多维三维统计柱图层（光伏装机 / 储能容量 / 年用电量 / 年节费收益）
 * 单批 InstancedMesh 绘制六棱柱体 + 柱顶盖板 + 地面底座环，支持切换指标时 380ms 平滑生长动画与点击拾取
 */
export class StatBarLayer extends BaseLayer {
  constructor(options = {}) {
    super(options.id || 'stat-bar-layer')
    this.origin = options.origin || DEFAULT_ORIGIN
    this.labelsVisible = options.labelsVisible !== false

    this.group = new THREE.Group()
    this.group.name = 'GisStatBarLayer'
    this.labelGroup = new THREE.Group()
    this.labelGroup.name = 'GisStatBarLabels'
    this.group.add(this.labelGroup)

    this._items = []
    this._metricConfig = { id: 'PV_CAP', label: '光伏装机', unit: 'kWp', color: '#38bdf8' }
    this._selectedId = null
    this._hoveredId = null
    this._lastZoomBucket = -1
    this._animStart = 0
    this._animDurationMs = 380
    this._animProgress = 1

    this._capacity = 0
    this._barMesh = null
    this._capMesh = null
    this._ringMesh = null
    this._labelObjects = []

    this._barGeo = new THREE.CylinderGeometry(0.42, 0.54, 1, 6)
    this._barGeo.translate(0, 0.5, 0)
    this._capGeo = new THREE.CylinderGeometry(0.45, 0.45, 0.09, 6)
    this._capGeo.translate(0, 0.045, 0)
    this._ringGeo = new THREE.RingGeometry(0.68, 0.96, 6)
    this._ringGeo.rotateX(-Math.PI / 2)

    this._barMat = new THREE.MeshStandardMaterial({
      color: 0xffffff,
      emissive: 0x0284c7,
      emissiveIntensity: 0.42,
      roughness: 0.3,
      metalness: 0.18
    })
    this._capMat = new THREE.MeshBasicMaterial({
      color: 0xe0f2fe
    })
    this._ringMat = new THREE.MeshBasicMaterial({
      color: 0xffffff,
      transparent: true,
      opacity: 0.65,
      side: THREE.DoubleSide,
      depthWrite: false
    })

    this._dummy = new THREE.Object3D()
    this._tmpColor = new THREE.Color()
  }

  attach(engine) {
    super.attach(engine)
    engine.scene.add(this.group)
    this._rebuildScene(true)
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
    this._clearLabels()
    if (this.visible) {
      this._animStart = performance.now()
      this._animProgress = 0.05
      this._rebuildScene(true)
    }
    this.engine?.requestRender(3)
  }

  setData(items, metricConfig = null) {
    this._items = Array.isArray(items)
      ? items.map((item) => ({
          ...item,
          world: lngLatToWorld(item.lng, item.lat, 0, this.origin)
        }))
      : []
    if (metricConfig && typeof metricConfig === 'object') {
      this._metricConfig = metricConfig
    }
    const baseHex = this._metricConfig?.color || '#38bdf8'
    this._barMat.emissive.set(baseHex).multiplyScalar(0.55)
    this._capMat.color.set(baseHex).lerp(new THREE.Color(0xffffff), 0.52)

    this._animStart = performance.now()
    this._animProgress = 0.05
    this._rebuildScene(true)
    this.engine?.requestRender(4)
  }

  setSelectedId(projectId) {
    this._selectedId = projectId ?? null
    this._rebuildScene(true)
    this.engine?.requestRender(2)
  }

  setHoveredId(projectId) {
    if (this._hoveredId === projectId) return
    this._hoveredId = projectId ?? null
    this._rebuildScene(true)
    this.engine?.requestRender(2)
  }

  setLabelsVisible(visible) {
    const next = Boolean(visible)
    if (this.labelsVisible === next) return
    this.labelsVisible = next
    this._rebuildScene(true)
    this.engine?.requestRender(2)
  }

  isBusy() {
    return this.visible && this._animProgress < 1
  }

  getWorldPositionForProject(projectId) {
    const item = this._items.find((x) => x.project?.projectId === projectId)
    if (!item) return null
    const scale = this._currentScale()
    const height = Math.max(0.55, item.ratio * 7.2) * scale * this._animProgress
    return new THREE.Vector3(item.world.x, height + 0.3 * scale, item.world.z)
  }

  _currentApproxZoom() {
    return this.engine ? this.engine.getApproxZoom() : 4.5
  }

  _currentScale() {
    if (!this.engine?.camera || !this.engine?.controls) return 24
    const dist = Math.max(4, this.engine.camera.position.distanceTo(this.engine.controls.target))
    return Math.max(0.45, Math.min(85, dist * 0.0115))
  }

  _ensureInstancedCapacity(needed) {
    if (needed <= this._capacity && this._barMesh) {
      return
    }
    this._disposeInstancedMeshes()
    const cap = Math.max(32, needed)
    this._capacity = cap

    this._barMesh = new THREE.InstancedMesh(this._barGeo, this._barMat, cap)
    this._capMesh = new THREE.InstancedMesh(this._capGeo, this._capMat, cap)
    this._ringMesh = new THREE.InstancedMesh(this._ringGeo, this._ringMat, cap)

    this._barMesh.frustumCulled = false
    this._capMesh.frustumCulled = false
    this._ringMesh.frustumCulled = false
    this._barMesh.renderOrder = 6
    this._capMesh.renderOrder = 7
    this._ringMesh.renderOrder = 4

    this.group.add(this._barMesh, this._capMesh, this._ringMesh)
  }

  _clearLabels() {
    for (const obj of this._labelObjects) {
      this.labelGroup.remove(obj)
      if (obj.element && obj.element.parentNode) {
        obj.element.parentNode.removeChild(obj.element)
      }
    }
    this._labelObjects = []
  }

  _rebuildScene(forceLabels = false) {
    if (!this.visible) return
    const zoomBucket = Math.max(2, Math.min(18, Math.round(this._currentApproxZoom())))
    const needLabelRebuild = forceLabels || zoomBucket !== this._lastZoomBucket
    if (needLabelRebuild) {
      this._lastZoomBucket = zoomBucket
      this._clearLabels()
    }

    this._ensureInstancedCapacity(this._items.length)
    if (this._barMesh) {
      this._barMesh.count = this._items.length
      this._capMesh.count = this._items.length
      this._ringMesh.count = this._items.length
    }

    const scale = this._currentScale()
    const themeColor = new THREE.Color(this._metricConfig?.color || '#38bdf8')

    this._items.forEach((item, index) => {
      const pid = item.project?.projectId
      const isSelected = pid === this._selectedId
      const isHovered = pid === this._hoveredId
      const hasStale = Boolean(item.project?.hasStaleModules)

      if (isSelected) {
        this._tmpColor.copy(SELECTED_COLOR)
      } else if (hasStale) {
        this._tmpColor.copy(STALE_COLOR)
      } else {
        this._tmpColor.copy(themeColor).offsetHSL(0, 0, (item.ratio - 0.5) * 0.14)
      }
      this._barMesh.setColorAt(index, this._tmpColor)
      this._ringMesh.setColorAt(index, this._tmpColor)

      const h = this._applyInstanceTransform(index, item, scale, isSelected, isHovered)

      if (needLabelRebuild) {
        const showLabel =
          this.labelsVisible && (isSelected || isHovered || item.isTopLabel || zoomBucket >= 7)
        if (showLabel) {
          const label = this._createStatLabel(item, h, scale, isSelected)
          this.labelGroup.add(label)
          this._labelObjects.push(label)
        }
      }
    })

    if (this._barMesh && this._items.length > 0) {
      this._barMesh.instanceMatrix.needsUpdate = true
      this._capMesh.instanceMatrix.needsUpdate = true
      this._ringMesh.instanceMatrix.needsUpdate = true
      if (this._barMesh.instanceColor) this._barMesh.instanceColor.needsUpdate = true
      if (this._ringMesh.instanceColor) this._ringMesh.instanceColor.needsUpdate = true
      this._barMesh.computeBoundingSphere()
      this._capMesh.computeBoundingSphere()
      this._ringMesh.computeBoundingSphere()
    }
  }

  _applyInstanceTransform(index, item, scale, isSelected, isHovered) {
    const boostXZ = isSelected ? 1.32 : isHovered ? 1.18 : 1.0
    const xzScale = scale * boostXZ
    const targetH = Math.max(0.55, item.ratio * 7.2) * scale
    const h = Math.max(0.12 * scale, targetH * this._animProgress)

    this._dummy.position.set(item.world.x, 0, item.world.z)
    this._dummy.rotation.set(0, 0, 0)
    this._dummy.scale.set(xzScale, h, xzScale)
    this._dummy.updateMatrix()
    this._barMesh.setMatrixAt(index, this._dummy.matrix)

    this._dummy.position.set(item.world.x, h, item.world.z)
    this._dummy.scale.set(xzScale, scale, xzScale)
    this._dummy.updateMatrix()
    this._capMesh.setMatrixAt(index, this._dummy.matrix)

    this._dummy.position.set(item.world.x, 0.08 * scale, item.world.z)
    this._dummy.scale.set(xzScale, 1, xzScale)
    this._dummy.updateMatrix()
    this._ringMesh.setMatrixAt(index, this._dummy.matrix)

    return h
  }

  _createStatLabel(item, barHeight, scale, isSelected) {
    const el = document.createElement('div')
    el.className = isSelected ? 'gis-stat-label is-selected' : 'gis-stat-label'
    const nameSpan = document.createElement('span')
    nameSpan.className = 'stat-name'
    nameSpan.textContent = item.project?.projectName || '未命名项目'
    const valSpan = document.createElement('span')
    valSpan.className = 'stat-val'
    valSpan.textContent = item.formattedValue
    el.append(nameSpan, valSpan)

    const obj = new CSS2DObject(el)
    obj.position.set(item.world.x, barHeight + 0.65 * scale, item.world.z)
    obj.userData = { projectId: item.project?.projectId, ratio: item.ratio }
    return obj
  }

  update() {
    if (!this.visible) return
    if (this._animProgress < 1) {
      const elapsed = performance.now() - this._animStart
      const t = Math.min(1, elapsed / this._animDurationMs)
      this._animProgress = 1 - Math.pow(1 - t, 3)
    }

    const zoomBucket = Math.max(2, Math.min(18, Math.round(this._currentApproxZoom())))
    if (zoomBucket !== this._lastZoomBucket) {
      this._rebuildScene(true)
      return
    }

    if (!this._barMesh || this._items.length === 0) return
    const scale = this._currentScale()
    const heightById = new Map()
    for (let i = 0; i < this._items.length; i++) {
      const item = this._items[i]
      const pid = item.project?.projectId
      const isSelected = pid === this._selectedId
      const isHovered = pid === this._hoveredId
      const h = this._applyInstanceTransform(i, item, scale, isSelected, isHovered)
      heightById.set(pid, h)
    }
    this._barMesh.instanceMatrix.needsUpdate = true
    this._capMesh.instanceMatrix.needsUpdate = true
    this._ringMesh.instanceMatrix.needsUpdate = true

    for (const obj of this._labelObjects) {
      const pid = obj.userData?.projectId
      const h = heightById.get(pid)
      if (h != null) {
        obj.position.y = h + 0.65 * scale
      }
    }
  }

  pick(raycaster) {
    if (!this.visible || !this._barMesh || this._items.length === 0) {
      return null
    }
    const hits = raycaster.intersectObjects([this._barMesh, this._capMesh], false)
    if (hits.length === 0) return null
    const id = hits[0].instanceId
    if (id == null || id < 0 || id >= this._items.length) return null
    return {
      type: 'project',
      project: this._items[id].project
    }
  }

  _disposeInstancedMeshes() {
    for (const mesh of [this._barMesh, this._capMesh, this._ringMesh]) {
      if (mesh) {
        this.group.remove(mesh)
        mesh.dispose()
      }
    }
    this._barMesh = null
    this._capMesh = null
    this._ringMesh = null
    this._capacity = 0
  }

  dispose() {
    this._clearLabels()
    this._disposeInstancedMeshes()
    this._barGeo.dispose()
    this._capGeo.dispose()
    this._ringGeo.dispose()
    this._barMat.dispose()
    this._capMat.dispose()
    this._ringMat.dispose()
    this.detach()
  }
}

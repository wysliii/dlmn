import * as THREE from 'three'
import Supercluster from 'supercluster'
import { CSS2DObject } from 'three/examples/jsm/renderers/CSS2DRenderer.js'
import { BaseLayer } from './BaseLayer'
import { DEFAULT_ORIGIN, lngLatToWorld } from '../core/coords'

const SCENE_COLORS = {
  GENERAL: 0x3b82f6,
  OFFICE: 0x3b82f6,
  NORTH_HEATING: 0x3b82f6,
  SCHOOL: 0xf59e0b,
  HOSPITAL_24H: 0x10b981,
  MUNICIPAL_STREETLIGHT: 0xa855f7
}

const SELECTED_COLOR = new THREE.Color(0x93c5fd)
const STALE_RING_COLOR = new THREE.Color(0xef4444)

/**
 * 业务项目点位与空间聚合图层：
 * - 使用 supercluster 按当前缩放级别做空间聚合
 * - 单个点位采用 InstancedMesh（立柱 + 顶球 + 地面脉冲环）单批绘制
 * - 聚合数字球与项目名牌使用 CSS2DObject 渲染，保证任意 DPI 清晰不模糊
 */
export class ProjectMarkerLayer extends BaseLayer {
  constructor(options = {}) {
    super(options.id || 'project-marker-layer')
    this.origin = options.origin || DEFAULT_ORIGIN
    this.clusterEnabled = options.clusterEnabled !== false
    this.labelsVisible = options.labelsVisible !== false

    this.onSelectProject = typeof options.onSelectProject === 'function' ? options.onSelectProject : null
    this.onClusterClick = typeof options.onClusterClick === 'function' ? options.onClusterClick : null

    this.group = new THREE.Group()
    this.group.name = 'GisProjectMarkerLayer'
    this.labelGroup = new THREE.Group()
    this.labelGroup.name = 'GisProjectMarkerLabels'
    this.group.add(this.labelGroup)

    this._projects = []
    this._clusterIndex = new Supercluster({
      radius: 56,
      maxZoom: 15,
      minPoints: 2
    })

    this._selectedId = null
    this._hoveredId = null
    this._lastZoomBucket = -1
    this._elapsed = 0

    this._singleItems = []
    this._labelObjects = []

    this._capacity = 0
    this._stalkMesh = null
    this._headMesh = null
    this._ringMesh = null

    this._stalkGeo = new THREE.CylinderGeometry(0.16, 0.24, 2.2, 12)
    this._stalkGeo.translate(0, 1.1, 0)
    this._headGeo = new THREE.SphereGeometry(0.56, 16, 12)
    this._ringGeo = new THREE.RingGeometry(0.75, 1.05, 24)
    this._ringGeo.rotateX(-Math.PI / 2)

    this._stalkMat = new THREE.MeshStandardMaterial({
      color: 0xffffff,
      emissive: 0x1d4ed8,
      emissiveIntensity: 0.45,
      roughness: 0.35,
      metalness: 0.1
    })
    this._headMat = new THREE.MeshStandardMaterial({
      color: 0xffffff,
      emissive: 0x3b82f6,
      emissiveIntensity: 0.55,
      roughness: 0.25,
      metalness: 0.15
    })
    this._ringMat = new THREE.MeshBasicMaterial({
      color: 0xffffff,
      transparent: true,
      opacity: 0.72,
      side: THREE.DoubleSide,
      depthWrite: false
    })

    this._dummy = new THREE.Object3D()
    this._tmpColor = new THREE.Color()
  }

  attach(engine) {
    super.attach(engine)
    engine.scene.add(this.group)
    this._rebuildClusterIndex()
    this._syncClusterView(true)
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
      this._syncClusterView(true)
    }
    this.engine?.requestRender(2)
  }

  setData(projects) {
    this._projects = (Array.isArray(projects) ? projects : []).filter(
      (p) =>
        Number.isFinite(Number(p?.longitude ?? p?.lng)) &&
        Number.isFinite(Number(p?.latitude ?? p?.lat))
    )
    this._rebuildClusterIndex()
    this._syncClusterView(true)
    this.engine?.requestRender(2)
  }

  setSelectedId(projectId) {
    this._selectedId = projectId ?? null
    this._syncClusterView(true)
    this.engine?.requestRender(2)
  }

  setHoveredId(projectId) {
    if (this._hoveredId === projectId) return
    this._hoveredId = projectId ?? null
    this._syncClusterView(true)
    this.engine?.requestRender(2)
  }

  setClusterEnabled(enabled) {
    const next = Boolean(enabled)
    if (this.clusterEnabled === next) return
    this.clusterEnabled = next
    this._syncClusterView(true)
    this.engine?.requestRender(2)
  }

  setLabelsVisible(visible) {
    const next = Boolean(visible)
    if (this.labelsVisible === next) return
    this.labelsVisible = next
    this._syncClusterView(true)
    this.engine?.requestRender(2)
  }

  hasAnimatedMarkers() {
    return this.visible && this._singleItems.length > 0
  }

  getWorldPositionForProject(projectId) {
    const p = this._projects.find((item) => item.projectId === projectId)
    if (!p) return null
    const lng = Number(p.longitude ?? p.lng)
    const lat = Number(p.latitude ?? p.lat)
    const world = lngLatToWorld(lng, lat, 0, this.origin)
    const markerScale = this._currentMarkerScale()
    return new THREE.Vector3(world.x, world.y + 2.5 * markerScale, world.z)
  }

  _rebuildClusterIndex() {
    const features = this._projects.map((p) => {
      const lng = Number(p.longitude ?? p.lng)
      const lat = Number(p.latitude ?? p.lat)
      return {
        type: 'Feature',
        properties: { project: p },
        geometry: {
          type: 'Point',
          coordinates: [lng, lat]
        }
      }
    })
    this._clusterIndex.load(features)
  }

  _ensureInstancedCapacity(needed) {
    if (needed <= this._capacity && this._stalkMesh) {
      return
    }
    this._disposeInstancedMeshes()
    const cap = Math.max(32, needed)
    this._capacity = cap

    this._stalkMesh = new THREE.InstancedMesh(this._stalkGeo, this._stalkMat, cap)
    this._headMesh = new THREE.InstancedMesh(this._headGeo, this._headMat, cap)
    this._ringMesh = new THREE.InstancedMesh(this._ringGeo, this._ringMat, cap)

    this._stalkMesh.frustumCulled = false
    this._headMesh.frustumCulled = false
    this._ringMesh.frustumCulled = false
    this._stalkMesh.renderOrder = 5
    this._headMesh.renderOrder = 6
    this._ringMesh.renderOrder = 4

    this.group.add(this._stalkMesh, this._headMesh, this._ringMesh)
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

  _currentApproxZoom() {
    return this.engine ? this.engine.getApproxZoom() : 4.5
  }

  _currentMarkerScale() {
    if (!this.engine?.camera || !this.engine?.controls) return 24
    const dist = Math.max(4, this.engine.camera.position.distanceTo(this.engine.controls.target))
    return Math.max(0.45, Math.min(85, dist * 0.0115))
  }

  _syncClusterView(force = false) {
    if (!this.visible) return
    const approxZoom = this._currentApproxZoom()
    const zoomBucket = Math.max(2, Math.min(18, Math.round(approxZoom)))
    if (!force && zoomBucket === this._lastZoomBucket) {
      return
    }
    this._lastZoomBucket = zoomBucket

    this._clearLabels()

    let clusters = []
    if (this.clusterEnabled && zoomBucket < 11 && this._projects.length > 0) {
      clusters = this._clusterIndex.getClusters([-180, -85, 180, 85], zoomBucket)
    } else {
      clusters = this._projects.map((p) => ({
        type: 'Feature',
        properties: { cluster: false, project: p },
        geometry: {
          type: 'Point',
          coordinates: [Number(p.longitude ?? p.lng), Number(p.latitude ?? p.lat)]
        }
      }))
    }

    const singles = []
    const clusterNodes = []
    for (const item of clusters) {
      if (item.properties?.cluster) {
        clusterNodes.push(item)
      } else if (item.properties?.project) {
        const p = item.properties.project
        const [lng, lat] = item.geometry.coordinates
        const w = lngLatToWorld(lng, lat, 0, this.origin)
        singles.push({ project: p, world: w })
      }
    }

    this._singleItems = singles
    this._ensureInstancedCapacity(singles.length)

    if (this._stalkMesh) {
      this._stalkMesh.count = singles.length
      this._headMesh.count = singles.length
      this._ringMesh.count = singles.length
    }

    const scale = this._currentMarkerScale()
    singles.forEach((item, index) => {
      const p = item.project
      const isSelected = p.projectId === this._selectedId
      const isHovered = p.projectId === this._hoveredId
      const colorHex = SCENE_COLORS[p.sceneType] || SCENE_COLORS.GENERAL

      if (isSelected) {
        this._tmpColor.copy(SELECTED_COLOR)
      } else {
        this._tmpColor.setHex(colorHex)
      }
      this._stalkMesh.setColorAt(index, this._tmpColor)
      this._headMesh.setColorAt(index, this._tmpColor)

      if (p.hasStaleModules) {
        this._ringMesh.setColorAt(index, STALE_RING_COLOR)
      } else {
        this._ringMesh.setColorAt(index, this._tmpColor)
      }

      this._applyInstanceTransforms(index, item.world, scale, isSelected, isHovered)

      const showName =
        this.labelsVisible && (isSelected || isHovered || zoomBucket >= 7)
      if (showName) {
        const label = this._createProjectLabel(p, item.world, scale, isSelected)
        this.labelGroup.add(label)
        this._labelObjects.push(label)
      }
    })

    if (this._stalkMesh && singles.length > 0) {
      this._stalkMesh.instanceMatrix.needsUpdate = true
      this._headMesh.instanceMatrix.needsUpdate = true
      this._ringMesh.instanceMatrix.needsUpdate = true
      if (this._stalkMesh.instanceColor) this._stalkMesh.instanceColor.needsUpdate = true
      if (this._headMesh.instanceColor) this._headMesh.instanceColor.needsUpdate = true
      if (this._ringMesh.instanceColor) this._ringMesh.instanceColor.needsUpdate = true
      this._stalkMesh.computeBoundingSphere()
      this._headMesh.computeBoundingSphere()
      this._ringMesh.computeBoundingSphere()
    }

    for (const c of clusterNodes) {
      const [lng, lat] = c.geometry.coordinates
      const world = lngLatToWorld(lng, lat, 0, this.origin)
      const label = this._createClusterBadge(c, lng, lat, world, scale)
      this.labelGroup.add(label)
      this._labelObjects.push(label)
    }
  }

  _applyInstanceTransforms(index, world, scale, isSelected, isHovered) {
    const boost = isSelected ? 1.45 : isHovered ? 1.25 : 1.0
    const s = scale * boost

    this._dummy.position.set(world.x, world.y, world.z)
    this._dummy.rotation.set(0, 0, 0)
    this._dummy.scale.set(s, s, s)
    this._dummy.updateMatrix()
    this._stalkMesh.setMatrixAt(index, this._dummy.matrix)

    this._dummy.position.set(world.x, world.y + 2.35 * s, world.z)
    this._dummy.scale.set(s, s, s)
    this._dummy.updateMatrix()
    this._headMesh.setMatrixAt(index, this._dummy.matrix)

    const pulse = 1 + 0.18 * Math.sin(this._elapsed * 3.0 + index * 0.7)
    this._dummy.position.set(world.x, world.y + 0.08 * s, world.z)
    this._dummy.scale.set(s * pulse, 1, s * pulse)
    this._dummy.updateMatrix()
    this._ringMesh.setMatrixAt(index, this._dummy.matrix)
  }

  _createProjectLabel(project, world, scale, isSelected) {
    const el = document.createElement('div')
    el.className = isSelected ? 'gis-marker-label is-selected' : 'gis-marker-label'
    el.textContent = project.projectName || '未命名项目'
    const obj = new CSS2DObject(el)
    obj.position.set(world.x, world.y + 3.4 * scale, world.z)
    obj.userData = { projectId: project.projectId }
    return obj
  }

  _createClusterBadge(clusterFeature, lng, lat, world, scale) {
    const count = clusterFeature.properties?.point_count || 0
    const clusterId = clusterFeature.properties?.cluster_id
    const el = document.createElement('button')
    el.type = 'button'
    el.className = 'gis-cluster-badge'
    el.textContent = String(clusterFeature.properties?.point_count_abbreviated ?? count)
    el.title = `包含 ${count} 个项目，点击展开`
    el.addEventListener('click', (evt) => {
      evt.stopPropagation()
      let expansionZoom = this._lastZoomBucket + 2
      try {
        expansionZoom = Math.min(14, this._clusterIndex.getClusterExpansionZoom(clusterId))
      } catch {
        // 忽略越界
      }
      this.onClusterClick?.({ lng, lat, count, expansionZoom })
    })
    const obj = new CSS2DObject(el)
    obj.position.set(world.x, world.y + 0.5 * scale, world.z)
    return obj
  }

  update(dt) {
    if (!this.visible) return
    this._elapsed += dt || 0.016
    this._syncClusterView(false)

    if (!this._stalkMesh || this._singleItems.length === 0) return
    const scale = this._currentMarkerScale()
    for (let i = 0; i < this._singleItems.length; i++) {
      const item = this._singleItems[i]
      const isSelected = item.project.projectId === this._selectedId
      const isHovered = item.project.projectId === this._hoveredId
      this._applyInstanceTransforms(i, item.world, scale, isSelected, isHovered)
    }
    this._stalkMesh.instanceMatrix.needsUpdate = true
    this._headMesh.instanceMatrix.needsUpdate = true
    this._ringMesh.instanceMatrix.needsUpdate = true

    for (const obj of this._labelObjects) {
      if (obj.userData?.projectId != null) {
        const isSelected = obj.userData.projectId === this._selectedId
        const isHovered = obj.userData.projectId === this._hoveredId
        const boost = isSelected ? 1.45 : isHovered ? 1.25 : 1.0
        obj.position.y = 3.4 * scale * boost
      }
    }
  }

  pick(raycaster) {
    if (!this.visible || !this._headMesh || this._singleItems.length === 0) {
      return null
    }
    const targets = [this._headMesh, this._stalkMesh]
    const hits = raycaster.intersectObjects(targets, false)
    if (hits.length === 0) {
      return null
    }
    const id = hits[0].instanceId
    if (id == null || id < 0 || id >= this._singleItems.length) {
      return null
    }
    return {
      type: 'project',
      project: this._singleItems[id].project
    }
  }

  _disposeInstancedMeshes() {
    for (const mesh of [this._stalkMesh, this._headMesh, this._ringMesh]) {
      if (mesh) {
        this.group.remove(mesh)
        mesh.dispose()
      }
    }
    this._stalkMesh = null
    this._headMesh = null
    this._ringMesh = null
    this._capacity = 0
  }

  dispose() {
    this._clearLabels()
    this._disposeInstancedMeshes()
    this._stalkGeo.dispose()
    this._headGeo.dispose()
    this._ringGeo.dispose()
    this._stalkMat.dispose()
    this._headMat.dispose()
    this._ringMat.dispose()
    this.detach()
  }
}

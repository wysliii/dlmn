import * as THREE from 'three'
import { BaseLayer } from './BaseLayer'
import { DEFAULT_ORIGIN, getEnuTransform } from '../core/coords'
import { createBuildingGltfLoader } from '../building/gltfLoaderFactory'
import {
  applyZoneStatusesToModel,
  disposeThreeObject,
  prepareBuildingModel,
  updateZonePulse
} from '../building/buildingModelStyler'

/**
 * 局部 ENU 坐标系 glTF / GLB 三维建筑模型图层
 * 支持单模型 addModel（兼容既有 API）以及多项目增量绑定 setModels / 状态联动 / 射线拾取
 */
export class ModelLayer extends BaseLayer {
  constructor(options = {}) {
    super(options.id || 'model-layer')
    this.origin = options.origin || DEFAULT_ORIGIN
    this.dracoDecoderPath = options.dracoDecoderPath
    this.group = new THREE.Group()
    this.group.name = 'GisModelLayer'
    this._models = new Map()
    this._buildingEntries = new Map()
    this._gltfCache = new Map() // url -> Promise<THREE.Group>
    this._gltfBundle = null
    this._disposed = false
    this._elapsed = 0
    this._hasActivePulse = false
    this._syncToken = 0
    this._worldPosVec = new THREE.Vector3()
  }

  attach(engine) {
    super.attach(engine)
    this._disposed = false
    engine.scene.add(this.group)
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
  }

  async _getGltfLoader(dracoDecoderPath) {
    const nextPath = dracoDecoderPath || this.dracoDecoderPath
    if (!this._gltfBundle || (dracoDecoderPath && nextPath !== this.dracoDecoderPath)) {
      this._gltfBundle?.dispose()
      this.dracoDecoderPath = nextPath
      this._gltfBundle = createBuildingGltfLoader({ dracoDecoderPath: nextPath })
    }
    return this._gltfBundle.loader
  }

  async _loadCachedTemplate(url, dracoDecoderPath) {
    if (this._gltfCache.has(url)) {
      return this._gltfCache.get(url)
    }
    const loader = await this._getGltfLoader(dracoDecoderPath)
    const promise = loader.loadAsync(url).then((gltf) => gltf.scene)
    this._gltfCache.set(url, promise)
    try {
      return await promise
    } catch (err) {
      this._gltfCache.delete(url)
      throw err
    }
  }

  async addModel(spec) {
    if (!spec || !spec.id || !spec.url) return null
    this.removeModel(spec.id)

    const loader = await this._getGltfLoader()
    const gltf = await loader.loadAsync(spec.url)
    if (this._disposed) {
      disposeThreeObject(gltf.scene)
      return null
    }

    const holder = new THREE.Group()
    const { position, unitScale } = getEnuTransform(
      spec.lng,
      spec.lat,
      spec.alt || 0,
      this.origin
    )
    const userScale = Number(spec.scale || 1)
    holder.position.set(position.x, position.y, position.z)
    holder.scale.setScalar(unitScale * userScale)
    holder.rotation.set(
      THREE.MathUtils.degToRad(Number(spec.pitch || 0)),
      THREE.MathUtils.degToRad(Number(spec.heading || 0)),
      THREE.MathUtils.degToRad(Number(spec.roll || 0))
    )
    holder.userData = { modelId: spec.id, projectId: spec.projectId ?? null }
    holder.add(gltf.scene)

    this.group.add(holder)
    this._models.set(spec.id, holder)
    return holder
  }

  removeModel(id) {
    const existing = this._models.get(id)
    if (!existing) return
    this.group.remove(existing)
    disposeThreeObject(existing)
    this._models.delete(id)
  }

  clearModels() {
    for (const id of Array.from(this._models.keys())) {
      this.removeModel(id)
    }
  }

  async setModels(specs = []) {
    const list = Array.isArray(specs) ? specs : []
    const token = ++this._syncToken
    const nextIds = new Set(list.map((s) => s.id))

    for (const [id, entry] of Array.from(this._buildingEntries.entries())) {
      if (!nextIds.has(id)) {
        this.group.remove(entry.holder)
        disposeThreeObject(entry.holder)
        this._buildingEntries.delete(id)
      }
    }

    for (const spec of list) {
      if (!spec?.id || !spec?.glbUrl) continue
      const existing = this._buildingEntries.get(spec.id)
      if (existing && existing.spec.glbUrl === spec.glbUrl) {
        this._applyBuildingTransform(existing.holder, spec)
        existing.spec = spec
        applyZoneStatusesToModel(existing.indexed, spec.viewerConfig, spec.zoneStatuses, {
          showAnnotations: true
        })
        continue
      }

      if (existing) {
        this.group.remove(existing.holder)
        disposeThreeObject(existing.holder)
        this._buildingEntries.delete(spec.id)
      }

      try {
        const template = await this._loadCachedTemplate(spec.glbUrl, spec.binding?.dracoDecoderPath)
        if (this._disposed || token !== this._syncToken) return

        const clone = template.clone(true)
        const indexed = prepareBuildingModel(clone, spec.viewerConfig, {
          hidePrefixes: spec.binding?.hideMeshPrefixesOnMap || ['Site_'],
          forMap: true
        })
        applyZoneStatusesToModel(indexed, spec.viewerConfig, spec.zoneStatuses, {
          showAnnotations: true
        })

        const holder = new THREE.Group()
        holder.name = `Building_${spec.id}`
        holder.userData = {
          bindingId: spec.bindingId,
          projectId: spec.projectId,
          modelId: spec.modelId
        }
        this._applyBuildingTransform(holder, spec)
        holder.add(clone)

        this.group.add(holder)
        this._buildingEntries.set(spec.id, {
          holder,
          spec,
          indexed,
          visibleByDistance: true
        })
      } catch (err) {
        console.warn(`[ModelLayer] 加载建筑模型失败 (${spec.glbUrl}):`, err)
      }
    }

    this._refreshPulseFlag()
    this.engine?.requestRender?.(4)
  }

  _applyBuildingTransform(holder, spec) {
    const mapCfg = spec.binding?.map || {}
    const { position, unitScale } = getEnuTransform(
      spec.lng,
      spec.lat,
      Number(mapCfg.altitudeOffsetM || 0),
      this.origin
    )
    const userScale = Number(mapCfg.scale ?? 1)
    holder.position.set(position.x, position.y, position.z)
    holder.scale.setScalar(unitScale * userScale)
    holder.rotation.set(0, -THREE.MathUtils.degToRad(Number(mapCfg.headingDeg || 0)), 0)
  }

  setZoneStatuses(zoneStatusByBinding = {}) {
    for (const entry of this._buildingEntries.values()) {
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
    this._refreshPulseFlag()
    this.engine?.requestRender?.(3)
  }

  _refreshPulseFlag() {
    let pulsing = false
    for (const entry of this._buildingEntries.values()) {
      if (!entry.holder.visible || !entry.spec.binding?.animateOnMap) continue
      if (updateZonePulse(entry.indexed, entry.spec.viewerConfig, entry.spec.zoneStatuses, this._elapsed)) {
        pulsing = true
      }
    }
    this._hasActivePulse = pulsing
  }

  hasAnimatedMarkers() {
    return this.visible && this._hasActivePulse
  }

  update(dt, camera) {
    if (!this.visible || this._buildingEntries.size === 0) {
      this._hasActivePulse = false
      return
    }
    this._elapsed += dt
    let anyPulsing = false

    for (const entry of this._buildingEntries.values()) {
      const maxDist = Number(entry.spec.binding?.maxThreeDistanceKm ?? 3)
      entry.holder.getWorldPosition(this._worldPosVec)
      const camDist = camera ? camera.position.distanceTo(this._worldPosVec) : 0
      const inRange = camDist <= maxDist
      entry.visibleByDistance = inRange
      entry.holder.visible = inRange

      if (inRange && entry.spec.binding?.animateOnMap) {
        if (updateZonePulse(entry.indexed, entry.spec.viewerConfig, entry.spec.zoneStatuses, this._elapsed)) {
          anyPulsing = true
        }
      }
    }
    this._hasActivePulse = anyPulsing
  }

  pick(raycaster) {
    if (!this.visible || !raycaster || this._buildingEntries.size === 0) return null
    const pickables = []
    const meshToEntry = new Map()

    for (const entry of this._buildingEntries.values()) {
      if (!entry.holder.visible) continue
      entry.holder.traverse((obj) => {
        if (obj.isMesh && obj.visible && !obj.userData?.__hiddenOnMap) {
          pickables.push(obj)
          meshToEntry.set(obj, entry)
        }
      })
    }
    if (pickables.length === 0) return null

    const hits = raycaster.intersectObjects(pickables, false)
    if (!hits || hits.length === 0) return null

    const hitEntry = meshToEntry.get(hits[0].object)
    if (!hitEntry) return null
    return {
      type: 'building',
      bindingId: hitEntry.spec.bindingId,
      projectId: hitEntry.spec.projectId,
      modelId: hitEntry.spec.modelId
    }
  }

  clearAllBuildings() {
    this._syncToken += 1
    for (const entry of this._buildingEntries.values()) {
      this.group.remove(entry.holder)
      disposeThreeObject(entry.holder)
    }
    this._buildingEntries.clear()
    this._hasActivePulse = false
  }

  dispose() {
    this._disposed = true
    this.clearModels()
    this.clearAllBuildings()
    for (const promise of this._gltfCache.values()) {
      promise.then((scene) => disposeThreeObject(scene)).catch(() => {})
    }
    this._gltfCache.clear()
    this._gltfBundle?.dispose()
    this._gltfBundle = null
    this.detach()
  }
}

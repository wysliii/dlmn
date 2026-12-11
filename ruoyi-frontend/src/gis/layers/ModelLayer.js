import * as THREE from 'three'
import { BaseLayer } from './BaseLayer'
import { DEFAULT_ORIGIN, getEnuTransform } from '../core/coords'
import { createBuildingGltfLoader } from '../building/gltfLoaderFactory'
import {
  applyZoneStatusesToModel,
  disposeClonedThreeObject,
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
    this._specsById = new Map() // id -> { spec, pos: THREE.Vector3 } 按视距惰性加载 GLB
    this._loadingIds = new Set()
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
    const nextIds = new Set(list.filter((s) => s?.id && s?.glbUrl).map((s) => s.id))

    for (const [id, entry] of Array.from(this._buildingEntries.entries())) {
      if (!nextIds.has(id)) {
        this.group.remove(entry.holder)
        disposeClonedThreeObject(entry.holder, entry.template)
        this._buildingEntries.delete(id)
      }
    }

    this._specsById.clear()
    this._loadingIds.clear()

    for (const spec of list) {
      if (!spec?.id || !spec?.glbUrl) continue
      const mapCfg = spec.binding?.map || {}
      const { position } = getEnuTransform(
        spec.lng,
        spec.lat,
        Number(mapCfg.altitudeOffsetM || 0),
        this.origin
      )
      this._specsById.set(spec.id, {
        spec,
        pos: new THREE.Vector3(position.x, position.y, position.z)
      })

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
        disposeClonedThreeObject(existing.holder, existing.template)
        this._buildingEntries.delete(spec.id)
      }
    }

    this._triggerLazyLoadsForCamera(this.engine?.camera, token)
    this._refreshPulseFlag()
    this.engine?.requestRender?.(4)
  }

  _triggerLazyLoadsForCamera(camera, token = this._syncToken) {
    if (this._disposed || !camera || this._specsById.size === 0) return
    for (const [id, item] of this._specsById.entries()) {
      if (this._buildingEntries.has(id) || this._loadingIds.has(id)) continue
      const maxDist = Number(item.spec.binding?.maxThreeDistanceKm ?? 3)
      const camDist = camera.position.distanceTo(item.pos)
      if (camDist <= maxDist * 1.5) {
        this._ensureBuildingLoaded(item.spec, token)
      }
    }
  }

  async _ensureBuildingLoaded(spec, token) {
    if (!spec?.id || !spec?.glbUrl || this._disposed) return
    if (this._buildingEntries.has(spec.id) || this._loadingIds.has(spec.id)) return
    this._loadingIds.add(spec.id)
    try {
      const template = await this._loadCachedTemplate(spec.glbUrl, spec.binding?.dracoDecoderPath)
      if (this._disposed || token !== this._syncToken) return
      const latestItem = this._specsById.get(spec.id)
      const latestSpec = latestItem?.spec
      if (!latestSpec || latestSpec.glbUrl !== spec.glbUrl || this._buildingEntries.has(spec.id)) return

      const clone = template.clone(true)
      const indexed = prepareBuildingModel(clone, latestSpec.viewerConfig, {
        hidePrefixes: latestSpec.binding?.hideMeshPrefixesOnMap || ['Site_'],
        forMap: true
      })
      applyZoneStatusesToModel(indexed, latestSpec.viewerConfig, latestSpec.zoneStatuses, {
        showAnnotations: true
      })

      const holder = new THREE.Group()
      holder.name = `Building_${latestSpec.id}`
      holder.userData = {
        bindingId: latestSpec.bindingId,
        projectId: latestSpec.projectId,
        modelId: latestSpec.modelId
      }
      this._applyBuildingTransform(holder, latestSpec)
      holder.add(clone)

      this.group.add(holder)
      this._buildingEntries.set(latestSpec.id, {
        holder,
        spec: latestSpec,
        indexed,
        template,
        visibleByDistance: true
      })
      this._refreshPulseFlag()
      this.engine?.requestRender?.(4)
    } catch (err) {
      console.warn(`[ModelLayer] 加载建筑模型失败 (${spec.glbUrl}):`, err)
    } finally {
      this._loadingIds.delete(spec.id)
    }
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
    for (const [id, item] of this._specsById.entries()) {
      const overrides = zoneStatusByBinding?.[item.spec.bindingId]
      if (!overrides) continue
      this._specsById.set(id, {
        ...item,
        spec: {
          ...item.spec,
          zoneStatuses: {
            ...item.spec.zoneStatuses,
            ...overrides
          }
        }
      })
    }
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
    if (!this.visible) {
      this._hasActivePulse = false
      return
    }
    if (this._specsById.size > 0 && camera) {
      this._triggerLazyLoadsForCamera(camera)
    }
    if (this._buildingEntries.size === 0) {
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
    this._specsById.clear()
    this._loadingIds.clear()
    for (const entry of this._buildingEntries.values()) {
      this.group.remove(entry.holder)
      disposeClonedThreeObject(entry.holder, entry.template)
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

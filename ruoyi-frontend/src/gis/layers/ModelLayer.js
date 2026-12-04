import * as THREE from 'three'
import { GLTFLoader } from 'three/examples/jsm/loaders/GLTFLoader.js'
import { BaseLayer } from './BaseLayer'
import { DEFAULT_ORIGIN, getEnuTransform } from '../core/coords'

/**
 * P3 预留图层：基于局部 ENU 坐标系在指定地理坐标挂载 glTF / GLB 三维模型
 * （现阶段默认不挂载外部模型，接口就绪可直接投入 P3）
 */
export class ModelLayer extends BaseLayer {
  constructor(options = {}) {
    super(options.id || 'model-layer')
    this.origin = options.origin || DEFAULT_ORIGIN
    this.group = new THREE.Group()
    this.group.name = 'GisModelLayer'
    this._models = new Map()
    this._loaderPromise = null
    this._disposed = false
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

  async _getGltfLoader() {
    if (!this._loaderPromise) {
      this._loaderPromise = Promise.resolve(new GLTFLoader())
    }
    return this._loaderPromise
  }

  async addModel(spec) {
    if (!spec || !spec.id || !spec.url) return null
    this.removeModel(spec.id)

    const loader = await this._getGltfLoader()
    const gltf = await loader.loadAsync(spec.url)
    if (this._disposed) {
      this._disposeObject(gltf.scene)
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
    this._disposeObject(existing)
    this._models.delete(id)
  }

  clearModels() {
    for (const id of Array.from(this._models.keys())) {
      this.removeModel(id)
    }
  }

  _disposeObject(root) {
    root.traverse((obj) => {
      if (obj.geometry) {
        obj.geometry.dispose()
      }
      if (obj.material) {
        const mats = Array.isArray(obj.material) ? obj.material : [obj.material]
        for (const mat of mats) {
          for (const key of Object.keys(mat)) {
            if (mat[key] && mat[key].isTexture) {
              mat[key].dispose()
            }
          }
          mat.dispose()
        }
      }
    })
  }

  dispose() {
    this._disposed = true
    this.clearModels()
    this.detach()
  }
}

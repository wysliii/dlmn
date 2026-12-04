import * as THREE from 'three'
import { TilesRenderer } from '3d-tiles-renderer'
import { BaseLayer } from './BaseLayer'

/**
 * P4 预留图层：基于 3d-tiles-renderer 流式加载 3D Tiles 城市白模 / 倾斜摄影模型
 * （现阶段默认不加载外部数据，接口就绪可直接投入 P4）
 */
export class Tiles3DLayer extends BaseLayer {
  constructor(options = {}) {
    super(options.id || 'tiles-3d-layer')
    this.group = new THREE.Group()
    this.group.name = 'GisTiles3DLayer'
    this.tilesetUrl = options.url || ''
    this.tiles = null
    this._camera = null
  }

  attach(engine) {
    super.attach(engine)
    engine.scene.add(this.group)
    if (this.tilesetUrl) {
      this.loadTileset(this.tilesetUrl)
    }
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

  loadTileset(url) {
    this._disposeTiles()
    this.tilesetUrl = typeof url === 'string' ? url.trim() : ''
    if (!this.tilesetUrl) return

    const tiles = new TilesRenderer(this.tilesetUrl)
    tiles.errorTarget = 6
    this.tiles = tiles
    this.group.add(tiles.group)
  }

  update(_dt, camera, engine) {
    if (!this.visible || !this.tiles || !camera || !engine?.renderer) return
    if (this._camera !== camera) {
      this.tiles.setCamera(camera)
      this._camera = camera
    }
    this.tiles.setResolutionFromRenderer(camera, engine.renderer)
    camera.updateMatrixWorld()
    this.tiles.update()
  }

  _disposeTiles() {
    if (this.tiles) {
      this.group.remove(this.tiles.group)
      this.tiles.dispose()
      this.tiles = null
      this._camera = null
    }
  }

  dispose() {
    this._disposeTiles()
    this.detach()
  }
}

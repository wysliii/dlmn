/**
 * GIS 图层抽象基类
 * 所有地图底图、业务点位、统计柱体、glTF 模型、3D Tiles 城市图层均实现此接口，
 * 以便后续按 P1 -> P4 增量叠加而不耦合页面视图。
 */
export class BaseLayer {
  constructor(id = 'layer') {
    this.id = id
    this.visible = true
    this.engine = null
  }

  attach(engine) {
    this.engine = engine
  }

  detach() {
    this.engine = null
  }

  setData(/* data */) {}

  setVisible(visible) {
    this.visible = Boolean(visible)
  }

  update(/* dt, camera, engine */) {}

  pick(/* raycaster, engine */) {
    return null
  }

  dispose() {
    this.detach()
  }
}

import * as THREE from 'three'
import { BaseLayer } from './BaseLayer'
import { DEFAULT_ORIGIN, lngLatToWorld } from '../core/coords'

const ARC_SEGMENTS = 36
const NORMAL_FROM_COLOR = new THREE.Color(0x38bdf8)
const NORMAL_TO_COLOR = new THREE.Color(0x34d399)
const STALE_FROM_COLOR = new THREE.Color(0xfbbf24)
const STALE_TO_COLOR = new THREE.Color(0xf87171)

/**
 * P2 项目树流光飞线图层：
 * 动态连接项目树中的目录汇聚节点 (GROUP) 与下属项目节点，直观展示母线/集团归集关系。
 */
export class TreeFlylineLayer extends BaseLayer {
  constructor(options = {}) {
    super(options.id || 'tree-flyline-layer')
    this.origin = options.origin || DEFAULT_ORIGIN
    this.labelsVisible = options.labelsVisible !== false

    this.group = new THREE.Group()
    this.group.name = 'GisTreeFlylineLayer'

    this._arcCount = 0
    this._hubItems = []
    this._elapsed = 0

    this._lineMesh = null
    this._hubRingMesh = null
    this._hubGeo = new THREE.RingGeometry(0.95, 1.35, 6)
    this._hubGeo.rotateX(-Math.PI / 2)
    this._hubMat = new THREE.MeshBasicMaterial({
      color: 0x38bdf8,
      transparent: true,
      opacity: 0.72,
      side: THREE.DoubleSide,
      depthWrite: false
    })

    this._flyMat = new THREE.ShaderMaterial({
      transparent: true,
      depthWrite: false,
      blending: THREE.AdditiveBlending,
      uniforms: {
        uTime: { value: 0 }
      },
      vertexShader: /* glsl */ `
        attribute float aProgress;
        attribute vec3 aColor;
        varying float vProgress;
        varying vec3 vColor;
        void main() {
          vProgress = aProgress;
          vColor = aColor;
          gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0);
        }
      `,
      fragmentShader: /* glsl */ `
        uniform float uTime;
        varying float vProgress;
        varying vec3 vColor;
        void main() {
          float phase = fract(vProgress - uTime * 0.42);
          float pulse = smoothstep(0.62, 1.0, phase);
          float alpha = 0.22 + pulse * 0.78;
          vec3 col = mix(vColor * 0.75, vec3(0.92, 0.98, 1.0), pulse * 0.65);
          gl_FragColor = vec4(col, alpha);
        }
      `
    })

    this._dummy = new THREE.Object3D()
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

  setLabelsVisible(visible) {
    this.labelsVisible = Boolean(visible)
  }

  hasAnimatedMarkers() {
    return this.visible && this._arcCount > 0
  }

  setFlylineData({ arcs = [], hubs = [] } = {}) {
    this._disposeLinesAndHubs()

    const validArcs = Array.isArray(arcs) ? arcs : []
    this._arcCount = validArcs.length
    this._hubItems = (Array.isArray(hubs) ? hubs : []).map((h) => ({
      ...h,
      world: lngLatToWorld(h.lng, h.lat, 0, this.origin)
    }))

    if (validArcs.length > 0) {
      const positions = []
      const progresses = []
      const colors = []
      const tmpColor = new THREE.Color()

      for (const arc of validArcs) {
        const p0 = lngLatToWorld(arc.from[0], arc.from[1], 0.4, this.origin)
        const p2 = lngLatToWorld(arc.to[0], arc.to[1], 0.4, this.origin)
        const chord = p0.distanceTo(p2)
        const arcH = Math.max(3, Math.min(280, chord * 0.24))
        const p1 = p0.clone().lerp(p2, 0.5)
        p1.y = arcH

        const curve = new THREE.QuadraticBezierCurve3(p0, p1, p2)
        const pts = curve.getPoints(ARC_SEGMENTS)
        const cFrom = arc.hasStale ? STALE_FROM_COLOR : NORMAL_FROM_COLOR
        const cTo = arc.hasStale ? STALE_TO_COLOR : NORMAL_TO_COLOR

        for (let i = 0; i < pts.length - 1; i++) {
          const tA = i / ARC_SEGMENTS
          const tB = (i + 1) / ARC_SEGMENTS

          positions.push(pts[i].x, pts[i].y, pts[i].z, pts[i + 1].x, pts[i + 1].y, pts[i + 1].z)
          progresses.push(tA, tB)

          tmpColor.copy(cFrom).lerp(cTo, tA)
          colors.push(tmpColor.r, tmpColor.g, tmpColor.b)
          tmpColor.copy(cFrom).lerp(cTo, tB)
          colors.push(tmpColor.r, tmpColor.g, tmpColor.b)
        }
      }

      const geo = new THREE.BufferGeometry()
      geo.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3))
      geo.setAttribute('aProgress', new THREE.Float32BufferAttribute(progresses, 1))
      geo.setAttribute('aColor', new THREE.Float32BufferAttribute(colors, 3))
      this._lineMesh = new THREE.LineSegments(geo, this._flyMat)
      this._lineMesh.renderOrder = 5
      this.group.add(this._lineMesh)
    }

    if (this._hubItems.length > 0) {
      this._hubRingMesh = new THREE.InstancedMesh(this._hubGeo, this._hubMat, this._hubItems.length)
      this._hubRingMesh.frustumCulled = false
      this._hubRingMesh.renderOrder = 4
      this.group.add(this._hubRingMesh)
      this._updateHubRingMatrices()
    }

    this.engine?.requestRender(3)
  }

  _currentHubScale() {
    if (!this.engine?.camera || !this.engine?.controls) return 24
    const dist = Math.max(4, this.engine.camera.position.distanceTo(this.engine.controls.target))
    return Math.max(0.5, Math.min(85, dist * 0.0115))
  }

  _updateHubRingMatrices() {
    if (!this._hubRingMesh || this._hubItems.length === 0) return
    const scale = this._currentHubScale()
    const pulse = 1 + 0.14 * Math.sin(this._elapsed * 2.4)
    this._hubItems.forEach((hub, idx) => {
      this._dummy.position.set(hub.world.x, 0.25, hub.world.z)
      this._dummy.rotation.set(0, this._elapsed * 0.35, 0)
      this._dummy.scale.set(scale * pulse, 1, scale * pulse)
      this._dummy.updateMatrix()
      this._hubRingMesh.setMatrixAt(idx, this._dummy.matrix)
    })
    this._hubRingMesh.instanceMatrix.needsUpdate = true
  }

  update(dt) {
    if (!this.visible) return
    this._elapsed += dt || 0.016
    this._flyMat.uniforms.uTime.value = this._elapsed
    this._updateHubRingMatrices()
  }

  _disposeLinesAndHubs() {
    if (this._lineMesh) {
      this.group.remove(this._lineMesh)
      this._lineMesh.geometry.dispose()
      this._lineMesh = null
    }
    if (this._hubRingMesh) {
      this.group.remove(this._hubRingMesh)
      this._hubRingMesh.dispose()
      this._hubRingMesh = null
    }
    this._arcCount = 0
    this._hubItems = []
  }

  dispose() {
    this._disposeLinesAndHubs()
    this._hubGeo.dispose()
    this._hubMat.dispose()
    this._flyMat.dispose()
    this.detach()
  }
}

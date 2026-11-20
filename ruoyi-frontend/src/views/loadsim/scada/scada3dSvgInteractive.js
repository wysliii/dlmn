import * as THREE from 'three'

const tmpVecA = new THREE.Vector3()
const tmpVecB = new THREE.Vector3()
const tmpVecC = new THREE.Vector3()
const tmpBox = new THREE.Box3()
const tmpSize = new THREE.Vector3()
const tmpCol = new THREE.Color()
const tmpQuat = new THREE.Quaternion()
const tmpE1 = new THREE.Vector3()
const tmpE2 = new THREE.Vector3()
const tmpCenter = new THREE.Vector3()

/**
 * 合并同一网格内的共面相邻三角面为凸四边形，同时预计算面法线与 LOD 精细度标签，
 * 显著降低导出 .svg 的多边形数量并提升浏览器 3D 拖拽帧率。
 */
export function extractCompactSvg3DGeometry(devicesGroup, hiddenMeshes = new Set()) {
  const palette = []
  const palMap = new Map()
  const verts = []
  const faces = [] // 每项为 [matIdx, fineOnly, nx, ny, nz, nv, i0, i1, i2(, i3)]
  const lines = []

  const getColorIdx = (mat) => {
    const m = Array.isArray(mat) ? mat[0] : mat
    if (!m || !m.color) return 0
    if (m.userData?.svgHex !== undefined) tmpCol.setHex(m.userData.svgHex)
    else tmpCol.copy(m.color)
    const r = Math.round(Math.min(1, Math.pow(tmpCol.r, 1 / 2.2)) * 255)
    const g = Math.round(Math.min(1, Math.pow(tmpCol.g, 1 / 2.2)) * 255)
    const b = Math.round(Math.min(1, Math.pow(tmpCol.b, 1 / 2.2)) * 255)
    let er = 0
    let eg = 0
    let eb = 0
    if (m.emissive && (m.emissiveIntensity ?? 1) > 0) {
      const ei = m.emissiveIntensity ?? 1
      tmpCol.copy(m.emissive)
      er = Math.round(Math.min(255, Math.pow(tmpCol.r, 1 / 2.2) * 255 * Math.min(1, ei * 0.75)))
      eg = Math.round(Math.min(255, Math.pow(tmpCol.g, 1 / 2.2) * 255 * Math.min(1, ei * 0.75)))
      eb = Math.round(Math.min(255, Math.pow(tmpCol.b, 1 / 2.2) * 255 * Math.min(1, ei * 0.75)))
    }
    const key = `${r},${g},${b},${er},${eg},${eb}`
    if (palMap.has(key)) return palMap.get(key)
    const idx = palette.length
    palette.push([r, g, b, er, eg, eb])
    palMap.set(key, idx)
    return idx
  }

  devicesGroup.updateMatrixWorld(true)
  devicesGroup.traverse((obj) => {
    if (!obj.visible) return
    let p = obj
    while (p) {
      if (hiddenMeshes.has(p) || !p.visible) return
      p = p.parent
    }

    if (obj.isLine || obj.isLineSegments) {
      const posAttr = obj.geometry?.attributes?.position
      if (!posAttr) return
      const lCol = obj.material?.color ? `#${obj.material.color.getHexString()}` : '#93c5fd'
      const step = obj.isLineSegments ? 2 : 1
      for (let i = 0; i + 1 < posAttr.count; i += step) {
        tmpVecA.fromBufferAttribute(posAttr, i).applyMatrix4(obj.matrixWorld)
        tmpVecB.fromBufferAttribute(posAttr, i + 1).applyMatrix4(obj.matrixWorld)
        lines.push([
          Number(tmpVecA.x.toFixed(2)),
          Number(tmpVecA.y.toFixed(2)),
          Number(tmpVecA.z.toFixed(2)),
          Number(tmpVecB.x.toFixed(2)),
          Number(tmpVecB.y.toFixed(2)),
          Number(tmpVecB.z.toFixed(2)),
          lCol
        ])
      }
      return
    }

    if (!obj.isMesh || !obj.geometry?.attributes?.position) return
    const posAttr = obj.geometry.attributes.position
    const indexAttr = obj.geometry.index
    const matIdx = getColorIdx(obj.material)
    const negDet = obj.matrixWorld.determinant() < 0
    const vStart = verts.length / 3

    tmpBox.makeEmpty()
    for (let i = 0; i < posAttr.count; i++) {
      tmpVecA.fromBufferAttribute(posAttr, i).applyMatrix4(obj.matrixWorld)
      tmpBox.expandByPoint(tmpVecA)
      verts.push(Number(tmpVecA.x.toFixed(2)), Number(tmpVecA.y.toFixed(2)), Number(tmpVecA.z.toFixed(2)))
    }
    tmpBox.getSize(tmpSize)
    const maxDim = Math.max(tmpSize.x, tmpSize.y, tmpSize.z)
    const fineOnly = maxDim < 0.28 ? 1 : 0

    // 收集本地三角面并按空间坐标键尝试共面四边形合并
    const localTris = []
    const triCount = indexAttr ? indexAttr.count : posAttr.count
    for (let i = 0; i + 2 < triCount; i += 3) {
      const ia = vStart + (indexAttr ? indexAttr.getX(i) : i)
      const ibRaw = vStart + (indexAttr ? indexAttr.getX(i + 1) : i + 1)
      const icRaw = vStart + (indexAttr ? indexAttr.getX(i + 2) : i + 2)
      const ib = negDet ? icRaw : ibRaw
      const ic = negDet ? ibRaw : icRaw

      const pa = ia * 3
      const pb = ib * 3
      const pc = ic * 3
      tmpVecA.set(verts[pa], verts[pa + 1], verts[pa + 2])
      tmpVecB.set(verts[pb], verts[pb + 1], verts[pb + 2])
      tmpVecC.set(verts[pc], verts[pc + 1], verts[pc + 2])
      tmpVecB.sub(tmpVecA)
      tmpVecC.sub(tmpVecA)
      tmpVecB.cross(tmpVecC)
      const len = tmpVecB.length()
      if (len < 1e-5) continue
      tmpVecB.divideScalar(len)

      localTris.push({
        idx: [ia, ib, ic],
        nx: Number(tmpVecB.x.toFixed(3)),
        ny: Number(tmpVecB.y.toFixed(3)),
        nz: Number(tmpVecB.z.toFixed(3)),
        used: false
      })
    }

    // 通过比较同方向法线的连续相邻三角形并检查反向共边 (V -> U)，合并成 4 顶点凸四边形
    const vKey = (vi) => `${verts[vi * 3]}_${verts[vi * 3 + 1]}_${verts[vi * 3 + 2]}`
    for (let i = 0; i < localTris.length; i++) {
      const t0 = localTris[i]
      if (t0.used) continue
      let merged = false

      const checkLimit = Math.min(localTris.length, i + 4)
      for (let j = i + 1; j < checkLimit; j++) {
        const t1 = localTris[j]
        if (t1.used) continue
        if (t0.nx * t1.nx + t0.ny * t1.ny + t0.nz * t1.nz < 0.995) continue

        // 检查 t0 的有向边 (u -> v) 是否与 t1 的有向边 (v -> u) 重合
        for (let e0 = 0; e0 < 3; e0++) {
          const u = t0.idx[e0]
          const v = t0.idx[(e0 + 1) % 3]
          const w = t0.idx[(e0 + 2) % 3]
          const uk = vKey(u)
          const vk = vKey(v)
          for (let e1 = 0; e1 < 3; e1++) {
            const a1 = t1.idx[e1]
            const b1 = t1.idx[(e1 + 1) % 3]
            if (vKey(a1) === vk && vKey(b1) === uk) {
              const p = t1.idx[(e1 + 2) % 3]
              t0.used = true
              t1.used = true
              faces.push([matIdx, fineOnly, t0.nx, t0.ny, t0.nz, 4, w, u, p, v])
              merged = true
              break
            }
          }
          if (merged) break
        }
        if (merged) break
      }

      if (!merged) {
        t0.used = true
        faces.push([matIdx, fineOnly, t0.nx, t0.ny, t0.nz, 3, t0.idx[0], t0.idx[1], t0.idx[2]])
      }
    }
  })

  return { palette, verts, faces, lines }
}

/**
 * 构建带旋转参数与紧凑场景状态的 SVG 交互载荷
 */
export function buildInteractiveSvgPayload({
  w,
  h,
  camera,
  controls,
  theme,
  halfW,
  halfH,
  zones,
  edges,
  spinningParts,
  labels,
  devicesGroup
}) {
  const hiddenSet = new Set()
  const rotors = []
  for (const sp of spinningParts) {
    if (!sp.svgKind || !sp.mesh) continue
    hiddenSet.add(sp.mesh)
    sp.mesh.updateWorldMatrix(true, false)
    sp.mesh.getWorldPosition(tmpCenter)
    if (sp.mesh.parent) sp.mesh.parent.getWorldQuaternion(tmpQuat)
    else tmpQuat.identity()

    if (sp.axis === 'z') {
      tmpE1.set(1, 0, 0).applyQuaternion(tmpQuat)
      tmpE2.set(0, 1, 0).applyQuaternion(tmpQuat)
    } else if (sp.axis === 'x') {
      tmpE1.set(0, 1, 0).applyQuaternion(tmpQuat)
      tmpE2.set(0, 0, 1).applyQuaternion(tmpQuat)
    } else {
      tmpE1.set(1, 0, 0).applyQuaternion(tmpQuat)
      tmpE2.set(0, 0, 1).applyQuaternion(tmpQuat)
    }

    rotors.push({
      c: [Number(tmpCenter.x.toFixed(2)), Number(tmpCenter.y.toFixed(2)), Number(tmpCenter.z.toFixed(2))],
      e1: [Number(tmpE1.x.toFixed(3)), Number(tmpE1.y.toFixed(3)), Number(tmpE1.z.toFixed(3))],
      e2: [Number(tmpE2.x.toFixed(3)), Number(tmpE2.y.toFixed(3)), Number(tmpE2.z.toFixed(3))],
      kind: sp.svgKind,
      r: Number((sp.radius || 1.5).toFixed(2)),
      dur: Number((Math.PI * 2 / Math.max(0.8, sp.speed || 2.6)).toFixed(2)),
      bc: sp.bladeColor || '#f8fafc',
      hc: sp.hubColor || '#06b6d4'
    })
  }

  const geom = extractCompactSvg3DGeometry(devicesGroup, hiddenSet)
  const tgt = controls?.target || new THREE.Vector3(0, 0.6, 1)
  const dx = camera.position.x - tgt.x
  const dy = camera.position.y - tgt.y
  const dz = camera.position.z - tgt.z
  const dist = Math.hypot(dx, dy, dz) || 65
  const pitch = Math.asin(Math.max(-0.98, Math.min(0.98, dy / dist)))
  const yaw = Math.atan2(dx, dz)

  return {
    w,
    h,
    fov: camera.fov,
    halfW: Number(halfW.toFixed(2)),
    halfH: Number(halfH.toFixed(2)),
    tgt: [Number(tgt.x.toFixed(2)), Number(tgt.y.toFixed(2)), Number(tgt.z.toFixed(2))],
    initYaw: Number(yaw.toFixed(4)),
    initPitch: Number(pitch.toFixed(4)),
    initDist: Number(dist.toFixed(2)),
    th: {
      isDark: !!theme.isDark,
      skyBg: theme.skyBg,
      apron: `#${theme.apronColor.toString(16).padStart(6, '0')}`,
      curb: `#${theme.curbColor.toString(16).padStart(6, '0')}`,
      grid: theme.svgGridStroke,
      gridOp: theme.svgGridOpacity,
      tagBg: theme.tagBg,
      tagTxt: theme.tagText,
      tagOp: theme.tagOpacity
    },
    zones: zones.map((z) => ({
      color: z.color,
      pts: z.corners.map((v) => [Number(v.x.toFixed(2)), Number(v.y.toFixed(2)), Number(v.z.toFixed(2))])
    })),
    pipes: edges.map((e) => ({
      color: e.color,
      w: Number(e.edge.width) || 2.5,
      med: e.medium || '',
      anim: !!e.edge.animated,
      rev: e.edge.direction === 'reverse',
      pts: e.curve.getPoints(12).map((v) => [Number(v.x.toFixed(2)), Number(v.y.toFixed(2)), Number(v.z.toFixed(2))])
    })),
    labels,
    rotors,
    geom
  }
}

/**
 * 向导出 SVG 根元素附加交互 UI 与高性能纯矢量 3D 动态重投影脚本
 */
export function attachInteractive3DSvgBehavior(svgEl, underLayer, hudGroup, payload) {
  const NS = 'http://www.w3.org/2000/svg'
  const mk = (tag, attrs) => {
    const el = document.createElementNS(NS, tag)
    if (attrs) {
      for (const k in attrs) el.setAttribute(k, String(attrs[k]))
    }
    return el
  }

  const uiBar = mk('g', { id: 'scada-svg-3d-controls', transform: `translate(${-payload.w / 2 + 18}, ${-payload.h / 2 + 18})`, style: 'display:none;cursor:pointer;user-select:none' })
  const bg = mk('rect', { x: 0, y: 0, width: 492, height: 34, rx: 8, fill: payload.th.tagBg, 'fill-opacity': 0.9, stroke: '#0284c7', 'stroke-width': 1.2 })
  const titleTxt = mk('text', { x: 12, y: 21, fill: '#0284c7', 'font-size': 12, 'font-weight': 'bold' })
  titleTxt.textContent = '3D 矢量视图(可拖拽旋转·滚轮缩放)'
  uiBar.appendChild(bg)
  uiBar.appendChild(titleTxt)

  const btns = [
    { id: 's3d-btn-iso', label: '45°全景', x: 222, w: 58 },
    { id: 's3d-btn-top', label: '顶视', x: 286, w: 44 },
    { id: 's3d-btn-front', label: '平视', x: 336, w: 44 },
    { id: 's3d-btn-spin', label: '↻ 巡航', x: 386, w: 54 },
    { id: 's3d-btn-reset', label: '重置', x: 446, w: 38 }
  ]
  for (const b of btns) {
    const g = mk('g', { id: b.id, transform: `translate(${b.x}, 5)` })
    const r = mk('rect', { x: 0, y: 0, width: b.w, height: 24, rx: 5, fill: payload.th.isDark ? '#1e293b' : '#f1f5f9', stroke: '#94a3b8', 'stroke-width': 0.9 })
    const t = mk('text', { x: b.w / 2, y: 16, fill: payload.th.tagTxt, 'font-size': 11, 'font-weight': 'bold', 'text-anchor': 'middle' })
    t.textContent = b.label
    g.appendChild(r)
    g.appendChild(t)
    uiBar.appendChild(g)
  }
  svgEl.appendChild(uiBar)

  // 动态三维重投影容器（置于 KPI 与控制栏下方，pointer-events:none 防止拖拽时触发矢量命中检测）
  const dynRoot = mk('g', { id: 'scada-svg-dynamic-3d', style: 'display:none;pointer-events:none' })
  const kpiLayer = svgEl.querySelector('#scada-3d-kpi-cards')
  svgEl.insertBefore(dynRoot, kpiLayer || uiBar)

  const safeDataJson = JSON.stringify(payload).replace(/\]\]>/g, ']\\]>').replace(/<\/script/gi, '<\\/script')
  const runtimeScript = `
(function(){
  var D = ${safeDataJson};
  var sc = document.currentScript;
  var svg = (sc && sc.closest && sc.closest('svg')) || (document.documentElement && document.documentElement.tagName && document.documentElement.tagName.toLowerCase()==='svg' ? document.documentElement : document.querySelector('svg'));
  var NS = 'http://www.w3.org/2000/svg';
  var dynRoot = document.getElementById('scada-svg-dynamic-3d');
  var uiControls = document.getElementById('scada-svg-3d-controls');
  if (!svg || !dynRoot) return;
  if (uiControls) uiControls.style.display = '';

  var yaw = D.initYaw, pitch = D.initPitch, dist = D.initDist;
  var tx = D.tgt[0], ty = D.tgt[1], tz = D.tgt[2];
  var activeDyn = false, autoSpin = false, dirty = false, rafId = 0, settleTimer = 0;

  var mk = function(tag, attrs){
    var el = document.createElementNS(NS, tag);
    if(attrs){ for(var k in attrs) el.setAttribute(k, attrs[k]); }
    return el;
  };

  var staticChildren = [];
  for(var i=0;i<svg.childNodes.length;i++){
    var cn = svg.childNodes[i];
    if(cn.nodeType===1 && cn.id!=='scada-svg-dynamic-3d' && cn.id!=='scada-svg-3d-controls' && cn.id!=='scada-3d-kpi-cards' && cn.tagName!=='script'){
      staticChildren.push(cn);
    }
  }

  var activateDynamic = function(){
    if(activeDyn) return;
    activeDyn = true;
    for(var i=0;i<staticChildren.length;i++){
      var node = staticChildren[i];
      if(node.id==='scada-3d-underlayer'){
        for(var j=0;j<node.childNodes.length;j++){
          if(node.childNodes[j].nodeType===1 && node.childNodes[j].tagName!=='defs'){
            node.childNodes[j].style.display='none';
          }
        }
      } else {
        node.style.display='none';
      }
    }
    dynRoot.style.display='';
    buildDynamicLayers();
  };

  var gFloor, gPipes, gMeshes, gLines, gRotors, gLabels;
  var deckEl = null, gridLines = [], zoneEls = [], pipeCoreEls = [], pipeBaseEls = [];
  var meshPool = [], linePool = [], rotorRefs = [], labelRefs = [];

  var verts = D.geom.verts, faces = D.geom.faces, pal = D.geom.palette, lines3D = D.geom.lines;
  var pVerts = new Float32Array(verts.length);
  var camFy = (D.h / 2) / Math.tan(D.fov * Math.PI / 360);
  var cx, cy, cz, rx, ry, rz, ux, uy, uz, fx, fy, fz;

  // 为所有唯一颜色与预计算法线提前缓存明暗着色结果（仅剩背面剔除计算，无动态乘方与开方）
  var faceColors = new Array(faces.length);
  for(var i=0;i<faces.length;i++){
    var f = faces[i], cArr = pal[f[0]];
    var nx = f[2], ny = f[3], nz = f[4];
    var d1 = nx*0.45 + ny*0.74 + nz*0.49; if(d1<0) d1=0;
    var d2 = -nx*0.64 + ny*0.49 - nz*0.59; if(d2<0) d2=0;
    var light = 0.56 + 0.52*d1 + 0.22*d2;
    var R = Math.min(255, (cArr[0]*light + cArr[3] + 0.5)|0);
    var G = Math.min(255, (cArr[1]*light + cArr[4] + 0.5)|0);
    var B = Math.min(255, (cArr[2]*light + cArr[5] + 0.5)|0);
    faceColors[i] = 'rgb('+R+','+G+','+B+')';
  }

  var updateCamera = function(){
    var cp = Math.cos(pitch), sp = Math.sin(pitch);
    var sy = Math.sin(yaw), cyaw = Math.cos(yaw);
    cx = tx + dist * cp * sy;
    cy = ty + dist * sp;
    cz = tz + dist * cp * cyaw;
    var fl = Math.hypot(tx-cx, ty-cy, tz-cz) || 1;
    fx = (tx-cx)/fl; fy = (ty-cy)/fl; fz = (tz-cz)/fl;
    rx = -fz; ry = 0; rz = fx;
    var rl = Math.hypot(rx, rz) || 1;
    rx /= rl; rz /= rl;
    ux = ry*fz - rz*fy; uy = rz*fx - rx*fz; uz = rx*fy - ry*fx;
  };

  var proj = function(x, y, z){
    var dx = x-cx, dy = y-cy, dz = z-cz;
    var vx = dx*rx + dy*ry + dz*rz;
    var vy = dx*ux + dy*uy + dz*uz;
    var vz = dx*fx + dy*fy + dz*fz;
    if(vz < 0.5) vz = 0.5;
    return [vx / vz * camFy, -vy / vz * camFy, vz];
  };

  var buildDynamicLayers = function(){
    while(dynRoot.firstChild) dynRoot.removeChild(dynRoot.firstChild);
    dynRoot.appendChild(mk('rect', { x:-D.w/2, y:-D.h/2, width:D.w, height:D.h, fill:D.th.skyBg }));
    gFloor = mk('g'); gPipes = mk('g'); gMeshes = mk('g'); gLines = mk('g'); gRotors = mk('g'); gLabels = mk('g');
    dynRoot.appendChild(gFloor);
    dynRoot.appendChild(gPipes);
    dynRoot.appendChild(gMeshes);
    dynRoot.appendChild(gLines);
    dynRoot.appendChild(gRotors);
    dynRoot.appendChild(gLabels);

    // 预分配地面、轴网、分区、管道 DOM 节点，拖拽时 0 次节点创建/销毁
    deckEl = mk('polygon', { fill: D.th.apron, stroke: D.th.curb, 'stroke-width': '1.5' });
    gFloor.appendChild(deckEl);
    var gGrid = mk('g', { stroke: D.th.grid, 'stroke-width': '0.8', 'stroke-opacity': D.th.gridOp });
    gFloor.appendChild(gGrid);
    gridLines = [];
    for(var i=0;i<=10;i++){
      var l1 = mk('line'), l2 = mk('line');
      gGrid.appendChild(l1); gGrid.appendChild(l2);
      gridLines.push(l1, l2);
    }
    zoneEls = [];
    for(var i=0;i<D.zones.length;i++){
      var z = D.zones[i];
      var zp = mk('polygon', { fill: z.color, 'fill-opacity': D.th.isDark ? 0.12 : 0.09, stroke: z.color, 'stroke-width': '1.3', 'stroke-opacity': '0.65', 'stroke-dasharray': '6 4' });
      gFloor.appendChild(zp);
      zoneEls.push({ el: zp, pts: z.pts });
    }

    pipeBaseEls = []; pipeCoreEls = [];
    for(var i=0;i<D.pipes.length;i++){
      var pe = D.pipes[i];
      var pBase = mk('path', { fill:'none', stroke:pe.color, 'stroke-width':Math.max(4.5, pe.w*1.5), 'stroke-opacity':D.th.isDark?'0.32':'0.25', 'stroke-linecap':'round', 'stroke-linejoin':'round' });
      var pCore = mk('path', { fill:'none', stroke:pe.color, 'stroke-width':Math.max(2.2, pe.w), 'stroke-linecap':'round', 'stroke-linejoin':'round' });
      var mCls = pe.med === 'ac' ? 'ac-' : pe.med === 'dc' ? 'dc-' : '';
      if(pe.anim) pCore.setAttribute('class', pe.rev ? ('s3d-flow-' + mCls + 'rev') : ('s3d-flow-' + mCls + 'fwd'));
      gPipes.appendChild(pBase); gPipes.appendChild(pCore);
      pipeBaseEls.push(pBase); pipeCoreEls.push(pCore);
    }

    rotorRefs = [];
    for(var i=0;i<D.rotors.length;i++){
      var rt = D.rotors[i];
      var mw = mk('g');
      var spin = mk('g');
      spin.appendChild(mk('animateTransform', { attributeName:'transform', type:'rotate', from:'0 0 0', to:'360 0 0', dur:rt.dur+'s', repeatCount:'indefinite' }));
      var r = rt.r;
      if(rt.kind==='wind_blades'){
        for(var d=0;d<3;d++){
          spin.appendChild(mk('path', { d:'M -0.09 0.18 L -0.15 0.58 L -0.045 '+r+' L 0.045 '+r+' L 0.15 0.58 L 0.09 0.18 Z', fill:rt.bc, stroke:'#475569', 'stroke-width':'1.1', 'vector-effect':'non-scaling-stroke', transform:'rotate('+(d*120)+')' }));
        }
        spin.appendChild(mk('circle', { cx:0, cy:0, r:0.26, fill:rt.hc, stroke:'#f8fafc', 'stroke-width':'1.2', 'vector-effect':'non-scaling-stroke' }));
      } else if(rt.kind==='fan_blades'){
        for(var d=0;d<4;d++){
          spin.appendChild(mk('path', { d:'M 0.08 -0.045 L '+(r*0.9).toFixed(2)+' -0.13 Q '+r+' 0 '+(r*0.9).toFixed(2)+' 0.13 L 0.08 0.045 Z', fill:rt.bc, stroke:'#334155', 'stroke-width':'1', 'vector-effect':'non-scaling-stroke', transform:'rotate('+(d*90)+')' }));
        }
        spin.appendChild(mk('circle', { cx:0, cy:0, r:0.16, fill:rt.hc }));
      } else {
        for(var d=0;d<2;d++){
          spin.appendChild(mk('rect', { x:-r, y:-0.06, width:r*2, height:0.12, rx:0.04, fill:rt.bc, stroke:'#b45309', 'stroke-width':'0.9', 'vector-effect':'non-scaling-stroke', transform:'rotate('+(d*90)+')' }));
        }
        spin.appendChild(mk('circle', { cx:0, cy:0, r:0.14, fill:rt.hc }));
      }
      mw.appendChild(spin);
      gRotors.appendChild(mw);
      rotorRefs.push({ el: mw, data: rt });
    }

    labelRefs = [];
    var haloStroke = D.th.isDark ? '#0c172b' : '#ffffff';
    for(var i=0;i<D.labels.length;i++){
      var lb = D.labels[i];
      var nFs = Number(lb.nameFontSize) || 11.5;
      var vFs = Number(lb.valueFontSize) || 11.5;
      var nameY = lb.val ? -Math.max(3, Math.round(vFs * 0.35)) : 4;
      var valY = Math.max(9, Math.round(vFs * 0.95));
      var g = mk('g');
      var t = mk('text', { x:0, y:nameY, fill:D.th.tagTxt, stroke:haloStroke, 'stroke-width':'3', 'paint-order':'stroke', 'font-size':nFs, 'font-weight':'bold', 'text-anchor':'middle' });
      t.textContent = lb.name !== undefined ? lb.name : (lb.text || '');
      g.appendChild(t);
      if(lb.val){
        var tv = mk('text', { x:0, y:valY, fill:lb.valColor || lb.accent || D.th.tagTxt, stroke:haloStroke, 'stroke-width':'3', 'paint-order':'stroke', 'font-size':vFs, 'font-weight':'bold', 'font-family':'monospace', 'text-anchor':'middle' });
        tv.textContent = lb.val;
        g.appendChild(tv);
      }
      gLabels.appendChild(g);
      labelRefs.push({ el: g, p: lb.p });
    }
  };

  var drawList = new Array(faces.length);
  var renderFrame = function(fastLod){
    updateCamera();
    var hw = D.halfW, hh = D.halfH;
    var c0 = proj(-hw, 0, -hh), c1 = proj(hw, 0, -hh), c2 = proj(hw, 0, hh), c3 = proj(-hw, 0, hh);
    deckEl.setAttribute('points', (c0[0]|0)+','+(c0[1]|0)+' '+(c1[0]|0)+','+(c1[1]|0)+' '+(c2[0]|0)+','+(c2[1]|0)+' '+(c3[0]|0)+','+(c3[1]|0));

    for(var i=0;i<=10;i++){
      var gx = -hw + hw*2*i/10, gz = -hh + hh*2*i/10;
      var a = proj(gx,0,-hh), b = proj(gx,0,hh), c = proj(-hw,0,gz), d = proj(hw,0,gz);
      var l1 = gridLines[i*2], l2 = gridLines[i*2+1];
      l1.setAttribute('x1', a[0]|0); l1.setAttribute('y1', a[1]|0); l1.setAttribute('x2', b[0]|0); l1.setAttribute('y2', b[1]|0);
      l2.setAttribute('x1', c[0]|0); l2.setAttribute('y1', c[1]|0); l2.setAttribute('x2', d[0]|0); l2.setAttribute('y2', d[1]|0);
    }

    for(var i=0;i<zoneEls.length;i++){
      var z = zoneEls[i], ptsStr = '';
      for(var j=0;j<z.pts.length;j++){
        var pp = proj(z.pts[j][0], z.pts[j][1], z.pts[j][2]);
        ptsStr += (j?',':'')+(pp[0]|0)+','+(pp[1]|0);
      }
      z.el.setAttribute('points', ptsStr);
    }

    for(var i=0;i<D.pipes.length;i++){
      var pts = D.pipes[i].pts, dStr = '';
      for(var j=0;j<pts.length;j++){
        var pt = proj(pts[j][0], pts[j][1], pts[j][2]);
        dStr += (j?' L ':'M ')+(pt[0]|0)+' '+(pt[1]|0);
      }
      pipeBaseEls[i].setAttribute('d', dStr);
      pipeCoreEls[i].setAttribute('d', dStr);
    }

    for(var i=0;i<verts.length;i+=3){
      var dx=verts[i]-cx, dy=verts[i+1]-cy, dz=verts[i+2]-cz;
      var vx=dx*rx+dy*ry+dz*rz, vy=dx*ux+dy*uy+dz*uz, vz=dx*fx+dy*fy+dz*fz;
      pVerts[i+2] = vz;
      var safeZ = vz < 0.6 ? 0.6 : vz;
      pVerts[i] = (vx / safeZ) * camFy;
      pVerts[i+1] = (-vy / safeZ) * camFy;
    }

    var dlCount = 0;
    for(var i=0;i<faces.length;i++){
      var f = faces[i];
      if(fastLod && f[1] === 1) continue;
      var ia = f[6]*3, ib = f[7]*3, ic = f[8]*3;
      var za = pVerts[ia+2], zb = pVerts[ib+2], zc = pVerts[ic+2];
      if(za<0.6 && zb<0.6 && zc<0.6) continue;
      // 零开方背面剔除
      if(f[2]*(verts[ia]-cx) + f[3]*(verts[ia+1]-cy) + f[4]*(verts[ia+2]-cz) > 0.02) continue;

      var nv = f[5], pathStr, zSum;
      if(nv === 4){
        var id = f[9]*3;
        zSum = (za + zb + zc + pVerts[id+2]) * 0.25;
        if(fastLod){
          pathStr = 'M'+(pVerts[ia]|0)+' '+(pVerts[ia+1]|0)+'L'+(pVerts[ib]|0)+' '+(pVerts[ib+1]|0)+'L'+(pVerts[ic]|0)+' '+(pVerts[ic+1]|0)+'L'+(pVerts[id]|0)+' '+(pVerts[id+1]|0)+'Z';
        } else {
          pathStr = 'M'+pVerts[ia].toFixed(1)+' '+pVerts[ia+1].toFixed(1)+'L'+pVerts[ib].toFixed(1)+' '+pVerts[ib+1].toFixed(1)+'L'+pVerts[ic].toFixed(1)+' '+pVerts[ic+1].toFixed(1)+'L'+pVerts[id].toFixed(1)+' '+pVerts[id+1].toFixed(1)+'Z';
        }
      } else {
        zSum = (za + zb + zc) * 0.3333;
        if(fastLod){
          pathStr = 'M'+(pVerts[ia]|0)+' '+(pVerts[ia+1]|0)+'L'+(pVerts[ib]|0)+' '+(pVerts[ib+1]|0)+'L'+(pVerts[ic]|0)+' '+(pVerts[ic+1]|0)+'Z';
        } else {
          pathStr = 'M'+pVerts[ia].toFixed(1)+' '+pVerts[ia+1].toFixed(1)+'L'+pVerts[ib].toFixed(1)+' '+pVerts[ib+1].toFixed(1)+'L'+pVerts[ic].toFixed(1)+' '+pVerts[ic+1].toFixed(1)+'Z';
        }
      }
      var item = drawList[dlCount];
      if(!item){ item = { z: zSum, p: pathStr, f: faceColors[i] }; drawList[dlCount] = item; }
      else { item.z = zSum; item.p = pathStr; item.f = faceColors[i]; }
      dlCount++;
    }

    var activeSlice = drawList.slice(0, dlCount);
    activeSlice.sort(function(a,b){ return b.z - a.z; });

    // 批合并连续相同填充颜色的多边形路径（极大减少 SVG <path> DOM 节点数与 Skia 描边绘制开销）
    var batchIdx = 0;
    var curFill = '';
    var curD = '';
    var strokeAttr = fastLod ? 'none' : '';
    var flushBatch = function(){
      if(!curD) return;
      var mp = meshPool[batchIdx];
      if(!mp){
        mp = mk('path', { 'stroke-width':'0.38', 'stroke-linejoin':'round' });
        meshPool.push(mp);
        gMeshes.appendChild(mp);
      }
      mp.style.display='';
      mp.setAttribute('d', curD);
      mp.setAttribute('fill', curFill);
      mp.setAttribute('stroke', strokeAttr || curFill);
      batchIdx++;
    };
    for(var i=0;i<activeSlice.length;i++){
      var dl = activeSlice[i];
      if(dl.f === curFill){
        curD += dl.p;
      } else {
        flushBatch();
        curFill = dl.f;
        curD = dl.p;
      }
    }
    flushBatch();
    for(var k=batchIdx;k<meshPool.length;k++) meshPool[k].style.display='none';

    gMeshes.setAttribute('shape-rendering', fastLod ? 'optimizeSpeed' : 'auto');
    gLines.style.display = fastLod ? 'none' : '';
    if(!fastLod){
      for(var i=0;i<lines3D.length;i++){
        var l = lines3D[i], a = proj(l[0],l[1],l[2]), b = proj(l[3],l[4],l[5]), lp = linePool[i];
        if(!lp){ lp = mk('line', { 'stroke-width':'1' }); linePool.push(lp); gLines.appendChild(lp); }
        lp.style.display=''; lp.setAttribute('x1', a[0].toFixed(1)); lp.setAttribute('y1', a[1].toFixed(1));
        lp.setAttribute('x2', b[0].toFixed(1)); lp.setAttribute('y2', b[1].toFixed(1)); lp.setAttribute('stroke', l[6]);
      }
      for(var k=lines3D.length;k<linePool.length;k++) linePool[k].style.display='none';
    }

    for(var i=0;i<rotorRefs.length;i++){
      var rr = rotorRefs[i], rt = rr.data;
      var p0 = proj(rt.c[0], rt.c[1], rt.c[2]);
      var p1 = proj(rt.c[0]+rt.e1[0], rt.c[1]+rt.e1[1], rt.c[2]+rt.e1[2]);
      var p2 = proj(rt.c[0]+rt.e2[0], rt.c[1]+rt.e2[1], rt.c[2]+rt.e2[2]);
      rr.el.setAttribute('transform', 'matrix('+(p1[0]-p0[0]).toFixed(3)+' '+(p1[1]-p0[1]).toFixed(3)+' '+(p2[0]-p0[0]).toFixed(3)+' '+(p2[1]-p0[1]).toFixed(3)+' '+p0[0].toFixed(1)+' '+p0[1].toFixed(1)+')');
    }

    for(var i=0;i<labelRefs.length;i++){
      var lr = labelRefs[i], lp = proj(lr.p[0], lr.p[1], lr.p[2]);
      lr.el.setAttribute('transform', 'translate('+(lp[0]|0)+','+(lp[1]|0)+')');
    }
  };

  var tick = function(){
    if(autoSpin){ activateDynamic(); yaw += 0.012; dirty = true; }
    if(dirty && activeDyn){ renderFrame(dragging || autoSpin); dirty = false; }
    if(autoSpin) rafId = requestAnimationFrame(tick);
    else rafId = 0;
  };
  var schedule = function(){ dirty = true; if(!rafId) rafId = requestAnimationFrame(tick); };
  var scheduleSettle = function(){
    if(settleTimer) clearTimeout(settleTimer);
    settleTimer = setTimeout(function(){ if(activeDyn && !dragging && !autoSpin) renderFrame(false); }, 95);
  };

  var dragging = false, lx = 0, ly = 0;
  svg.addEventListener('pointerdown', function(e){
    if(e.target && e.target.closest && e.target.closest('#scada-svg-3d-controls')) return;
    dragging = true; lx = e.clientX; ly = e.clientY;
    if(settleTimer) clearTimeout(settleTimer);
    activateDynamic(); schedule();
  });
  window.addEventListener('pointermove', function(e){
    if(!dragging) return;
    var dx = e.clientX - lx, dy = e.clientY - ly;
    lx = e.clientX; ly = e.clientY;
    yaw -= dx * 0.0075;
    pitch = Math.max(0.08, Math.min(1.48, pitch + dy * 0.0065));
    schedule();
  });
  window.addEventListener('pointerup', function(){
    if(!dragging) return;
    dragging = false;
    scheduleSettle();
  });
  svg.addEventListener('wheel', function(e){
    e.preventDefault();
    activateDynamic();
    dist = Math.max(16, Math.min(115, dist + e.deltaY * 0.04));
    dirty = true;
    if(!rafId) rafId = requestAnimationFrame(function(){ if(dirty){ renderFrame(true); dirty=false; } rafId=0; });
    scheduleSettle();
  }, { passive: false });

  var bindBtn = function(id, fn){ var b = document.getElementById(id); if(b) b.addEventListener('click', fn); };
  bindBtn('s3d-btn-iso', function(){ autoSpin=false; activateDynamic(); yaw=D.initYaw; pitch=D.initPitch; dist=D.initDist; renderFrame(false); });
  bindBtn('s3d-btn-top', function(){ autoSpin=false; activateDynamic(); yaw=0; pitch=1.46; dist=60; renderFrame(false); });
  bindBtn('s3d-btn-front', function(){ autoSpin=false; activateDynamic(); yaw=0; pitch=0.28; dist=56; renderFrame(false); });
  bindBtn('s3d-btn-reset', function(){ autoSpin=false; activateDynamic(); yaw=D.initYaw; pitch=D.initPitch; dist=D.initDist; renderFrame(false); });
  bindBtn('s3d-btn-spin', function(){
    autoSpin = !autoSpin;
    var b = document.getElementById('s3d-btn-spin');
    if(b){ b.querySelector('rect').setAttribute('fill', autoSpin ? '#0284c7' : (D.th.isDark ? '#1e293b' : '#f1f5f9')); b.querySelector('text').setAttribute('fill', autoSpin ? '#ffffff' : D.th.tagTxt); }
    if(autoSpin) schedule();
    else if(activeDyn) renderFrame(false);
  });
})();
`

  return `<script type="application/ecmascript">//<![CDATA[\n${runtimeScript}\n//]]></script>`
}

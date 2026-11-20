import * as THREE from 'three'
import { OrbitControls } from 'three/examples/jsm/controls/OrbitControls.js'
import { GLTFLoader } from 'three/examples/jsm/loaders/GLTFLoader.js'
import { RoomEnvironment } from 'three/examples/jsm/environments/RoomEnvironment.js'

window.initScadaStandalone3D = function initScadaStandalone3D(payload) {
  const container = document.getElementById('viewport')
  const labelsHost = document.getElementById('labels-layer')
  const kpiHost = document.getElementById('kpi-bar')
  const infoCard = document.getElementById('node-info-card')
  if (!container) return

  const THEMES = payload.themes
  let currentTheme = payload.theme || 'daylight'
  let autoRotate = false

  const scene = new THREE.Scene()
  const w = container.clientWidth || window.innerWidth
  const h = container.clientHeight || window.innerHeight
  const camera = new THREE.PerspectiveCamera(40, w / h, 0.5, 380)
  if (payload.cameraPos) {
    camera.position.set(payload.cameraPos[0], payload.cameraPos[1], payload.cameraPos[2])
  } else {
    camera.position.set(0, 39, 54)
  }

  const renderer = new THREE.WebGLRenderer({ antialias: true, powerPreference: 'high-performance' })
  renderer.setSize(w, h)
  renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2))
  renderer.shadowMap.enabled = true
  renderer.shadowMap.type = THREE.PCFSoftShadowMap
  renderer.toneMapping = THREE.ACESFilmicToneMapping
  container.appendChild(renderer.domElement)

  const pmrem = new THREE.PMREMGenerator(renderer)
  const envRT = pmrem.fromScene(new RoomEnvironment(), 0.04)
  scene.environment = envRT.texture
  pmrem.dispose()

  const controls = new OrbitControls(camera, renderer.domElement)
  controls.enableDamping = true
  controls.dampingFactor = 0.07
  controls.maxPolarAngle = Math.PI / 2.08
  controls.minDistance = 10
  controls.maxDistance = 130
  if (payload.targetPos) {
    controls.target.set(payload.targetPos[0], payload.targetPos[1], payload.targetPos[2])
  } else {
    controls.target.set(0, 0.6, 1)
  }
  controls.update()

  const lightsGroup = new THREE.Group()
  scene.add(lightsGroup)

  const applyTheme = (key) => {
    currentTheme = key
    const th = THEMES[key] || THEMES.daylight
    document.body.className = 'theme-' + key
    scene.background = new THREE.Color(th.skyBg)
    scene.fog = new THREE.FogExp2(th.fogColor, th.fogDensity)
    scene.environmentIntensity = th.envIntensity
    renderer.toneMappingExposure = th.exposure

    while (lightsGroup.children.length > 0) lightsGroup.remove(lightsGroup.children[0])
    lightsGroup.add(new THREE.AmbientLight(th.ambientColor, th.ambientIntensity))
    lightsGroup.add(new THREE.HemisphereLight(th.hemiSky, th.hemiGround, th.hemiIntensity))

    const dir = new THREE.DirectionalLight(th.keyColor, th.keyIntensity)
    dir.position.set(28, 46, 30)
    dir.castShadow = true
    dir.shadow.mapSize.set(2048, 2048)
    dir.shadow.camera.near = 6
    dir.shadow.camera.far = 140
    dir.shadow.bias = -0.0004
    dir.shadow.normalBias = 0.025
    const d = 44
    dir.shadow.camera.left = -d
    dir.shadow.camera.right = d
    dir.shadow.camera.top = d
    dir.shadow.camera.bottom = -d
    lightsGroup.add(dir)

    const rim = new THREE.DirectionalLight(th.rimColor, th.rimIntensity)
    rim.position.set(-26, 20, -24)
    lightsGroup.add(rim)

    document.querySelectorAll('.theme-btn').forEach((btn) => {
      btn.classList.toggle('active', btn.dataset.theme === key)
    })
  }
  applyTheme(currentTheme)

  // 解码 Base64 GLB 二进制并加载真 3D 场景与旋转动画轨道
  const binStr = atob(payload.glbBase64)
  const bytes = new Uint8Array(binStr.length)
  for (let i = 0; i < binStr.length; i++) bytes[i] = binStr.charCodeAt(i)

  let mixer = null
  const pickable = []
  const nodeMap = {}
  ;(payload.nodeInfos || []).forEach((n) => { nodeMap[n.id] = n })

  const loader = new GLTFLoader()
  loader.parse(bytes.buffer, '', (gltf) => {
    const root = gltf.scene
    root.traverse((obj) => {
      if (obj.isMesh) {
        obj.castShadow = true
        obj.receiveShadow = true
        if (obj.userData && obj.userData.nodeId) {
          pickable.push(obj)
        } else {
          let p = obj.parent
          while (p) {
            if (p.userData && p.userData.nodeId) {
              obj.userData.nodeId = p.userData.nodeId
              pickable.push(obj)
              break
            }
            p = p.parent
          }
        }
      }
    })
    scene.add(root)

    if (gltf.animations && gltf.animations.length > 0) {
      mixer = new THREE.AnimationMixer(root)
      gltf.animations.forEach((clip) => {
        const action = mixer.clipAction(clip)
        action.setLoop(THREE.LoopRepeat, Infinity)
        action.play()
      })
    }
  })

  // 重建管道流动能量粒子
  const flowItems = []
  ;(payload.edgePaths || []).forEach((ep) => {
    if (!ep.animated || !ep.points || ep.points.length < 2) return
    const vecs = ep.points.map((p) => new THREE.Vector3(p[0], p[1], p[2]))
    const curve = new THREE.CatmullRomCurve3(vecs)
    const color = new THREE.Color(ep.color || '#0ea5e9')
    const r = Math.max(0.14, (ep.width || 3) * 0.052)
    for (let k = 0; k < 2; k++) {
      const orb = new THREE.Mesh(
        new THREE.SphereGeometry(r, 10, 10),
        new THREE.MeshStandardMaterial({ color: 0xffffff, emissive: color, emissiveIntensity: 1.4 })
      )
      scene.add(orb)
      flowItems.push({ mesh: orb, curve, t: k * 0.5, speed: ep.speed || 0.36, dir: ep.dir || 1 })
    }
  })

  // 顶部 KPI 胶囊
  if (kpiHost && payload.kpis) {
    payload.kpis.forEach((k) => {
      const card = document.createElement('div')
      card.className = 'kpi-pill'
      card.style.borderColor = k.color || '#0284c7'
      card.innerHTML = `<span class="kpi-name">${k.name}</span><span class="kpi-val" style="color:${k.color || '#0284c7'}">${k.val}</span>`
      kpiHost.appendChild(card)
    })
  }

  // 生成随 3D 旋转实时跟随投影的悬浮设备标签
  const labelEls = []
  if (labelsHost && payload.labels) {
    payload.labels.forEach((lb) => {
      const div = document.createElement('div')
      div.className = 'node-tag'
      const nameSpan = document.createElement('span')
      nameSpan.className = 't-name'
      nameSpan.textContent = lb.name || ''
      if (lb.nameFontSize) nameSpan.style.fontSize = `${lb.nameFontSize}px`
      div.appendChild(nameSpan)
      if (lb.val) {
        const valSpan = document.createElement('span')
        valSpan.className = 't-val'
        valSpan.style.color = lb.valColor || lb.accent || '#0284c7'
        if (lb.valueFontSize) valSpan.style.fontSize = `${lb.valueFontSize}px`
        valSpan.textContent = lb.val
        div.appendChild(valSpan)
      }
      labelsHost.appendChild(div)
      labelEls.push({ el: div, pos: new THREE.Vector3(lb.x, lb.y, lb.z) })
    })
  }

  // 点击 3D 设备弹出参数面板
  const showNodeInfo = (nid) => {
    const info = nodeMap[nid]
    if (!info || !infoCard) return
    infoCard.style.display = 'block'
    const rows = (info.metrics || []).map((m) => `<div class="info-row"><span>${m.k}</span><strong>${m.v}</strong></div>`).join('')
    infoCard.innerHTML = `
      <div class="info-hdr">
        <span style="border-left:3px solid ${info.color};padding-left:8px">${info.name}</span>
        <button id="close-info-btn" title="关闭">×</button>
      </div>
      <div class="info-sub">类型: ${info.typeLabel || info.type} · 状态: ${info.statusLabel}</div>
      ${rows}
    `
    const cb = document.getElementById('close-info-btn')
    if (cb) cb.onclick = () => { infoCard.style.display = 'none' }
  }

  const raycaster = new THREE.Raycaster()
  const pointer = new THREE.Vector2()
  let downPos = { x: 0, y: 0 }
  renderer.domElement.addEventListener('pointerdown', (e) => {
    downPos = { x: e.clientX, y: e.clientY }
  })
  renderer.domElement.addEventListener('pointerup', (e) => {
    if (Math.hypot(e.clientX - downPos.x, e.clientY - downPos.y) > 5) return
    const rect = renderer.domElement.getBoundingClientRect()
    pointer.x = ((e.clientX - rect.left) / rect.width) * 2 - 1
    pointer.y = -((e.clientY - rect.top) / rect.height) * 2 + 1
    raycaster.setFromCamera(pointer, camera)
    const hits = raycaster.intersectObjects(pickable, false)
    if (hits.length > 0 && hits[0].object.userData?.nodeId) {
      showNodeInfo(hits[0].object.userData.nodeId)
    }
  })

  // 视角按钮与主题按钮绑定
  document.querySelectorAll('.preset-btn').forEach((btn) => {
    btn.onclick = () => {
      const p = btn.dataset.preset
      if (p === 'iso') camera.position.set(0, 39, 54)
      else if (p === 'top') camera.position.set(0, 60, 5)
      else if (p === 'front') camera.position.set(0, 17, 54)
      controls.target.set(0, 0.6, 1)
      controls.update()
    }
  })
  document.querySelectorAll('.theme-btn').forEach((btn) => {
    btn.onclick = () => applyTheme(btn.dataset.theme)
  })
  const spinBtn = document.getElementById('toggle-autorotate')
  if (spinBtn) {
    spinBtn.onclick = () => {
      autoRotate = !autoRotate
      spinBtn.classList.toggle('active', autoRotate)
      spinBtn.textContent = autoRotate ? '停止巡航' : '自动巡航'
    }
  }

  window.addEventListener('resize', () => {
    const nw = container.clientWidth
    const nh = container.clientHeight
    if (nw <= 0 || nh <= 0) return
    camera.aspect = nw / nh
    camera.updateProjectionMatrix()
    renderer.setSize(nw, nh)
  })

  const projVec = new THREE.Vector3()
  const clock = new THREE.Clock()
  const animate = () => {
    requestAnimationFrame(animate)
    const dt = Math.min(clock.getDelta(), 0.05)
    if (mixer) mixer.update(dt)

    for (let i = 0; i < flowItems.length; i++) {
      const f = flowItems[i]
      f.t += dt * f.speed * f.dir
      if (f.t > 1) f.t -= 1
      if (f.t < 0) f.t += 1
      const pt = f.curve.getPointAt(Math.max(0, Math.min(1, f.t)))
      f.mesh.position.copy(pt)
    }

    controls.autoRotate = autoRotate
    controls.autoRotateSpeed = 0.9
    controls.update()
    renderer.render(scene, camera)

    const vw = container.clientWidth
    const vh = container.clientHeight
    for (let i = 0; i < labelEls.length; i++) {
      const item = labelEls[i]
      projVec.copy(item.pos).project(camera)
      if (projVec.z > 1) {
        item.el.style.display = 'none'
      } else {
        const sx = (projVec.x * 0.5 + 0.5) * vw
        const sy = (-projVec.y * 0.5 + 0.5) * vh
        item.el.style.display = 'flex'
        item.el.style.transform = `translate(-50%, -50%) translate3d(${sx.toFixed(1)}px, ${sy.toFixed(1)}px, 0)`
      }
    }
  }
  animate()
}

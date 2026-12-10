import test from 'node:test'
import assert from 'node:assert/strict'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import {
  DEFAULT_BUILDING_REGISTRY,
  DEFAULT_VIEWER_CONFIG,
  buildMapModelSpecs,
  isVecLike,
  matchesZoneMesh,
  mergeZoneRetrofitPlans,
  mergeZoneStatuses,
  normalizeAmapCameraParams,
  normalizeBuildingRegistry,
  normalizeViewerConfig,
  normalizeZoneRetrofitPlan,
  offsetLngLatMeters,
  parseHexColorInt,
  resolveMeshLayerKey,
  resolveProjectBinding,
  resolveZoneMeshKind,
  resolveZonePinVisibility
} from '../building/buildingModelConfig.js'
import { amapZoomToDistanceKm, distanceKmToAmapZoom } from '../core/coords.js'

const __dirname = path.dirname(fileURLToPath(import.meta.url))

test('buildingModelConfig: normalizeBuildingRegistry 与 normalizeViewerConfig 对残缺或异常输入安全回退默认值', () => {
  const regEmpty = normalizeBuildingRegistry(null)
  assert.equal(regEmpty.enabled, true)
  assert.equal(regEmpty.defaults.amapRenderMode, 'overlay-canvas')
  assert.equal(regEmpty.defaults.zoneStatusPersistence, 'local')
  assert.equal(regEmpty.bindings.length, 1)
  assert.equal(regEmpty.bindings[0].map.scale, 1.0)

  const regCustom = normalizeBuildingRegistry({
    defaults: { amapRenderMode: 'invalid', minAmapZoom: 99 },
    bindings: [
      { id: 'b1', match: { projectId: '42', fallbackProjectName: '测试' }, modelId: 'gropius_house', map: { scale: -5 } }
    ]
  })
  assert.equal(regCustom.defaults.amapRenderMode, 'overlay-canvas')
  assert.equal(regCustom.defaults.minAmapZoom, 20)
  assert.equal(regCustom.bindings[0].match.projectId, 42)
  assert.equal(regCustom.bindings[0].map.scale, 0.01)

  const viewerBad = normalizeViewerConfig('not-an-object')
  assert.equal(viewerBad.layers.length, DEFAULT_VIEWER_CONFIG.layers.length)
  assert.equal(viewerBad.zones.length, DEFAULT_VIEWER_CONFIG.zones.length)
  assert.equal(viewerBad.displayModes.length, DEFAULT_VIEWER_CONFIG.displayModes.length)
  assert.equal(parseHexColorInt('#ff6b08'), 0xff6b08)
  assert.equal(parseHexColorInt('#abc'), 0xaabbcc)
  assert.equal(parseHexColorInt('not-hex', 0x123456), 0x123456)
})

test('buildingModelConfig: resolveProjectBinding 严格区分 projectId 与 fallbackProjectName 匹配', () => {
  // 1. projectId 为 null 时，通过 fallbackProjectName 精确匹配「测试」且不误命中「测试1」
  const regFallback = normalizeBuildingRegistry(DEFAULT_BUILDING_REGISTRY)
  assert.equal(resolveProjectBinding({ projectId: 10, projectName: '测试' }, regFallback)?.id, 'test-gropius')
  assert.equal(resolveProjectBinding({ projectId: 11, projectName: '测试1' }, regFallback), null)
  assert.equal(resolveProjectBinding({ projectId: 12, projectName: '其他项目' }, regFallback), null)

  // 2. 一旦设置了显式 projectId，仅按 projectId 精确匹配，不回退到名称
  const regById = normalizeBuildingRegistry({
    ...DEFAULT_BUILDING_REGISTRY,
    bindings: [
      {
        ...DEFAULT_BUILDING_REGISTRY.bindings[0],
        match: { projectId: 105, fallbackProjectName: '测试' }
      }
    ]
  })
  assert.equal(resolveProjectBinding({ projectId: 105, projectName: '改名后的办公楼' }, regById)?.id, 'test-gropius')
  assert.equal(resolveProjectBinding({ projectId: 99, projectName: '测试' }, regById), null)

  // 3. 禁用开关生效
  const regDisabled = normalizeBuildingRegistry({ ...DEFAULT_BUILDING_REGISTRY, enabled: false })
  assert.equal(resolveProjectBinding({ projectId: 10, projectName: '测试' }, regDisabled), null)
})

test('buildingModelConfig: offsetLngLatMeters 与 buildMapModelSpecs 动态读取项目坐标', () => {
  const zero = offsetLngLatMeters(111.75, 40.84, 0, 0)
  assert.equal(zero.lng, 111.75)
  assert.equal(zero.lat, 40.84)

  const shifted = offsetLngLatMeters(111.75, 40.84, 100, -50)
  assert.ok(shifted.lng > 111.75 && shifted.lng < 111.752)
  assert.ok(shifted.lat < 40.84 && shifted.lat > 40.839)

  const specs = buildMapModelSpecs(
    [
      { projectId: 1, nodeType: 'GROUP', projectName: '测试', longitude: 111.75, latitude: 40.84 },
      { projectId: 10, nodeType: 'PROJECT', projectName: '测试', longitude: 111.75, latitude: 40.84 },
      { projectId: 11, nodeType: 'PROJECT', projectName: '测试1', longitude: 111.76, latitude: 40.84 }
    ],
    DEFAULT_BUILDING_REGISTRY,
    { gropius_house: DEFAULT_VIEWER_CONFIG },
    { 'test-gropius': { f2_master: 'TO_RETROFIT', f1_living: 'UNDER_RENOVATION', f1_study: 'INSPECTION', f2_deck: 'CLOSED' } }
  )
  assert.equal(specs.length, 1)
  assert.equal(specs[0].projectId, 10)
  assert.equal(specs[0].zoneStatuses.stairwell, 'TO_RETROFIT')
  assert.equal(specs[0].zoneStatuses.f2_master, 'TO_RETROFIT')
  assert.equal(specs[0].zoneStatuses.f1_living, 'TO_RETROFIT')
  assert.equal(specs[0].zoneStatuses.f1_study, 'TO_RETROFIT')
  assert.equal(specs[0].zoneStatuses.f2_deck, 'TO_RETROFIT')
  assert.deepEqual(mergeZoneStatuses(DEFAULT_VIEWER_CONFIG, { bad: 'X', f1_study: 'INVALID' }).f1_study, 'NORMAL')
})

test('buildingModelConfig: resolveZonePinVisibility 精确复现楼梯间合拢/展开/单层标牌与网格层匹配', () => {
  const cfg = normalizeViewerConfig(DEFAULT_VIEWER_CONFIG)
  const stairwell = cfg.zones.find((z) => z.id === 'stairwell')
  const pin1F = stairwell.pins.find((p) => p.suffix === '1F')
  const pin2F = stairwell.pins.find((p) => p.suffix === '2F')
  const pinTop = stairwell.pins.find((p) => p.suffix === 'Top')

  // 展开模式：显示 1F + 2F，隐藏 Top
  assert.equal(
    resolveZonePinVisibility(stairwell, pin1F, {
      showAnnotations: true,
      statusActive: true,
      layerVis: { roof: true, f2: true, f1: true },
      currentExplode: 1.0
    }),
    true
  )
  assert.equal(
    resolveZonePinVisibility(stairwell, pinTop, {
      showAnnotations: true,
      statusActive: true,
      layerVis: { roof: true, f2: true, f1: true },
      currentExplode: 1.0
    }),
    false
  )

  // 合拢且屋顶可见：只显示 Top
  assert.equal(
    resolveZonePinVisibility(stairwell, pinTop, {
      showAnnotations: true,
      statusActive: true,
      layerVis: { roof: true, f2: true, f1: true },
      currentExplode: 0.0
    }),
    true
  )
  assert.equal(
    resolveZonePinVisibility(stairwell, pin1F, {
      showAnnotations: true,
      statusActive: true,
      layerVis: { roof: true, f2: true, f1: true },
      currentExplode: 0.0
    }),
    false
  )

  // 仅看 1F：仅显示 1F
  assert.equal(
    resolveZonePinVisibility(stairwell, pin1F, {
      showAnnotations: true,
      statusActive: true,
      layerVis: { roof: false, f2: false, f1: true },
      currentExplode: 0.0
    }),
    true
  )
  assert.equal(
    resolveZonePinVisibility(stairwell, pin2F, {
      showAnnotations: true,
      statusActive: true,
      layerVis: { roof: false, f2: false, f1: true },
      currentExplode: 0.0
    }),
    false
  )

  // 非激活状态或隐藏标注：全部隐藏
  assert.equal(
    resolveZonePinVisibility(stairwell, pin1F, {
      showAnnotations: true,
      statusActive: false,
      layerVis: { roof: true, f2: true, f1: true },
      currentExplode: 1.0
    }),
    false
  )

  assert.equal(resolveMeshLayerKey('Zone_Vol_stairwell_1F', cfg.layers), 'f1')
  assert.equal(resolveMeshLayerKey('Zone_Wire_stairwell_2F', cfg.layers), 'f2')
})

test('coords: 近景建筑级高德缩放级别与视距换算', () => {
  const zBuilding = distanceKmToAmapZoom(0.08)
  assert.ok(zBuilding >= 19.2 && zBuilding <= 20)
  assert.ok(Math.abs(amapZoomToDistanceKm(zBuilding) - 0.08) < 0.02)
  assert.equal(distanceKmToAmapZoom(0.01), 20)
  assert.equal(amapZoomToDistanceKm(20), 0.07)
})

test('public/building-models 运行时资产与 JSON 配置完整且格式有效', () => {
  const publicRoot = path.resolve(__dirname, '../../../public/building-models')
  const regPath = path.join(publicRoot, 'registry.json')
  const viewerPath = path.join(publicRoot, 'gropius_house/viewer.json')
  const glbPath = path.join(publicRoot, 'gropius_house/model.glb')

  assert.equal(fs.existsSync(regPath), true)
  assert.equal(fs.existsSync(viewerPath), true)
  assert.equal(fs.existsSync(glbPath), true)
  assert.ok(fs.statSync(glbPath).size > 100 * 1024)

  const regJson = JSON.parse(fs.readFileSync(regPath, 'utf8'))
  const viewerJson = JSON.parse(fs.readFileSync(viewerPath, 'utf8'))
  const reg = normalizeBuildingRegistry(regJson)
  const viewer = normalizeViewerConfig(viewerJson)

  assert.equal(reg.bindings[0].id, 'test-gropius')
  assert.ok(reg.bindings[0].map.scale >= 1.0)
  assert.equal(
    resolveProjectBinding(
      { projectId: 2, projectCode: 'PROJ-2026-002', projectName: '东部产业园光储充负荷项目' },
      reg
    )?.id,
    'demo-gropius'
  )
  assert.equal(
    resolveProjectBinding(
      { projectId: 2, projectCode: 'PROJ-2026-002', projectName: '东部产业园光储充负荷项目' },
      reg
    )?.modelId,
    'gropius_house'
  )
  assert.equal(reg.defaults.dracoDecoderPath, '/draco/gltf/')
  assert.equal(reg.bindings[0].dracoDecoderPath, '/draco/gltf/')
  assert.equal(viewer.displayModes.length, 4)
  assert.equal(viewer.zones.length, 5)

  const regCustomDraco = normalizeBuildingRegistry({
    defaults: { dracoDecoderPath: '/custom/draco' },
    bindings: [{ id: 'b2', modelId: 'gropius_house' }]
  })
  assert.equal(regCustomDraco.defaults.dracoDecoderPath, '/custom/draco/')
  assert.equal(regCustomDraco.bindings[0].dracoDecoderPath, '/custom/draco/')
})

test('离线 Draco 解码器资产与模型接入规范文档存在且完整', () => {
  const dracoRoot = path.resolve(__dirname, '../../../public/draco/gltf')
  for (const fname of ['draco_decoder.wasm', 'draco_wasm_wrapper.js', 'draco_decoder.js']) {
    const fpath = path.join(dracoRoot, fname)
    assert.equal(fs.existsSync(fpath), true, `缺少 Draco 解码器文件: ${fname}`)
    assert.ok(fs.statSync(fpath).size > 10 * 1024, `Draco 解码器文件过小: ${fname}`)
  }

  const stdDocPath = path.resolve(__dirname, '../../../../docs/BUILDING_3D_MODEL_STANDARD.md')
  assert.equal(fs.existsSync(stdDocPath), true)
  const docContent = fs.readFileSync(stdDocPath, 'utf8')
  assert.match(docContent, /DRACOLoader/)
  assert.match(docContent, /CTRL_Floor_/)
})

test('buildingModelConfig: isVecLike 与 normalizeAmapCameraParams 兼容 TypedArray 与弧度/角度 fov', () => {
  assert.equal(isVecLike([1, 2, 3], 3), true)
  assert.equal(isVecLike(new Float32Array([10, 20, 30]), 3), true)
  assert.equal(isVecLike(new Float64Array([10, 20]), 2), true)
  assert.equal(isVecLike(new Float32Array([10, NaN, 30]), 3), false)
  assert.equal(isVecLike(null, 3), false)

  // TypedArray + 弧度制 fov
  const radParams = normalizeAmapCameraParams({
    fov: Math.PI / 4,
    near: 0.5,
    far: 5000,
    position: new Float64Array([0, -100, 120]),
    up: new Float32Array([0, 0, 1]),
    lookAt: new Float32Array([0, 0, 0])
  })
  assert.ok(radParams)
  assert.ok(Math.abs(radParams.fov - 45) < 1e-6)
  assert.deepEqual(radParams.position, [0, -100, 120])
  assert.deepEqual(radParams.up, [0, 0, 1])

  // 普通数组 + 角度制 fov
  const degParams = normalizeAmapCameraParams({
    fov: 38,
    near: 0,
    far: 5,
    position: [1, 2, 3],
    up: [0, 0, 1],
    lookAt: [0, 0, 0]
  })
  assert.ok(degParams)
  assert.equal(degParams.fov, 38)
  assert.equal(degParams.near, 0.01)
  assert.ok(degParams.far >= 10)

  assert.equal(normalizeAmapCameraParams(null), null)
  assert.equal(normalizeAmapCameraParams({ fov: 0, near: 1, far: 100, position: [0, 0, 1], up: [0, 0, 1], lookAt: [0, 0, 0] }), null)
})

test('public_service_center 资产、测试1绑定及多命名热区匹配', () => {
  const publicRoot = path.resolve(__dirname, '../../../public/building-models')
  const regPath = path.join(publicRoot, 'registry.json')
  const pscViewerPath = path.join(publicRoot, 'public_service_center/viewer.json')
  const pscGlbPath = path.join(publicRoot, 'public_service_center/model.glb')

  assert.equal(fs.existsSync(pscViewerPath), true)
  assert.equal(fs.existsSync(pscGlbPath), true)
  assert.ok(fs.statSync(pscGlbPath).size > 1024 * 1024)

  const reg = normalizeBuildingRegistry(JSON.parse(fs.readFileSync(regPath, 'utf8')))
  const pscViewer = normalizeViewerConfig(JSON.parse(fs.readFileSync(pscViewerPath, 'utf8')))

  assert.equal(pscViewer.layers.filter((l) => l.controller).length, 4)
  assert.equal(pscViewer.zones.length, 74)
  assert.deepEqual(pscViewer.scene.modelOffset, [-32.4, 0, 5.4])

  const boundTest1 = resolveProjectBinding({ projectId: 11, projectName: '测试1' }, reg)
  assert.equal(boundTest1?.id, 'test1-public-service-center')
  assert.equal(boundTest1?.modelId, 'public_service_center')

  const boundTest = resolveProjectBinding({ projectId: 10, projectName: '测试' }, reg)
  assert.equal(boundTest?.id, 'test-gropius')

  const naming = pscViewer.naming
  assert.equal(resolveZoneMeshKind('Zone_Vol_stairwell_1F', naming), 'vol')
  assert.equal(resolveZoneMeshKind('Zone_Vol_Z01_24hSelfService_24h', naming), 'vol')
  assert.equal(resolveZoneMeshKind('Zone_Wire_Z01', naming), 'wire')
  assert.equal(resolveZoneMeshKind('2F-Z11_ThermalZone', naming), 'vol')
  assert.equal(resolveZoneMeshKind('2F-Z11_ThermalWire', naming), 'wire')
  assert.equal(resolveZoneMeshKind('Wall_Exterior_South', naming), null)

  assert.equal(matchesZoneMesh('Zone_Vol_stairwell_1F', 'stairwell', 'vol', naming), true)
  assert.equal(matchesZoneMesh('Zone_Vol_Z01_24hSelfService_24h', 'Z01', 'vol', naming), true)
  assert.equal(matchesZoneMesh('Zone_Wire_Z01', 'Z01', 'wire', naming), true)
  assert.equal(matchesZoneMesh('2F-Z11_ThermalZone', '2F-Z11', 'vol', naming), true)
  assert.equal(matchesZoneMesh('2F-Z11_ThermalWire', '2F-Z11', 'wire', naming), true)

  // 防止跨区或前缀包含误匹配
  assert.equal(matchesZoneMesh('2F-Z01_ThermalZone', 'Z01', 'vol', naming), false)
  assert.equal(matchesZoneMesh('Zone_Wire_Z10', 'Z1', 'wire', naming), false)
})

test('public_service_center_8f 资产、政务服务中心绑定及 B1-8 层扩展配置', () => {
  const publicRoot = path.resolve(__dirname, '../../../public/building-models')
  const regPath = path.join(publicRoot, 'registry.json')
  const psc8ViewerPath = path.join(publicRoot, 'public_service_center_8f/viewer.json')
  const psc8GlbPath = path.join(publicRoot, 'public_service_center_8f/model.glb')

  assert.equal(fs.existsSync(psc8ViewerPath), true)
  assert.equal(fs.existsSync(psc8GlbPath), true)
  assert.ok(fs.statSync(psc8GlbPath).size > 9 * 1024 * 1024)

  const reg = normalizeBuildingRegistry(JSON.parse(fs.readFileSync(regPath, 'utf8')))
  const psc8Viewer = normalizeViewerConfig(JSON.parse(fs.readFileSync(psc8ViewerPath, 'utf8')))

  const exteriorLayer = psc8Viewer.layers.find((l) => l.key === 'exterior')
  assert.equal(exteriorLayer?.controller, 'Exterior_Shell')
  assert.equal(exteriorLayer?.hideWhenExploded, true)

  const b1Layer = psc8Viewer.layers.find((l) => l.key === 'b1')
  assert.equal(b1Layer?.controller, 'Floor_B1')
  assert.deepEqual(b1Layer?.extraControllers, ['TZ_Floor_B1'])
  assert.equal(b1Layer?.explodeOffsetY, -6)

  const floorLayers = psc8Viewer.layers.filter((l) => /^f[1-8]$/.test(l.key))
  assert.equal(floorLayers.length, 8)
  for (let i = 1; i <= 8; i += 1) {
    const fl = floorLayers.find((l) => l.key === `f${i}`)
    assert.equal(fl?.controller, `Floor_${i}F`)
    assert.deepEqual(fl?.extraControllers, [`TZ_Floor_${i}F`])
  }

  assert.equal(psc8Viewer.naming.preserveGlassOpacity, true)
  assert.equal(psc8Viewer.zones.length, 158)
  assert.equal(psc8Viewer.displayModes.length, 11)
  assert.ok(psc8Viewer.displayModes.some((m) => m.id === 'ONLY_B1'))
  assert.ok(psc8Viewer.floorPins.some((p) => p.key === 'B1'))
  assert.deepEqual(psc8Viewer.scene.modelOffset, [-32.4, 0, 5.4])

  // 绑定匹配：精确名称与带地区前缀均命中 psc-8f-main，原有绑定不受影响
  const boundExact = resolveProjectBinding({ projectId: 12, projectName: '政务服务中心' }, reg)
  assert.equal(boundExact?.id, 'psc-8f-main')
  assert.equal(boundExact?.modelId, 'public_service_center_8f')
  assert.equal(boundExact?.map?.headingDeg, -90)
  assert.ok(boundExact?.hideMeshPrefixesOnMap?.includes('Ext_B1Retaining_'))
  assert.ok(boundExact?.hideMeshPrefixesOnMap?.includes('B1_'))
  assert.ok(boundExact?.hideMeshPrefixesOnMap?.includes('B1-'))

  const boundPrefixed = resolveProjectBinding({ projectId: 13, projectName: 'XX市政务服务中心' }, reg)
  assert.equal(boundPrefixed?.id, 'psc-8f-main')
  assert.equal(boundPrefixed?.modelId, 'public_service_center_8f')

  assert.equal(resolveProjectBinding({ projectId: 10, projectName: '测试' }, reg)?.id, 'test-gropius')
  assert.equal(resolveProjectBinding({ projectId: 11, projectName: '测试1' }, reg)?.id, 'test1-public-service-center')

  const naming = psc8Viewer.naming
  assert.equal(resolveZoneMeshKind('B1-Z01_ThermalZone', naming), 'vol')
  assert.equal(resolveZoneMeshKind('B1-Z17_ThermalWire', naming), 'wire')
  assert.equal(matchesZoneMesh('B1-Z10_ThermalZone', 'B1-Z10', 'vol', naming), true)
  assert.equal(matchesZoneMesh('B1-Z10_ThermalZone', '1F-Z10', 'vol', naming), false)
  assert.equal(resolveZoneMeshKind('1F-Z01_ThermalZone', naming), 'vol')
  assert.equal(resolveZoneMeshKind('8F-Z14_ThermalWire', naming), 'wire')
  assert.equal(matchesZoneMesh('1F-Z01_ThermalZone', '1F-Z01', 'vol', naming), true)
  assert.equal(matchesZoneMesh('8F-Z14_ThermalWire', '8F-Z14', 'wire', naming), true)
  assert.equal(matchesZoneMesh('8F-Z14_ThermalWire', '1F-Z14', 'wire', naming), false)
  assert.equal(matchesZoneMesh('1F-Z01_ThermalZone', '1F-Z0', 'vol', naming), false)

  assert.equal(DEFAULT_VIEWER_CONFIG.defaults.showZonePins, false)
  assert.equal(DEFAULT_VIEWER_CONFIG.defaults.panelCollapsed, true)
  assert.equal(DEFAULT_VIEWER_CONFIG.ui.zoneSectionTitle, '改造情况')
  assert.equal(psc8Viewer.defaults.showZonePins, false)
  assert.equal(psc8Viewer.defaults.panelCollapsed, true)
  assert.equal(psc8Viewer.ui.zoneSectionTitle, '改造情况')
  assert.deepEqual(Object.keys(DEFAULT_VIEWER_CONFIG.statuses), ['TO_RETROFIT', 'NORMAL'])
  assert.deepEqual(Object.keys(psc8Viewer.statuses), ['TO_RETROFIT', 'NORMAL'])
  assert.equal(psc8Viewer.statuses.TO_RETROFIT.cn, '待改造')
  assert.equal(psc8Viewer.statuses.NORMAL.cn, '无需改造')
  assert.ok(psc8Viewer.statuses.TO_RETROFIT.volOpacity >= 0.35)
  assert.ok(psc8Viewer.statuses.TO_RETROFIT.pulse)

  for (const mid of ['gropius_house', 'public_service_center', 'public_service_center_8f']) {
    const v = normalizeViewerConfig(JSON.parse(fs.readFileSync(path.join(publicRoot, `${mid}/viewer.json`), 'utf8')))
    assert.deepEqual(Object.keys(v.statuses), ['TO_RETROFIT', 'NORMAL'])
    assert.ok(v.statuses.TO_RETROFIT.volOpacity >= 0.35)
    assert.ok(v.statuses.TO_RETROFIT.pulse)
  }

  const mergedPlans = mergeZoneRetrofitPlans(psc8Viewer, {
    '1F-Z02': { title: ' 自定义门斗节能门改造 ', category: ' 围护结构 ', content: '加装风幕机' }
  })
  assert.ok(mergedPlans['1F-Z01'].title.includes('24小时自助服务区'))
  assert.ok(mergedPlans['5F-Z02'].title.includes('指挥调度中心'))
  assert.equal(mergedPlans['1F-Z02'].title, '自定义门斗节能门改造')
  assert.equal(mergedPlans['1F-Z02'].category, '围护结构')
  assert.deepEqual(normalizeZoneRetrofitPlan(null), {
    title: '',
    category: '',
    content: '',
    updatedAt: ''
  })
})

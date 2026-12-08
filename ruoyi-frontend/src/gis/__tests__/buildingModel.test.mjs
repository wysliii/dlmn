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
  mergeZoneStatuses,
  normalizeAmapCameraParams,
  normalizeBuildingRegistry,
  normalizeViewerConfig,
  offsetLngLatMeters,
  parseHexColorInt,
  resolveMeshLayerKey,
  resolveProjectBinding,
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
    { 'test-gropius': { f2_master: 'CLOSED' } }
  )
  assert.equal(specs.length, 1)
  assert.equal(specs[0].projectId, 10)
  assert.equal(specs[0].zoneStatuses.stairwell, 'UNDER_RENOVATION')
  assert.equal(specs[0].zoneStatuses.f2_master, 'CLOSED')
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

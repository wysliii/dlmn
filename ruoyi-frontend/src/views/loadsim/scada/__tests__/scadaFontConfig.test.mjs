import test from 'node:test'
import assert from 'node:assert/strict'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import {
  DEFAULT_NODE_FONT_CONFIG,
  DEFAULT_NODE_FONT_CONFIG_2D,
  DEFAULT_NODE_FONT_CONFIG_3D,
  WIDGET_FONT_BASELINES,
  PRESET_TEMPLATES,
  SYMBOL_VIEWBOX_MAP,
  getNodeFontBaselines,
  getSymbolViewBoxSize,
  getSymbolSvgScale,
  hasPrimarySymbolCodeBadge,
  resolvePrimarySymbolCodeVisible,
  resolveNodeFontSizes
} from '../scadaSymbols.js'

test('默认字号配置：2D 默认 16，3D 默认保持原先 13', () => {
  assert.deepEqual(DEFAULT_NODE_FONT_CONFIG_2D, {
    nameFontSize: 16,
    valueFontSize: 16
  })
  assert.deepEqual(DEFAULT_NODE_FONT_CONFIG_3D, {
    nameFontSize: 13,
    valueFontSize: 13
  })
  assert.deepEqual(DEFAULT_NODE_FONT_CONFIG, {
    nameFontSize: 16,
    valueFontSize: 16,
    nameFontSize3d: 13,
    valueFontSize3d: 13
  })
  assert.deepEqual(getNodeFontBaselines('pv_array', '2d'), { name: 16, value: 16 })
  assert.deepEqual(getNodeFontBaselines('pv_array', '3d'), { name: 13, value: 13 })
})

test('2D 与 3D 全局字号及单图元字号解析完全独立互不干扰', () => {
  const node = { id: 'n1', type: 'pv_array', props: {} }

  // 缺省全局配置时：2D=16/16，3D=13/13
  assert.deepEqual(resolveNodeFontSizes(node, {}, '2d'), { nameSize: 16, valueSize: 16 })
  assert.deepEqual(resolveNodeFontSizes(node, {}, '3d'), { nameSize: 13, valueSize: 13 })

  // 修改 2D 全局字号不影响 3D，修改 3D 全局字号不影响 2D
  const globalCfg = {
    nameFontSize: 20,
    valueFontSize: 18,
    nameFontSize3d: 11,
    valueFontSize3d: 14
  }
  assert.deepEqual(resolveNodeFontSizes(node, globalCfg, '2d'), { nameSize: 20, valueSize: 18 })
  assert.deepEqual(resolveNodeFontSizes(node, globalCfg, '3d'), { nameSize: 11, valueSize: 14 })

  // 单图元覆盖：2D 覆盖不影响 3D，3D 覆盖不影响 2D
  const customNode = {
    id: 'n2',
    type: 'busbar',
    props: {
      nameFontSize: 24,
      valueFontSize: 22,
      nameFontSize3d: 15
    }
  }
  assert.deepEqual(resolveNodeFontSizes(customNode, globalCfg, '2d'), { nameSize: 24, valueSize: 22 })
  assert.deepEqual(resolveNodeFontSizes(customNode, globalCfg, '3d'), { nameSize: 15, valueSize: 14 })
})

test('特殊微件基线与 text_label 在 2D/3D 模式下各自按基准偏移', () => {
  const sensor = { id: 's1', type: 'sensor_node', props: {} }
  const sensorBase = WIDGET_FONT_BASELINES.sensor_node
  assert.deepEqual(resolveNodeFontSizes(sensor, DEFAULT_NODE_FONT_CONFIG, '2d'), {
    nameSize: sensorBase.name,
    valueSize: sensorBase.value
  })
  assert.deepEqual(resolveNodeFontSizes(sensor, DEFAULT_NODE_FONT_CONFIG, '3d'), {
    nameSize: sensorBase.name,
    valueSize: sensorBase.value
  })

  // 全局 2D 增加 2px，3D 保持 13 不变
  const cfg = {
    nameFontSize: 18,
    valueFontSize: 18,
    nameFontSize3d: 13,
    valueFontSize3d: 13
  }
  assert.deepEqual(resolveNodeFontSizes(sensor, cfg, '2d'), {
    nameSize: sensorBase.name + 2,
    valueSize: sensorBase.value + 2
  })
  assert.deepEqual(resolveNodeFontSizes(sensor, cfg, '3d'), {
    nameSize: sensorBase.name,
    valueSize: sensorBase.value
  })

  // zone_platform 与 text_label 各自维度独立
  const zone = { id: 'z1', type: 'zone_platform', props: { nameFontSize: 19 } }
  assert.equal(resolveNodeFontSizes(zone, cfg, '2d').nameSize, 19)
  assert.equal(resolveNodeFontSizes(zone, cfg, '3d').nameSize, WIDGET_FONT_BASELINES.zone_platform.name)

  const txt = { id: 't1', type: 'text_label', props: { fontSize: 24, fontSize3d: 14 } }
  assert.deepEqual(resolveNodeFontSizes(txt, cfg, '2d'), { nameSize: 24, valueSize: 24 })
  assert.deepEqual(resolveNodeFontSizes(txt, cfg, '3d'), { nameSize: 14, valueSize: 14 })
})

test('6 个预置组态模板均为 2D 16 号、3D 13 号，且无残留小于 16 的单图元覆盖', () => {
  assert.equal(PRESET_TEMPLATES.length, 6)
  for (const tpl of PRESET_TEMPLATES) {
    assert.equal(tpl.canvas?.nameFontSize, 16, `${tpl.id} nameFontSize`)
    assert.equal(tpl.canvas?.valueFontSize, 16, `${tpl.id} valueFontSize`)
    assert.equal(tpl.canvas?.nameFontSize3d, 13, `${tpl.id} nameFontSize3d`)
    assert.equal(tpl.canvas?.valueFontSize3d, 13, `${tpl.id} valueFontSize3d`)
    assert.equal(tpl.canvas?.fontDefaultVersion, 3, `${tpl.id} fontDefaultVersion`)

    for (const n of tpl.nodes || []) {
      const p = n.props || {}
      if (p.nameFontSize != null) {
        assert.ok(Number(p.nameFontSize) >= 16, `${tpl.id}/${n.id} nameFontSize=${p.nameFontSize}`)
      }
      if (p.valueFontSize != null) {
        assert.ok(Number(p.valueFontSize) >= 16, `${tpl.id}/${n.id} valueFontSize=${p.valueFontSize}`)
      }
    }
  }
})

test('getSymbolViewBoxSize 与 getSymbolSvgScale 精确计算缩放并实现视觉等大补偿', () => {
  // 未缩放 <g> 图元应恒返回 null / 1
  for (const unscaled of ['busbar', 'busbar_v', 'zone_platform', 'custom_svg', 'sym_line', 'gauge_meter']) {
    assert.equal(getSymbolViewBoxSize(unscaled), null, `${unscaled} 不应有外层缩放 viewBox`)
    assert.equal(getSymbolSvgScale(unscaled, 80, 40), 1)
  }

  // 一次电气符号使用 136x104
  assert.deepEqual(getSymbolViewBoxSize('sym_qf'), [136, 104])
  assert.equal(getSymbolSvgScale('sym_qf', 136, 104), 1)

  // 缩放设备视觉像素还原验证（目标 16px）
  const cases = [
    { type: 'pv_array', w: 117, h: 112 },
    { type: 'stacked_battery', w: 89, h: 111 },
    { type: 'string_inverter', w: 49, h: 64 },
    { type: 'ev_charger', w: 170, h: 142 },
    { type: 'ev_charger', w: 300, h: 250 },
    { type: 'fire_pump', w: 78, h: 112 },
    { type: 'sym_qf', w: 136, h: 104 }
  ]
  const targetFs = 16
  for (const c of cases) {
    const vb = getSymbolViewBoxSize(c.type)
    assert.ok(vb, `${c.type} 应有 viewBox`)
    const expectedScale = Math.min(c.w / vb[0], c.h / vb[1])
    const actualScale = getSymbolSvgScale(c.type, c.w, c.h)
    assert.ok(Math.abs(actualScale - expectedScale) < 1e-9, `${c.type} scale 应为 ${expectedScale}`)
    const renderFs = Number((targetFs / actualScale).toFixed(2))
    const visualPx = renderFs * actualScale
    assert.ok(Math.abs(visualPx - targetFs) <= 0.05, `${c.type} (${c.w}x${c.h}) 视觉字号应为 16px，实际 ${visualPx}`)
  }
})

test('ScadaSymbolNode.vue 中全部内嵌 <svg viewBox> 与 SYMBOL_VIEWBOX_MAP 严格一致', () => {
  const here = path.dirname(fileURLToPath(import.meta.url))
  const vueSrc = fs.readFileSync(path.resolve(here, '../ScadaSymbolNode.vue'), 'utf8')
  const svgBlockRe = /<svg\s+v-else-if="node\.type === '([^']+)'"[\s\S]*?viewBox="0 0 (\d+) (\d+)"/g
  const foundTypes = new Set()
  let m
  while ((m = svgBlockRe.exec(vueSrc)) !== null) {
    const [, type, vbW, vbH] = m
    foundTypes.add(type)
    assert.deepEqual(
      SYMBOL_VIEWBOX_MAP[type],
      [Number(vbW), Number(vbH)],
      `SYMBOL_VIEWBOX_MAP['${type}'] 应匹配 ScadaSymbolNode.vue 的 viewBox="0 0 ${vbW} ${vbH}"`
    )
  }
  assert.equal(foundTypes.size, Object.keys(SYMBOL_VIEWBOX_MAP).length, 'SYMBOL_VIEWBOX_MAP 不应包含多余或遗漏的图元类型')
})

test('hasPrimarySymbolCodeBadge 与 resolvePrimarySymbolCodeVisible 默认隐藏且支持全局/单图元独立控制', () => {
  const badgeTypes = [
    'sym_qf',
    'sym_qs',
    'sym_ql',
    'sym_fuse_ql',
    'sym_fuse_qs',
    'sym_dropout_fuse',
    'sym_fuse',
    'sym_arrester',
    'sym_hv_arrester',
    'sym_reactor',
    'sym_split_reactor',
    'sym_ac_generator',
    'sym_two_winding_tx'
  ]
  for (const t of badgeTypes) {
    assert.equal(hasPrimarySymbolCodeBadge(t), true, `${t} 应支持种类符号框控制`)
    assert.equal(resolvePrimarySymbolCodeVisible({ type: t, props: {} }), false, `${t} 默认应隐藏种类符号框`)
    assert.equal(resolvePrimarySymbolCodeVisible({ type: t, props: {} }, false), false)
    assert.equal(resolvePrimarySymbolCodeVisible({ type: t, props: {} }, true), true)
    assert.equal(resolvePrimarySymbolCodeVisible({ type: t, props: { showSymbolCode: true } }, false), true)
    assert.equal(resolvePrimarySymbolCodeVisible({ type: t, props: { showSymbolCode: false } }, true), false)
  }

  for (const nonBadge of ['sym_line', 'sym_other_load', 'sym_kitchen_load', 'pv_array', 'busbar']) {
    assert.equal(hasPrimarySymbolCodeBadge(nonBadge), false, `${nonBadge} 不应包含种类符号框`)
    assert.equal(resolvePrimarySymbolCodeVisible({ type: nonBadge, props: { showSymbolCode: true } }, true), false)
  }
})

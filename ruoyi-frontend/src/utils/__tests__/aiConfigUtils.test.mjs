import test from 'node:test'
import assert from 'node:assert/strict'
import {
  parseSseBuffer,
  validateJsonObjectString,
  filterModelsByCapability,
  formatParamSourceLabel,
  formatMs,
  formatTokens,
  getSceneHealthTag
} from '../aiConfigUtils.js'

test('parseSseBuffer 支持跨分片截断的版本化 SSE 事件解析', () => {
  const part1 = 'event: meta\ndata: {"version":"1","type":"meta","seq":1,"payload":{"modelId":"gpt-4o"}}\n\nevent: thinking\ndata: {"version":"1","type":"think'
  const r1 = parseSseBuffer(part1)
  assert.equal(r1.events.length, 1)
  assert.equal(r1.events[0].event, 'meta')
  assert.equal(r1.events[0].data.payload.modelId, 'gpt-4o')
  assert.ok(r1.remaining.includes('event: thinking'))

  const part2 = r1.remaining + 'ing","seq":2,"payload":{"delta":"先分析"}}\n\nevent: content\ndata: {"version":"1","type":"content","seq":3,"payload":{"delta":"结论"}}\n\n'
  const r2 = parseSseBuffer(part2)
  assert.equal(r2.events.length, 2)
  assert.equal(r2.events[0].data.type, 'thinking')
  assert.equal(r2.events[0].data.payload.delta, '先分析')
  assert.equal(r2.events[1].data.type, 'content')
  assert.equal(r2.events[1].data.payload.delta, '结论')
  assert.equal(r2.remaining, '')
})

test('validateJsonObjectString 严格区分合法对象、数组与非法 JSON', () => {
  assert.equal(validateJsonObjectString('').valid, true)
  assert.equal(validateJsonObjectString('{"seed": 42}').valid, true)
  assert.equal(validateJsonObjectString('[1,2,3]').valid, false)
  assert.equal(validateJsonObjectString('{bad').valid, false)
})

test('filterModelsByCapability 仅保留已启用且具备目标能力的模型', () => {
  const models = [
    { modelId: 'gpt-4o', enabled: true, capabilities: ['TEXT', 'VISION'] },
    { modelId: 'deepseek-r1', enabled: true, capabilities: ['TEXT', 'REASONING'] },
    { modelId: 'disabled-vl', enabled: false, capabilities: ['TEXT', 'VISION'] }
  ]
  const vis = filterModelsByCapability(models, 'VISION')
  assert.deepEqual(vis.map((m) => m.modelId), ['gpt-4o'])
})

test('格式化工具与健康状态标签输出正确', () => {
  assert.equal(formatParamSourceLabel('SCENE'), '场景覆盖')
  assert.equal(formatParamSourceLabel('MODEL'), '模型默认')
  assert.equal(formatMs(420), '420 ms')
  assert.equal(formatMs(2345), '2.35 s')
  assert.equal(formatTokens(12500), '12.5k')
  assert.equal(getSceneHealthTag('MODEL_MISSING').type, 'danger')
})

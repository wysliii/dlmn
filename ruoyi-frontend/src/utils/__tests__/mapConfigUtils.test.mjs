import test from 'node:test'
import assert from 'node:assert/strict'
import {
  normalizeRuntimeMapConfig,
  resolveEffectiveMapMode,
  maskAmapKey
} from '../mapConfigUtils.js'

test('normalizeRuntimeMapConfig 未配置或停用时不返回高德密钥并标记 configured=false', () => {
  assert.deepEqual(normalizeRuntimeMapConfig(null), {
    provider: 'AMAP',
    configured: false,
    enabled: false,
    amapKey: '',
    amapSecurityCode: ''
  })

  assert.deepEqual(
    normalizeRuntimeMapConfig({
      configured: false,
      enabled: false,
      amapKey: 'should-not-leak',
      amapSecurityCode: 'sec-should-not-leak'
    }),
    {
      provider: 'AMAP',
      configured: false,
      enabled: false,
      amapKey: '',
      amapSecurityCode: ''
    }
  )

  assert.deepEqual(
    normalizeRuntimeMapConfig({
      configured: true,
      amapKey: '   ',
      amapSecurityCode: 'abc'
    }),
    {
      provider: 'AMAP',
      configured: false,
      enabled: false,
      amapKey: '',
      amapSecurityCode: ''
    }
  )
})

test('normalizeRuntimeMapConfig 已启用且有有效 Key 时保留裁剪后的配置', () => {
  assert.deepEqual(
    normalizeRuntimeMapConfig({
      configured: true,
      enabled: true,
      amapKey: '  1234567890abcdef  ',
      amapSecurityCode: '  sec123  '
    }),
    {
      provider: 'AMAP',
      configured: true,
      enabled: true,
      amapKey: '1234567890abcdef',
      amapSecurityCode: 'sec123'
    }
  )
})

test('resolveEffectiveMapMode 未配置高德时强制回退内置离线交互图', () => {
  assert.equal(resolveEffectiveMapMode('amap', false), 'builtin')
  assert.equal(resolveEffectiveMapMode('builtin', false), 'builtin')
  assert.equal(resolveEffectiveMapMode('amap', true), 'amap')
  assert.equal(resolveEffectiveMapMode('builtin', true), 'builtin')
})

test('maskAmapKey 对空串、短串与标准 Key 进行掩码脱敏', () => {
  assert.equal(maskAmapKey(''), '')
  assert.equal(maskAmapKey('   '), '')
  assert.equal(maskAmapKey('12345678'), '****')
  assert.equal(maskAmapKey('1234567890abcdef'), '1234****cdef')
})

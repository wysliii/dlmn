import test from 'node:test'
import assert from 'node:assert/strict'
import {
  BREAKPOINT_MOBILE,
  BREAKPOINT_PHONE,
  BREAKPOINT_SMALL_PHONE,
  resolveViewportFlags
} from '../../composables/useViewport.js'

test('resolveViewportFlags 正确判定桌面端、平板端、手机端与小屏手机断点', () => {
  assert.equal(BREAKPOINT_MOBILE, 992)
  assert.equal(BREAKPOINT_PHONE, 768)
  assert.equal(BREAKPOINT_SMALL_PHONE, 480)

  assert.deepEqual(resolveViewportFlags(1440), {
    width: 1440,
    isMobile: false,
    isPhone: false,
    isSmallPhone: false
  })

  assert.deepEqual(resolveViewportFlags(992), {
    width: 992,
    isMobile: true,
    isPhone: false,
    isSmallPhone: false
  })

  assert.deepEqual(resolveViewportFlags(768), {
    width: 768,
    isMobile: true,
    isPhone: true,
    isSmallPhone: false
  })

  assert.deepEqual(resolveViewportFlags(390), {
    width: 390,
    isMobile: true,
    isPhone: true,
    isSmallPhone: true
  })
})

test('resolveViewportFlags 对非法或缺失宽度安全兜底为桌面默认宽度', () => {
  assert.deepEqual(resolveViewportFlags(NaN), {
    width: 1440,
    isMobile: false,
    isPhone: false,
    isSmallPhone: false
  })
  assert.deepEqual(resolveViewportFlags(0), {
    width: 1440,
    isMobile: false,
    isPhone: false,
    isSmallPhone: false
  })
})

import { computed, ref } from 'vue'

export const BREAKPOINT_MOBILE = 992
export const BREAKPOINT_PHONE = 768
export const BREAKPOINT_SMALL_PHONE = 480

/**
 * Pure helper for viewport breakpoint calculation so unit tests can run without a DOM.
 * @param {number} width
 */
export function resolveViewportFlags(width) {
  const safeWidth = Number.isFinite(width) && width > 0 ? width : 1440
  return {
    width: safeWidth,
    isMobile: safeWidth <= BREAKPOINT_MOBILE,
    isPhone: safeWidth <= BREAKPOINT_PHONE,
    isSmallPhone: safeWidth <= BREAKPOINT_SMALL_PHONE
  }
}

const getWindowWidth = () => (typeof window !== 'undefined' ? window.innerWidth : 1440)
const viewportWidth = ref(getWindowWidth())

let listenerBound = false

function ensureResizeListener() {
  if (listenerBound || typeof window === 'undefined') return
  listenerBound = true
  const update = () => {
    viewportWidth.value = window.innerWidth
  }
  window.addEventListener('resize', update, { passive: true })
  window.addEventListener('orientationchange', update, { passive: true })
}

/**
 * Shared singleton reactive viewport breakpoints for H5/tablet/desktop adaptation.
 */
export function useViewport() {
  ensureResizeListener()
  const isMobile = computed(() => viewportWidth.value <= BREAKPOINT_MOBILE)
  const isPhone = computed(() => viewportWidth.value <= BREAKPOINT_PHONE)
  const isSmallPhone = computed(() => viewportWidth.value <= BREAKPOINT_SMALL_PHONE)
  return {
    viewportWidth,
    isMobile,
    isPhone,
    isSmallPhone
  }
}

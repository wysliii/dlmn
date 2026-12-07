import * as echarts from 'echarts/core'
import {
  BarChart,
  LineChart,
  ScatterChart,
  EffectScatterChart,
  HeatmapChart
} from 'echarts/charts'
import {
  TitleComponent,
  TooltipComponent,
  LegendComponent,
  GridComponent,
  DataZoomComponent,
  VisualMapComponent,
  CalendarComponent,
  MarkLineComponent,
  MarkAreaComponent,
  AxisPointerComponent,
  GraphicComponent
} from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'

echarts.use([
  BarChart,
  LineChart,
  ScatterChart,
  EffectScatterChart,
  HeatmapChart,
  TitleComponent,
  TooltipComponent,
  LegendComponent,
  GridComponent,
  DataZoomComponent,
  VisualMapComponent,
  CalendarComponent,
  MarkLineComponent,
  MarkAreaComponent,
  AxisPointerComponent,
  GraphicComponent,
  CanvasRenderer
])

export const ENERGY_CHART_PALETTE = {
  primary: '#1d4ed8', // 负荷 / 主电（皇家钴蓝）
  pv: '#0d9488', // 光伏 / 绿电（精密青绿）
  storage: '#d97706', // 储能 / 峰谷（琥珀金）
  grid: '#64748b', // 电网 / 基准（冷板岩灰）
  danger: '#e11d48', // 峰值 / 越限（绯红）
  cyan: '#0284c7', // 耦合 / 余量（冷青蓝）
  indigo: '#1e3a8a', // 深钴辅线
  muted: '#94a3b8' // 弱化标注
}

const CHART_FONT_FAMILY =
  '"PingFang SC", "HarmonyOS Sans SC", "Hiragino Sans GB", "Microsoft YaHei", system-ui, -apple-system, sans-serif'

export const ENERGY_CHART_THEME = {
  color: [
    ENERGY_CHART_PALETTE.primary,
    ENERGY_CHART_PALETTE.pv,
    ENERGY_CHART_PALETTE.storage,
    ENERGY_CHART_PALETTE.grid,
    ENERGY_CHART_PALETTE.cyan,
    ENERGY_CHART_PALETTE.danger
  ],
  backgroundColor: 'transparent',
  textStyle: {
    fontFamily: CHART_FONT_FAMILY,
    color: '#334155'
  },
  title: {
    textStyle: {
      fontFamily: CHART_FONT_FAMILY,
      color: '#0f172a',
      fontWeight: 600,
      fontSize: 14
    },
    subtextStyle: {
      fontFamily: CHART_FONT_FAMILY,
      color: '#64748b',
      fontSize: 12
    }
  },
  tooltip: {
    backgroundColor: 'rgba(10, 22, 46, 0.88)',
    borderColor: 'rgba(255, 255, 255, 0.22)',
    borderWidth: 1,
    padding: [10, 14],
    textStyle: {
      color: '#f8fafc',
      fontSize: 12,
      fontFamily: CHART_FONT_FAMILY
    },
    axisPointer: {
      lineStyle: {
        color: 'rgba(148, 163, 184, 0.65)',
        width: 1,
        type: 'dashed'
      },
      crossStyle: {
        color: 'rgba(148, 163, 184, 0.65)',
        width: 1
      },
      shadowStyle: {
        color: 'rgba(37, 99, 235, 0.06)'
      }
    },
    extraCssText:
      'border-radius: 12px; box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.18), 0 14px 34px rgba(8, 15, 34, 0.28); backdrop-filter: blur(14px); -webkit-backdrop-filter: blur(14px); font-variant-numeric: tabular-nums;'
  },
  legend: {
    textStyle: {
      color: '#475569',
      fontSize: 12,
      fontFamily: CHART_FONT_FAMILY
    },
    pageTextStyle: {
      color: '#64748b'
    },
    itemWidth: 12,
    itemHeight: 8,
    itemGap: 14
  },
  categoryAxis: {
    axisLine: {
      show: true,
      lineStyle: { color: 'rgba(100, 116, 139, 0.22)' }
    },
    axisTick: { show: false },
    axisLabel: {
      color: '#475569',
      fontSize: 11.5,
      fontFamily: CHART_FONT_FAMILY
    },
    splitLine: {
      show: false
    }
  },
  valueAxis: {
    nameTextStyle: {
      color: '#475569',
      fontSize: 11.5,
      fontFamily: CHART_FONT_FAMILY
    },
    axisLine: { show: false },
    axisTick: { show: false },
    axisLabel: {
      color: '#475569',
      fontSize: 11.5,
      fontFamily: CHART_FONT_FAMILY
    },
    splitLine: {
      show: true,
      lineStyle: {
        color: 'rgba(100, 116, 139, 0.16)',
        type: 'dashed'
      }
    }
  },
  bar: {
    barMaxWidth: 28,
    itemStyle: {
      borderRadius: [4, 4, 0, 0]
    }
  },
  line: {
    symbolSize: 6
  },
  dataZoom: [
    {
      fillerColor: 'rgba(29, 78, 216, 0.12)',
      borderColor: '#e2e8f0',
      handleStyle: {
        color: '#1e40af',
        borderColor: '#1e40af'
      },
      dataBackground: {
        lineStyle: { color: '#94a3b8' },
        areaStyle: { color: '#e2e8f0' }
      },
      textStyle: {
        color: '#64748b',
        fontSize: 11
      }
    }
  ]
}

echarts.registerTheme('energy-flagship', ENERGY_CHART_THEME)

const themedEcharts = {
  ...echarts,
  init(dom, theme, opts) {
    return echarts.init(dom, theme || 'energy-flagship', opts)
  }
}

export * from 'echarts/core'
export default themedEcharts

/**
 * 判断图表容器当前是否可见并具备有效尺寸，避免在隐藏 tab / v-show=false 时初始化坍缩为 100px 宽度。
 */
export function canInitChart(el) {
  return Boolean(el && el.clientWidth > 0 && el.clientHeight > 0)
}

/**
 * 统一的图表尺寸自适应控制器：
 * - 自动绑定 ResizeObserver 与 window resize 降级监听
 * - 通过 requestAnimationFrame 合并高频回调，避免侧边栏折叠/拖拽产生布局抖动
 * - 在组件卸载时彻底释放监听，防止内存泄漏
 */
export function createChartResizeController(onResize) {
  const observed = new Set()
  let resizeObserver = null
  let rafId = 0
  let disposed = false
  let boundWindow = false

  const scheduleResize = () => {
    if (disposed || typeof onResize !== 'function') return
    if (typeof requestAnimationFrame !== 'function') {
      onResize()
      return
    }
    if (rafId) return
    rafId = requestAnimationFrame(() => {
      rafId = 0
      if (!disposed) {
        onResize()
      }
    })
  }

  const handleWindowResize = () => {
    scheduleResize()
  }

  const ensureListeners = () => {
    if (disposed) return
    if (!boundWindow && typeof window !== 'undefined') {
      window.addEventListener('resize', handleWindowResize)
      boundWindow = true
    }
    if (!resizeObserver && typeof ResizeObserver !== 'undefined') {
      resizeObserver = new ResizeObserver((entries) => {
        if (disposed) return
        const hasVisible = entries.some((entry) => {
          const rect = entry.contentRect
          return rect && rect.width > 0 && rect.height > 0
        })
        if (hasVisible) {
          scheduleResize()
        }
      })
    }
  }

  const observe = (el) => {
    if (disposed || !el || observed.has(el)) return
    ensureListeners()
    observed.add(el)
    if (resizeObserver) {
      resizeObserver.observe(el)
    }
  }

  const dispose = () => {
    if (disposed) return
    disposed = true
    if (rafId && typeof cancelAnimationFrame === 'function') {
      cancelAnimationFrame(rafId)
      rafId = 0
    }
    if (boundWindow && typeof window !== 'undefined') {
      window.removeEventListener('resize', handleWindowResize)
      boundWindow = false
    }
    if (resizeObserver) {
      resizeObserver.disconnect()
      resizeObserver = null
    }
    observed.clear()
  }

  return {
    observe,
    scheduleResize,
    dispose
  }
}

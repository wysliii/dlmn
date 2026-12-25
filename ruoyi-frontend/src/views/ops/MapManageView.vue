<template>
  <div class="map-manage-page">
    <el-card class="box-card" shadow="never">
      <div class="es-page-banner">
        <div class="es-banner-left">
          <div class="es-banner-icon">
            <el-icon :size="20"><MapLocation /></el-icon>
          </div>
          <div>
            <h3 class="es-banner-title">
              地图与 GIS 大屏统一管理中心
              <el-tag size="small" type="info" effect="plain">GIS · 天地图 · 高德选址</el-tag>
            </h3>
            <p class="es-banner-desc">
              集中配置全域 GIS 首页默认视角、大屏标题、面板卡片显隐、天地图底图代理缓存与高德选址密钥；所有配置全局持久化并实时生效。
            </p>
          </div>
        </div>
        <div class="es-banner-actions">
          <el-tag :type="tiandituStatusTagType" size="small" effect="light">
            {{ tiandituStatusTagLabel }}
          </el-tag>
          <el-tag :type="statusTagType" size="small" effect="light">
            {{ statusTagLabel }}
          </el-tag>
        </div>
      </div>
    </el-card>

    <el-tabs v-model="activeTab" class="map-manage-tabs" type="border-card" @tab-change="handleTabChange">
      <!-- Tab 1: 全域 GIS 大屏配置 -->
      <el-tab-pane label="全域 GIS 大屏配置" name="gisHome">
        <el-card v-loading="gisHomeLoading" class="box-card" shadow="never" style="border: none">
          <template #header>
            <div class="card-header">
              <span>全域 GIS 首页与汇报大屏可视化配置</span>
              <div style="display: flex; gap: 8px; align-items: center">
                <el-tag size="small" :type="gisHomeMeta.customized ? 'success' : 'info'" effect="light">
                  {{ gisHomeMeta.customized ? '已自定义配置' : '当前使用默认配置' }}
                </el-tag>
                <el-button
                  v-if="authStore.canNavigate('/home', 'loadsim:home:view')"
                  size="small"
                  type="primary"
                  plain
                  @click="router.push('/home')"
                >
                  前往首页查看效果 →
                </el-button>
              </div>
            </div>
          </template>

          <el-alert
            v-if="!canEdit"
            title="当前账号仅具备查看权限 (ops:map:view)，如需修改配置请联系管理员授予 ops:map:edit 权限。"
            type="info"
            :closable="false"
            show-icon
            style="margin-bottom: 14px"
          />

          <GisScreenConfigForm v-model="gisHomeForm" :disabled="!canEdit" />

          <el-form label-width="140px" size="small" :disabled="!canEdit" style="margin-top: 12px">
            <el-form-item label="配置备注">
              <el-input
                v-model="gisHomeRemark"
                type="textarea"
                :rows="2"
                maxlength="500"
                show-word-limit
                placeholder="选填，记录本次大屏配置用途或汇报场景"
              />
            </el-form-item>
          </el-form>

          <div v-if="gisHomeMeta.customized || gisHomeMeta.updateBy" class="meta-summary">
            <div class="meta-item">
              <span class="meta-label">最近更新人：</span>
              <span>{{ gisHomeMeta.updateBy || '-' }}</span>
            </div>
            <div class="meta-item">
              <span class="meta-label">最近更新时间：</span>
              <span>{{ gisHomeMeta.updateTime || '-' }}</span>
            </div>
          </div>

          <div v-if="canEdit" class="form-actions">
            <el-button type="primary" :loading="gisHomeSaving" @click="handleSaveGisHome">
              保存大屏配置
            </el-button>
            <el-button :disabled="gisHomeSaving || gisHomeResetting" @click="resetGisHomeDraftToServer">
              撤销未保存修改
            </el-button>
            <el-button
              type="danger"
              plain
              :loading="gisHomeResetting"
              :disabled="!gisHomeMeta.customized || gisHomeSaving"
              @click="handleResetGisHome"
            >
              恢复出厂默认
            </el-button>
          </div>
        </el-card>
      </el-tab-pane>

      <!-- Tab 2: 高德地图选点配置 -->
      <el-tab-pane label="高德地图选点配置" name="amap">
    <el-row :gutter="16">
      <!-- 左侧：高德地图 Key 配置表单 -->
      <el-col :xs="24" :lg="12">
        <el-card v-loading="loading" class="box-card" shadow="never">
          <template #header>
            <div class="card-header">
              <span>高德地图密钥配置</span>
              <el-tag size="small" type="info" effect="plain">AMap JS API 2.0</el-tag>
            </div>
          </template>

          <el-alert
            v-if="!canEdit"
            title="当前账号仅具备查看权限 (ops:map:view)，如需修改或清空配置请联系管理员授予 ops:map:edit 权限。"
            type="info"
            :closable="false"
            show-icon
            style="margin-bottom: 16px"
          />

          <el-form :model="form" label-width="148px" :disabled="!canEdit">
            <el-form-item label="启用高德地图">
              <el-switch
                v-model="form.enabled"
                active-text="启用"
                inactive-text="停用"
              />
              <div class="form-help">
                停用或未填写 Key 时，业务页面仅保留免 Key 离线中国经纬交互图，不显示高德地图入口。
              </div>
            </el-form-item>

            <el-form-item label="高德 Web JS API Key">
              <el-input
                v-model="form.amapKey"
                type="password"
                show-password
                clearable
                maxlength="128"
                autocomplete="off"
                placeholder="请输入高德开放平台 Web 端 (JS API) Key，留空则不显示"
              />
              <div class="form-help">
                仅支持填写高德开放平台「Web 端 (JS API)」类型的 Key；留空保存后将关闭前端高德地图展示。
              </div>
            </el-form-item>

            <el-form-item label="安全密钥 (securityJsCode)">
              <el-input
                v-model="form.amapSecurityCode"
                type="password"
                show-password
                clearable
                maxlength="128"
                autocomplete="off"
                placeholder="高德 JS API 2.0 配套安全密钥（地点搜索必填）"
              />
              <div class="form-help">
                高德 Web JS API 2.0 必须同时配置配套安全密钥（securityJsCode），否则地图地点搜索、输入联想等服务会鉴权失败。
              </div>
            </el-form-item>

            <el-form-item label="备注说明">
              <el-input
                v-model="form.remark"
                type="textarea"
                :rows="2"
                maxlength="500"
                show-word-limit
                placeholder="例如：生产环境高德应用 Key / 绑定域名白名单说明"
              />
            </el-form-item>
          </el-form>

          <div v-if="serverConfig.hasKey || serverConfig.updateBy" class="meta-summary">
            <div class="meta-item">
              <span class="meta-label">当前 Key 摘要：</span>
              <span>{{ serverConfig.amapKeyMasked || '未配置' }}</span>
            </div>
            <div class="meta-item">
              <span class="meta-label">最近更新人：</span>
              <span>{{ serverConfig.updateBy || '-' }}</span>
            </div>
            <div class="meta-item">
              <span class="meta-label">最近更新时间：</span>
              <span>{{ serverConfig.updateTime || '-' }}</span>
            </div>
          </div>

          <div v-if="canEdit" class="form-actions">
            <el-button type="primary" :loading="saving" @click="handleSave">
              保存配置
            </el-button>
            <el-button :disabled="saving || clearing" @click="resetFormToServer">
              重置
            </el-button>
            <el-button
              type="danger"
              plain
              :loading="clearing"
              :disabled="!serverConfig.hasKey || saving"
              @click="handleClear"
            >
              清空配置
            </el-button>
          </div>
        </el-card>
      </el-col>

      <!-- 右侧：生效状态与在线地图预览 -->
      <el-col :xs="24" :lg="12">
        <el-card class="box-card" shadow="never">
          <template #header>
            <div class="card-header">
              <span>生效状态与在线地图预览</span>
              <el-button
                v-if="serverConfig.configured"
                size="small"
                type="primary"
                plain
                :loading="previewLoading"
                @click="loadPreviewMap"
              >
                {{ previewReady ? '刷新预览' : '加载高德地图预览' }}
              </el-button>
            </div>
          </template>

          <div v-if="!serverConfig.configured" class="unconfigured-panel">
            <el-empty
              description="当前未配置或已停用高德地图，前端页面不显示高德地图"
              :image-size="88"
            />
            <div class="guide-box">
              <div class="guide-title">高德 Web JS API Key 获取指引</div>
              <ol class="guide-list">
                <li>登录高德开放平台控制台（<code>lbs.amap.com</code>），进入「应用管理 → 我的应用」。</li>
                <li>创建应用并添加 Key，服务平台选择「Web 端 (JS API)」，按需设置域名白名单。</li>
                <li>复制生成的 <strong>Key</strong> 与配套 <strong>安全密钥 (securityJsCode)</strong> 填入左侧并保存。</li>
              </ol>
            </div>
          </div>

          <div v-else class="configured-panel">
            <el-descriptions :column="1" border size="small" style="margin-bottom: 14px">
              <el-descriptions-item label="生效页面">
                专项改造计算 → 光伏改造 → 光伏发电量计算（交互式选点地图）
              </el-descriptions-item>
              <el-descriptions-item label="Key 摘要">
                {{ serverConfig.amapKeyMasked }}
              </el-descriptions-item>
              <el-descriptions-item label="安全密钥状态">
                <el-tag size="small" :type="serverConfig.hasSecurityCode ? 'success' : 'warning'">
                  {{ serverConfig.hasSecurityCode ? '已配置 securityJsCode' : '未配置（地点搜索不可用，请补充）' }}
                </el-tag>
              </el-descriptions-item>
            </el-descriptions>

            <div class="preview-wrap">
              <!-- 左上角悬浮搜索胶囊 -->
              <div v-if="previewReady" class="preview-floating-search">
                <div class="preview-search-row">
                  <el-input
                    v-model="previewSearchKeyword"
                    size="small"
                    clearable
                    placeholder="测试高德地点搜索（如：乌拉特后旗、北京市政府）"
                    @focus="handlePreviewSearchFocus"
                    @keyup.enter="runPreviewSearch()"
                    @clear="clearPreviewSearch"
                  >
                    <template #prefix>
                      <el-icon><Search /></el-icon>
                    </template>
                  </el-input>
                  <el-button size="small" type="primary" :loading="previewSearching" @click="runPreviewSearch()">
                    搜索
                  </el-button>
                </div>

                <div
                  v-if="previewDropdownVisible && (previewSearchResults.length > 0 || previewSearchCities.length > 0 || previewSearchError)"
                  class="preview-dropdown-body"
                >
                  <div class="preview-dropdown-header">
                    <span v-if="previewSearchError">搜索提示</span>
                    <span v-else-if="previewSearchCities.length > 0">多个城市匹配，点击筛选</span>
                    <span v-else>匹配地点（{{ previewSearchResults.length }}）</span>
                    <el-button link size="small" @click="previewDropdownVisible = false">收起</el-button>
                  </div>
                  <div v-if="previewSearchError" class="preview-search-msg">{{ previewSearchError }}</div>
                  <ul v-else-if="previewSearchCities.length > 0" class="preview-result-list">
                    <li
                      v-for="city in previewSearchCities"
                      :key="city.id"
                      class="preview-result-item"
                      @click="runPreviewSearch(city.adcode || city.name, city.name)"
                    >
                      <span class="poi-name">{{ city.name }}</span>
                      <span class="poi-action">{{ city.count > 0 ? `${city.count} 条` : '筛选' }}</span>
                    </li>
                  </ul>
                  <ul v-else class="preview-result-list">
                    <li
                      v-for="item in previewSearchResults"
                      :key="item.id"
                      class="preview-result-item"
                      @click="focusPreviewPoi(item)"
                    >
                      <div class="poi-main">
                        <div class="poi-name">{{ item.name }}</div>
                        <div v-if="item.fullAddress" class="poi-addr">{{ item.fullAddress }}</div>
                      </div>
                      <span class="poi-action">定位</span>
                    </li>
                  </ul>
                </div>
              </div>

              <!-- 右上角悬浮 标准 / 卫星 分段开关 -->
              <div v-if="previewReady" class="preview-layer-switch" role="group" aria-label="地图图层切换">
                <button
                  type="button"
                  :class="['layer-btn', { active: previewLayerType === 'standard' }]"
                  @click="setPreviewLayer('standard')"
                >
                  标准
                </button>
                <button
                  type="button"
                  :class="['layer-btn', { active: previewLayerType === 'satellite' }]"
                  @click="setPreviewLayer('satellite')"
                >
                  卫星
                </button>
              </div>

              <AmapLocateButton
                v-if="previewReady"
                class="preview-locate-btn"
                theme="light"
                size="md"
                :loading="previewLocating"
                :located="previewLocated"
                title="查看当前位置"
                @click="handleLocatePreviewPosition"
              />

              <div v-if="!previewReady" class="preview-placeholder">
                <p style="margin: 0 0 8px 0; font-weight: 600; color: #303133">
                  高德地图已启用，可按需测试连通性
                </p>
                <p style="margin: 0 0 12px 0; font-size: 12px; color: #606266">
                  {{ previewError || '点击右上角或下方按钮加载高德在线地图，验证当前 Key 与安全密钥是否可用。' }}
                </p>
                <el-button type="primary" size="small" :loading="previewLoading" @click="loadPreviewMap">
                  加载高德地图预览
                </el-button>
              </div>
              <div v-show="previewReady" ref="previewContainerRef" class="preview-canvas"></div>
            </div>
          </div>
        </el-card>
      </el-col>
    </el-row>
      </el-tab-pane>

      <!-- Tab 3: 天地图底图与瓦片缓存 -->
      <el-tab-pane label="天地图底图与瓦片缓存" name="tianditu">
    <el-row :gutter="16" style="margin-top: 4px">
      <el-col :xs="24" :lg="12">
        <el-card v-loading="tiandituLoading" class="box-card" shadow="never">
          <template #header>
            <div class="card-header">
              <span>天地图配置（GIS 首页底图 · WGS-84）</span>
              <el-tag :type="tiandituStatusTagType" size="small" effect="light">
                {{ tiandituStatusTagLabel }}
              </el-tag>
            </div>
          </template>

          <el-form :model="tiandituForm" label-width="148px" :disabled="!canEdit">
            <el-form-item label="启用天地图底图">
              <el-switch
                v-model="tiandituForm.enabled"
                active-text="启用"
                inactive-text="停用"
              />
              <div class="form-help">
                启用并填写有效密钥 (tk) 后，全域 GIS 地图首页将默认加载天地图在线影像与矢量瓦片；停用或无外网时自动降级为离线经纬底图。
              </div>
            </el-form-item>

            <el-form-item label="天地图密钥 (tk)">
              <el-input
                v-model="tiandituForm.tiandituTk"
                type="password"
                show-password
                clearable
                maxlength="128"
                autocomplete="off"
                placeholder="请输入天地图开放平台 Web 服务密钥 (tk)"
              />
            </el-form-item>

            <el-form-item label="备注说明">
              <el-input
                v-model="tiandituForm.remark"
                type="textarea"
                :rows="2"
                maxlength="500"
                show-word-limit
                placeholder="例如：天地图 Web 瓦片服务密钥（CGCS2000 / WGS-84）"
              />
            </el-form-item>
          </el-form>

          <div v-if="tiandituServerConfig.hasKey || tiandituServerConfig.updateBy" class="meta-summary">
            <div class="meta-item">
              <span class="meta-label">当前密钥摘要：</span>
              <span>{{ tiandituServerConfig.tiandituTkMasked || '未配置' }}</span>
            </div>
            <div class="meta-item">
              <span class="meta-label">最近更新人：</span>
              <span>{{ tiandituServerConfig.updateBy || '-' }}</span>
            </div>
            <div class="meta-item">
              <span class="meta-label">最近更新时间：</span>
              <span>{{ tiandituServerConfig.updateTime || '-' }}</span>
            </div>
          </div>

          <div v-if="canEdit" class="form-actions">
            <el-button type="primary" :loading="tiandituSaving" @click="handleSaveTianditu">
              保存天地图配置
            </el-button>
            <el-button :disabled="tiandituSaving || tiandituClearing" @click="resetTiandituFormToServer">
              重置
            </el-button>
            <el-button
              type="danger"
              plain
              :loading="tiandituClearing"
              :disabled="!tiandituServerConfig.hasKey || tiandituSaving"
              @click="handleClearTianditu"
            >
              清空配置
            </el-button>
          </div>
        </el-card>
      </el-col>

      <el-col :xs="24" :lg="12">
        <el-card class="box-card" shadow="never">
          <template #header>
            <div class="card-header">
              <span>天地图代理连通性与瓦片缓存</span>
              <div style="display: flex; gap: 8px">
                <el-button
                  size="small"
                  plain
                  :loading="tiandituCacheLoading"
                  @click="fetchTiandituCacheStats"
                >
                  刷新缓存状态
                </el-button>
                <el-button
                  size="small"
                  type="primary"
                  plain
                  :loading="tiandituTesting"
                  :disabled="!(tiandituForm.tiandituTk || tiandituServerConfig.tiandituTk)"
                  @click="testTiandituConnectivity"
                >
                  测试代理连通性
                </el-button>
              </div>
            </div>
          </template>

          <el-descriptions :column="1" border size="small" style="margin-bottom: 12px">
            <el-descriptions-item label="生效页面">
              全域地图首页（Three.js + WGS-84 + 服务端缓存代理）
            </el-descriptions-item>
            <el-descriptions-item label="默认图层">
              天地图影像底图 (img_w) + 影像注记 (cia_w)，支持切换矢量/深蓝暗色/离线模式
            </el-descriptions-item>
            <el-descriptions-item label="当前密钥摘要">
              {{ tiandituServerConfig.tiandituTkMasked || '未配置' }}
            </el-descriptions-item>
            <el-descriptions-item label="代理缓存状态">
              <div class="cache-stats-row">
                <span>
                  内存 {{ tiandituCacheStats.memoryEntries }}/{{ tiandituCacheStats.memoryMaxEntries }} ·
                  磁盘 {{ tiandituCacheStats.diskFileCount }} 张 ({{ formatBytesText(tiandituCacheStats.diskBytes) }} / {{ formatBytesText(tiandituCacheStats.diskMaxBytes) }}) ·
                  命中 {{ totalCacheHits }} 次
                </span>
                <el-button
                  v-if="canEdit"
                  type="danger"
                  link
                  size="small"
                  :loading="tiandituCacheClearing"
                  @click="handleClearTiandituCache"
                >
                  清空缓存
                </el-button>
              </div>
            </el-descriptions-item>
          </el-descriptions>

          <el-alert
            v-if="tiandituTestResult"
            :title="tiandituTestResult.message"
            :type="tiandituTestResult.ok ? 'success' : 'warning'"
            show-icon
            :closable="false"
            style="margin-bottom: 12px"
          />

          <div class="guide-box">
            <div class="guide-title">天地图与高德双引擎分工说明</div>
            <ol class="guide-list">
              <li><strong>天地图（CGCS2000 ≈ WGS-84）</strong>：由服务端代理并做内存+磁盘二级缓存，隐藏 <code>tk</code> 不暴露给客户端，大幅减少并发 429 限流。</li>
              <li><strong>高德地图（GCJ-02）</strong>：保留用于项目新建/编辑与光伏选址中的 POI 地点搜索与逆地理编码。</li>
            </ol>
          </div>
        </el-card>
      </el-col>
    </el-row>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { mapConfigApi } from '@/api/loadsim'
import { useAuthStore } from '@/store/authStore'
import { useMapConfigStore } from '@/store/mapConfigStore'
import GisScreenConfigForm from '@/components/GisScreenConfigForm.vue'
import AmapLocateButton from '@/components/map/AmapLocateButton.vue'
import { clearClientTileCache } from '@/gis/sources/tileFetcher'
import { normalizeGisHomeConfig } from '@/utils/mapConfigUtils'
import { DEFAULT_AMAP_PLUGINS, ensureAmapPlugins, loadAmapSdk } from '@/utils/amapLoader'
import { formatAmapSearchError, normalizeAmapCityList, normalizeAmapPoiList } from '@/utils/amapSearchUtils'
import { locateCurrentPosition } from '@/utils/mapGeolocation'
import { createAmapTeardropMarkerContent, createAmapUserLocationOverlay } from '@/utils/amapLocationOverlay'

const router = useRouter()
const authStore = useAuthStore()
const mapConfigStore = useMapConfigStore()

const activeTab = ref('gisHome')
const canEdit = computed(() => authStore.hasPermi('ops:map:edit'))

const gisHomeLoading = ref(false)
const gisHomeSaving = ref(false)
const gisHomeResetting = ref(false)
const gisHomeServerConfig = ref(normalizeGisHomeConfig(null))
const gisHomeForm = ref(normalizeGisHomeConfig(null))
const gisHomeRemark = ref('')
const gisHomeMeta = reactive({
  customized: false,
  remark: '',
  updateBy: '',
  updateTime: null
})

const loading = ref(false)
const saving = ref(false)
const clearing = ref(false)

const tiandituLoading = ref(false)
const tiandituSaving = ref(false)
const tiandituClearing = ref(false)
const tiandituTesting = ref(false)
const tiandituTestResult = ref(null)
const tiandituCacheLoading = ref(false)
const tiandituCacheClearing = ref(false)
const tiandituCacheStats = reactive({
  memoryEntries: 0,
  memoryMaxEntries: 2048,
  diskFileCount: 0,
  diskBytes: 0,
  diskMaxBytes: 512 * 1024 * 1024,
  upstreamMaxConcurrency: 8,
  memoryHits: 0,
  diskHits: 0,
  offlineHits: 0,
  upstreamFetches: 0,
  upstreamErrors: 0
})

const totalCacheHits = computed(
  () =>
    (Number(tiandituCacheStats.memoryHits) || 0) +
    (Number(tiandituCacheStats.diskHits) || 0) +
    (Number(tiandituCacheStats.offlineHits) || 0)
)

const tiandituServerConfig = reactive({
  provider: 'TIANDITU',
  configured: false,
  enabled: false,
  hasKey: false,
  tiandituTk: '',
  tiandituTkMasked: '',
  remark: '',
  updateBy: '',
  updateTime: null
})

const tiandituForm = reactive({
  enabled: true,
  tiandituTk: '',
  remark: ''
})

const tiandituStatusTagType = computed(() => {
  if (tiandituServerConfig.configured) return 'success'
  if (tiandituServerConfig.hasKey && !tiandituServerConfig.enabled) return 'warning'
  return 'info'
})

const tiandituStatusTagLabel = computed(() => {
  if (tiandituServerConfig.configured) return '已启用 · GIS 首页在线底图'
  if (tiandituServerConfig.hasKey && !tiandituServerConfig.enabled) return '已停用 · 降级离线底图'
  return '未配置 · 降级离线底图'
})

const serverConfig = reactive({
  provider: 'AMAP',
  configured: false,
  enabled: false,
  hasKey: false,
  amapKey: '',
  amapKeyMasked: '',
  amapSecurityCode: '',
  hasSecurityCode: false,
  remark: '',
  updateBy: '',
  updateTime: null
})

const form = reactive({
  enabled: true,
  amapKey: '',
  amapSecurityCode: '',
  remark: ''
})

const previewContainerRef = ref(null)
const previewLoading = ref(false)
const previewReady = ref(false)
const previewError = ref('')
const previewLocating = ref(false)
const previewLocated = ref(false)
const previewLayerType = ref('standard')
const previewSearchKeyword = ref('')
const previewSearching = ref(false)
const previewSearchResults = ref([])
const previewSearchCities = ref([])
const previewSearchError = ref('')
const previewDropdownVisible = ref(false)
let previewMapInstance = null
let previewMarkerInstance = null
let previewUserLocOverlay = null
let previewDefaultLayer = null
let previewSatelliteLayer = null
let previewRoadNetLayer = null
let previewPlaceSearch = null
let previewGeocoder = null
let previewSearchTimeoutTimer = null
let previewSearchSeq = 0

const statusTagType = computed(() => {
  if (serverConfig.configured) return 'success'
  if (serverConfig.hasKey && !serverConfig.enabled) return 'warning'
  return 'info'
})

const statusTagLabel = computed(() => {
  if (serverConfig.configured) return '已启用 · 前端显示高德地图'
  if (serverConfig.hasKey && !serverConfig.enabled) return '已停用 · 前端不显示高德地图'
  return '未配置 · 前端不显示高德地图'
})

function clearPreviewSearchTimeout() {
  if (previewSearchTimeoutTimer) {
    clearTimeout(previewSearchTimeoutTimer)
    previewSearchTimeoutTimer = null
  }
}

function clearPreviewSearch() {
  clearPreviewSearchTimeout()
  previewSearchSeq++
  previewSearching.value = false
  previewSearchResults.value = []
  previewSearchCities.value = []
  previewSearchError.value = ''
  previewDropdownVisible.value = false
}

function destroyPreviewMap() {
  clearPreviewSearch()
  if (previewUserLocOverlay) {
    previewUserLocOverlay.destroy()
    previewUserLocOverlay = null
  }
  if (previewMapInstance) {
    previewMapInstance.destroy()
    previewMapInstance = null
  }
  previewMarkerInstance = null
  previewDefaultLayer = null
  previewSatelliteLayer = null
  previewRoadNetLayer = null
  previewPlaceSearch = null
  previewGeocoder = null
  previewLayerType.value = 'standard'
  previewReady.value = false
  previewLocated.value = false
  previewError.value = ''
}

function applyServerData(data) {
  const prevKey = serverConfig.amapKey
  const prevSec = serverConfig.amapSecurityCode
  const prevConfigured = serverConfig.configured

  serverConfig.provider = data?.provider || 'AMAP'
  serverConfig.configured = Boolean(data?.configured)
  serverConfig.enabled = Boolean(data?.enabled)
  serverConfig.hasKey = Boolean(data?.hasKey)
  serverConfig.amapKey = data?.amapKey || ''
  serverConfig.amapKeyMasked = data?.amapKeyMasked || ''
  serverConfig.amapSecurityCode = data?.amapSecurityCode || ''
  serverConfig.hasSecurityCode = Boolean(data?.hasSecurityCode)
  serverConfig.remark = data?.remark || ''
  serverConfig.updateBy = data?.updateBy || ''
  serverConfig.updateTime = data?.updateTime || null

  resetFormToServer()
  mapConfigStore.applyRuntimeConfig(
    serverConfig.configured
      ? {
          provider: 'AMAP',
          configured: true,
          enabled: true,
          amapKey: serverConfig.amapKey,
          amapSecurityCode: serverConfig.amapSecurityCode
        }
      : {
          provider: 'AMAP',
          configured: false,
          enabled: false,
          amapKey: '',
          amapSecurityCode: ''
        }
  )

  if (
    !serverConfig.configured ||
    prevConfigured !== serverConfig.configured ||
    prevKey !== serverConfig.amapKey ||
    prevSec !== serverConfig.amapSecurityCode
  ) {
    destroyPreviewMap()
  }
}

function resetFormToServer() {
  form.enabled = serverConfig.hasKey ? serverConfig.enabled : true
  form.amapKey = serverConfig.amapKey
  form.amapSecurityCode = serverConfig.amapSecurityCode
  form.remark = serverConfig.remark
}

async function fetchConfig() {
  loading.value = true
  tiandituLoading.value = true
  gisHomeLoading.value = true
  try {
    const [amapRes, tiandituRes, gisHomeRes] = await Promise.all([
      mapConfigApi.getAdminConfig(),
      mapConfigApi.getTiandituConfig().catch(() => ({ data: {} })),
      mapConfigApi.getGisHomeConfig().catch(() => ({ data: {} }))
    ])
    applyServerData(amapRes?.data || {})
    applyTiandituServerData(tiandituRes?.data || {})
    applyGisHomeServerData(gisHomeRes?.data || {})
    await fetchTiandituCacheStats()
  } finally {
    loading.value = false
    tiandituLoading.value = false
    gisHomeLoading.value = false
  }
}

function applyGisHomeServerData(data) {
  const normalized = normalizeGisHomeConfig(data?.config || data || null)
  gisHomeServerConfig.value = normalized
  gisHomeForm.value = normalizeGisHomeConfig(normalized)
  gisHomeMeta.customized = Boolean(data?.customized)
  gisHomeMeta.remark = data?.remark || ''
  gisHomeMeta.updateBy = data?.updateBy || ''
  gisHomeMeta.updateTime = data?.updateTime || null
  gisHomeRemark.value = gisHomeMeta.remark
  mapConfigStore.applyGisHomeConfig(normalized)
}

function resetGisHomeDraftToServer() {
  gisHomeForm.value = normalizeGisHomeConfig(gisHomeServerConfig.value)
  gisHomeRemark.value = gisHomeMeta.remark
}

async function handleSaveGisHome() {
  gisHomeSaving.value = true
  try {
    const res = await mapConfigApi.saveGisHomeConfig({
      config: normalizeGisHomeConfig(gisHomeForm.value),
      remark: (gisHomeRemark.value || '').trim()
    })
    applyGisHomeServerData(res?.data || {})
    await mapConfigStore.fetchRuntimeConfig(true)
    ElMessage.success(res?.msg || '全域 GIS 大屏配置保存成功')
  } finally {
    gisHomeSaving.value = false
  }
}

async function handleResetGisHome() {
  try {
    await ElMessageBox.confirm(
      '恢复默认后，全域 GIS 首页与大屏将重置为系统默认视角、默认标题及面板布局。确认继续吗？',
      '恢复默认确认',
      { type: 'warning' }
    )
  } catch {
    return
  }
  gisHomeResetting.value = true
  try {
    const res = await mapConfigApi.resetGisHomeConfig()
    applyGisHomeServerData(res?.data || {})
    await mapConfigStore.fetchRuntimeConfig(true)
    ElMessage.success(res?.msg || '已恢复默认配置')
  } finally {
    gisHomeResetting.value = false
  }
}

function handleTabChange(tabName) {
  if (tabName === 'amap') {
    nextTick(() => {
      previewMapInstance?.resize?.()
    })
  }
}

function applyTiandituCacheStats(data) {
  if (!data || typeof data !== 'object') return
  tiandituCacheStats.memoryEntries = Number(data.memoryEntries) || 0
  tiandituCacheStats.memoryMaxEntries = Number(data.memoryMaxEntries) || 2048
  tiandituCacheStats.diskFileCount = Number(data.diskFileCount) || 0
  tiandituCacheStats.diskBytes = Number(data.diskBytes) || 0
  tiandituCacheStats.diskMaxBytes = Number(data.diskMaxBytes) || 512 * 1024 * 1024
  tiandituCacheStats.upstreamMaxConcurrency = Number(data.upstreamMaxConcurrency) || 8
  tiandituCacheStats.memoryHits = Number(data.memoryHits) || 0
  tiandituCacheStats.diskHits = Number(data.diskHits) || 0
  tiandituCacheStats.offlineHits = Number(data.offlineHits) || 0
  tiandituCacheStats.upstreamFetches = Number(data.upstreamFetches) || 0
  tiandituCacheStats.upstreamErrors = Number(data.upstreamErrors) || 0
}

async function fetchTiandituCacheStats() {
  tiandituCacheLoading.value = true
  try {
    const res = await mapConfigApi.getTiandituCacheStats()
    applyTiandituCacheStats(res?.data)
  } catch {
    // 忽略瞬时统计查询异常
  } finally {
    tiandituCacheLoading.value = false
  }
}

async function handleClearTiandituCache() {
  try {
    await ElMessageBox.confirm(
      '清空后将移除服务端内存与磁盘中的天地图缓存瓦片，后续访问将重新从天地图回源拉取。确认继续吗？',
      '清空缓存确认',
      { type: 'warning' }
    )
  } catch {
    return
  }
  tiandituCacheClearing.value = true
  try {
    const res = await mapConfigApi.clearTiandituCache()
    clearClientTileCache()
    applyTiandituCacheStats(res?.data?.stats)
    ElMessage.success(res?.msg || '已清空天地图代理缓存')
  } finally {
    tiandituCacheClearing.value = false
  }
}

function formatBytesText(bytes) {
  const val = Number(bytes) || 0
  if (val < 1024) return `${val} B`
  if (val < 1024 * 1024) return `${(val / 1024).toFixed(1)} KB`
  return `${(val / (1024 * 1024)).toFixed(2)} MB`
}

function applyTiandituServerData(data) {
  tiandituServerConfig.provider = data?.provider || 'TIANDITU'
  tiandituServerConfig.configured = Boolean(data?.configured)
  tiandituServerConfig.enabled = Boolean(data?.enabled)
  tiandituServerConfig.hasKey = Boolean(data?.hasKey)
  tiandituServerConfig.tiandituTk = data?.tiandituTk || ''
  tiandituServerConfig.tiandituTkMasked = data?.tiandituTkMasked || ''
  tiandituServerConfig.remark = data?.remark || ''
  tiandituServerConfig.updateBy = data?.updateBy || ''
  tiandituServerConfig.updateTime = data?.updateTime || null

  resetTiandituFormToServer()
  mapConfigStore.applyTiandituRuntimeConfig(
    tiandituServerConfig.configured
      ? {
          provider: 'TIANDITU',
          configured: true,
          enabled: true,
          proxyEnabled: true,
          tileProxyBase: '/api/ops/map/tiles/tdt',
          tk: ''
        }
      : {
          provider: 'TIANDITU',
          configured: false,
          enabled: false,
          proxyEnabled: false,
          tileProxyBase: '',
          tk: ''
        }
  )
}

function resetTiandituFormToServer() {
  tiandituForm.enabled = tiandituServerConfig.hasKey ? tiandituServerConfig.enabled : true
  tiandituForm.tiandituTk = tiandituServerConfig.tiandituTk
  tiandituForm.remark = tiandituServerConfig.remark
}

async function handleSaveTianditu() {
  const tk = (tiandituForm.tiandituTk || '').trim()
  if (/\s/.test(tk)) {
    ElMessage.warning('天地图密钥 (tk) 不能包含空白字符')
    return
  }

  tiandituSaving.value = true
  tiandituTestResult.value = null
  try {
    const res = await mapConfigApi.saveTiandituConfig({
      enabled: tk ? tiandituForm.enabled : false,
      tiandituTk: tk,
      remark: (tiandituForm.remark || '').trim()
    })
    applyTiandituServerData(res?.data || {})
    await mapConfigStore.fetchRuntimeConfig(true)
    ElMessage.success(res?.msg || '天地图配置保存成功')
  } finally {
    tiandituSaving.value = false
  }
}

async function handleClearTianditu() {
  try {
    await ElMessageBox.confirm(
      '清空后将移除当前天地图密钥，GIS 首页将自动降级为离线经纬底图。确认继续吗？',
      '清空确认',
      { type: 'warning' }
    )
  } catch {
    return
  }

  tiandituClearing.value = true
  tiandituTestResult.value = null
  try {
    const res = await mapConfigApi.clearTiandituConfig()
    applyTiandituServerData(res?.data || {})
    await mapConfigStore.fetchRuntimeConfig(true)
    ElMessage.success(res?.msg || '已清空天地图配置')
  } finally {
    tiandituClearing.value = false
  }
}

async function testTiandituConnectivity() {
  const tk = (tiandituForm.tiandituTk || tiandituServerConfig.tiandituTk || '').trim()
  if (!tk) {
    ElMessage.warning('请先填写天地图密钥 (tk)')
    return
  }
  tiandituTesting.value = true
  tiandituTestResult.value = null
  try {
    const res = await mapConfigApi.testTiandituConnectivity({ tiandituTk: tk })
    const result = res?.data || {}
    tiandituTestResult.value = {
      ok: Boolean(result.ok),
      message: result.message || (result.ok ? '服务端代理连接成功' : '服务端代理连通测试异常')
    }
  } catch (err) {
    tiandituTestResult.value = {
      ok: false,
      message: `连接测试失败：${err?.message || '服务端代理请求异常'}`
    }
  } finally {
    tiandituTesting.value = false
  }
}

async function handleSave() {
  const key = (form.amapKey || '').trim()
  const sec = (form.amapSecurityCode || '').trim()
  if (/\s/.test(key)) {
    ElMessage.warning('高德地图 Key 不能包含空白字符')
    return
  }
  if (/\s/.test(sec)) {
    ElMessage.warning('高德地图安全密钥不能包含空白字符')
    return
  }

  saving.value = true
  try {
    const res = await mapConfigApi.saveConfig({
      enabled: key ? form.enabled : false,
      amapKey: key,
      amapSecurityCode: sec,
      remark: (form.remark || '').trim()
    })
    applyServerData(res?.data || {})
    ElMessage.success(res?.msg || '地图配置保存成功')
  } finally {
    saving.value = false
  }
}

async function handleClear() {
  try {
    await ElMessageBox.confirm(
      '清空后将移除当前高德地图 Key 与安全密钥，前端业务页面将不再显示高德地图。确认继续吗？',
      '清空确认',
      { type: 'warning' }
    )
  } catch {
    return
  }

  clearing.value = true
  try {
    const res = await mapConfigApi.clearConfig()
    applyServerData(res?.data || {})
    ElMessage.success(res?.msg || '已清空高德地图配置')
  } finally {
    clearing.value = false
  }
}

async function loadPreviewMap() {
  if (!serverConfig.configured || !serverConfig.amapKey) {
    return
  }
  previewLoading.value = true
  previewError.value = ''
  try {
    const AMap = await loadAmapSdk(serverConfig.amapKey, serverConfig.amapSecurityCode)
    await ensureAmapPlugins(AMap, DEFAULT_AMAP_PLUGINS)
    previewReady.value = true
    await nextTick()
    destroyPreviewMapKeepReady()

    previewDefaultLayer =
      typeof AMap.createDefaultLayer === 'function'
        ? AMap.createDefaultLayer()
        : new AMap.TileLayer()
    previewSatelliteLayer = AMap.TileLayer?.Satellite
      ? new AMap.TileLayer.Satellite({ visible: false })
      : null
    previewRoadNetLayer = AMap.TileLayer?.RoadNet
      ? new AMap.TileLayer.RoadNet({ visible: false })
      : null

    const initLayers = [previewDefaultLayer, previewSatelliteLayer, previewRoadNetLayer].filter(Boolean)
    previewMapInstance = new AMap.Map(previewContainerRef.value, {
      zoom: 11,
      center: [116.397428, 39.90923],
      layers: initLayers
    })
    previewLayerType.value = 'standard'

    try {
      if (AMap.ToolBar) {
        previewMapInstance.addControl(new AMap.ToolBar({ position: { right: '12px', bottom: '36px' } }))
      }
      if (AMap.Scale) {
        previewMapInstance.addControl(new AMap.Scale({ position: { left: '12px', bottom: '12px' } }))
      }
    } catch {
      // 忽略控件加载异常
    }
    if (AMap.PlaceSearch) {
      previewPlaceSearch = new AMap.PlaceSearch({ pageSize: 8, pageIndex: 1, city: '全国', extensions: 'base' })
    }
    if (AMap.Geocoder) {
      previewGeocoder = new AMap.Geocoder({ city: '全国' })
    }
    previewUserLocOverlay = createAmapUserLocationOverlay(AMap, previewMapInstance)
    previewMarkerInstance = new AMap.Marker({
      position: [116.397428, 39.90923],
      content: createAmapTeardropMarkerContent({ variant: 'red' }),
      anchor: 'bottom-center'
    })
    previewMapInstance.add(previewMarkerInstance)
    previewMapInstance.on('click', () => {
      previewDropdownVisible.value = false
    })
  } catch (err) {
    destroyPreviewMap()
    previewError.value = err?.message || '高德地图预览加载失败'
  } finally {
    previewLoading.value = false
  }
}

function setPreviewLayer(type) {
  if (!previewMapInstance) return
  if (type === 'satellite') {
    if (!previewSatelliteLayer) return
    previewDefaultLayer?.hide?.()
    previewSatelliteLayer.show?.()
    previewRoadNetLayer?.show?.()
    previewLayerType.value = 'satellite'
    return
  }
  previewSatelliteLayer?.hide?.()
  previewRoadNetLayer?.hide?.()
  previewDefaultLayer?.show?.()
  previewLayerType.value = 'standard'
}

function handlePreviewSearchFocus() {
  if (
    previewSearchResults.value.length > 0 ||
    previewSearchCities.value.length > 0 ||
    previewSearchError.value
  ) {
    previewDropdownVisible.value = true
  }
}

function formatPreviewDiagnostic(status, result) {
  const baseMsg = formatAmapSearchError(status, result)
  if (!serverConfig.hasSecurityCode && (status === 'error' || status === 'timeout') && !baseMsg.includes('securityJsCode')) {
    return `${baseMsg}（检测到当前未填写安全密钥 securityJsCode，请在左侧补充安全密钥并保存后刷新预览）`
  }
  return baseMsg
}

async function runPreviewSearch(cityAdcode = '', cityLabel = '') {
  const kw = previewSearchKeyword.value.trim()
  const adcode = typeof cityAdcode === 'string' ? cityAdcode.trim() : ''
  const filterCityName = typeof cityLabel === 'string' ? cityLabel.trim() : ''
  if (!kw) {
    clearPreviewSearch()
    return
  }
  if (!previewReady.value) return

  if ((!previewPlaceSearch || !previewGeocoder) && window.AMap) {
    await ensureAmapPlugins(window.AMap, DEFAULT_AMAP_PLUGINS)
    if (!previewPlaceSearch && window.AMap.PlaceSearch) {
      previewPlaceSearch = new window.AMap.PlaceSearch({ pageSize: 8, pageIndex: 1, city: '全国', extensions: 'base' })
    }
    if (!previewGeocoder && window.AMap.Geocoder) {
      previewGeocoder = new window.AMap.Geocoder({ city: '全国' })
    }
  }
  if (!previewPlaceSearch && !previewGeocoder) {
    previewSearchError.value = '高德搜索插件未就绪，请点击「刷新预览」后重试'
    previewDropdownVisible.value = true
    return
  }

  clearPreviewSearchTimeout()
  const seq = ++previewSearchSeq
  previewSearching.value = true
  previewSearchError.value = ''
  previewSearchCities.value = []
  previewDropdownVisible.value = true

  previewSearchTimeoutTimer = setTimeout(() => {
    if (seq !== previewSearchSeq) return
    previewSearching.value = false
    previewSearchResults.value = []
    previewSearchCities.value = []
    previewSearchError.value = formatPreviewDiagnostic('timeout', null)
    previewDropdownVisible.value = true
  }, 6000)

  const handleEmpty = () => {
    clearPreviewSearchTimeout()
    previewSearching.value = false
    previewSearchResults.value = []
    previewSearchCities.value = []
    previewSearchError.value = formatAmapSearchError('no_data', null)
    previewDropdownVisible.value = true
  }

  const runGeoFallback = (queryText) => {
    if (!previewGeocoder) {
      handleEmpty()
      return
    }
    previewGeocoder.getLocation(queryText, (gStatus, gResult) => {
      if (seq !== previewSearchSeq) return
      clearPreviewSearchTimeout()
      previewSearching.value = false
      if (gStatus === 'complete' && Array.isArray(gResult?.geocodes) && gResult.geocodes.length > 0) {
        const mapped = gResult.geocodes.map((g, idx) => ({
          id: `geo_${idx}`,
          name: g.formattedAddress || kw,
          district: g.district || g.city || g.province || '',
          address: '',
          location: g.location
        }))
        const items = normalizeAmapPoiList(mapped).filter((item) => item.hasLocation)
        if (items.length > 0) {
          previewSearchCities.value = []
          previewSearchResults.value = items
          previewSearchError.value = ''
          previewDropdownVisible.value = true
          focusPreviewPoi(items[0], false)
          return
        }
      }
      if (gStatus === 'error') {
        console.warn('[AMap Preview Search]', gStatus, gResult)
        previewSearchCities.value = []
        previewSearchResults.value = []
        previewSearchError.value = formatPreviewDiagnostic(gStatus, gResult)
        previewDropdownVisible.value = true
        return
      }
      handleEmpty()
    })
  }

  if (previewPlaceSearch) {
    if (typeof previewPlaceSearch.setCity === 'function') {
      previewPlaceSearch.setCity(adcode || '全国')
    }
    if (typeof previewPlaceSearch.setCityLimit === 'function') {
      previewPlaceSearch.setCityLimit(Boolean(adcode))
    }
    previewPlaceSearch.search(kw, (status, result) => {
      if (seq !== previewSearchSeq) return
      if (status === 'complete' && result?.poiList?.pois?.length > 0) {
        const items = normalizeAmapPoiList(result.poiList.pois).filter((item) => item.hasLocation)
        if (items.length > 0) {
          clearPreviewSearchTimeout()
          previewSearching.value = false
          previewSearchCities.value = []
          previewSearchResults.value = items
          previewSearchError.value = ''
          previewDropdownVisible.value = true
          focusPreviewPoi(items[0], false)
          return
        }
      }
      if (status === 'complete' && result?.cityList?.length > 0 && !adcode) {
        const cities = normalizeAmapCityList(result.cityList)
        if (cities.length > 0) {
          clearPreviewSearchTimeout()
          previewSearching.value = false
          previewSearchResults.value = []
          previewSearchCities.value = cities
          previewSearchError.value = ''
          previewDropdownVisible.value = true
          return
        }
      }
      if (status === 'error') {
        console.warn('[AMap Preview Search]', status, result)
        clearPreviewSearchTimeout()
        previewSearching.value = false
        previewSearchResults.value = []
        previewSearchCities.value = []
        previewSearchError.value = formatPreviewDiagnostic(status, result)
        previewDropdownVisible.value = true
        return
      }
      runGeoFallback(filterCityName ? `${filterCityName} ${kw}` : kw)
    })
  } else {
    runGeoFallback(filterCityName ? `${filterCityName} ${kw}` : kw)
  }
}

function focusPreviewPoi(item, closeDropdown = true) {
  if (!item || !item.hasLocation || !previewMapInstance) return
  previewMapInstance.setZoomAndCenter(15, [item.lng, item.lat])
  if (previewMarkerInstance) {
    previewMarkerInstance.setPosition([item.lng, item.lat])
  }
  if (closeDropdown) {
    previewSearchKeyword.value = item.name
    previewDropdownVisible.value = false
  }
}

async function handleLocatePreviewPosition() {
  if (!previewMapInstance || previewLocating.value) return
  previewLocating.value = true
  try {
    const res = await locateCurrentPosition({
      allowAmapIpFallback: true,
      amapKey: serverConfig.amapKey,
      securityJsCode: serverConfig.amapSecurityCode
    })
    if (!res.ok) {
      ElMessage.warning(res.message)
      return
    }
    if (!previewUserLocOverlay && window.AMap) {
      previewUserLocOverlay = createAmapUserLocationOverlay(window.AMap, previewMapInstance)
    }
    previewUserLocOverlay?.update({
      gcjLng: res.gcjLng,
      gcjLat: res.gcjLat,
      accuracy: res.accuracy,
      isApproximate: res.isApproximate
    })
    previewMapInstance.setZoomAndCenter(res.zoomHint, [res.gcjLng, res.gcjLat])
    previewLocated.value = true
    if (res.isApproximate) {
      ElMessage.info(res.message)
    } else {
      ElMessage.success(res.message)
    }
  } finally {
    previewLocating.value = false
  }
}

function destroyPreviewMapKeepReady() {
  if (previewUserLocOverlay) {
    previewUserLocOverlay.destroy()
    previewUserLocOverlay = null
  }
  if (previewMapInstance) {
    previewMapInstance.destroy()
    previewMapInstance = null
  }
  previewMarkerInstance = null
  previewDefaultLayer = null
  previewSatelliteLayer = null
  previewRoadNetLayer = null
  previewPlaceSearch = null
  previewGeocoder = null
  previewLocated.value = false
}

onMounted(() => {
  fetchConfig()
})

onBeforeUnmount(() => {
  destroyPreviewMap()
})
</script>

<style scoped>
.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-weight: 600;
  color: var(--es-text-primary);
}

.form-help {
  width: 100%;
  margin-top: 4px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--es-text-secondary);
}

.meta-summary {
  margin: 12px 0 18px 0;
  padding: 12px 14px;
  border-radius: 8px;
  background: var(--es-surface-sub);
  border: 1px solid var(--es-border);
  font-size: 12px;
  color: var(--es-text-regular);
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.meta-label {
  font-weight: 600;
  color: var(--es-text-primary);
}

.cache-stats-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
}

.form-actions {
  display: flex;
  gap: 10px;
  padding-left: 148px;
}

.unconfigured-panel {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.guide-box {
  padding: 14px 16px;
  border-radius: 10px;
  background: var(--es-surface-sub);
  border: 1px solid var(--es-border);
}

.guide-title {
  font-weight: 600;
  font-size: 13px;
  color: var(--es-text-primary);
  margin-bottom: 6px;
}

.guide-list {
  margin: 0;
  padding-left: 18px;
  font-size: 12px;
  line-height: 1.7;
  color: var(--es-text-regular);
}

.preview-wrap {
  position: relative;
  width: 100%;
  height: 400px;
  border-radius: 10px;
  border: 1px solid var(--es-border);
  overflow: hidden;
  background: var(--es-surface-sub);
}

.preview-floating-search {
  position: absolute;
  top: 10px;
  left: 10px;
  z-index: 500;
  width: min(330px, calc(100% - 136px));
  background: rgba(255, 255, 255, 0.96);
  backdrop-filter: blur(8px);
  border-radius: 8px;
  border: 1px solid var(--es-border);
  box-shadow: 0 4px 14px rgba(15, 23, 42, 0.14);
  overflow: hidden;
}

.preview-search-row {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 6px 8px;
}

.preview-search-row :deep(.el-input) {
  flex: 1;
}

.preview-dropdown-body {
  border-top: 1px solid var(--es-border-soft);
  max-height: 240px;
  display: flex;
  flex-direction: column;
}

.preview-dropdown-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 5px 10px;
  font-size: 12px;
  font-weight: 600;
  color: var(--es-text-regular);
  background: var(--es-surface-head);
  border-bottom: 1px solid var(--es-border-soft);
  flex-shrink: 0;
}

.preview-search-msg {
  padding: 10px 12px;
  font-size: 12px;
  color: var(--es-warning-deep);
  line-height: 1.5;
}

.preview-result-list {
  list-style: none;
  margin: 0;
  padding: 0;
  overflow-y: auto;
}

.preview-result-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 8px 10px;
  cursor: pointer;
  border-bottom: 1px solid var(--es-border-soft);
}

.preview-result-item:last-child {
  border-bottom: none;
}

.preview-result-item:hover {
  background: var(--es-primary-soft);
}

.poi-main {
  min-width: 0;
  flex: 1;
}

.poi-name {
  font-size: 13px;
  font-weight: 600;
  color: var(--es-text-primary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.poi-addr {
  margin-top: 2px;
  font-size: 11px;
  color: var(--es-text-secondary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.poi-action {
  flex-shrink: 0;
  font-size: 12px;
  color: var(--es-primary);
  font-weight: 600;
}

.preview-layer-switch {
  position: absolute;
  top: 10px;
  right: 10px;
  z-index: 500;
  display: flex;
  align-items: center;
  background: rgba(255, 255, 255, 0.96);
  backdrop-filter: blur(8px);
  border-radius: 8px;
  padding: 2px;
  border: 1px solid var(--es-border);
  box-shadow: 0 4px 12px rgba(15, 23, 42, 0.14);
}

.layer-btn {
  border: none;
  background: transparent;
  padding: 5px 12px;
  font-size: 12px;
  font-weight: 500;
  color: var(--es-text-regular);
  cursor: pointer;
  border-radius: 6px;
  line-height: 1.2;
}

.layer-btn:hover {
  color: var(--es-primary);
}

.layer-btn.active {
  background: linear-gradient(135deg, #1e3a8a 0%, #2563eb 100%);
  color: #ffffff;
}

.preview-locate-btn {
  position: absolute;
  right: 12px;
  bottom: 116px;
  z-index: 500;
}

.preview-placeholder {
  height: 400px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 16px;
  text-align: center;
}

.preview-canvas {
  position: relative;
  z-index: 1;
  width: 100%;
  height: 400px;
}

.map-manage-tabs {
  margin-top: 14px;
  border-radius: 10px;
  overflow: hidden;
}

:deep(.es-banner-actions) {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

@media (max-width: 768px) {
  .form-actions {
    padding-left: 0;
    flex-wrap: wrap;
  }
  .preview-wrap,
  .preview-canvas,
  .preview-placeholder {
    height: 300px;
  }
  .preview-floating-search {
    width: calc(100% - 20px);
    left: 10px;
    right: 10px;
  }
  .preview-layer-switch {
    top: 58px;
    right: 10px;
  }
}
</style>

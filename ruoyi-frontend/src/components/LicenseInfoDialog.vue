<template>
  <el-dialog
    v-model="visible"
    width="860px"
    append-to-body
    class="license-info-dialog"
    :close-on-click-modal="true"
  >
    <template #header>
      <div class="lic-dialog-header">
        <div class="lic-dialog-title-group">
          <span class="lic-header-icon" aria-hidden="true">
            <el-icon :size="18"><Key /></el-icon>
          </span>
          <div class="lic-title-meta">
            <span class="lic-dialog-title">系统授权信息</span>
            <span class="lic-dialog-subtitle">授权档案 · 模块许可矩阵 · 在线续期管理</span>
          </div>
        </div>
        <el-button
          size="small"
          class="lic-refresh-btn"
          :loading="loading"
          @click="fetchDetail"
        >
          <el-icon v-if="!loading"><Refresh /></el-icon>
          <span>刷新</span>
        </el-button>
      </div>
    </template>

    <div v-loading="loading" class="lic-dialog-body">
      <el-alert
        v-if="loadError && !detail"
        type="error"
        show-icon
        :closable="false"
        class="lic-load-error"
      >
        <template #title>
          <div class="lic-load-error-row">
            <span>{{ loadError }}</span>
            <el-button size="small" type="danger" plain @click="fetchDetail">重试</el-button>
          </div>
        </template>
      </el-alert>

      <template v-if="detail">
        <!-- 顶部授权状态卡 -->
        <section :class="['lic-status-hero', statusMeta.className]">
          <div class="lic-status-left">
            <div class="lic-status-icon-wrap" aria-hidden="true">
              <el-icon :size="26">
                <CircleCloseFilled v-if="statusMeta.kind === 'grace'" />
                <WarningFilled v-else-if="statusMeta.kind === 'warning'" />
                <CircleCheckFilled v-else />
              </el-icon>
            </div>
            <div class="lic-status-copy">
              <div class="lic-status-headline">
                <el-tag :type="statusMeta.tagType" effect="dark" size="small" class="lic-status-tag">
                  {{ statusMeta.label }}
                </el-tag>
                <span class="lic-status-customer">{{ detail.customer || '未命名授权企业' }}</span>
              </div>
              <p class="lic-status-desc">{{ statusMeta.message }}</p>
            </div>
          </div>
          <div class="lic-days-badge">
            <div class="lic-days-value">{{ statusMeta.daysDisplay }}</div>
            <div class="lic-days-label">{{ statusMeta.daysLabel }}</div>
          </div>
        </section>

        <!-- 授权档案详情 -->
        <section class="lic-section">
          <div class="lic-section-head">
            <span class="es-sec-title">授权档案详情</span>
            <span class="lic-section-pill">{{ bindModeLabel }}</span>
          </div>
          <el-descriptions
            :column="isPhone ? 1 : 2"
            border
            size="default"
            class="lic-descriptions"
          >
            <el-descriptions-item label="授权企业">
              <span class="lic-desc-strong">{{ detail.customer || '-' }}</span>
            </el-descriptions-item>
            <el-descriptions-item label="客户编码">
              <span class="lic-mono">{{ detail.customerCode || '-' }}</span>
            </el-descriptions-item>
            <el-descriptions-item label="授权编号">
              <span class="lic-mono">{{ detail.licenseId || '-' }}</span>
            </el-descriptions-item>
            <el-descriptions-item label="交付溯源码">
              <span class="lic-mono">{{ detail.deliveryId || '-' }}</span>
            </el-descriptions-item>
            <el-descriptions-item label="生效日期">
              <span class="lic-mono">{{ detail.notBefore || '-' }}</span>
            </el-descriptions-item>
            <el-descriptions-item label="到期日期">
              <span class="lic-mono">{{ detail.expireAt || '-' }}</span>
            </el-descriptions-item>
            <el-descriptions-item label="宽限期">
              <span class="lic-mono">{{ detail.graceDays != null ? `${detail.graceDays} 天` : '-' }}</span>
            </el-descriptions-item>
            <el-descriptions-item label="绑定模式">
              <el-tag
                size="small"
                :type="detail.bindMode === 'HOST' ? 'primary' : 'info'"
                effect="plain"
              >
                {{ bindModeLabel }}
              </el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="签名密钥">
              <span class="lic-mono">{{ detail.kid || '-' }}</span>
            </el-descriptions-item>
            <el-descriptions-item label="内核主版本">
              <span class="lic-mono">{{ detail.coreMajor != null ? `v${detail.coreMajor}` : '-' }}</span>
            </el-descriptions-item>
          </el-descriptions>
        </section>

        <!-- 6 大商业模块授权矩阵 -->
        <section class="lic-section">
          <div class="lic-section-head">
            <span class="es-sec-title">商业模块授权矩阵</span>
            <span class="lic-section-pill is-highlight">
              已开通 {{ authorizedModuleCount }} / {{ moduleList.length }} 项
            </span>
          </div>
          <div v-if="moduleList.length > 0" class="lic-modules-grid">
            <article
              v-for="mod in moduleList"
              :key="mod.code"
              :class="['lic-module-card', mod.authorized ? 'is-authorized' : 'is-unauthorized']"
            >
              <div class="lic-module-top">
                <div class="lic-module-title-wrap">
                  <span class="lic-module-name">{{ mod.name || mod.code }}</span>
                  <code class="lic-module-code">{{ mod.code }}</code>
                </div>
                <el-tag
                  size="small"
                  :type="mod.authorized ? 'success' : 'info'"
                  :effect="mod.authorized ? 'light' : 'plain'"
                  class="lic-module-tag"
                >
                  {{ mod.authorized ? '已授权' : '未授权' }}
                </el-tag>
              </div>
              <p class="lic-module-desc">{{ mod.description || '商业许可模块' }}</p>
            </article>
          </div>
          <el-empty v-else description="暂未获取到模块授权列表" :image-size="64" />
        </section>

        <!-- 管理员专属区：硬件指纹申报 & 在线续期 -->
        <section v-if="detail?.canManage && authStore.hasRole('admin')" class="lic-admin-zone">
          <div class="lic-admin-divider">
            <el-icon><Lock /></el-icon>
            <span>管理员专属控制台</span>
          </div>

          <!-- 服务器硬件指纹卡片 -->
          <div class="lic-admin-card">
            <div class="lic-admin-card-head">
              <div class="lic-admin-card-title-group">
                <el-icon class="lic-card-icon"><Monitor /></el-icon>
                <div>
                  <div class="lic-admin-card-title">服务器硬件指纹</div>
                  <div class="lic-admin-card-sub">用于向厂商申报绑定或更换授权证书</div>
                </div>
              </div>
              <el-button
                size="small"
                type="primary"
                plain
                :disabled="!hasFingerprints"
                @click="copyFingerprints"
              >
                <el-icon><CopyDocument /></el-icon>
                <span>一键复制指纹申报信息</span>
              </el-button>
            </div>
            <div class="lic-fp-grid">
              <div class="lic-fp-item">
                <span class="lic-fp-label">主指纹 (FP1)</span>
                <code class="lic-fp-value">{{ detail.fingerprints?.fp1 || '未采集' }}</code>
              </div>
              <div class="lic-fp-item">
                <span class="lic-fp-label">辅指纹 (FP2)</span>
                <code class="lic-fp-value">{{ detail.fingerprints?.fp2 || '未采集' }}</code>
              </div>
            </div>
          </div>

          <!-- 在线续期 / 模块升级面板 -->
          <div class="lic-admin-card">
            <div class="lic-admin-card-head">
              <div class="lic-admin-card-title-group">
                <el-icon class="lic-card-icon"><Document /></el-icon>
                <div>
                  <div class="lic-admin-card-title">在线续期 / 模块升级</div>
                  <div class="lic-admin-card-sub">上传新签发的 .lic 证书文件或粘贴文本，通过验签后即时热更新生效</div>
                </div>
              </div>
              <el-tag
                v-if="detail.onlineRenewSupported === false"
                type="warning"
                size="small"
                effect="light"
              >
                只读挂载
              </el-tag>
              <el-tag
                v-else
                type="success"
                size="small"
                effect="light"
              >
                支持热更新
              </el-tag>
            </div>

            <el-alert
              v-if="detail.onlineRenewSupported === false"
              type="warning"
              show-icon
              :closable="false"
              class="lic-readonly-alert"
              title="当前证书文件或目录为只读挂载（如 Docker :ro），无法在线落盘，请联系运维改为可写挂载或手动替换重启。"
            />

            <el-tabs v-model="renewTab" class="lic-renew-tabs" @tab-change="handleTabChange">
              <el-tab-pane label="上传 .lic 文件" name="file">
                <el-upload
                  ref="uploadRef"
                  class="lic-upload-area"
                  drag
                  action="#"
                  :auto-upload="false"
                  :show-file-list="false"
                  :limit="1"
                  accept=".lic,.txt"
                  :disabled="detail.onlineRenewSupported === false || submitting"
                  :on-change="handleFileChange"
                  :on-exceed="handleFileExceed"
                >
                  <el-icon class="el-icon--upload lic-upload-icon"><UploadFilled /></el-icon>
                  <div class="el-upload__text">
                    拖拽授权文件至此，或 <em>点击选择文件</em>
                  </div>
                  <template #tip>
                    <div class="lic-upload-tip">
                      仅支持 .lic / .txt 格式，文件大小不超过 64 KB（65,536 字节）
                    </div>
                  </template>
                </el-upload>

                <div v-if="selectedFile" class="lic-selected-file">
                  <div class="lic-selected-file-info">
                    <el-icon class="lic-file-badge-icon"><Document /></el-icon>
                    <span class="lic-file-name">{{ selectedFile.name }}</span>
                    <span class="lic-file-size">{{ formatByteSize(selectedFile.size) }}</span>
                  </div>
                  <el-button
                    link
                    type="danger"
                    :disabled="submitting"
                    @click="clearSelectedFile"
                  >
                    移除
                  </el-button>
                </div>

                <div class="lic-renew-actions">
                  <el-button
                    type="primary"
                    :loading="submitting"
                    :disabled="!selectedFile || detail.onlineRenewSupported === false"
                    @click="submitFileRenew"
                  >
                    验证并立即激活
                  </el-button>
                </div>
              </el-tab-pane>

              <el-tab-pane label="粘贴证书文本" name="text">
                <el-input
                  v-model="certText"
                  type="textarea"
                  :rows="5"
                  resize="vertical"
                  class="lic-cert-textarea"
                  :disabled="detail.onlineRenewSupported === false || submitting"
                  placeholder="LOADSIM-LIC-1.K2026A...."
                  @input="renewError = ''"
                />
                <div class="lic-text-meta">
                  <span :class="['lic-size-hint', { 'is-over': certByteLength > MAX_LICENSE_BYTES }]">
                    当前文本大小：{{ certByteLength.toLocaleString() }} / 65,536 字节（64 KB 上限）
                  </span>
                  <el-button
                    v-if="certText"
                    link
                    type="info"
                    :disabled="submitting"
                    @click="clearCertText"
                  >
                    清空文本
                  </el-button>
                </div>
                <div class="lic-renew-actions">
                  <el-button
                    type="primary"
                    :loading="submitting"
                    :disabled="!canSubmitText || detail.onlineRenewSupported === false"
                    @click="submitTextRenew"
                  >
                    验证并立即激活
                  </el-button>
                </div>
              </el-tab-pane>
            </el-tabs>

            <el-alert
              v-if="renewError"
              type="error"
              show-icon
              :title="renewError"
              class="lic-renew-error"
              @close="renewError = ''"
            />
          </div>
        </section>
      </template>

      <el-empty
        v-else-if="!loading && !loadError"
        description="暂无授权信息"
        :image-size="72"
      />
    </div>

    <template #footer>
      <div class="lic-dialog-footer">
        <span class="lic-footer-tip">如遇授权异常或需增购模块，请联系厂商技术支持</span>
        <el-button @click="visible = false">关闭</el-button>
      </div>
    </template>
  </el-dialog>
</template>

<script setup>
import { ref, computed, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  Key,
  Refresh,
  CircleCheckFilled,
  WarningFilled,
  CircleCloseFilled,
  Lock,
  Monitor,
  CopyDocument,
  Document,
  UploadFilled
} from '@element-plus/icons-vue'
import { licenseApi } from '@/api/loadsim'
import { useAuthStore } from '@/store/authStore'
import { useViewport } from '@/composables/useViewport'

const MAX_LICENSE_BYTES = 64 * 1024

const props = defineProps({
  modelValue: {
    type: Boolean,
    default: false
  }
})

const emit = defineEmits(['update:modelValue', 'renewed'])

const authStore = useAuthStore()
const { isPhone } = useViewport()

const visible = computed({
  get: () => props.modelValue,
  set: (val) => emit('update:modelValue', val)
})

const loading = ref(false)
const loadError = ref('')
const detail = ref(null)

const renewTab = ref('file')
const uploadRef = ref(null)
const selectedFile = ref(null)
const certText = ref('')
const submitting = ref(false)
const renewError = ref('')

const utf8Encoder = typeof TextEncoder !== 'undefined' ? new TextEncoder() : null

const getUtf8ByteLength = (str) => {
  if (!str) return 0
  if (utf8Encoder) {
    return utf8Encoder.encode(str).length
  }
  return new Blob([str]).size
}

const certByteLength = computed(() => getUtf8ByteLength(certText.value.trim()))

const canSubmitText = computed(
  () => certByteLength.value > 0 && certByteLength.value <= MAX_LICENSE_BYTES
)

const moduleList = computed(() => (Array.isArray(detail.value?.modules) ? detail.value.modules : []))

const authorizedModuleCount = computed(
  () => moduleList.value.filter((item) => Boolean(item?.authorized)).length
)

const bindModeLabel = computed(() => {
  const mode = String(detail.value?.bindMode || '').toUpperCase()
  if (mode === 'HOST') return '硬件绑定 (HOST)'
  if (mode === 'NONE') return '不限主机 (NONE)'
  return mode || '-'
})

const hasFingerprints = computed(
  () => Boolean(detail.value?.fingerprints?.fp1 || detail.value?.fingerprints?.fp2)
)

const statusMeta = computed(() => {
  const d = detail.value
  if (!d) {
    return {
      kind: 'valid',
      className: 'is-valid',
      tagType: 'info',
      label: '读取中',
      message: '正在获取授权状态信息...',
      daysDisplay: '--',
      daysLabel: '剩余天数'
    }
  }
  if (d.inGrace) {
    const graceDays = Math.max(0, Number(d.graceRemainingDays ?? 0))
    return {
      kind: 'grace',
      className: 'is-grace',
      tagType: 'danger',
      label: '宽限期',
      message: `授权已于 ${d.expireAt || '-'} 到期，当前处于宽限期内（剩余 ${graceDays} 天），请尽快续期以避免核心功能停服。`,
      daysDisplay: String(graceDays),
      daysLabel: '宽限剩余天'
    }
  }
  if (typeof d.remainingDays === 'number' && d.remainingDays <= 30) {
    const rem = Math.max(0, d.remainingDays)
    return {
      kind: 'warning',
      className: 'is-warning',
      tagType: 'warning',
      label: '临期预警',
      message: `授权将于 ${d.expireAt || '-'} 到期，剩余 ${rem} 天，建议提前完成在线续期或联系厂商更换证书。`,
      daysDisplay: String(rem),
      daysLabel: '剩余天数'
    }
  }
  const rem = typeof d.remainingDays === 'number' ? String(Math.max(0, d.remainingDays)) : '--'
  return {
    kind: 'valid',
    className: 'is-valid',
    tagType: 'success',
    label: '正常有效',
    message: `当前企业授权运行正常，有效期至 ${d.expireAt || '-'}，所有已授权模块均可正常使用。`,
    daysDisplay: rem,
    daysLabel: '剩余天数'
  }
})

const formatByteSize = (bytes) => {
  const size = Number(bytes || 0)
  if (size < 1024) return `${size} B`
  return `${(size / 1024).toFixed(2)} KB (${size.toLocaleString()} B)`
}

const clearSelectedFile = () => {
  selectedFile.value = null
  uploadRef.value?.clearFiles?.()
}

const clearCertText = () => {
  certText.value = ''
  renewError.value = ''
}

const resetTransientState = () => {
  renewError.value = ''
  loadError.value = ''
  clearSelectedFile()
  certText.value = ''
}

const handleTabChange = () => {
  renewError.value = ''
}

const validateAndSelectFile = (rawFile) => {
  renewError.value = ''
  if (!rawFile) return
  const lowerName = String(rawFile.name || '').toLowerCase()
  if (!lowerName.endsWith('.lic') && !lowerName.endsWith('.txt')) {
    clearSelectedFile()
    renewError.value = '仅支持上传 .lic 或 .txt 格式的授权证书文件。'
    return
  }
  if (rawFile.size <= 0) {
    clearSelectedFile()
    renewError.value = '所选文件为空，请重新选择有效的授权证书文件。'
    return
  }
  if (rawFile.size > MAX_LICENSE_BYTES) {
    clearSelectedFile()
    renewError.value = `文件大小超出 64 KB 上限（当前 ${formatByteSize(rawFile.size)}）。`
    return
  }
  selectedFile.value = rawFile
}

const handleFileChange = (uploadFile) => {
  validateAndSelectFile(uploadFile?.raw)
}

const handleFileExceed = (files) => {
  uploadRef.value?.clearFiles?.()
  const nextRaw = files && files.length > 0 ? files[0] : null
  validateAndSelectFile(nextRaw)
}

const fetchDetail = async () => {
  loading.value = true
  loadError.value = ''
  try {
    const res = await licenseApi.getDetail()
    detail.value = res?.data || null
  } catch (err) {
    loadError.value = err?.message || '获取系统授权信息失败，请稍后重试。'
  } finally {
    loading.value = false
  }
}

const fallbackCopyText = (text) => {
  const ta = document.createElement('textarea')
  ta.value = text
  ta.setAttribute('readonly', '')
  ta.style.position = 'fixed'
  ta.style.top = '-9999px'
  ta.style.left = '-9999px'
  ta.style.opacity = '0'
  document.body.appendChild(ta)
  ta.focus()
  ta.select()
  let copied = false
  try {
    copied = document.execCommand('copy')
  } catch (_) {
    copied = false
  } finally {
    document.body.removeChild(ta)
  }
  return copied
}

const copyFingerprints = async () => {
  const d = detail.value || {}
  const fp1 = d.fingerprints?.fp1 || '-'
  const fp2 = d.fingerprints?.fp2 || '-'
  const reportText = [
    `授权企业：${d.customer || '-'}`,
    `客户编码：${d.customerCode || '-'}`,
    `当前授权编号：${d.licenseId || '-'}`,
    `硬件指纹 FP1：${fp1}`,
    `硬件指纹 FP2：${fp2}`
  ].join('\n')

  if (navigator.clipboard && typeof navigator.clipboard.writeText === 'function') {
    try {
      await navigator.clipboard.writeText(reportText)
      ElMessage.success('硬件指纹申报信息已复制到剪贴板')
      return
    } catch (_) {
      // 回退到 execCommand
    }
  }
  if (fallbackCopyText(reportText)) {
    ElMessage.success('硬件指纹申报信息已复制到剪贴板')
  } else {
    ElMessage.warning('当前浏览器不支持自动复制，请手动选择指纹文本复制')
  }
}

const handleRenewSuccess = (res) => {
  const updated = res?.data || null
  if (updated) {
    detail.value = updated
  }
  const modCount = Array.isArray(updated?.modules)
    ? updated.modules.filter((m) => Boolean(m?.authorized)).length
    : 0
  const expireText = updated?.expireAt || '-'
  ElMessage.success(`授权已激活生效！新到期日：${expireText}，已授权 ${modCount} 个模块`)
  clearSelectedFile()
  certText.value = ''
  renewError.value = ''
  emit('renewed', updated)
}

const submitFileRenew = async () => {
  if (!selectedFile.value || detail.value?.onlineRenewSupported === false) return
  if (selectedFile.value.size > MAX_LICENSE_BYTES) {
    renewError.value = '授权文件大小超过 64 KB 上限，请检查文件是否正确。'
    return
  }
  submitting.value = true
  renewError.value = ''
  try {
    const fd = new FormData()
    fd.append('file', selectedFile.value)
    const res = await licenseApi.uploadLicense(fd)
    handleRenewSuccess(res)
  } catch (err) {
    // http 拦截器已弹出错误提示，此处仅在面板内展示明确原因，避免重复弹窗轰炸
    renewError.value = err?.message || '授权文件验证或激活失败，请检查证书内容后重试。'
  } finally {
    submitting.value = false
  }
}

const submitTextRenew = async () => {
  const trimmed = certText.value.trim()
  if (!trimmed) {
    renewError.value = '请先粘贴完整的授权证书文本。'
    return
  }
  if (getUtf8ByteLength(trimmed) > MAX_LICENSE_BYTES) {
    renewError.value = '证书文本大小超过 64 KB 上限，请检查是否包含多余内容。'
    return
  }
  if (detail.value?.onlineRenewSupported === false) return

  submitting.value = true
  renewError.value = ''
  try {
    const res = await licenseApi.renewByText(trimmed)
    handleRenewSuccess(res)
  } catch (err) {
    // http 拦截器已弹出错误提示，此处仅在面板内展示明确原因，避免重复弹窗轰炸
    renewError.value = err?.message || '授权文本验证或激活失败，请检查证书内容后重试。'
  } finally {
    submitting.value = false
  }
}

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      resetTransientState()
      fetchDetail()
    }
  },
  { immediate: true }
)
</script>

<style scoped>
.lic-dialog-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding-right: 6px;
}

.lic-dialog-title-group {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.lic-header-icon {
  width: 34px;
  height: 34px;
  border-radius: 10px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  color: #ffffff;
  background: linear-gradient(135deg, #1e3a8a 0%, #2563eb 60%, #0284c7 100%);
  box-shadow: 0 4px 12px rgba(29, 78, 216, 0.28);
}

.lic-title-meta {
  display: flex;
  flex-direction: column;
  min-width: 0;
  line-height: 1.25;
}

.lic-dialog-title {
  font-size: 16px;
  font-weight: 700;
  color: var(--es-text-primary, #0b1730);
}

.lic-dialog-subtitle {
  font-size: 12px;
  color: var(--es-text-muted, #64748b);
  margin-top: 2px;
}

.lic-refresh-btn {
  flex-shrink: 0;
}

.lic-dialog-body {
  display: flex;
  flex-direction: column;
  gap: 18px;
  min-height: 180px;
}

.lic-load-error-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

/* 顶部授权状态卡 */
.lic-status-hero {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 18px;
  padding: 16px 20px;
  border-radius: 14px;
  border: 1px solid rgba(148, 163, 184, 0.24);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.85), 0 6px 20px -8px rgba(15, 23, 42, 0.08);
}

.lic-status-hero.is-valid {
  background: linear-gradient(125deg, rgba(236, 253, 245, 0.92) 0%, rgba(239, 246, 255, 0.88) 100%);
  border-color: rgba(16, 185, 129, 0.34);
}

.lic-status-hero.is-warning {
  background: linear-gradient(125deg, rgba(255, 251, 235, 0.94) 0%, rgba(254, 243, 199, 0.78) 100%);
  border-color: rgba(217, 119, 6, 0.38);
}

.lic-status-hero.is-grace {
  background: linear-gradient(125deg, rgba(254, 242, 242, 0.95) 0%, rgba(254, 226, 226, 0.82) 100%);
  border-color: rgba(220, 38, 38, 0.4);
}

.lic-status-left {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  min-width: 0;
  flex: 1;
}

.lic-status-icon-wrap {
  width: 44px;
  height: 44px;
  border-radius: 12px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  background: rgba(255, 255, 255, 0.82);
  box-shadow: 0 2px 8px rgba(15, 23, 42, 0.06);
}

.is-valid .lic-status-icon-wrap {
  color: #059669;
}

.is-warning .lic-status-icon-wrap {
  color: #d97706;
}

.is-grace .lic-status-icon-wrap {
  color: #dc2626;
}

.lic-status-copy {
  min-width: 0;
  flex: 1;
}

.lic-status-headline {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 5px;
}

.lic-status-tag {
  font-weight: 600;
}

.lic-status-customer {
  font-size: 16px;
  font-weight: 700;
  color: #0b1730;
  word-break: break-word;
}

.lic-status-desc {
  margin: 0;
  font-size: 13px;
  line-height: 1.5;
  color: #334155;
}

.lic-days-badge {
  flex-shrink: 0;
  min-width: 96px;
  padding: 10px 14px;
  border-radius: 12px;
  text-align: center;
  background: rgba(255, 255, 255, 0.84);
  border: 1px solid rgba(255, 255, 255, 0.94);
  box-shadow: 0 4px 12px rgba(15, 23, 42, 0.06);
}

.lic-days-value {
  font-size: 30px;
  font-weight: 800;
  line-height: 1.1;
  font-variant-numeric: tabular-nums;
}

.is-valid .lic-days-value {
  color: #047857;
}

.is-warning .lic-days-value {
  color: #b45309;
}

.is-grace .lic-days-value {
  color: #b91c1c;
}

.lic-days-label {
  margin-top: 4px;
  font-size: 11.5px;
  font-weight: 600;
  color: #64748b;
}

/* 通用分区 */
.lic-section {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.lic-section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.lic-section-pill {
  display: inline-flex;
  align-items: center;
  padding: 2px 10px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 600;
  color: #1e3a8a;
  background: rgba(239, 246, 255, 0.9);
  border: 1px solid rgba(147, 197, 253, 0.55);
}

.lic-section-pill.is-highlight {
  color: #047857;
  background: rgba(236, 253, 245, 0.9);
  border-color: rgba(110, 231, 183, 0.6);
}

.lic-descriptions :deep(.el-descriptions__label) {
  width: 118px;
  font-weight: 600;
  color: #475569;
  background: rgba(241, 245, 249, 0.82) !important;
}

.lic-descriptions :deep(.el-descriptions__content) {
  color: #0b1730;
  background: rgba(255, 255, 255, 0.82) !important;
  word-break: break-word;
}

.lic-desc-strong {
  font-weight: 600;
  color: #0b1730;
}

.lic-mono {
  font-family: var(--es-font-mono, monospace);
  font-size: 12.5px;
  color: #1e293b;
  font-variant-numeric: tabular-nums;
}

/* 6 大商业模块矩阵 */
.lic-modules-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
}

.lic-module-card {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 13px 14px;
  border-radius: 12px;
  border: 1px solid rgba(148, 163, 184, 0.28);
  transition: transform 0.18s ease, box-shadow 0.18s ease, border-color 0.18s ease;
}

.lic-module-card.is-authorized {
  background: linear-gradient(155deg, rgba(255, 255, 255, 0.94) 0%, rgba(239, 246, 255, 0.72) 100%);
  border-color: rgba(59, 130, 246, 0.28);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.95), 0 4px 14px -6px rgba(29, 78, 216, 0.14);
}

.lic-module-card.is-authorized::before {
  content: '';
  position: absolute;
  left: 0;
  top: 10px;
  bottom: 10px;
  width: 3px;
  border-radius: 0 3px 3px 0;
  background: linear-gradient(180deg, #059669 0%, #0891b2 100%);
}

.lic-module-card.is-unauthorized {
  background: rgba(241, 245, 249, 0.65);
  border-style: dashed;
  border-color: rgba(148, 163, 184, 0.42);
  opacity: 0.72;
  filter: grayscale(0.45);
}

.lic-module-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 8px;
}

.lic-module-title-wrap {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.lic-module-name {
  font-size: 13.5px;
  font-weight: 700;
  color: #0b1730;
  line-height: 1.3;
}

.lic-module-code {
  display: inline-block;
  align-self: flex-start;
  padding: 1px 6px;
  border-radius: 5px;
  font-family: var(--es-font-mono, monospace);
  font-size: 11px;
  color: #1e40af;
  background: rgba(219, 234, 254, 0.65);
}

.is-unauthorized .lic-module-code {
  color: #475569;
  background: rgba(226, 232, 240, 0.8);
}

.lic-module-tag {
  flex-shrink: 0;
}

.lic-module-desc {
  margin: 0;
  font-size: 12px;
  line-height: 1.48;
  color: #475569;
}

/* 管理员专属控制台 */
.lic-admin-zone {
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding-top: 4px;
}

.lic-admin-divider {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12.5px;
  font-weight: 700;
  color: #1e3a8a;
  letter-spacing: 0.3px;
}

.lic-admin-divider::after {
  content: '';
  flex: 1;
  height: 1px;
  background: linear-gradient(90deg, rgba(59, 130, 246, 0.32) 0%, rgba(148, 163, 184, 0.12) 100%);
}

.lic-admin-card {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 15px 16px;
  border-radius: 14px;
  background: rgba(248, 251, 255, 0.82);
  border: 1px solid rgba(147, 197, 253, 0.38);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.92);
}

.lic-admin-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.lic-admin-card-title-group {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.lic-card-icon {
  width: 30px;
  height: 30px;
  border-radius: 8px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  color: #1d4ed8;
  background: rgba(219, 234, 254, 0.72);
}

.lic-admin-card-title {
  font-size: 14px;
  font-weight: 700;
  color: #0b1730;
}

.lic-admin-card-sub {
  font-size: 12px;
  color: #64748b;
  margin-top: 1px;
}

.lic-fp-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
}

.lic-fp-item {
  display: flex;
  flex-direction: column;
  gap: 5px;
  padding: 10px 12px;
  border-radius: 10px;
  background: rgba(11, 22, 46, 0.04);
  border: 1px solid rgba(148, 163, 184, 0.25);
}

.lic-fp-label {
  font-size: 11.5px;
  font-weight: 600;
  color: #475569;
}

.lic-fp-value {
  font-family: var(--es-font-mono, monospace);
  font-size: 12.5px;
  line-height: 1.45;
  color: #0f172a;
  word-break: break-all;
  user-select: all;
}

.lic-readonly-alert {
  border-color: rgba(217, 119, 6, 0.35) !important;
}

.lic-renew-tabs :deep(.el-tabs__header) {
  margin-bottom: 12px;
}

.lic-upload-area :deep(.el-upload-dragger) {
  padding: 20px 16px;
  border-radius: 12px;
  background: rgba(255, 255, 255, 0.76);
  border: 1.5px dashed rgba(59, 130, 246, 0.42);
}

.lic-upload-area :deep(.el-upload-dragger:hover) {
  border-color: #1d4ed8;
  background: rgba(239, 246, 255, 0.8);
}

.lic-upload-icon {
  font-size: 36px;
  color: #2563eb;
  margin-bottom: 6px;
}

.lic-upload-tip {
  margin-top: 6px;
  font-size: 12px;
  color: #64748b;
  text-align: center;
}

.lic-selected-file {
  margin-top: 10px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 8px 12px;
  border-radius: 10px;
  background: rgba(239, 246, 255, 0.85);
  border: 1px solid rgba(96, 165, 250, 0.45);
}

.lic-selected-file-info {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  flex-wrap: wrap;
}

.lic-file-badge-icon {
  color: #1d4ed8;
  flex-shrink: 0;
}

.lic-file-name {
  font-size: 13px;
  font-weight: 600;
  color: #0f172a;
  word-break: break-all;
}

.lic-file-size {
  font-family: var(--es-font-mono, monospace);
  font-size: 12px;
  color: #475569;
}

.lic-cert-textarea :deep(.el-textarea__inner) {
  font-family: var(--es-font-mono, monospace);
  font-size: 12.5px;
  line-height: 1.5;
}

.lic-text-meta {
  margin-top: 6px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.lic-size-hint {
  font-size: 12px;
  color: #64748b;
  font-variant-numeric: tabular-nums;
}

.lic-size-hint.is-over {
  color: #dc2626;
  font-weight: 600;
}

.lic-renew-actions {
  margin-top: 12px;
  display: flex;
  justify-content: flex-end;
}

.lic-renew-error {
  margin-top: 4px;
}

.lic-dialog-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.lic-footer-tip {
  font-size: 12px;
  color: #64748b;
}

@media (max-width: 768px) {
  .lic-status-hero {
    flex-direction: column;
    align-items: stretch;
    padding: 14px;
  }

  .lic-days-badge {
    display: flex;
    align-items: baseline;
    justify-content: space-between;
    gap: 10px;
    padding: 8px 14px;
  }

  .lic-days-value {
    font-size: 24px;
  }

  .lic-modules-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .lic-fp-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 520px) {
  .lic-modules-grid {
    grid-template-columns: 1fr;
  }

  .lic-dialog-header {
    padding-right: 4px;
  }

  .lic-dialog-subtitle {
    display: none;
  }
}
</style>

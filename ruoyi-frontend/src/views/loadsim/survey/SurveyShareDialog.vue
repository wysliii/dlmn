<template>
  <el-dialog
    :model-value="modelValue"
    title="分享收资表给业主（免登录填写 · 自动保存）"
    width="620px"
    @update:model-value="emit('update:modelValue', $event)"
    @open="loadConfig"
  >
    <div v-loading="loading">
      <el-alert
        type="info"
        :closable="false"
        show-icon
        style="margin-bottom: 14px"
        :title="`目标项目：${displayProjectName}。业主打开链接后无需登录即可直接填报并实时自动保存。`"
      />

      <!-- 尚未开启分享 -->
      <template v-if="!share.exists">
        <el-form label-width="140px" size="default">
          <el-form-item label="链接有效期">
            <el-radio-group v-model="form.expirePreset">
              <el-radio-button label="7">7 天</el-radio-button>
              <el-radio-button label="30">30 天</el-radio-button>
              <el-radio-button label="90">90 天</el-radio-button>
              <el-radio-button label="0">长期有效</el-radio-button>
            </el-radio-group>
          </el-form-item>
          <el-form-item label="现场照片/附件上传">
            <el-switch
              v-model="form.allowUpload"
              active-text="允许业主上传铭牌/账单照片"
              inactive-text="仅填写表单"
            />
          </el-form-item>
          <el-form-item label="给业主的填写提示">
            <el-input
              v-model="form.remark"
              type="textarea"
              :rows="3"
              maxlength="500"
              show-word-limit
              placeholder="例如：请核对基本概况与近三年水电气暖账单，设备铭牌与屋顶情况可拍照上传。"
            />
          </el-form-item>
        </el-form>
        <div style="text-align: center; margin-top: 12px">
          <el-button type="primary" :loading="saving" @click="handleCreateShare">
            <el-icon><Share /></el-icon> 生成免登录分享链接
          </el-button>
        </div>
      </template>

      <!-- 已生成分享链接 -->
      <template v-else>
        <div class="share-link-box">
          <div class="share-status-row">
            <div style="display: flex; align-items: center; gap: 8px">
              <span style="font-weight: 600; color: #0f172a">专属免登录填报链接</span>
              <el-tag :type="statusTag.type" size="small" effect="dark">{{ statusTag.label }}</el-tag>
            </div>
            <el-button link type="primary" size="small" @click="loadConfig">
              <el-icon><Refresh /></el-icon> 刷新填报动态
            </el-button>
          </div>

          <el-input :model-value="fullShareUrl" readonly size="default" style="margin: 10px 0">
            <template #append>
              <el-button type="primary" @click="copyShareUrl">复制链接</el-button>
            </template>
          </el-input>

          <div class="share-quick-actions">
            <el-button size="small" type="primary" plain @click="copyShareUrl">
              <el-icon><CopyDocument /></el-icon> 复制链接
            </el-button>
            <el-button size="small" type="success" plain @click="copyShareMessage">
              <el-icon><ChatDotRound /></el-icon> 复制转发文案
            </el-button>
            <el-button size="small" plain @click="openPreviewWindow">
              <el-icon><TopRight /></el-icon> 新窗口打开预览
            </el-button>
          </div>
        </div>

        <div class="share-stats-grid">
          <div class="stat-item">
            <div class="stat-lbl">最近访问</div>
            <div class="stat-val">{{ share.lastAccessTime || '暂无' }}</div>
          </div>
          <div class="stat-item">
            <div class="stat-lbl">最近自动保存</div>
            <div class="stat-val">{{ share.lastSaveTime || '暂无' }}</div>
          </div>
          <div class="stat-item">
            <div class="stat-lbl">最近填报人</div>
            <div class="stat-val">{{ share.lastFillerName || '暂无' }}</div>
          </div>
          <div class="stat-item">
            <div class="stat-lbl">累计保存次数</div>
            <div class="stat-val">{{ share.saveCount || 0 }} 次</div>
          </div>
        </div>

        <el-form label-width="140px" size="default" style="margin-top: 14px">
          <el-form-item label="链接访问开关">
            <el-switch
              v-model="form.enabled"
              active-text="开启免登录填写"
              inactive-text="已暂停访问"
              @change="handleQuickToggleEnabled"
            />
          </el-form-item>
          <el-form-item label="现场照片/附件上传">
            <el-switch
              v-model="form.allowUpload"
              active-text="允许业主上传与删除己方附件"
              inactive-text="仅填写表单"
            />
          </el-form-item>
          <el-form-item label="有效期调整">
            <el-select v-model="form.expirePreset" style="width: 100%">
              <el-option :label="keepExpireLabel" value="keep" />
              <el-option label="从现在起 7 天内有效" value="7" />
              <el-option label="从现在起 30 天内有效" value="30" />
              <el-option label="从现在起 90 天内有效" value="90" />
              <el-option label="设为长期有效（永不过期）" value="0" />
            </el-select>
          </el-form-item>
          <el-form-item label="给业主的填写提示">
            <el-input
              v-model="form.remark"
              type="textarea"
              :rows="2"
              maxlength="500"
              show-word-limit
              placeholder="展示在业主填报页顶部的说明"
            />
          </el-form-item>
        </el-form>
      </template>
    </div>

    <template #footer>
      <div class="dialog-footer-bar">
        <el-button
          v-if="share.exists"
          type="danger"
          plain
          :loading="resetting"
          @click="handleResetToken"
        >
          重置链接（作废旧链接）
        </el-button>
        <div style="margin-left: auto; display: flex; gap: 8px">
          <el-button @click="emit('update:modelValue', false)">关闭</el-button>
          <el-button v-if="share.exists" type="primary" :loading="saving" @click="handleSaveConfig">
            保存分享配置
          </el-button>
        </div>
      </div>
    </template>
  </el-dialog>
</template>

<script setup>
import { ref, computed, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { surveyApi } from '@/api/loadsim'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  projectId: { type: Number, default: 0 },
  projectName: { type: String, default: '' }
})

const emit = defineEmits(['update:modelValue'])

const loading = ref(false)
const saving = ref(false)
const resetting = ref(false)
const share = ref({ exists: false })
const form = ref({
  enabled: true,
  allowUpload: true,
  expirePreset: '30',
  remark: ''
})

const displayProjectName = computed(() => share.value.projectName || props.projectName || '当前项目')

const fullShareUrl = computed(() => {
  if (!share.value.shareToken) return ''
  return `${window.location.origin}/survey-share/${share.value.shareToken}`
})

const statusTag = computed(() => {
  if (Number(share.value.enabled) !== 1) return { type: 'info', label: '已暂停关闭' }
  if (share.value.expired) return { type: 'danger', label: '已过期' }
  return { type: 'success', label: '生效中' }
})

const keepExpireLabel = computed(() => {
  if (!share.value.expireTime) return '保持当前有效期（当前：长期有效）'
  return `保持当前有效期（截止：${share.value.expireTime}）`
})

const applyServerShare = (data) => {
  share.value = data || { exists: false }
  if (share.value.exists) {
    form.value = {
      enabled: Number(share.value.enabled) === 1,
      allowUpload: Number(share.value.allowUpload) === 1,
      expirePreset: 'keep',
      remark: share.value.remark || ''
    }
  } else {
    form.value = {
      enabled: true,
      allowUpload: true,
      expirePreset: '30',
      remark: ''
    }
  }
}

const loadConfig = async () => {
  if (!props.projectId) return
  loading.value = true
  try {
    const res = await surveyApi.getShareConfig(props.projectId)
    applyServerShare(res?.data)
  } finally {
    loading.value = false
  }
}

const handleCreateShare = async () => {
  saving.value = true
  try {
    const res = await surveyApi.saveShareConfig({
      projectId: props.projectId,
      enabled: 1,
      allowUpload: form.value.allowUpload ? 1 : 0,
      expireDays: Number(form.value.expirePreset),
      remark: form.value.remark
    })
    applyServerShare(res?.data)
    ElMessage.success('已生成免登录分享链接！')
  } finally {
    saving.value = false
  }
}

const handleSaveConfig = async () => {
  saving.value = true
  try {
    const payload = {
      projectId: props.projectId,
      enabled: form.value.enabled ? 1 : 0,
      allowUpload: form.value.allowUpload ? 1 : 0,
      remark: form.value.remark
    }
    if (form.value.expirePreset !== 'keep') {
      payload.expireDays = Number(form.value.expirePreset)
    }
    const res = await surveyApi.saveShareConfig(payload)
    applyServerShare(res?.data)
    ElMessage.success('分享配置已更新')
  } finally {
    saving.value = false
  }
}

const handleQuickToggleEnabled = async (val) => {
  saving.value = true
  try {
    const res = await surveyApi.saveShareConfig({
      projectId: props.projectId,
      enabled: val ? 1 : 0
    })
    applyServerShare(res?.data)
    ElMessage.success(val ? '已开启免登录填报访问' : '已暂停该分享链接访问')
  } catch (_) {
    form.value.enabled = !val
  } finally {
    saving.value = false
  }
}

const handleResetToken = async () => {
  try {
    await ElMessageBox.confirm(
      '重置后原分享链接将立即失效（已填写的数据不会丢失），需要把新链接重新发送给业主。确认重置吗？',
      '重置分享链接确认',
      { type: 'warning', confirmButtonText: '确认重置', cancelButtonText: '取消' }
    )
    resetting.value = true
    const res = await surveyApi.resetShareToken(props.projectId)
    applyServerShare(res?.data)
    ElMessage.success('已生成全新分享链接，旧链接已失效')
  } catch (_) {
  } finally {
    resetting.value = false
  }
}

const copyText = async (text, successMsg) => {
  if (!text) return
  try {
    if (navigator.clipboard && window.isSecureContext) {
      await navigator.clipboard.writeText(text)
    } else {
      const ta = document.createElement('textarea')
      ta.value = text
      ta.style.position = 'fixed'
      ta.style.left = '-9999px'
      document.body.appendChild(ta)
      ta.focus()
      ta.select()
      const ok = document.execCommand('copy')
      document.body.removeChild(ta)
      if (!ok) throw new Error('copy failed')
    }
    ElMessage.success(successMsg)
  } catch (_) {
    ElMessage.warning('自动复制受浏览器限制，请手动选中链接复制')
  }
}

const copyShareUrl = () => {
  copyText(fullShareUrl.value, '已复制免登录填报链接！')
}

const copyShareMessage = () => {
  const expireText = share.value.expireTime ? `（链接有效期至 ${share.value.expireTime}）` : '（长期有效）'
  const noteText = form.value.remark ? `\n填写说明：${form.value.remark}` : ''
  const msg = `【${displayProjectName.value}】能源费用托管项目调研收资表\n请点击下方链接免登录填写，系统会在您填写后自动保存，支持随时关闭后再次打开继续补充${expireText}：\n${fullShareUrl.value}${noteText}`
  copyText(msg, '已复制微信/钉钉转发文案！')
}

const openPreviewWindow = () => {
  if (fullShareUrl.value) {
    window.open(fullShareUrl.value, '_blank', 'noopener')
  }
}

watch(
  () => props.projectId,
  () => {
    if (props.modelValue) {
      loadConfig()
    }
  }
)
</script>

<style scoped>
.share-link-box {
  background: #f8fafc;
  border: 1px solid #dbe4f0;
  border-radius: 8px;
  padding: 12px 14px;
}
.share-status-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
}
.share-quick-actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}
.share-stats-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 8px;
  margin-top: 12px;
}
.stat-item {
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 6px;
  padding: 8px 10px;
}
.stat-lbl {
  font-size: 11.5px;
  color: #64748b;
}
.stat-val {
  font-size: 12.5px;
  font-weight: 600;
  color: #0f172a;
  margin-top: 3px;
  word-break: break-all;
}
.dialog-footer-bar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  width: 100%;
  gap: 10px;
}
@media (max-width: 640px) {
  .share-stats-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .dialog-footer-bar > div {
    margin-left: 0 !important;
    width: 100%;
    justify-content: flex-end;
    flex-wrap: wrap;
  }
}
</style>

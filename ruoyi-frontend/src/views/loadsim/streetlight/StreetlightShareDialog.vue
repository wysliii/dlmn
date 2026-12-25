<template>
  <el-dialog
    :model-value="modelValue"
    title="微信扫码免登录采集二维码管理（一项目多片区/多队伍）"
    width="900px"
    top="6vh"
    append-to-body
    @update:model-value="emit('update:modelValue', $event)"
    @open="loadShares"
  >
    <div v-loading="loading">
      <el-alert
        type="info"
        :closable="false"
        show-icon
        style="margin-bottom: 12px"
        :title="`当前项目：${projectName || '未命名项目'}。可按片区/外包小组创建多个可独立启停的采集二维码，现场微信扫码输入姓名即可离线采集；外链仅允许改删本机未审核记录。`"
      />

      <!-- 顶部工具条 -->
      <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 10px">
        <el-button type="primary" size="small" @click="openEditor(null)">
          <el-icon><Plus /></el-icon> 新建采集二维码
        </el-button>
        <el-button size="small" @click="loadShares">
          <el-icon><Refresh /></el-icon> 刷新同步进度
        </el-button>
      </div>

      <!-- 二维码列表 -->
      <el-table :data="shares" border stripe size="small" max-height="320">
        <el-table-column prop="shareName" label="二维码名称/队伍" min-width="135" show-overflow-tooltip />
        <el-table-column prop="defaultDistrict" label="默认片区" width="90" show-overflow-tooltip>
          <template #default="{ row }">{{ row.defaultDistrict || '不限' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="78" align="center">
          <template #default="{ row }">
            <el-tag v-if="!row.enabled" type="info" size="small">已停用</el-tag>
            <el-tag v-else-if="row.expired" type="danger" size="small">已过期</el-tag>
            <el-tag v-else type="success" size="small">启用中</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="有效期" width="145" show-overflow-tooltip>
          <template #default="{ row }">{{ row.expireTime || '长期有效' }}</template>
        </el-table-column>
        <el-table-column label="采集进度(箱/杆/同步)" width="148" align="center">
          <template #default="{ row }">
            <span>{{ row.cabinetCount || 0 }} / {{ row.poleCount || 0 }} / {{ row.syncCount || 0 }}次</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="215">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="showQrPreview(row)">二维码</el-button>
            <el-button link type="primary" size="small" @click="copyLink(row)">复制链接</el-button>
            <el-button link type="warning" size="small" @click="openEditor(row)">配置</el-button>
            <el-button link type="danger" size="small" @click="handleResetToken(row)">重置</el-button>
            <el-button link type="danger" size="small" @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <!-- 二维码海报预览区 -->
      <div v-if="activeQrShare" class="qr-preview-panel">
        <div class="qr-left">
          <img v-if="qrDataUrl" :src="qrDataUrl" alt="微信扫码采集二维码" class="qr-img" />
        </div>
        <div class="qr-right">
          <div class="qr-title">
            {{ activeQrShare.shareName }}
            <el-tag v-if="activeQrShare.defaultDistrict" size="small" type="primary" style="margin-left: 6px">
              默认片区：{{ activeQrShare.defaultDistrict }}
            </el-tag>
          </div>
          <el-input :model-value="buildShareUrl(activeQrShare)" readonly size="small" style="margin: 8px 0">
            <template #append>
              <el-button @click="copyLink(activeQrShare)">复制</el-button>
            </template>
          </el-input>
          <div style="display: flex; gap: 8px; flex-wrap: wrap">
            <el-button type="primary" size="small" @click="downloadQrPoster(activeQrShare)">
              <el-icon><Download /></el-icon> 下载微信群转发二维码海报
            </el-button>
            <el-button type="success" size="small" plain @click="openMobilePreview(activeQrShare)">
              <el-icon><Iphone /></el-icon> 新窗口模拟打开手机端
            </el-button>
          </div>
          <div class="qr-hint">
            提示：手机微信调用 GPS 定位需通过 HTTPS 域名访问；现场弱网时自动离线缓存至浏览器本地，有网一键同步。
          </div>
        </div>
      </div>

      <!-- 新建/编辑配置表单 -->
      <el-dialog
        v-model="editorVisible"
        :title="editForm.shareId ? '编辑采集二维码配置' : '新建采集二维码'"
        width="500px"
        append-to-body
      >
        <el-form label-width="110px" size="default">
          <el-form-item label="二维码名称" required>
            <el-input v-model="editForm.shareName" maxlength="100" placeholder="例如：城东一队路灯普查码" />
          </el-form-item>
          <el-form-item label="默认片区">
            <el-input v-model="editForm.defaultDistrict" maxlength="64" placeholder="例如：城东街道（扫码后自动带入）" />
          </el-form-item>
          <el-form-item label="有效期">
            <el-radio-group v-model="editForm.expireDays">
              <el-radio-button v-if="editForm.shareId" :value="-1">保持原有效期</el-radio-button>
              <el-radio-button :value="7">7天</el-radio-button>
              <el-radio-button :value="30">30天</el-radio-button>
              <el-radio-button :value="90">90天</el-radio-button>
              <el-radio-button :value="0">长期有效</el-radio-button>
            </el-radio-group>
          </el-form-item>
          <el-form-item label="启用状态">
            <el-switch v-model="editForm.enabledBool" active-text="启用" inactive-text="停用" />
          </el-form-item>
          <el-form-item label="允许拍传照片">
            <el-switch v-model="editForm.allowUploadBool" active-text="允许" inactive-text="禁止" />
          </el-form-item>
          <el-form-item label="现场注意事项">
            <el-input
              v-model="editForm.remark"
              type="textarea"
              :rows="3"
              maxlength="500"
              placeholder="例如：请优先全量开箱拍摄配电箱内部及电表户号，灯杆按道路逐杆连拍。"
            />
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button @click="editorVisible = false">取消</el-button>
          <el-button type="primary" :loading="saving" @click="submitEditor">保存</el-button>
        </template>
      </el-dialog>
    </div>
  </el-dialog>
</template>

<script setup>
import { ref, reactive } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import QRCode from 'qrcode'
import { streetlightApi } from '@/api/streetlight'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  projectId: { type: [Number, String], default: null },
  projectName: { type: String, default: '' }
})

const emit = defineEmits(['update:modelValue'])

const loading = ref(false)
const saving = ref(false)
const shares = ref([])
const activeQrShare = ref(null)
const qrDataUrl = ref('')

const editorVisible = ref(false)
const editForm = reactive({
  shareId: null,
  shareName: '',
  defaultDistrict: '',
  expireDays: 30,
  enabledBool: true,
  allowUploadBool: true,
  remark: ''
})

const buildShareUrl = (row) => `${window.location.origin}/streetlight-share/${row.shareToken}`

const loadShares = async () => {
  if (!props.projectId) return
  loading.value = true
  try {
    const res = await streetlightApi.listShares(props.projectId)
    shares.value = res?.data || []
    if (shares.value.length > 0) {
      const keep = activeQrShare.value
        ? shares.value.find((s) => s.shareId === activeQrShare.value.shareId)
        : null
      await showQrPreview(keep || shares.value[0])
    } else {
      activeQrShare.value = null
      qrDataUrl.value = ''
    }
  } finally {
    loading.value = false
  }
}

const showQrPreview = async (row) => {
  activeQrShare.value = row
  try {
    qrDataUrl.value = await QRCode.toDataURL(buildShareUrl(row), {
      width: 240,
      margin: 2,
      color: { dark: '#0f172a', light: '#ffffff' }
    })
  } catch (e) {
    ElMessage.error('生成二维码失败：' + (e?.message || '未知错误'))
  }
}

const openEditor = (row) => {
  if (row) {
    editForm.shareId = row.shareId
    editForm.shareName = row.shareName || ''
    editForm.defaultDistrict = row.defaultDistrict || ''
    editForm.expireDays = -1
    editForm.enabledBool = Boolean(row.enabled)
    editForm.allowUploadBool = Boolean(row.allowUpload)
    editForm.remark = row.remark || ''
  } else {
    editForm.shareId = null
    editForm.shareName = `${props.projectName || '路灯普查'}-外勤采集码`
    editForm.defaultDistrict = ''
    editForm.expireDays = 30
    editForm.enabledBool = true
    editForm.allowUploadBool = true
    editForm.remark = ''
  }
  editorVisible.value = true
}

const submitEditor = async () => {
  if (!editForm.shareName.trim()) {
    ElMessage.warning('请填写二维码名称')
    return
  }
  saving.value = true
  try {
    const payload = {
      projectId: props.projectId,
      shareId: editForm.shareId,
      shareName: editForm.shareName.trim(),
      defaultDistrict: editForm.defaultDistrict.trim(),
      enabled: editForm.enabledBool ? 1 : 0,
      allowUpload: editForm.allowUploadBool ? 1 : 0,
      remark: editForm.remark.trim()
    }
    if (editForm.expireDays >= 0) {
      payload.expireDays = editForm.expireDays
    }
    const res = await streetlightApi.saveShare(payload)
    ElMessage.success(res?.msg || '保存成功')
    editorVisible.value = false
    await loadShares()
    if (res?.data) {
      await showQrPreview(res.data)
    }
  } finally {
    saving.value = false
  }
}

const copyLink = async (row) => {
  const url = buildShareUrl(row)
  try {
    await navigator.clipboard.writeText(url)
    ElMessage.success('已复制免登录采集链接')
  } catch (_) {
    ElMessage.info(`请手动复制：${url}`)
  }
}

const openMobilePreview = (row) => {
  window.open(buildShareUrl(row), '_blank', 'noopener,noreferrer')
}

const downloadQrPoster = async (row) => {
  try {
    const qrUrl = await QRCode.toDataURL(buildShareUrl(row), {
      width: 360,
      margin: 2,
      color: { dark: '#0f172a', light: '#ffffff' }
    })
    const img = new Image()
    img.onload = () => {
      const canvas = document.createElement('canvas')
      canvas.width = 460
      canvas.height = 560
      const ctx = canvas.getContext('2d')
      ctx.fillStyle = '#ffffff'
      ctx.fillRect(0, 0, canvas.width, canvas.height)
      ctx.fillStyle = '#0f172a'
      ctx.fillRect(0, 0, canvas.width, 96)
      ctx.fillStyle = '#ffffff'
      ctx.font = 'bold 20px "Microsoft YaHei", sans-serif'
      ctx.textAlign = 'center'
      ctx.fillText('市政路灯现场普查采集码', 230, 42)
      ctx.fillStyle = '#93c5fd'
      ctx.font = '14px "Microsoft YaHei", sans-serif'
      ctx.fillText(`${props.projectName || ''} · ${row.shareName}`, 230, 74, 420)
      ctx.drawImage(img, 50, 114, 360, 360)
      ctx.fillStyle = '#334155'
      ctx.font = 'bold 15px "Microsoft YaHei", sans-serif'
      ctx.fillText(row.defaultDistrict ? `默认片区：${row.defaultDistrict}` : '微信扫一扫 · 免登录直接开工', 230, 505)
      ctx.fillStyle = '#64748b'
      ctx.font = '12px "Microsoft YaHei", sans-serif'
      ctx.fillText('支持弱网离线缓存 · 拍照自动加经纬度水印', 230, 534)

      const a = document.createElement('a')
      a.href = canvas.toDataURL('image/png')
      a.download = `路灯普查二维码_${row.shareName}.png`
      a.click()
    }
    img.src = qrUrl
  } catch (e) {
    ElMessage.error('生成二维码海报失败')
  }
}

const handleResetToken = async (row) => {
  try {
    await ElMessageBox.confirm(`重置【${row.shareName}】令牌后，旧二维码将立即作废！确认继续？`, '重置令牌确认', {
      type: 'warning'
    })
  } catch {
    return
  }
  await streetlightApi.resetShareToken(props.projectId, row.shareId)
  ElMessage.success('令牌已重置，旧二维码已作废')
  await loadShares()
}

const handleDelete = async (row) => {
  try {
    await ElMessageBox.confirm(`确认删除采集二维码【${row.shareName}】？（已同步的数据不会删除）`, '删除确认', {
      type: 'warning'
    })
  } catch {
    return
  }
  await streetlightApi.deleteShare(props.projectId, row.shareId)
  ElMessage.success('已删除')
  await loadShares()
}
</script>

<style scoped>
.qr-preview-panel {
  margin-top: 14px;
  padding: 14px;
  border-radius: 10px;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  display: flex;
  gap: 16px;
  align-items: center;
}
.qr-left {
  flex-shrink: 0;
  background: #fff;
  padding: 6px;
  border-radius: 8px;
  border: 1px solid #e2e8f0;
}
.qr-img {
  width: 156px;
  height: 156px;
  display: block;
}
.qr-right {
  flex: 1;
  min-width: 0;
}
.qr-title {
  font-size: 15px;
  font-weight: 700;
  color: #0f172a;
}
.qr-hint {
  margin-top: 10px;
  font-size: 12px;
  color: #64748b;
  line-height: 1.5;
}
@media (max-width: 640px) {
  .qr-preview-panel {
    flex-direction: column;
    align-items: center;
    padding: 12px;
  }
  .qr-right {
    width: 100%;
  }
}
</style>

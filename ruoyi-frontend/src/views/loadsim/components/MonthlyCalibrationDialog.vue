<template>
  <el-dialog
    v-model="visible"
    title="月度电量校准与基荷保留配置（供电局账单对齐）"
    width="980px"
    top="4vh"
    destroy-on-close
  >
    <el-alert type="info" :closable="false" show-icon style="margin-bottom: 14px">
      <template #title>
        <span>
          支持填报 1–12 月供电局账单电量（kWh）。采用<strong>保留基荷模式</strong>时，系统将自动识别夜间/低谷基荷底盘并保持不变，仅缩放温敏/占用增量负荷；手动录入日（MANUAL）始终豁免缩放。
        </span>
      </template>
    </el-alert>

    <!-- 1. 校准模式与固定基荷配置 -->
    <el-form :inline="true" size="default" style="margin-bottom: 10px">
      <el-form-item label="校准模式">
        <el-select v-model="localMode" :disabled="!canEdit" style="width: 300px">
          <el-option
            v-for="opt in CALIBRATION_MODE_OPTIONS"
            :key="opt.value"
            :label="opt.label"
            :value="opt.value"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="固定基荷功率 (kW)">
        <el-input-number
          v-model="localFixedBaseload"
          :disabled="!canEdit || localMode !== 'BASELOAD_PRESERVING'"
          :min="0"
          :precision="2"
          :controls="false"
          placeholder="留空自动按夜间低谷估算"
          style="width: 175px"
        />
      </el-form-item>
      <el-form-item label="全年总电量兜底 (kWh)">
        <el-input-number
          v-model="localAnnualEnergy"
          :disabled="!canEdit"
          :min="0"
          :precision="2"
          :controls="false"
          placeholder="选填（仅用于未填月份）"
          style="width: 175px"
        />
      </el-form-item>
    </el-form>

    <!-- 2. 收资表带入与 Excel 粘贴工具条 -->
    <div class="toolbar-box">
      <div class="toolbar-left">
        <template v-if="surveyMonthlyBills && surveyMonthlyBills.length > 0">
          <span class="toolbar-label">收资表账单：</span>
          <el-select v-model="selectedSurveyYear" size="small" style="width: 155px">
            <el-option
              v-for="b in surveyMonthlyBills"
              :key="b.year"
              :label="`${b.year}年 (${b.filledMonths}个月)`"
              :value="b.year"
            />
          </el-select>
          <el-button type="success" size="small" plain :disabled="!canEdit" @click="applySurveyBill">
            从收资表一键带入 (已换算kWh)
          </el-button>
        </template>
        <span v-else class="toolbar-muted">项目收资表暂未填报逐月用电量，可直接下方录入或粘贴 Excel</span>
      </div>
      <div class="toolbar-right">
        <el-button size="small" type="primary" plain :disabled="!canEdit" @click="showPasteBox = !showPasteBox">
          {{ showPasteBox ? '收起粘贴框' : '粘贴 Excel 12月数据' }}
        </el-button>
        <el-button size="small" type="danger" plain :disabled="!canEdit" @click="clearMonthly">
          清空月度
        </el-button>
      </div>
    </div>

    <div v-if="showPasteBox" class="paste-box">
      <div style="display: flex; align-items: center; gap: 10px; margin-bottom: 8px; flex-wrap: wrap">
        <span style="font-size: 12px; color: #606266">粘贴单位：</span>
        <el-radio-group v-model="pasteUnit" size="small">
          <el-radio-button label="KWH">kWh (度)</el-radio-button>
          <el-radio-button label="WAN_KWH">万 kWh</el-radio-button>
        </el-radio-group>
        <span style="font-size: 12px; color: #909399">
          支持从 Excel 直接复制 1 行或 1 列 12 个月数值（自动忽略“1月”等文字表头）
        </span>
      </div>
      <el-input
        v-model="pasteText"
        type="textarea"
        :rows="2"
        placeholder="示例：12.5  10.8  11.2  ..."
      />
      <div style="margin-top: 8px; text-align: right">
        <el-button size="small" type="primary" @click="applyPastedText">解析并填入 1–12 月</el-button>
      </div>
    </div>

    <!-- 3. 12个月电量输入网格 -->
    <div class="month-grid">
      <div v-for="m in 12" :key="m" class="month-cell">
        <div class="month-cell-label">{{ m }} 月 (kWh)</div>
        <el-input-number
          v-model="localMonthly[m - 1]"
          :disabled="!canEdit"
          :min="0"
          :precision="2"
          :controls="false"
          size="small"
          placeholder="留空不强制"
          style="width: 100%"
        />
      </div>
    </div>

    <div class="summary-bar">
      <span>
        已填月份：<strong>{{ monthlySummary.filledCount }} / 12</strong> 个月，
        月度合计：<strong>{{ monthlySummary.totalKwh.toLocaleString('zh-CN', { maximumFractionDigits: 2 }) }}</strong> kWh
      </span>
      <span v-if="localAnnualEnergy > 0" style="color: #606266">
        全年兜底目标：<strong>{{ Number(localAnnualEnergy).toLocaleString('zh-CN', { maximumFractionDigits: 2 }) }}</strong> kWh
      </span>
    </div>

    <!-- 4. 最近一次校准前后逐月审计表 -->
    <template v-if="lastCalibrationSummary && lastCalibrationSummary.calibrationType && lastCalibrationSummary.calibrationType !== 'NONE'">
      <el-divider content-position="left">
        最近一次校准前后对比摘要（{{ lastCalibrationSummary.calibrationType }} · 校准前 {{ formatNum(lastCalibrationSummary.totalBeforeEnergyKwh) }} kWh → 校准后 {{ formatNum(lastCalibrationSummary.totalAfterEnergyKwh) }} kWh）
      </el-divider>
      <el-alert
        v-if="lastCalibrationSummary.warnings && lastCalibrationSummary.warnings.length > 0"
        type="warning"
        :closable="false"
        show-icon
        style="margin-bottom: 10px"
        title="校准降级与护栏提示"
      >
        <ul style="margin: 2px 0 0 0; padding-left: 18px; font-size: 12px">
          <li v-for="(w, i) in lastCalibrationSummary.warnings" :key="i">{{ w }}</li>
        </ul>
      </el-alert>
      <el-table :data="lastCalibrationSummary.months || []" border stripe size="small" max-height="240">
        <el-table-column prop="month" label="月份" width="60" align="center">
          <template #default="{ row }">{{ row.month }}月</template>
        </el-table-column>
        <el-table-column label="目标电量(kWh)" width="115" align="right">
          <template #default="{ row }">{{ row.targetEnergyKwh != null ? formatNum(row.targetEnergyKwh) : '--' }}</template>
        </el-table-column>
        <el-table-column label="校准前(kWh)" width="110" align="right">
          <template #default="{ row }">{{ formatNum(row.beforeEnergyKwh) }}</template>
        </el-table-column>
        <el-table-column label="校准后(kWh)" width="110" align="right">
          <template #default="{ row }">
            <span style="font-weight: 700; color: var(--es-primary)">{{ formatNum(row.afterEnergyKwh) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="估算基荷(kW)" width="105" align="right">
          <template #default="{ row }">{{ row.estimatedBaseloadKw != null ? formatNum(row.estimatedBaseloadKw) : '--' }}</template>
        </el-table-column>
        <el-table-column label="缩放系数" width="85" align="right">
          <template #default="{ row }">{{ row.variableScaleFactor != null ? `${Number(row.variableScaleFactor).toFixed(3)}×` : '--' }}</template>
        </el-table-column>
        <el-table-column label="执行方式" width="120" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.appliedMode === 'BASELOAD_PRESERVING'" type="success" size="small">保留基荷</el-tag>
            <el-tag v-else-if="row.appliedMode === 'PROPORTIONAL_FALLBACK'" type="warning" size="small">护栏降级等比</el-tag>
            <el-tag v-else-if="row.appliedMode === 'PROPORTIONAL'" type="primary" size="small">整体等比</el-tag>
            <el-tag v-else type="info" size="small">{{ row.appliedMode || '未调整' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="note" label="说明" min-width="180" show-overflow-tooltip />
      </el-table>
    </template>

    <template #footer>
      <div style="display: flex; justify-content: flex-end; gap: 10px; flex-wrap: wrap">
        <el-button @click="visible = false">取消</el-button>
        <el-button v-if="canEdit" :loading="saving" @click="handleSave(false)">仅保存配置</el-button>
        <el-button v-if="canEdit" type="primary" :loading="saving" @click="handleSave(true)">
          保存并重新生成 8760
        </el-button>
      </div>
    </template>
  </el-dialog>
</template>

<script setup>
import { ref, computed } from 'vue'
import { ElMessage } from 'element-plus'
import {
  CALIBRATION_MODE_OPTIONS,
  createEmptyMonthlyArray,
  mapToMonthlyArray,
  monthlyArrayToMap,
  sumMonthlyTargets,
  parsePastedMonthlyText
} from '@/utils/monthlyCalibrationUtils'

const props = defineProps({
  canEdit: { type: Boolean, default: false },
  surveyMonthlyBills: { type: Array, default: () => [] },
  lastCalibrationSummary: { type: Object, default: null }
})

const emit = defineEmits(['save-config', 'save-and-generate'])

const visible = ref(false)
const saving = ref(false)
const localMode = ref('BASELOAD_PRESERVING')
const localFixedBaseload = ref(undefined)
const localAnnualEnergy = ref(undefined)
const localMonthly = ref(createEmptyMonthlyArray())
const selectedSurveyYear = ref('')
const showPasteBox = ref(false)
const pasteUnit = ref('KWH')
const pasteText = ref('')

const monthlySummary = computed(() => sumMonthlyTargets(localMonthly.value))

const formatNum = (val) => {
  if (val === null || val === undefined || !Number.isFinite(Number(val))) return '--'
  return Number(val).toFixed(2)
}

const open = (currentForm = {}) => {
  localMode.value = currentForm.calibrationMode || 'BASELOAD_PRESERVING'
  localFixedBaseload.value =
    currentForm.fixedBaseloadKw !== null && currentForm.fixedBaseloadKw !== undefined
      ? Number(currentForm.fixedBaseloadKw)
      : undefined
  localAnnualEnergy.value =
    currentForm.targetAnnualEnergy !== null && currentForm.targetAnnualEnergy !== undefined && Number(currentForm.targetAnnualEnergy) > 0
      ? Number(currentForm.targetAnnualEnergy)
      : undefined
  localMonthly.value = mapToMonthlyArray(currentForm.monthlyTargetEnergies)
  if (props.surveyMonthlyBills && props.surveyMonthlyBills.length > 0) {
    selectedSurveyYear.value = props.surveyMonthlyBills[0].year
  } else {
    selectedSurveyYear.value = ''
  }
  showPasteBox.value = false
  pasteText.value = ''
  visible.value = true
}

const applySurveyBill = () => {
  const bill = (props.surveyMonthlyBills || []).find((b) => String(b.year) === String(selectedSurveyYear.value))
  if (!bill) {
    ElMessage.warning('未找到所选年份的收资表月度电量数据')
    return
  }
  localMonthly.value = mapToMonthlyArray(bill.monthlyKwhs)
  if (bill.annualKwh && Number(bill.annualKwh) > 0 && monthlySummary.value.filledCount < 12) {
    localAnnualEnergy.value = Number(bill.annualKwh)
  }
  ElMessage.success(`已带入 ${bill.year} 年收资表 ${monthlySummary.value.filledCount} 个月用电量（已由万kWh自动换算为kWh）`)
}

const applyPastedText = () => {
  const { values, parsedCount } = parsePastedMonthlyText(pasteText.value, pasteUnit.value)
  if (parsedCount === 0) {
    ElMessage.warning('未能从粘贴文本中识别出有效的正数电量，请检查格式')
    return
  }
  localMonthly.value = values
  showPasteBox.value = false
  ElMessage.success(`已解析并填入 ${parsedCount} 个月的目标电量`)
}

const clearMonthly = () => {
  localMonthly.value = createEmptyMonthlyArray()
}

const buildPayload = () => ({
  monthlyTargetEnergies: monthlyArrayToMap(localMonthly.value),
  targetAnnualEnergy: localAnnualEnergy.value > 0 ? Number(localAnnualEnergy.value) : null,
  calibrationMode: localMode.value || 'BASELOAD_PRESERVING',
  fixedBaseloadKw:
    localFixedBaseload.value !== null && localFixedBaseload.value !== undefined && localFixedBaseload.value >= 0
      ? Number(localFixedBaseload.value)
      : null
})

const handleSave = (andGenerate) => {
  const payload = buildPayload()
  visible.value = false
  emit(andGenerate ? 'save-and-generate' : 'save-config', payload)
}

defineExpose({ open })
</script>

<style scoped>
.toolbar-box {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  padding: 10px 12px;
  background: #f5f7fa;
  border-radius: 6px;
  margin-bottom: 12px;
}
.toolbar-left,
.toolbar-right {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.toolbar-label {
  font-size: 13px;
  font-weight: 600;
  color: #303133;
}
.toolbar-muted {
  font-size: 12px;
  color: #909399;
}
.paste-box {
  padding: 10px 12px;
  border: 1px dashed #409eff;
  border-radius: 6px;
  margin-bottom: 12px;
  background: #ecf5ff55;
}
.month-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
  margin-bottom: 12px;
}
.month-cell {
  border: 1px solid #ebeef5;
  border-radius: 6px;
  padding: 8px 10px;
  background: #fff;
}
.month-cell-label {
  font-size: 12px;
  color: #606266;
  margin-bottom: 4px;
  font-weight: 600;
}
.summary-bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  font-size: 13px;
  padding: 8px 12px;
  background: #f0f9eb;
  border-radius: 6px;
  margin-bottom: 8px;
}
@media (max-width: 768px) {
  .month-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .toolbar-left,
  .toolbar-right {
    width: 100%;
  }
  .toolbar-left .el-select {
    width: 100% !important;
  }
}
</style>

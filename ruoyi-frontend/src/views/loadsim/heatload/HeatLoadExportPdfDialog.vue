<template>
  <el-dialog
    :model-value="visible"
    title="导出《供暖设计热负荷计算书》标准 A4 PDF"
    width="560px"
    destroy-on-close
    @update:model-value="$emit('update:visible', $event)"
  >
    <el-form :model="form" label-width="115px" size="small">
      <el-form-item label="输出工况">
        <el-radio-group v-model="form.scenarioKey">
          <el-radio-button label="BASELINE">现状基准工况</el-radio-button>
          <el-radio-button v-if="retrofitEnabled" label="RETROFIT">节能改造后工况</el-radio-button>
        </el-radio-group>
      </el-form-item>
      <el-form-item label="工程名称">
        <el-input v-model="form.reportMeta.projectTitle" placeholder="默认取当前项目名称" />
      </el-form-item>
      <el-form-item label="建设单位">
        <el-input v-model="form.reportMeta.builderUnit" placeholder="选填，将打印在抬头建设单位栏" />
      </el-form-item>
      <el-form-item label="计算阶段">
        <el-input v-model="form.reportMeta.calcStage" placeholder="方案设计" />
      </el-form-item>
      <el-row :gutter="10">
        <el-col :xs="24" :sm="12">
          <el-form-item label="计算人" label-width="115px">
            <el-input v-model="form.reportMeta.calculatorName" placeholder="选填" />
          </el-form-item>
        </el-col>
        <el-col :xs="24" :sm="12">
          <el-form-item label="校核人" label-width="72px">
            <el-input v-model="form.reportMeta.checkerName" placeholder="选填" />
          </el-form-item>
        </el-col>
      </el-row>
      <el-row :gutter="10">
        <el-col :xs="24" :sm="12">
          <el-form-item label="审核人" label-width="115px">
            <el-input v-model="form.reportMeta.reviewerName" placeholder="选填" />
          </el-form-item>
        </el-col>
        <el-col :xs="24" :sm="12">
          <el-form-item label="设计单位" label-width="72px">
            <el-input v-model="form.reportMeta.designOrgName" placeholder="选填" />
          </el-form-item>
        </el-col>
      </el-row>
      <el-form-item label="附带附录页">
        <div style="display: flex; flex-direction: column; gap: 6px">
          <el-checkbox v-model="form.includeParamAppendix">附第 2 页：热区几何、围护 U 值与冷风渗透计算参数明细</el-checkbox>
          <el-checkbox v-if="retrofitEnabled" v-model="form.includeComparison">附对比页：现状基准 vs 围护节能改造后负荷对比表</el-checkbox>
        </div>
      </el-form-item>
    </el-form>

    <template #footer>
      <el-button @click="$emit('update:visible', false)">取消</el-button>
      <el-button type="primary" :loading="exporting" @click="handleExport">
        <el-icon><Download /></el-icon> 一键下载标准 A4 PDF
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { reactive, watch } from 'vue'

const props = defineProps({
  visible: { type: Boolean, default: false },
  retrofitEnabled: { type: Boolean, default: false },
  activeScenario: { type: String, default: 'BASELINE' },
  reportMeta: { type: Object, default: () => ({}) },
  defaultProjectName: { type: String, default: '' },
  exporting: { type: Boolean, default: false }
})

const emit = defineEmits(['update:visible', 'confirm'])

const form = reactive({
  scenarioKey: 'BASELINE',
  includeParamAppendix: true,
  includeComparison: false,
  reportMeta: {
    projectTitle: '',
    builderUnit: '',
    calcStage: '方案设计',
    calculatorName: '',
    checkerName: '',
    reviewerName: '',
    designOrgName: ''
  }
})

watch(() => props.visible, (v) => {
  if (!v) return
  form.scenarioKey = props.activeScenario || 'BASELINE'
  form.includeComparison = Boolean(props.retrofitEnabled)
  form.reportMeta.projectTitle = props.reportMeta?.projectTitle || props.defaultProjectName || ''
  form.reportMeta.builderUnit = props.reportMeta?.builderUnit || ''
  form.reportMeta.calcStage = props.reportMeta?.calcStage || '方案设计'
  form.reportMeta.calculatorName = props.reportMeta?.calculatorName || ''
  form.reportMeta.checkerName = props.reportMeta?.checkerName || ''
  form.reportMeta.reviewerName = props.reportMeta?.reviewerName || ''
  form.reportMeta.designOrgName = props.reportMeta?.designOrgName || ''
})

function handleExport() {
  emit('confirm', {
    scenarioKey: form.scenarioKey,
    includeParamAppendix: form.includeParamAppendix,
    includeComparison: form.includeComparison,
    reportMeta: { ...form.reportMeta }
  })
}
</script>

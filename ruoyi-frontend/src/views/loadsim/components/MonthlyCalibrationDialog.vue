<template>
  <el-dialog
    v-model="visible"
    title="电量联合校准配置（多年度分月账单 + 典型日单日总用电量 · 支持多表号分表合算）"
    width="1120px"
    top="3vh"
    destroy-on-close
  >
    <!-- 顶部口径切换与校准策略行 -->
    <div class="mode-switch-bar">
      <div class="mode-switch-left">
        <span class="mode-switch-label">录入与合表方式：</span>
        <el-radio-group v-model="localMultiMeterEnabled" :disabled="!canEdit" size="default" @change="onMultiModeChange">
          <el-radio-button :label="false">单总表口径</el-radio-button>
          <el-radio-button :label="true">多表号分表校准 → 逐时合表</el-radio-button>
        </el-radio-group>
        <el-tag v-if="rawDataYears && rawDataYears.length > 0" type="success" size="small" effect="plain">
          已导入实测24h年份：{{ rawDataYears.join('、') }}年
        </el-tag>
      </div>
      <div class="mode-switch-right">
        <el-select v-model="localMode" :disabled="!canEdit" size="default" style="width: 265px">
          <el-option
            v-for="opt in CALIBRATION_MODE_OPTIONS"
            :key="opt.value"
            :label="opt.label"
            :value="opt.value"
          />
        </el-select>
      </div>
    </div>

    <!-- 多年度单月合成规则 & 跨年日历口径行 -->
    <div class="history-rule-bar">
      <div class="history-rule-item">
        <span class="rule-label">多年度单月合成规则：</span>
        <el-select v-model="localMonthlyAggRule" :disabled="!canEdit" size="small" style="width: 250px">
          <el-option
            v-for="opt in MONTHLY_AGG_RULE_OPTIONS"
            :key="opt.value"
            :label="opt.label"
            :value="opt.value"
          />
        </el-select>
        <el-select
          v-if="localMonthlyAggRule === 'SINGLE_YEAR'"
          v-model="localMonthlySourceYear"
          :disabled="!canEdit"
          size="small"
          placeholder="选择基准年"
          style="width: 112px"
        >
          <el-option v-for="y in selectableSourceYears" :key="y" :label="`${y}年`" :value="y" />
        </el-select>
      </div>
      <div class="history-rule-item">
        <span class="rule-label">跨年日历口径（映射至 {{ simYear }} 年）：</span>
        <el-select v-model="localCrossYearAdjust" :disabled="!canEdit" size="small" style="width: 240px">
          <el-option
            v-for="opt in CROSS_YEAR_ADJUST_OPTIONS"
            :key="opt.value"
            :label="opt.label"
            :value="opt.value"
          />
        </el-select>
        <el-tooltip
          content="若账单来自2025年或2024闰年，选【直接沿用原值】保证逐月与历史账单分毫不差；选【按目标年日历折算】将自动修正闰年2月29天及2025/2026春节跨月工作日差异"
          placement="top"
        >
          <el-tag size="small" type="info" effect="plain" style="cursor: help">说明</el-tag>
        </el-tooltip>
      </div>
    </div>

    <el-alert
      v-if="localMultiMeterEnabled"
      type="info"
      :closable="false"
      show-icon
      style="margin-bottom: 10px"
    >
      <template #title>
        <span>
          <strong>多表号分表独立校准后逐时累加：</strong>支持按表号分别录入 2023/2024/2025/2026 等多年度单月电量与典型日单日总用电量（各表年份、典型日日期可不一致），系统按上方规则逐表合成目标并独立校准出 8760 后逐时相加。
        </span>
      </template>
    </el-alert>
    <el-alert
      v-else-if="!hasCleanHourlyData"
      type="success"
      :closable="false"
      show-icon
      style="margin-bottom: 10px"
    >
      <template #title>
        <span>
          <strong>无 24h 曲线冷启动模式已就绪：</strong>直接按年份（如 2025 年或前几年）填报单月电量与若干典型日单日总用电量，即可结合项目场景模板一键生成 {{ simYear }} 年 8760 负荷表！
        </span>
      </template>
    </el-alert>

    <!-- ================================================================
         模式 A：单总表口径（支持多年度分月录入 + 典型日联合校准）
         ================================================================ -->
    <template v-if="!localMultiMeterEnabled">
      <el-form :inline="true" size="default" style="margin-bottom: 6px">
        <el-form-item label="固定基荷功率 (kW)">
          <el-input-number
            v-model="localFixedBaseload"
            :disabled="!canEdit || localMode !== 'BASELOAD_PRESERVING'"
            :min="0"
            :precision="2"
            :controls="false"
            placeholder="留空自动按夜间低谷估算"
            style="width: 180px"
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
            style="width: 180px"
          />
        </el-form-item>
      </el-form>

      <div class="section-heading">
        <span>一、按年份管理 1–12 月单月用电量账单 (kWh)</span>
        <span class="section-sub">可同时保存上年度（如 2025 年）与前几年度单月数据，系统自动按规则合成 1–12 月校准目标</span>
      </div>

      <!-- 年度页签切换条 + 收资表多年度一键带入 -->
      <div class="toolbar-box">
        <div class="toolbar-left">
          <span class="toolbar-label">编辑年份：</span>
          <el-radio-group v-model="activeSingleYear" size="small">
            <el-radio-button v-for="y in singleYearList" :key="y" :label="y">
              {{ y }}年 ({{ sumMonthlyTargets(localHistoricalByYear[y]).filledCount }}月)
            </el-radio-button>
          </el-radio-group>
          <el-dropdown v-if="canEdit" trigger="click" @command="addSingleHistoryYear">
            <el-button size="small" plain>+ 添加年份</el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item
                  v-for="candY in candidateAddYears"
                  :key="candY"
                  :command="candY"
                  :disabled="singleYearList.includes(candY)"
                >
                  {{ candY }}年
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
        <div class="toolbar-right">
          <template v-if="surveyMonthlyBills && surveyMonthlyBills.length > 0">
            <el-button type="success" size="small" plain :disabled="!canEdit" @click="applyAllSurveyBills">
              一键带入收资表全部年度 ({{ surveyMonthlyBills.length }}年)
            </el-button>
          </template>
          <el-button size="small" type="primary" plain :disabled="!canEdit" @click="showPasteBox = !showPasteBox">
            {{ showPasteBox ? '收起粘贴框' : `粘贴 ${activeSingleYear}年 12月数据` }}
          </el-button>
          <el-button size="small" type="danger" plain :disabled="!canEdit" @click="clearCurrentYearMonthly">
            清空 {{ activeSingleYear }}年
          </el-button>
        </div>
      </div>

      <div v-if="showPasteBox" class="paste-box">
        <div style="display: flex; align-items: center; gap: 10px; margin-bottom: 8px; flex-wrap: wrap">
          <span style="font-size: 12px; color: #606266">粘贴至 <strong>{{ activeSingleYear }} 年</strong> · 单位：</span>
          <el-radio-group v-model="pasteUnit" size="small">
            <el-radio-button label="KWH">kWh (度)</el-radio-button>
            <el-radio-button label="WAN_KWH">万 kWh</el-radio-button>
          </el-radio-group>
          <span style="font-size: 12px; color: #909399">
            支持从 Excel 直接复制 1 行或 1 列 12 个月数值（自动忽略“1月”等文字表头）
          </span>
        </div>
        <el-input v-model="pasteText" type="textarea" :rows="2" placeholder="示例：12.5  10.8  11.2  ..." />
        <div style="margin-top: 8px; text-align: right">
          <el-button size="small" type="primary" @click="applyPastedText">解析并填入 {{ activeSingleYear }}年 1–12月</el-button>
        </div>
      </div>

      <div v-if="currentSingleYearArray" class="month-grid">
        <div v-for="m in 12" :key="`${activeSingleYear}-${m}`" class="month-cell">
          <div class="month-cell-label">
            <span>{{ activeSingleYear }}年 {{ m }}月</span>
            <span
              v-if="singleEffectivePreview.monthSourceLabels[m - 1] && singleEffectivePreview.monthSourceLabels[m - 1] !== `${activeSingleYear}年`"
              class="month-cell-src"
            >
              生效:{{ singleEffectivePreview.monthSourceLabels[m - 1] }}
            </span>
          </div>
          <el-input-number
            v-model="currentSingleYearArray[m - 1]"
            :disabled="!canEdit"
            :min="0"
            :precision="2"
            :controls="false"
            size="small"
            placeholder="留空"
            style="width: 100%"
          />
        </div>
      </div>

      <div class="summary-bar">
        <span>
          <strong>{{ singleEffectivePreview.summaryText }}</strong>
        </span>
        <span v-if="localAnnualEnergy > 0" style="color: #606266">
          全年兜底目标：<strong>{{ Number(localAnnualEnergy).toLocaleString('zh-CN', { maximumFractionDigits: 2 }) }}</strong> kWh
        </span>
      </div>

      <!-- 典型日单日总用电量锚点 -->
      <div class="section-heading" style="margin-top: 12px">
        <span>二、典型日单日总用电量锚点（具体日期 + 单日总电量 kWh）</span>
        <span class="section-sub">支持 2025/2024 等历史具体日期（自动查当年日历识工作日/周末/春节/寒暑假，并映射到 {{ simYear }} 年同月同日类型）</span>
      </div>

      <div class="toolbar-box">
        <div class="toolbar-left">
          <span class="toolbar-label">已录入有效典型日：<strong>{{ validTypicalCount }}</strong> 天</span>
          <span class="toolbar-muted">填报具体日期后自动匹配该日期所在年份的项目工作日历</span>
        </div>
        <div class="toolbar-right">
          <el-button size="small" type="success" plain :disabled="!canEdit" @click="addTypicalDayRow">
            + 添加典型日
          </el-button>
          <el-button size="small" type="primary" plain :disabled="!canEdit" @click="showTypicalPasteBox = !showTypicalPasteBox">
            {{ showTypicalPasteBox ? '收起典型日粘贴框' : '批量粘贴典型日 (日期+电量)' }}
          </el-button>
          <el-button
            v-if="localTypicalDays.length > 0"
            size="small"
            type="danger"
            plain
            :disabled="!canEdit"
            @click="clearTypicalDays"
          >
            清空典型日
          </el-button>
        </div>
      </div>

      <TypicalDayPastePanel
        v-if="showTypicalPasteBox"
        :default-year="defaultTypicalSeedYear()"
        :sim-year="simYear"
        :calendar-day-types="calendarDayTypes"
        target-label="当前"
        @apply="handleSingleTypicalPasteApply"
        @cancel="showTypicalPasteBox = false"
      />

      <el-table
        :data="localTypicalDays"
        border
        stripe
        size="small"
        max-height="210"
        empty-text="暂未录入典型日单日用电量，点击上方【+ 添加典型日】或【批量粘贴典型日】录入"
        style="margin-bottom: 10px"
      >
        <el-table-column label="具体日期" width="160" align="center">
          <template #default="{ row }">
            <el-date-picker
              v-model="row.dataDate"
              type="date"
              size="small"
              value-format="YYYY-MM-DD"
              placeholder="选择日期"
              :disabled="!canEdit"
              style="width: 138px"
            />
          </template>
        </el-table-column>
        <el-table-column label="日历识别 / 日类型" width="225">
          <template #default="{ row }">
            <div style="display: flex; align-items: center; gap: 6px; flex-wrap: wrap">
              <el-select v-model="row.dayType" size="small" :disabled="!canEdit" style="width: 112px">
                <el-option v-for="opt in DAY_TYPE_OPTIONS" :key="opt.value" :label="opt.label" :value="opt.value" />
              </el-select>
              <el-tag v-if="row.dataDate" size="small" :type="resolvedDayTypeTag(row)" effect="plain">
                {{ formatResolvedLabel(row) }}
              </el-tag>
              <el-tag v-if="isCrossYearRow(row)" size="small" type="warning" effect="light">跨年</el-tag>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="单日总电量 (kWh)" width="155" align="right">
          <template #default="{ row }">
            <el-input-number
              v-model="row.dailyEnergyKwh"
              :disabled="!canEdit"
              :min="0"
              :precision="2"
              :controls="false"
              size="small"
              placeholder="单日 kWh"
              style="width: 100%"
            />
          </template>
        </el-table-column>
        <el-table-column label="代表同月同类型" width="120" align="center">
          <template #default="{ row }">
            <el-tooltip content="开启：锁定当日且作为同月同日类型典型代表；关闭：仅锁定该具体日期本身" placement="top">
              <el-switch v-model="row.representMonthDayType" :disabled="!canEdit" size="small" />
            </el-tooltip>
          </template>
        </el-table-column>
        <el-table-column label="备注说明" min-width="150">
          <template #default="{ row }">
            <el-input v-model="row.remark" size="small" :disabled="!canEdit" placeholder="如：夏季高峰工作日 / 周末低谷" clearable />
          </template>
        </el-table-column>
        <el-table-column v-if="canEdit" label="操作" width="64" align="center">
          <template #default="{ $index }">
            <el-button type="danger" link size="small" @click="removeTypicalDayRow($index)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div v-if="consistencyChecks.length > 0" class="consistency-box">
        <div class="consistency-title">
          日历联动一致性预检（同年份历史账单自动按当年日历核验，否则按 {{ simYear }} 年日历）：
        </div>
        <div class="consistency-list">
          <div
            v-for="item in consistencyChecks"
            :key="item.month"
            class="consistency-item"
            :class="`is-${item.status}`"
          >
            <span class="consistency-month">{{ item.month }}月 ({{ item.anchorCount }}日)</span>
            <span>{{ item.message }}</span>
          </div>
        </div>
      </div>
    </template>

    <!-- ================================================================
         模式 B：多表号分表录入（每表独立支持多年度分月 + 典型日）→ 逐时合表
         ================================================================ -->
    <template v-else>
      <div class="toolbar-box">
        <div class="toolbar-left">
          <span class="toolbar-label">
            已启用表计：<strong>{{ multiMergeOverview.activeMeterCount }} / {{ multiMergeOverview.totalMeterCount }}</strong> 块
          </span>
          <span class="toolbar-muted">
            合表生效月度总计：<strong>{{ multiMergeOverview.grandMonthlyTotalKwh.toLocaleString('zh-CN', { maximumFractionDigits: 2 }) }}</strong> kWh
            <template v-if="multiMergeOverview.totalTypicalCount > 0">
              · 合计典型日 {{ multiMergeOverview.totalTypicalCount }} 天
            </template>
          </span>
          <el-tag v-if="multiMergeOverview.partialMonthCount > 0" type="warning" size="small" effect="plain">
            {{ multiMergeOverview.partialMonthCount }} 个月份存在缺表
          </el-tag>
        </div>
        <div class="toolbar-right">
          <el-button
            v-if="knownMeters && knownMeters.length > 0"
            size="small"
            type="success"
            plain
            :disabled="!canEdit"
            @click="importKnownProjectMeters"
          >
            一键带入项目已有表号 ({{ knownMeters.length }}块)
          </el-button>
          <el-button size="small" type="primary" plain :disabled="!canEdit" @click="addNewMeterTab">
            + 新增表号
          </el-button>
        </div>
      </div>

      <el-tabs v-model="activeMeterTab" type="border-card" class="meter-tabs">
        <!-- 每块表计一个独立编辑 Tab -->
        <el-tab-pane
          v-for="(meter, mIdx) in localMeters"
          :key="meter.uid"
          :name="meter.uid"
        >
          <template #label>
            <span :class="{ 'meter-tab-disabled': !meter.enabled }">
              {{ meter.meterCode || `未命名表${mIdx + 1}` }}
              <template v-if="meter.meterName && meter.meterName !== meter.meterCode">
                · {{ meter.meterName }}
              </template>
              <el-tag v-if="!meter.enabled" size="small" type="info" style="margin-left: 4px">停用</el-tag>
            </span>
          </template>

          <!-- 表计基础信息行 -->
          <div class="meter-meta-bar">
            <div class="meter-meta-grid">
              <div class="meter-field">
                <label>表号 / 户号 *</label>
                <el-input v-model="meter.meterCode" size="small" :disabled="!canEdit" placeholder="如 M01 / 户号" />
              </div>
              <div class="meter-field">
                <label>表计名称</label>
                <el-input v-model="meter.meterName" size="small" :disabled="!canEdit" placeholder="如：1#门诊楼总表 / 2#住院专变" />
              </div>
              <div class="meter-field">
                <label>分表场景画像</label>
                <el-select v-model="meter.sceneType" size="small" :disabled="!canEdit" style="width: 100%">
                  <el-option v-for="opt in SCENE_TYPE_OVERRIDE_OPTIONS" :key="opt.value" :label="opt.label" :value="opt.value" />
                </el-select>
              </div>
              <div class="meter-field">
                <label>分表固定基荷 (kW)</label>
                <el-input-number
                  v-model="meter.fixedBaseloadKw"
                  :disabled="!canEdit || localMode !== 'BASELOAD_PRESERVING'"
                  :min="0"
                  :precision="2"
                  :controls="false"
                  size="small"
                  placeholder="留空自动估算"
                  style="width: 100%"
                />
              </div>
              <div class="meter-field">
                <label>全年兜底电量 (kWh)</label>
                <el-input-number
                  v-model="meter.targetAnnualEnergy"
                  :disabled="!canEdit"
                  :min="0"
                  :precision="2"
                  :controls="false"
                  size="small"
                  placeholder="选填（未填月份）"
                  style="width: 100%"
                />
              </div>
            </div>

            <div class="meter-meta-actions">
              <el-tag
                size="small"
                :type="findKnownMeterInfo(meter.meterCode)?.hasHourlyData ? 'success' : 'primary'"
                effect="plain"
              >
                {{
                  findKnownMeterInfo(meter.meterCode)?.hasHourlyData
                    ? `已匹配实测 24h 曲线 (${findKnownMeterInfo(meter.meterCode).cleanHourlyDayCount} 天)`
                    : '无该表 24h 曲线，将按分表场景模板冷启动'
                }}
              </el-tag>
              <div style="display: flex; align-items: center; gap: 10px">
                <el-switch
                  v-model="meter.enabled"
                  :disabled="!canEdit"
                  active-text="计入合表"
                  inactive-text="暂不计入"
                  size="small"
                />
                <el-popconfirm
                  v-if="canEdit && localMeters.length > 1"
                  :title="`确定删除表计【${meter.meterName || meter.meterCode}】？`"
                  @confirm="removeMeterTab(mIdx)"
                >
                  <template #reference>
                    <el-button size="small" type="danger" link>删除此表</el-button>
                  </template>
                </el-popconfirm>
              </div>
            </div>
          </div>

          <!-- 该表多年度 1–12 月分月电量 -->
          <div class="section-heading">
            <span>{{ meter.meterName || meter.meterCode || '本表' }} · 按年份管理 1–12 月电量 (kWh)</span>
            <div style="display: flex; gap: 8px; align-items: center; flex-wrap: wrap">
              <el-radio-group v-model="meter.activeYear" size="small">
                <el-radio-button v-for="y in getMeterYearList(meter)" :key="y" :label="y">
                  {{ y }}年 ({{ sumMonthlyTargets(meter.historicalByYear[y]).filledCount }}月)
                </el-radio-button>
              </el-radio-group>
              <el-dropdown v-if="canEdit" trigger="click" @command="(y) => addMeterHistoryYear(meter, y)">
                <el-button size="small" plain>+ 年份</el-button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item
                      v-for="candY in candidateAddYears"
                      :key="candY"
                      :command="candY"
                      :disabled="getMeterYearList(meter).includes(candY)"
                    >
                      {{ candY }}年
                    </el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
              <el-button size="small" type="primary" plain :disabled="!canEdit" @click="toggleMeterMonthlyPaste(meter.uid)">
                {{ meterMonthlyPasteUid === meter.uid ? '收起粘贴框' : `粘贴 ${meter.activeYear}年 12月` }}
              </el-button>
              <el-button size="small" type="danger" plain :disabled="!canEdit" @click="clearMeterCurrentYearMonthly(meter)">
                清空 {{ meter.activeYear }}年
              </el-button>
            </div>
          </div>

          <div v-if="meterMonthlyPasteUid === meter.uid" class="paste-box">
            <div style="display: flex; align-items: center; gap: 10px; margin-bottom: 8px; flex-wrap: wrap">
              <span style="font-size: 12px; color: #606266">粘贴至本表 <strong>{{ meter.activeYear }} 年</strong> · 单位：</span>
              <el-radio-group v-model="pasteUnit" size="small">
                <el-radio-button label="KWH">kWh (度)</el-radio-button>
                <el-radio-button label="WAN_KWH">万 kWh</el-radio-button>
              </el-radio-group>
              <span style="font-size: 12px; color: #909399">复制本表 1 行或 1 列 12 个月数值（自动忽略表头）</span>
            </div>
            <el-input v-model="meterPasteText" type="textarea" :rows="2" placeholder="示例：42000  38000  41000  ..." />
            <div style="margin-top: 8px; text-align: right">
              <el-button size="small" type="primary" @click="applyMeterPastedMonthly(meter)">填入本表 {{ meter.activeYear }}年 1–12月</el-button>
            </div>
          </div>

          <div v-if="meter.historicalByYear[meter.activeYear]" class="month-grid">
            <div v-for="m in 12" :key="`${meter.uid}-${meter.activeYear}-${m}`" class="month-cell">
              <div class="month-cell-label">
                <span>{{ meter.activeYear }}年 {{ m }}月</span>
                <span
                  v-if="getMeterEffectivePreview(meter).monthSourceLabels[m - 1] && getMeterEffectivePreview(meter).monthSourceLabels[m - 1] !== `${meter.activeYear}年`"
                  class="month-cell-src"
                >
                  生效:{{ getMeterEffectivePreview(meter).monthSourceLabels[m - 1] }}
                </span>
              </div>
              <el-input-number
                v-model="meter.historicalByYear[meter.activeYear][m - 1]"
                :disabled="!canEdit"
                :min="0"
                :precision="2"
                :controls="false"
                size="small"
                placeholder="留空"
                style="width: 100%"
              />
            </div>
          </div>

          <div class="summary-bar" style="margin-bottom: 10px">
            <span><strong>{{ getMeterEffectivePreview(meter).summaryText }}</strong></span>
          </div>

          <!-- 该表典型日单日总用电量锚点 -->
          <div class="section-heading">
            <span>{{ meter.meterName || meter.meterCode || '本表' }} · 典型日单日总用电量 (kWh)</span>
            <div style="display: flex; gap: 8px; align-items: center">
              <el-button size="small" type="success" plain :disabled="!canEdit" @click="addMeterTypicalDayRow(meter)">
                + 添加典型日
              </el-button>
              <el-button size="small" type="primary" plain :disabled="!canEdit" @click="toggleMeterTypicalPaste(meter.uid)">
                {{ meterTypicalPasteUid === meter.uid ? '收起粘贴框' : '粘贴本表典型日 (日期+电量)' }}
              </el-button>
              <el-button
                v-if="meter.typicalDayEnergies.length > 0"
                size="small"
                type="danger"
                plain
                :disabled="!canEdit"
                @click="meter.typicalDayEnergies = []"
              >
                清空
              </el-button>
            </div>
          </div>

          <TypicalDayPastePanel
            v-if="meterTypicalPasteUid === meter.uid"
            :default-year="Number(meter.activeYear) || defaultTypicalSeedYear()"
            :sim-year="simYear"
            :calendar-day-types="calendarDayTypes"
            :target-label="`本表`"
            placeholder="粘贴本表典型日，例如：&#10;2025-07-15  2150  门诊高峰工作日&#10;7月19日：820度  周末低谷"
            @apply="(payload) => handleMeterTypicalPasteApply(meter, payload)"
            @cancel="meterTypicalPasteUid = ''"
          />

          <el-table
            :data="meter.typicalDayEnergies"
            border
            stripe
            size="small"
            max-height="185"
            empty-text="本表暂未录入典型日单日总用电量"
            style="margin-bottom: 8px"
          >
            <el-table-column label="具体日期" width="155" align="center">
              <template #default="{ row }">
                <el-date-picker
                  v-model="row.dataDate"
                  type="date"
                  size="small"
                  value-format="YYYY-MM-DD"
                  placeholder="选择日期"
                  :disabled="!canEdit"
                  style="width: 135px"
                />
              </template>
            </el-table-column>
            <el-table-column label="日历识别 / 日类型" width="220">
              <template #default="{ row }">
                <div style="display: flex; align-items: center; gap: 6px; flex-wrap: wrap">
                  <el-select v-model="row.dayType" size="small" :disabled="!canEdit" style="width: 110px">
                    <el-option v-for="opt in DAY_TYPE_OPTIONS" :key="opt.value" :label="opt.label" :value="opt.value" />
                  </el-select>
                  <el-tag v-if="row.dataDate" size="small" :type="resolvedDayTypeTag(row)" effect="plain">
                    {{ formatResolvedLabel(row) }}
                  </el-tag>
                  <el-tag v-if="isCrossYearRow(row)" size="small" type="warning" effect="light">跨年</el-tag>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="本表单日电量 (kWh)" width="155" align="right">
              <template #default="{ row }">
                <el-input-number
                  v-model="row.dailyEnergyKwh"
                  :disabled="!canEdit"
                  :min="0"
                  :precision="2"
                  :controls="false"
                  size="small"
                  placeholder="单日 kWh"
                  style="width: 100%"
                />
              </template>
            </el-table-column>
            <el-table-column label="代表同月同类型" width="118" align="center">
              <template #default="{ row }">
                <el-switch v-model="row.representMonthDayType" :disabled="!canEdit" size="small" />
              </template>
            </el-table-column>
            <el-table-column label="备注" min-width="140">
              <template #default="{ row }">
                <el-input v-model="row.remark" size="small" :disabled="!canEdit" placeholder="选填" clearable />
              </template>
            </el-table-column>
            <el-table-column v-if="canEdit" label="操作" width="60" align="center">
              <template #default="{ $index }">
                <el-button type="danger" link size="small" @click="meter.typicalDayEnergies.splice($index, 1)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>

          <div v-if="getMeterConsistencyChecks(meter).length > 0" class="consistency-box">
            <div class="consistency-title">本表日历联动一致性预检：</div>
            <div class="consistency-list">
              <div
                v-for="item in getMeterConsistencyChecks(meter)"
                :key="item.month"
                class="consistency-item"
                :class="`is-${item.status}`"
              >
                <span class="consistency-month">{{ item.month }}月 ({{ item.anchorCount }}日)</span>
                <span>{{ item.message }}</span>
              </div>
            </div>
          </div>
        </el-tab-pane>

        <!-- 全项目合表总览 Tab -->
        <el-tab-pane name="__OVERVIEW__">
          <template #label>
            <span style="font-weight: 700; color: var(--es-primary)">
              合表汇总总览
              <el-tag
                v-if="multiMergeOverview.partialMonthCount > 0"
                size="small"
                type="warning"
                style="margin-left: 4px"
              >
                {{ multiMergeOverview.partialMonthCount }}缺
              </el-tag>
            </span>
          </template>

          <div class="section-heading">
            <span>各分表台账与生效月度电量占比</span>
            <span class="section-sub">各表已按多年度合成规则汇总出 1–12 月生效目标，停用表不计入合表</span>
          </div>
          <el-table :data="multiMergeOverview.meterRows" border stripe size="small" style="margin-bottom: 12px">
            <el-table-column prop="meterCode" label="表号/户号" width="120" />
            <el-table-column prop="meterName" label="表计名称" min-width="140" />
            <el-table-column label="状态" width="84" align="center">
              <template #default="{ row }">
                <el-tag :type="row.enabled ? 'success' : 'info'" size="small">{{ row.enabled ? '计入合表' : '已停用' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="24h曲线底稿" width="130" align="center">
              <template #default="{ row }">
                <el-tag
                  size="small"
                  :type="findKnownMeterInfo(row.meterCode)?.hasHourlyData ? 'success' : 'primary'"
                  effect="plain"
                >
                  {{
                    findKnownMeterInfo(row.meterCode)?.hasHourlyData
                      ? `实测 ${findKnownMeterInfo(row.meterCode).cleanHourlyDayCount} 天`
                      : '场景模板冷启动'
                  }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="已录账单年份" width="120" align="center">
              <template #default="{ row }">
                {{ row.histYears && row.histYears.length > 0 ? row.histYears.join('/') : '--' }}
              </template>
            </el-table-column>
            <el-table-column label="覆盖月数" width="82" align="center">
              <template #default="{ row }">{{ row.filledMonths }} / 12</template>
            </el-table-column>
            <el-table-column label="典型日" width="74" align="center">
              <template #default="{ row }">{{ row.typicalCount }} 天</template>
            </el-table-column>
            <el-table-column label="生效月度合计 (kWh)" width="142" align="right">
              <template #default="{ row }">{{ formatNum(row.monthlyTotalKwh) }}</template>
            </el-table-column>
            <el-table-column label="占比" width="74" align="right">
              <template #default="{ row }">{{ row.enabled ? `${row.sharePct}%` : '--' }}</template>
            </el-table-column>
          </el-table>

          <div class="section-heading">
            <span>1–12 月多表合表电量矩阵 (kWh)</span>
            <span class="section-sub">若某月有表未填，生成时该表将按其自身实测基准或典型日估算后再逐时叠加</span>
          </div>
          <el-table :data="multiMergeOverview.monthlyRows" border stripe size="small" max-height="250">
            <el-table-column label="月份" width="60" align="center">
              <template #default="{ row }">{{ row.month }}月</template>
            </el-table-column>
            <el-table-column
              v-for="m in multiMergeOverview.activeMeters"
              :key="m.uid"
              :label="m.meterName || m.meterCode"
              min-width="110"
              align="right"
            >
              <template #default="{ row }">
                <span v-if="row.perMeterKwh[m.meterCode] != null">{{ formatNum(row.perMeterKwh[m.meterCode]) }}</span>
                <span v-else style="color: #e6a23c">未填</span>
              </template>
            </el-table-column>
            <el-table-column label="合表月总计 (kWh)" width="135" align="right">
              <template #default="{ row }">
                <strong style="color: var(--es-primary)">{{ row.totalKwh > 0 ? formatNum(row.totalKwh) : '--' }}</strong>
              </template>
            </el-table-column>
            <el-table-column label="完整性" min-width="150" align="center">
              <template #default="{ row }">
                <el-tag v-if="row.status === 'complete'" type="success" size="small">
                  {{ row.filledMeterCount }}/{{ row.activeMeterCount }} 齐备
                </el-tag>
                <el-tag v-else-if="row.status === 'partial'" type="warning" size="small">
                  缺：{{ row.missingMeterNames.join('、') }}
                </el-tag>
                <el-tag v-else type="info" size="small">均未填月目标</el-tag>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </template>

    <!-- ================================================================
         4. 最近一次校准前后审计摘要（含历史来源年份、日历折算系数与分表切换）
         ================================================================ -->
    <template v-if="lastCalibrationSummary && lastCalibrationSummary.calibrationType && lastCalibrationSummary.calibrationType !== 'NONE'">
      <el-divider content-position="left">
        最近一次校准审计摘要（{{ formatCalibrationTypeCn(lastCalibrationSummary.calibrationType) }} · 校准前 {{ formatNum(lastCalibrationSummary.totalBeforeEnergyKwh) }} kWh → 校准后 {{ formatNum(lastCalibrationSummary.totalAfterEnergyKwh) }} kWh）
      </el-divider>

      <div
        v-if="lastCalibrationSummary.multiMeterMerged && lastCalibrationSummary.meterSummaries && lastCalibrationSummary.meterSummaries.length > 0"
        class="audit-scope-bar"
      >
        <span class="toolbar-label">审计查看口径：</span>
        <el-radio-group v-model="auditMeterScope" size="small">
          <el-radio-button label="__MERGED__">
            全项目合表总计 ({{ lastCalibrationSummary.activeMeterCount }}表)
          </el-radio-button>
          <el-radio-button
            v-for="ms in lastCalibrationSummary.meterSummaries"
            :key="ms.meterCode"
            :label="ms.meterCode"
          >
            {{ ms.meterCode }}{{ ms.meterName && ms.meterName !== ms.meterCode ? `·${ms.meterName}` : '' }} ({{ ms.sharePct }}%)
          </el-radio-button>
        </el-radio-group>
      </div>

      <div class="audit-meta-strip">
        <el-tag v-if="activeAuditView.coldStartUsed" size="small" type="success" effect="plain">
          无24h曲线模板冷启动：{{ activeAuditView.coldStartTemplateLabel || '场景标准模板' }}
        </el-tag>
        <el-tag v-if="activeAuditView.typicalAnchorCount > 0" size="small" type="primary" effect="plain">
          典型日锚点：{{ activeAuditView.typicalAnchorCount }} 天
        </el-tag>
        <el-tag v-if="activeAuditView.learnedNonWorkdayRatio != null" size="small" type="info" effect="plain">
          推导非工作日/工作日比：{{ Number(activeAuditView.learnedNonWorkdayRatio).toFixed(2) }}×
        </el-tag>
        <el-tag v-if="activeAuditView.learnedVacationRatio != null" size="small" type="info" effect="plain">
          推导寒暑假/工作日比：{{ Number(activeAuditView.learnedVacationRatio).toFixed(2) }}×
        </el-tag>
        <el-tag v-if="activeAuditView.peakAfterKw != null" size="small" type="warning" effect="plain">
          校准后峰值：{{ Number(activeAuditView.peakAfterKw).toFixed(2) }} kW
        </el-tag>
      </div>

      <el-alert
        v-if="activeAuditView.warnings && activeAuditView.warnings.length > 0"
        type="warning"
        :closable="false"
        show-icon
        style="margin-bottom: 10px"
        title="校准降级、缺表、跨年折算与一致性提示"
      >
        <ul style="margin: 2px 0 0 0; padding-left: 18px; font-size: 12px">
          <li v-for="(w, i) in activeAuditView.warnings" :key="i">{{ w }}</li>
        </ul>
      </el-alert>

      <el-tabs v-model="auditTab" type="border-card" class="audit-tabs">
        <el-tab-pane label="逐月校准对比与日类型均值" name="monthly">
          <el-table :data="activeAuditView.months || []" border stripe size="small" max-height="230">
            <el-table-column prop="month" label="月份" width="54" align="center">
              <template #default="{ row }">{{ row.month }}月</template>
            </el-table-column>
            <el-table-column label="账单来源" width="118" align="center" show-overflow-tooltip>
              <template #default="{ row }">
                <span v-if="row.sourceYearLabel">
                  {{ row.sourceYearLabel }}
                  <span
                    v-if="row.calendarAdjustFactor != null && Math.abs(Number(row.calendarAdjustFactor) - 1) > 0.005"
                    style="color: #d97706; font-weight: 600"
                  >
                    (×{{ Number(row.calendarAdjustFactor).toFixed(3) }})
                  </span>
                </span>
                <span v-else>--</span>
              </template>
            </el-table-column>
            <el-table-column label="月目标(kWh)" width="106" align="right">
              <template #default="{ row }">{{ row.targetEnergyKwh != null ? formatNum(row.targetEnergyKwh) : '--' }}</template>
            </el-table-column>
            <el-table-column label="校准前(kWh)" width="102" align="right">
              <template #default="{ row }">{{ formatNum(row.beforeEnergyKwh) }}</template>
            </el-table-column>
            <el-table-column label="校准后(kWh)" width="106" align="right">
              <template #default="{ row }">
                <span style="font-weight: 700; color: var(--es-primary)">{{ formatNum(row.afterEnergyKwh) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="工作日均(kWh/天)" width="118" align="right">
              <template #default="{ row }">{{ row.workdayAvgKwh != null ? formatNum(row.workdayAvgKwh) : '--' }}</template>
            </el-table-column>
            <el-table-column label="非工作日均(kWh/天)" width="124" align="right">
              <template #default="{ row }">{{ row.nonWorkdayAvgKwh != null ? formatNum(row.nonWorkdayAvgKwh) : '--' }}</template>
            </el-table-column>
            <el-table-column label="寒暑假均(kWh/天)" width="116" align="right">
              <template #default="{ row }">{{ row.vacationAvgKwh != null ? formatNum(row.vacationAvgKwh) : '--' }}</template>
            </el-table-column>
            <el-table-column label="执行方式" width="108" align="center">
              <template #default="{ row }">
                <el-tag v-if="row.appliedMode === 'BASELOAD_PRESERVING'" type="success" size="small">保留基荷</el-tag>
                <el-tag v-else-if="row.appliedMode === 'MULTI_METER_MERGED'" type="success" size="small">多表逐时合算</el-tag>
                <el-tag v-else-if="row.appliedMode === 'PROPORTIONAL_FALLBACK'" type="warning" size="small">护栏降级等比</el-tag>
                <el-tag v-else-if="row.appliedMode === 'PROPORTIONAL'" type="primary" size="small">整体等比</el-tag>
                <el-tag v-else-if="row.appliedMode === 'RATIO_ALIGNED'" type="info" size="small">比例优化</el-tag>
                <el-tag v-else type="info" size="small">{{ row.appliedMode || '未调整' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="note" label="说明" min-width="175" show-overflow-tooltip />
          </el-table>
        </el-tab-pane>

        <el-tab-pane
          v-if="activeAuditView.typicalDays && activeAuditView.typicalDays.length > 0"
          :label="`典型日锚点达标明细 (${activeAuditView.typicalDays.length}天)`"
          name="typical"
        >
          <el-table :data="activeAuditView.typicalDays || []" border stripe size="small" max-height="230">
            <el-table-column prop="dataDate" label="具体日期" width="112" align="center" />
            <el-table-column label="识别日类型" width="112" align="center">
              <template #default="{ row }">
                <el-tag
                  size="small"
                  :type="row.resolvedDayType === 'WORKDAY' ? 'primary' : (row.resolvedDayType === 'VACATION' ? 'danger' : 'warning')"
                  effect="plain"
                >
                  {{ row.month }}月 · {{ formatDayTypeLabel(row.resolvedDayType) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="目标单日(kWh)" width="118" align="right">
              <template #default="{ row }">{{ formatNum(row.targetDailyEnergyKwh) }}</template>
            </el-table-column>
            <el-table-column label="校准前(kWh)" width="110" align="right">
              <template #default="{ row }">{{ formatNum(row.beforeDailyEnergyKwh) }}</template>
            </el-table-column>
            <el-table-column label="校准后(kWh)" width="115" align="right">
              <template #default="{ row }">
                <span style="font-weight: 700; color: var(--es-primary)">{{ formatNum(row.afterDailyEnergyKwh) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="偏差%" width="85" align="right">
              <template #default="{ row }">
                <span
                  :style="{
                    fontWeight: 600,
                    color: Math.abs(Number(row.deviationPct || 0)) <= 1 ? '#67c23a' : (Math.abs(Number(row.deviationPct || 0)) <= 15 ? '#409eff' : '#e6a23c')
                  }"
                >
                  {{ Number(row.deviationPct || 0) >= 0 ? '+' : '' }}{{ Number(row.deviationPct || 0).toFixed(1) }}%
                </span>
              </template>
            </el-table-column>
            <el-table-column label="执行方式" width="128" align="center">
              <template #default="{ row }">
                <el-tag v-if="row.appliedMode === 'EXACT_LOCKED'" type="success" size="small">精确锁日</el-tag>
                <el-tag v-else-if="row.appliedMode === 'CROSS_YEAR_TYPE_ANCHOR'" type="primary" size="small">跨年类型锚定</el-tag>
                <el-tag v-else-if="row.appliedMode === 'MONTH_TYPE_RECONCILED'" type="warning" size="small">月度守恒协调</el-tag>
                <el-tag v-else-if="row.appliedMode === 'RELAXED_FOR_MONTHLY'" type="warning" size="small">放宽保月总量</el-tag>
                <el-tag v-else type="info" size="small">{{ row.appliedMode }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="note" label="说明" min-width="200" show-overflow-tooltip />
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </template>

    <template #footer>
      <div style="display: flex; justify-content: flex-end; gap: 10px; flex-wrap: wrap">
        <el-button @click="visible = false">取消</el-button>
        <el-button v-if="canEdit" :loading="saving" @click="handleSave(false)">仅保存配置</el-button>
        <el-button v-if="canEdit" type="primary" :loading="saving" @click="handleSave(true)">
          {{ localMultiMeterEnabled ? '保存并按分表合算生成 8760' : '保存并重新生成 8760' }}
        </el-button>
      </div>
    </template>
  </el-dialog>
</template>

<script setup>
import { ref, computed } from 'vue'
import { ElMessage } from 'element-plus'
import TypicalDayPastePanel from './TypicalDayPastePanel.vue'
import {
  CALIBRATION_MODE_OPTIONS,
  MONTHLY_AGG_RULE_OPTIONS,
  CROSS_YEAR_ADJUST_OPTIONS,
  DAY_TYPE_OPTIONS,
  SCENE_TYPE_OVERRIDE_OPTIONS,
  formatDayTypeLabel,
  createEmptyMonthlyArray,
  mapToMonthlyArray,
  sumMonthlyTargets,
  parsePastedMonthlyText,
  normalizeHistoricalMonthlyMap,
  buildEditableHistoricalMap,
  resolveEffectiveMonthlyPreview,
  normalizeTypicalDayList,
  resolveAnchorDayType,
  computeTypicalMonthlyConsistency,
  normalizeMeterCalibrationList,
  createEditableMeterItem,
  computeMultiMeterMergeOverview
} from '@/utils/monthlyCalibrationUtils'

const props = defineProps({
  canEdit: { type: Boolean, default: false },
  simYear: { type: Number, default: 2026 },
  hasCleanHourlyData: { type: Boolean, default: true },
  cleanHourlyDayCount: { type: Number, default: 0 },
  rawDataYears: { type: Array, default: () => [] },
  knownMeters: { type: Array, default: () => [] },
  surveyMonthlyBills: { type: Array, default: () => [] },
  lastCalibrationSummary: { type: Object, default: null },
  calendarMonthDayCounts: { type: Array, default: () => [] },
  calendarMonthDayCountsByYear: { type: Object, default: () => ({}) },
  calendarDayTypes: { type: Object, default: () => ({}) }
})

const emit = defineEmits(['save-config', 'save-and-generate'])

const visible = ref(false)
const saving = ref(false)
const localMode = ref('BASELOAD_PRESERVING')
const localMonthlyAggRule = ref('LATEST_AVAILABLE')
const localMonthlySourceYear = ref(null)
const localCrossYearAdjust = ref('EXACT_HISTORY')
const localFixedBaseload = ref(undefined)
const localAnnualEnergy = ref(undefined)
const localHistoricalByYear = ref({})
const activeSingleYear = ref(2025)
const localTypicalDays = ref([])

const localMultiMeterEnabled = ref(false)
const localMeters = ref([])
const activeMeterTab = ref('__OVERVIEW__')
const meterMonthlyPasteUid = ref('')
const meterPasteText = ref('')
const meterTypicalPasteUid = ref('')

const showPasteBox = ref(false)
const pasteUnit = ref('KWH')
const pasteText = ref('')
const showTypicalPasteBox = ref(false)
const auditTab = ref('monthly')
const auditMeterScope = ref('__MERGED__')

const candidateAddYears = computed(() => {
  const base = Number(props.simYear) || 2026
  const list = []
  for (let y = base; y >= Math.max(2020, base - 6); y--) {
    list.push(y)
  }
  return list
})

const singleYearList = computed(() =>
  Object.keys(localHistoricalByYear.value || {})
    .map(Number)
    .filter((y) => Number.isInteger(y))
    .sort((a, b) => b - a)
)

const selectableSourceYears = computed(() => {
  const s = new Set(singleYearList.value)
  for (const m of localMeters.value || []) {
    for (const y of Object.keys(m.historicalByYear || {})) {
      s.add(Number(y))
    }
  }
  return Array.from(s).filter(Number.isInteger).sort((a, b) => b - a)
})

const currentSingleYearArray = computed(() => {
  if (!localHistoricalByYear.value[activeSingleYear.value]) {
    localHistoricalByYear.value[activeSingleYear.value] = createEmptyMonthlyArray()
  }
  return localHistoricalByYear.value[activeSingleYear.value]
})

const singleEffectivePreview = computed(() =>
  resolveEffectiveMonthlyPreview({
    historicalByYear: localHistoricalByYear.value,
    rule: localMonthlyAggRule.value,
    sourceYear: localMonthlySourceYear.value,
    simYear: props.simYear
  })
)

const validTypicalCount = computed(() => normalizeTypicalDayList(localTypicalDays.value).length)

const consistencyChecks = computed(() =>
  computeTypicalMonthlyConsistency({
    monthlyArray: singleEffectivePreview.value.effectiveArray,
    typicalDays: localTypicalDays.value,
    calendarMonthDayCounts: props.calendarMonthDayCounts,
    calendarMonthDayCountsByYear: props.calendarMonthDayCountsByYear,
    monthSourceYearNums: singleEffectivePreview.value.monthSourceYearNums,
    calendarDayTypes: props.calendarDayTypes,
    simYear: props.simYear
  })
)

const multiMergeOverview = computed(() =>
  computeMultiMeterMergeOverview(localMeters.value, {
    rule: localMonthlyAggRule.value,
    sourceYear: localMonthlySourceYear.value,
    simYear: props.simYear
  })
)

const activeAuditView = computed(() => {
  const sum = props.lastCalibrationSummary
  if (!sum) return {}
  if (sum.multiMeterMerged && auditMeterScope.value !== '__MERGED__') {
    const found = (sum.meterSummaries || []).find((m) => m.meterCode === auditMeterScope.value)
    if (found) return found
  }
  return sum
})

const findKnownMeterInfo = (meterCode) => {
  const code = String(meterCode || '').trim()
  if (!code) return null
  return (props.knownMeters || []).find((m) => String(m.meterCode || '').trim() === code) || null
}

const getMeterYearList = (meter) =>
  Object.keys(meter.historicalByYear || {})
    .map(Number)
    .filter(Number.isInteger)
    .sort((a, b) => b - a)

const getMeterEffectivePreview = (meter) =>
  resolveEffectiveMonthlyPreview({
    historicalByYear: meter.historicalByYear,
    rule: meter.monthlyAggregationRule || localMonthlyAggRule.value,
    sourceYear: meter.monthlySourceYear || localMonthlySourceYear.value,
    simYear: props.simYear
  })

const getMeterConsistencyChecks = (meter) => {
  const prev = getMeterEffectivePreview(meter)
  return computeTypicalMonthlyConsistency({
    monthlyArray: prev.effectiveArray,
    typicalDays: meter.typicalDayEnergies,
    calendarMonthDayCounts: props.calendarMonthDayCounts,
    calendarMonthDayCountsByYear: props.calendarMonthDayCountsByYear,
    monthSourceYearNums: prev.monthSourceYearNums,
    calendarDayTypes: props.calendarDayTypes,
    simYear: props.simYear
  })
}

const formatNum = (val) => {
  if (val === null || val === undefined || !Number.isFinite(Number(val))) return '--'
  return Number(val).toFixed(2)
}

const formatCalibrationTypeCn = (type) => {
  const map = {
    ANNUAL: '全年总量校准',
    MONTHLY: '分月电量校准',
    MONTHLY_WITH_ANNUAL_REMAINDER: '分月+年度兜底',
    MONTHLY_AND_TYPICAL: '分月+典型日联合校准',
    MONTHLY_TYPICAL_ANNUAL: '分月+典型日+年度兜底',
    TYPICAL_ONLY: '典型日单日电量校准',
    TYPICAL_WITH_ANNUAL: '典型日+年度兜底',
    MULTI_METER_MERGED: '多表分表校准逐时合算'
  }
  return map[type] || type || '未启用'
}

const formatResolvedLabel = (row) => {
  if (!row || !row.dataDate) return ''
  const m = Number(String(row.dataDate).slice(5, 7))
  const dt = resolveAnchorDayType(row, props.calendarDayTypes)
  return `${m}月·${formatDayTypeLabel(dt)}`
}

const resolvedDayTypeTag = (row) => {
  const dt = resolveAnchorDayType(row, props.calendarDayTypes)
  if (dt === 'WORKDAY') return 'primary'
  if (dt === 'VACATION') return 'danger'
  return 'warning'
}

const isCrossYearRow = (row) => {
  if (!row || !row.dataDate) return false
  const y = Number(String(row.dataDate).slice(0, 4))
  return Number.isFinite(y) && y !== Number(props.simYear)
}

const defaultTypicalSeedYear = () => {
  if (props.rawDataYears && props.rawDataYears.length > 0) {
    return Number(props.rawDataYears[props.rawDataYears.length - 1])
  }
  return Number(activeSingleYear.value) || Number(props.simYear) - 1
}

const seedDefaultMetersIfEmpty = () => {
  if (localMeters.value.length > 0) return
  if (props.knownMeters && props.knownMeters.length > 0) {
    localMeters.value = props.knownMeters.map((km) =>
      createEditableMeterItem(
        {
          meterCode: km.meterCode,
          meterName: km.meterName || km.meterCode,
          enabled: true
        },
        props.simYear
      )
    )
  } else {
    const histClean = normalizeHistoricalMonthlyMap(localHistoricalByYear.value)
    const hasSingleData =
      Object.keys(histClean).length > 0 || validTypicalCount.value > 0 || Number(localAnnualEnergy.value) > 0
    localMeters.value = [
      createEditableMeterItem(
        {
          meterCode: 'M01',
          meterName: '1#表计',
          enabled: true,
          historicalMonthlyEnergies: hasSingleData ? histClean : {},
          typicalDayEnergies: hasSingleData ? localTypicalDays.value.map((t) => ({ ...t })) : [],
          targetAnnualEnergy: hasSingleData ? localAnnualEnergy.value : undefined,
          fixedBaseloadKw: hasSingleData ? localFixedBaseload.value : undefined
        },
        props.simYear
      )
    ]
  }
  activeMeterTab.value = localMeters.value[0]?.uid || '__OVERVIEW__'
}

const onMultiModeChange = (val) => {
  if (val) {
    seedDefaultMetersIfEmpty()
  }
}

const open = (currentForm = {}) => {
  localMode.value = currentForm.calibrationMode || 'BASELOAD_PRESERVING'
  localMonthlyAggRule.value = currentForm.monthlyAggregationRule || 'LATEST_AVAILABLE'
  localMonthlySourceYear.value = currentForm.monthlySourceYear ? Number(currentForm.monthlySourceYear) : null
  localCrossYearAdjust.value = currentForm.crossYearCalendarAdjust || 'EXACT_HISTORY'
  localFixedBaseload.value =
    currentForm.fixedBaseloadKw !== null && currentForm.fixedBaseloadKw !== undefined
      ? Number(currentForm.fixedBaseloadKw)
      : undefined
  localAnnualEnergy.value =
    currentForm.targetAnnualEnergy !== null && currentForm.targetAnnualEnergy !== undefined && Number(currentForm.targetAnnualEnergy) > 0
      ? Number(currentForm.targetAnnualEnergy)
      : undefined

  const preferredSeed =
    props.rawDataYears && props.rawDataYears.length > 0
      ? Number(props.rawDataYears[props.rawDataYears.length - 1])
      : Number(props.simYear) - 1
  localHistoricalByYear.value = buildEditableHistoricalMap(
    currentForm.historicalMonthlyEnergies,
    currentForm.monthlyTargetEnergies,
    props.simYear,
    preferredSeed
  )
  const years = Object.keys(localHistoricalByYear.value).map(Number).sort((a, b) => b - a)
  const filledYear = years.find((y) => sumMonthlyTargets(localHistoricalByYear.value[y]).filledCount > 0)
  activeSingleYear.value = filledYear || (localHistoricalByYear.value[preferredSeed] ? preferredSeed : years[0])

  localTypicalDays.value = normalizeTypicalDayList(currentForm.typicalDayEnergies).map((item) => ({ ...item }))

  localMultiMeterEnabled.value = Boolean(currentForm.multiMeterCalibrationEnabled)
  localMeters.value = normalizeMeterCalibrationList(currentForm.meterCalibrations, {
    rule: localMonthlyAggRule.value,
    sourceYear: localMonthlySourceYear.value,
    simYear: props.simYear
  }).map((m) => createEditableMeterItem(m, props.simYear))

  if (localMultiMeterEnabled.value) {
    seedDefaultMetersIfEmpty()
    activeMeterTab.value = localMeters.value[0]?.uid || '__OVERVIEW__'
  } else {
    activeMeterTab.value = '__OVERVIEW__'
  }

  showPasteBox.value = false
  pasteText.value = ''
  showTypicalPasteBox.value = false
  meterMonthlyPasteUid.value = ''
  meterPasteText.value = ''
  meterTypicalPasteUid.value = ''
  auditTab.value = 'monthly'
  auditMeterScope.value = '__MERGED__'
  visible.value = true
}

const addSingleHistoryYear = (y) => {
  const yearNum = Number(y)
  if (!Number.isInteger(yearNum)) return
  if (!localHistoricalByYear.value[yearNum]) {
    localHistoricalByYear.value[yearNum] = createEmptyMonthlyArray()
  }
  activeSingleYear.value = yearNum
}

const applyAllSurveyBills = () => {
  const bills = props.surveyMonthlyBills || []
  if (bills.length === 0) {
    ElMessage.warning('项目收资表暂无逐月电量数据')
    return
  }
  let importedYears = 0
  let latestFilledYear = null
  for (const b of bills) {
    const y = Number(b.year)
    if (!Number.isInteger(y) || y < 2000 || y > 2100) continue
    const arr = mapToMonthlyArray(b.monthlyKwhs)
    if (sumMonthlyTargets(arr).filledCount > 0) {
      localHistoricalByYear.value[y] = arr
      importedYears++
      if (latestFilledYear === null || y > latestFilledYear) {
        latestFilledYear = y
      }
    }
  }
  if (importedYears > 0) {
    activeSingleYear.value = latestFilledYear
    ElMessage.success(`已从收资表一键带入 ${importedYears} 个年度的逐月电量（已由万kWh自动换算为kWh）`)
  } else {
    ElMessage.warning('收资表中未识别到有效的正数分月电量')
  }
}

const applyPastedText = () => {
  const { values, parsedCount } = parsePastedMonthlyText(pasteText.value, pasteUnit.value)
  if (parsedCount === 0) {
    ElMessage.warning('未能从粘贴文本中识别出有效的正数电量，请检查格式')
    return
  }
  localHistoricalByYear.value[activeSingleYear.value] = values
  showPasteBox.value = false
  pasteText.value = ''
  ElMessage.success(`已解析并填入 ${activeSingleYear.value} 年 ${parsedCount} 个月的电量`)
}

const clearCurrentYearMonthly = () => {
  localHistoricalByYear.value[activeSingleYear.value] = createEmptyMonthlyArray()
}

const addTypicalDayRow = () => {
  const defaultMonth = String(Math.min(12, localTypicalDays.value.length + 1)).padStart(2, '0')
  localTypicalDays.value.push({
    dataDate: `${defaultTypicalSeedYear()}-${defaultMonth}-15`,
    dailyEnergyKwh: undefined,
    dayType: '',
    representMonthDayType: true,
    remark: ''
  })
}

const removeTypicalDayRow = (idx) => {
  localTypicalDays.value.splice(idx, 1)
}

const clearTypicalDays = () => {
  localTypicalDays.value = []
}

const handleSingleTypicalPasteApply = ({ items, replaceAll, mergedDuplicateGroupsCount }) => {
  if (!items || items.length === 0) {
    ElMessage.warning('当前没有可写入的有效典型日记录')
    return
  }
  if (replaceAll) {
    localTypicalDays.value = items.map((t) => ({ ...t }))
  } else {
    localTypicalDays.value = normalizeTypicalDayList([...localTypicalDays.value, ...items])
  }
  showTypicalPasteBox.value = false
  const mergeTip = mergedDuplicateGroupsCount > 0 ? `（含 ${mergedDuplicateGroupsCount} 个重复日期已按日求和合并）` : ''
  ElMessage.success(`已填入 ${items.length} 个典型日单日总用电量锚点${mergeTip}`)
}

// 多表管理方法
const addNewMeterTab = () => {
  let idx = localMeters.value.length + 1
  let code = `M${String(idx).padStart(2, '0')}`
  const existing = new Set(localMeters.value.map((m) => String(m.meterCode || '').trim()))
  while (existing.has(code)) {
    idx++
    code = `M${String(idx).padStart(2, '0')}`
  }
  const item = createEditableMeterItem(
    {
      meterCode: code,
      meterName: `${idx}#表计`,
      enabled: true
    },
    props.simYear
  )
  localMeters.value.push(item)
  activeMeterTab.value = item.uid
}

const removeMeterTab = (idx) => {
  const removed = localMeters.value.splice(idx, 1)[0]
  if (removed && activeMeterTab.value === removed.uid) {
    activeMeterTab.value = localMeters.value[Math.max(0, idx - 1)]?.uid || '__OVERVIEW__'
  }
}

const importKnownProjectMeters = () => {
  const existing = new Set(localMeters.value.map((m) => String(m.meterCode || '').trim()))
  let added = 0
  for (const km of props.knownMeters || []) {
    const code = String(km.meterCode || '').trim()
    if (!code || existing.has(code)) continue
    localMeters.value.push(
      createEditableMeterItem(
        {
          meterCode: code,
          meterName: km.meterName || code,
          enabled: true
        },
        props.simYear
      )
    )
    existing.add(code)
    added++
  }
  if (added > 0) {
    activeMeterTab.value = localMeters.value[0]?.uid || '__OVERVIEW__'
    ElMessage.success(`已带入 ${added} 块项目已有表号，请分别按年份填报各表月度与典型日电量`)
  } else {
    ElMessage.info('项目已有表号均已在当前列表中')
  }
}

const addMeterHistoryYear = (meter, y) => {
  const yearNum = Number(y)
  if (!Number.isInteger(yearNum)) return
  if (!meter.historicalByYear[yearNum]) {
    meter.historicalByYear[yearNum] = createEmptyMonthlyArray()
  }
  meter.activeYear = yearNum
}

const toggleMeterMonthlyPaste = (uid) => {
  if (meterMonthlyPasteUid.value === uid) {
    meterMonthlyPasteUid.value = ''
  } else {
    meterMonthlyPasteUid.value = uid
    meterPasteText.value = ''
  }
}

const applyMeterPastedMonthly = (meter) => {
  const { values, parsedCount } = parsePastedMonthlyText(meterPasteText.value, pasteUnit.value)
  if (parsedCount === 0) {
    ElMessage.warning('未能识别出有效的正数电量，请检查格式')
    return
  }
  meter.historicalByYear[meter.activeYear] = values
  meterMonthlyPasteUid.value = ''
  meterPasteText.value = ''
  ElMessage.success(`已为表计【${meter.meterName || meter.meterCode}】填入 ${meter.activeYear}年 ${parsedCount} 个月电量`)
}

const clearMeterCurrentYearMonthly = (meter) => {
  meter.historicalByYear[meter.activeYear] = createEmptyMonthlyArray()
}

const addMeterTypicalDayRow = (meter) => {
  const defaultMonth = String(Math.min(12, (meter.typicalDayEnergies?.length || 0) + 1)).padStart(2, '0')
  const seedY = Number(meter.activeYear) || defaultTypicalSeedYear()
  meter.typicalDayEnergies.push({
    dataDate: `${seedY}-${defaultMonth}-15`,
    dailyEnergyKwh: undefined,
    dayType: '',
    representMonthDayType: true,
    remark: ''
  })
}

const toggleMeterTypicalPaste = (uid) => {
  meterTypicalPasteUid.value = meterTypicalPasteUid.value === uid ? '' : uid
}

const handleMeterTypicalPasteApply = (meter, { items, replaceAll, mergedDuplicateGroupsCount }) => {
  if (!items || items.length === 0) {
    ElMessage.warning('当前没有可写入的有效典型日记录')
    return
  }
  if (replaceAll) {
    meter.typicalDayEnergies = items.map((t) => ({ ...t }))
  } else {
    meter.typicalDayEnergies = normalizeTypicalDayList([...(meter.typicalDayEnergies || []), ...items])
  }
  meterTypicalPasteUid.value = ''
  const mergeTip = mergedDuplicateGroupsCount > 0 ? `（含 ${mergedDuplicateGroupsCount} 个重复日期已按日求和合并）` : ''
  ElMessage.success(`已为表计【${meter.meterName || meter.meterCode}】填入 ${items.length} 个典型日${mergeTip}`)
}

const buildPayload = () => {
  const cleanHistSingle = normalizeHistoricalMonthlyMap(localHistoricalByYear.value)
  const resolvedSingle = resolveEffectiveMonthlyPreview({
    historicalByYear: cleanHistSingle,
    rule: localMonthlyAggRule.value,
    sourceYear: localMonthlySourceYear.value,
    simYear: props.simYear
  })
  return {
    monthlyTargetEnergies: resolvedSingle.effectiveMap,
    historicalMonthlyEnergies: cleanHistSingle,
    monthlyAggregationRule: localMonthlyAggRule.value || 'LATEST_AVAILABLE',
    monthlySourceYear:
      localMonthlyAggRule.value === 'SINGLE_YEAR' && localMonthlySourceYear.value
        ? Number(localMonthlySourceYear.value)
        : null,
    crossYearCalendarAdjust: localCrossYearAdjust.value || 'EXACT_HISTORY',
    typicalDayEnergies: normalizeTypicalDayList(localTypicalDays.value),
    reconciliationStrategy: 'MONTHLY_STRICT',
    targetAnnualEnergy: localAnnualEnergy.value > 0 ? Number(localAnnualEnergy.value) : null,
    calibrationMode: localMode.value || 'BASELOAD_PRESERVING',
    fixedBaseloadKw:
      localFixedBaseload.value !== null && localFixedBaseload.value !== undefined && localFixedBaseload.value >= 0
        ? Number(localFixedBaseload.value)
        : null,
    multiMeterCalibrationEnabled: Boolean(localMultiMeterEnabled.value),
    meterCalibrations: normalizeMeterCalibrationList(localMeters.value, {
      rule: localMonthlyAggRule.value,
      sourceYear: localMonthlySourceYear.value,
      simYear: props.simYear
    }),
    simYear: props.simYear
  }
}

const handleSave = (andGenerate) => {
  if (localMultiMeterEnabled.value) {
    const codeSeen = new Set()
    for (const m of localMeters.value) {
      const code = String(m.meterCode || '').trim()
      if (!code) {
        activeMeterTab.value = m.uid
        ElMessage.warning('存在未填写「表号 / 户号」的表计页签，请补齐或删除')
        return
      }
      if (codeSeen.has(code)) {
        activeMeterTab.value = m.uid
        ElMessage.warning(`表号【${code}】重复，请为每块表计设置唯一表号`)
        return
      }
      codeSeen.add(code)
      const badTip = (m.typicalDayEnergies || []).find(
        (r) => (r.dataDate && !(Number(r.dailyEnergyKwh) > 0)) || (!r.dataDate && Number(r.dailyEnergyKwh) > 0)
      )
      if (badTip) {
        activeMeterTab.value = m.uid
        ElMessage.warning(`表计【${m.meterName || code}】的典型日列表存在未填写完整的行`)
        return
      }
    }
    const enabledCount = localMeters.value.filter((m) => m.enabled !== false).length
    if (enabledCount === 0) {
      ElMessage.warning('多表模式下请至少启用 1 块表计')
      return
    }
  } else {
    const invalidRow = (localTypicalDays.value || []).find(
      (r) => (r.dataDate && !(Number(r.dailyEnergyKwh) > 0)) || (!r.dataDate && Number(r.dailyEnergyKwh) > 0)
    )
    if (invalidRow) {
      ElMessage.warning('典型日列表存在未填写完整的行（请补齐具体日期和单日总电量，或删除空白行）')
      return
    }
  }
  const payload = buildPayload()
  visible.value = false
  emit(andGenerate ? 'save-and-generate' : 'save-config', payload)
}

defineExpose({ open })
</script>

<style scoped>
.mode-switch-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  padding: 9px 12px;
  background: #f0f5ff;
  border: 1px solid #d6e4ff;
  border-radius: 6px;
  margin-bottom: 8px;
}
.mode-switch-left,
.mode-switch-right {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.mode-switch-label {
  font-size: 13px;
  font-weight: 700;
  color: #1e3a8a;
}
.history-rule-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px 18px;
  flex-wrap: wrap;
  padding: 8px 12px;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 6px;
  margin-bottom: 10px;
}
.history-rule-item {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.rule-label {
  font-size: 12.5px;
  font-weight: 600;
  color: #334155;
}
.section-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 8px;
  font-size: 13.5px;
  font-weight: 700;
  color: #303133;
}
.section-sub {
  font-size: 12px;
  font-weight: 400;
  color: #909399;
}
.toolbar-box {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  padding: 8px 12px;
  background: #f5f7fa;
  border-radius: 6px;
  margin-bottom: 10px;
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
  color: #606266;
}
.paste-box {
  padding: 10px 12px;
  border: 1px dashed #409eff;
  border-radius: 6px;
  margin-bottom: 10px;
  background: #ecf5ff55;
}
.month-grid {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 8px;
  margin-bottom: 10px;
}
.month-cell {
  border: 1px solid #ebeef5;
  border-radius: 6px;
  padding: 6px 8px;
  background: #fff;
}
.month-cell-label {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 4px;
  font-size: 12px;
  color: #606266;
  margin-bottom: 4px;
  font-weight: 600;
}
.month-cell-src {
  font-size: 10.5px;
  font-weight: 500;
  color: #409eff;
}
.summary-bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  font-size: 12.5px;
  padding: 8px 12px;
  background: #f0f9eb;
  border-radius: 6px;
  margin-bottom: 6px;
}
.meter-tabs {
  margin-bottom: 10px;
}
.meter-tabs :deep(.el-tabs__content) {
  padding: 12px;
}
.meter-tab-disabled {
  color: #909399;
  text-decoration: line-through;
}
.meter-meta-bar {
  padding: 10px 12px;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 6px;
  margin-bottom: 12px;
}
.meter-meta-grid {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 10px;
  margin-bottom: 8px;
}
.meter-field {
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.meter-field label {
  font-size: 12px;
  font-weight: 600;
  color: #475569;
}
.meter-meta-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  padding-top: 6px;
  border-top: 1px dashed #e2e8f0;
}
.consistency-box {
  padding: 9px 12px;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 6px;
  margin-bottom: 10px;
}
.consistency-title {
  font-size: 12px;
  font-weight: 600;
  color: #475569;
  margin-bottom: 6px;
}
.consistency-list {
  display: flex;
  flex-direction: column;
  gap: 5px;
}
.consistency-item {
  display: flex;
  align-items: baseline;
  gap: 8px;
  font-size: 12px;
  line-height: 1.5;
  padding: 4px 8px;
  border-radius: 4px;
}
.consistency-item.is-ok {
  background: #f0f9eb;
  color: #2f6f1b;
}
.consistency-item.is-info {
  background: #eff6ff;
  color: #1d4ed8;
}
.consistency-item.is-warn {
  background: #fdf6ec;
  color: #b45309;
}
.consistency-item.is-danger {
  background: #fef0f0;
  color: #c43d3d;
}
.consistency-month {
  font-weight: 700;
  white-space: nowrap;
}
.audit-scope-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 10px;
}
.audit-meta-strip {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 10px;
}
.audit-tabs :deep(.el-tabs__content) {
  padding: 10px;
}
@media (max-width: 768px) {
  .month-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .meter-meta-grid {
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

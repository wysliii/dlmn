<template>
  <div class="survey-body" v-loading="loading">
    <div :class="['left-nav-col', { 'is-public-nav': isPublic }]">
      <el-card shadow="never" class="nav-card" :body-style="{ padding: '8px' }">
        <div class="nav-list">
          <div
            v-for="sec in survey.sections"
            :key="sec.key"
            class="nav-item"
            :class="{ active: activeSection === sec.key }"
            @click="selectSection(sec.key)"
          >
            <div class="nav-title">{{ sec.label }}</div>
            <el-tag
              v-if="sec.key !== 'attachments' && survey.completeness?.sectionStats?.[sec.key]"
              size="small"
              :type="survey.completeness.sectionStats[sec.key].pct >= 100 ? 'success' : 'info'"
              effect="plain"
            >
              {{ survey.completeness.sectionStats[sec.key].filled }}/{{ survey.completeness.sectionStats[sec.key].total }}
            </el-tag>
            <el-tag v-else-if="sec.key === 'attachments'" size="small" type="primary" effect="plain">
              {{ survey.attachments?.length || 0 }}
            </el-tag>
          </div>
        </div>
      </el-card>
    </div>

    <div class="right-form-col">
      <!-- 1. 总体情况 -->
      <el-card v-show="activeSection === 'general'" shadow="never" class="sub-card">
        <template #header>
          <div class="sub-header">
            <span class="es-sec-title"><el-icon><Document /></el-icon>总体情况（{{ currentTemplateShort }}版）</span>
            <el-tag size="small" type="info">{{ survey.templateTitle }}</el-tag>
          </div>
        </template>
        <el-form label-width="140px" size="default" :disabled="!canEdit">
          <el-row :gutter="16">
            <el-col :span="24">
              <el-form-item label="单位名称（全称）" required>
                <el-input v-model="survey.surveyData.general.unitName" placeholder="请输入完整单位/学校/医院名称" />
              </el-form-item>
            </el-col>
            <el-col :xs="24" :lg="12">
              <el-form-item label="联系人">
                <el-input v-model="survey.surveyData.general.contactName" placeholder="负责人姓名" />
              </el-form-item>
            </el-col>
            <el-col :xs="24" :lg="12">
              <el-form-item label="联系方式">
                <el-input v-model="survey.surveyData.general.contactPhone" placeholder="手机/座机" />
              </el-form-item>
            </el-col>

            <el-col :xs="24" :lg="12">
              <el-form-item label="建筑面积 (m²)">
                <el-input-number v-model="survey.surveyData.general.buildingAreaM2" :min="0" :precision="2" controls-position="right" style="width: 100%" />
              </el-form-item>
            </el-col>
            <el-col :xs="24" :lg="12">
              <el-form-item label="屋顶面积 (m²)">
                <el-input-number v-model="survey.surveyData.general.roofAreaM2" :min="0" :precision="2" controls-position="right" style="width: 100%" />
              </el-form-item>
            </el-col>
            <el-col :xs="24" :lg="12">
              <el-form-item label="投运时间">
                <el-date-picker
                  v-model="survey.surveyData.general.commissionDate"
                  type="month"
                  value-format="YYYY-MM"
                  format="YYYY年MM月"
                  placeholder="选择投运年月"
                  clearable
                  style="width: 100%"
                />
              </el-form-item>
            </el-col>
            <el-col :span="24">
              <el-form-item label="楼层数">
                <div style="display: flex; gap: 6px; align-items: center; flex-wrap: wrap; width: 100%">
                  <span class="inline-lbl">地上</span>
                  <el-input-number
                    v-model="survey.surveyData.general.aboveGroundFloors"
                    :min="0"
                    :max="120"
                    :precision="0"
                    :controls="false"
                    placeholder="层"
                    style="width: 78px"
                    @change="syncFloorCountText"
                  />
                  <span class="inline-lbl">地下</span>
                  <el-input-number
                    v-model="survey.surveyData.general.undergroundFloors"
                    :min="0"
                    :max="20"
                    :precision="0"
                    :controls="false"
                    placeholder="层"
                    style="width: 78px"
                    @change="syncFloorCountText"
                  />
                  <el-input
                    v-model="survey.surveyData.general.floorCount"
                    placeholder="或补充说明"
                    style="flex: 1; min-width: 140px"
                  />
                </div>
              </el-form-item>
            </el-col>

            <el-col :span="24">
              <el-form-item label="房屋产权资料">
                <div style="display: flex; gap: 8px; flex-wrap: wrap; width: 100%">
                  <el-select v-model="survey.surveyData.general.propertyRightsStatus" placeholder="是否齐全" style="width: 135px" clearable>
                    <el-option label="齐全" value="齐全" />
                    <el-option label="部分齐全" value="部分齐全" />
                    <el-option label="待补办/缺失" value="缺失" />
                  </el-select>
                  <el-input v-model="survey.surveyData.general.propertyRightsDesc" placeholder="土地证、房产证等说明" style="flex: 1; min-width: 180px" />
                </div>
              </el-form-item>
            </el-col>

            <el-col :span="24">
              <el-form-item label="屋顶结构及防水情况">
                <div style="display: flex; gap: 10px; flex-wrap: wrap; width: 100%; align-items: center">
                  <el-checkbox-group v-model="survey.surveyData.general.roofStructures">
                    <el-checkbox label="平屋顶" />
                    <el-checkbox label="坡屋顶" />
                    <el-checkbox label="曲面屋顶" />
                  </el-checkbox-group>
                  <el-select
                    v-model="survey.surveyData.general.roofWaterproofMaterial"
                    allow-create
                    filterable
                    clearable
                    placeholder="选择防水层材料"
                    style="width: 180px"
                  >
                    <el-option v-for="m in ROOF_WATERPROOF_OPTIONS" :key="m" :label="m" :value="m" />
                  </el-select>
                  <el-date-picker
                    v-model="survey.surveyData.general.roofWaterproofDate"
                    type="year"
                    value-format="YYYY"
                    format="YYYY年"
                    placeholder="铺设年份"
                    clearable
                    style="width: 125px"
                  />
                  <el-input v-model="survey.surveyData.general.roofDesc" placeholder="踏勘防水老化/女儿墙/荷载说明" style="flex: 1; min-width: 180px" />
                </div>
              </el-form-item>
            </el-col>

            <!-- 学校专属 -->
            <template v-if="survey.templateType === 'SCHOOL'">
              <el-col :xs="24" :md="12" :xl="8">
                <el-form-item label="教职工人数 (人)">
                  <el-input-number v-model="survey.surveyData.general.staffCount" :min="0" controls-position="right" style="width: 100%" />
                </el-form-item>
              </el-col>
              <el-col :xs="24" :md="12" :xl="8">
                <el-form-item label="在校学生人数 (人)">
                  <el-input-number v-model="survey.surveyData.general.studentCount" :min="0" controls-position="right" style="width: 100%" />
                </el-form-item>
              </el-col>
              <el-col :xs="24" :md="12" :xl="8">
                <el-form-item label="住校生人数 (人)">
                  <el-input-number v-model="survey.surveyData.general.boardingStudentCount" :min="0" controls-position="right" style="width: 100%" />
                </el-form-item>
              </el-col>
              <el-col :xs="24" :xl="12">
                <el-form-item label="寒假时间">
                  <div class="survey-vac-range-row">
                    <el-date-picker
                      v-model="winterVacationRange"
                      type="daterange"
                      unlink-panels
                      clearable
                      range-separator="至"
                      start-placeholder="寒假开始日期"
                      end-placeholder="寒假结束日期"
                      value-format="YYYY-MM-DD"
                      format="YYYY-MM-DD"
                      style="flex: 1; min-width: 220px"
                    />
                    <el-tag v-if="winterVacationDays > 0" size="small" type="primary" effect="plain">
                      {{ winterVacationDays }}天
                    </el-tag>
                  </div>
                </el-form-item>
              </el-col>
              <el-col :xs="24" :xl="12">
                <el-form-item label="暑假时间">
                  <div class="survey-vac-range-row">
                    <el-date-picker
                      v-model="summerVacationRange"
                      type="daterange"
                      unlink-panels
                      clearable
                      range-separator="至"
                      start-placeholder="暑假开始日期"
                      end-placeholder="暑假结束日期"
                      value-format="YYYY-MM-DD"
                      format="YYYY-MM-DD"
                      style="flex: 1; min-width: 220px"
                    />
                    <el-tag v-if="summerVacationDays > 0" size="small" type="danger" effect="plain">
                      {{ summerVacationDays }}天
                    </el-tag>
                  </div>
                </el-form-item>
              </el-col>
              <el-col :span="24">
                <el-form-item label="寒暑假补充说明">
                  <el-input v-model="survey.surveyData.general.vacationRemark" placeholder="寒暑假期间校园留校/值班情况说明" />
                </el-form-item>
              </el-col>
            </template>

            <!-- 医院专属 -->
            <template v-else-if="survey.templateType === 'HOSPITAL'">
              <el-col :xs="24" :md="12" :xl="8">
                <el-form-item label="职工人数 (人)">
                  <el-input-number v-model="survey.surveyData.general.hospitalStaffCount" :min="0" controls-position="right" style="width: 100%" />
                </el-form-item>
              </el-col>
              <el-col :xs="24" :md="12" :xl="8">
                <el-form-item label="床位数 (张)">
                  <el-input-number v-model="survey.surveyData.general.bedCount" :min="0" controls-position="right" style="width: 100%" />
                </el-form-item>
              </el-col>
              <el-col :xs="24" :md="12" :xl="8">
                <el-form-item label="上年住院人数 (人)">
                  <el-input-number v-model="survey.surveyData.general.lastYearInpatients" :min="0" controls-position="right" style="width: 100%" />
                </el-form-item>
              </el-col>
            </template>

            <!-- 机关单位专属 -->
            <template v-else>
              <el-col :xs="24" :lg="12">
                <el-form-item label="单位人数 (人)">
                  <el-input-number v-model="survey.surveyData.general.agencyStaffCount" :min="0" controls-position="right" style="width: 100%" />
                </el-form-item>
              </el-col>
            </template>

            <el-col :span="24">
              <el-form-item label="踏勘总结备注">
                <el-input v-model="survey.remark" type="textarea" :rows="2" placeholder="总体改造条件、限制因素或业主诉求" />
              </el-form-item>
            </el-col>
          </el-row>
        </el-form>
      </el-card>

      <!-- 2. 电力供应 -->
      <el-card v-show="activeSection === 'electricity'" shadow="never" class="sub-card">
        <template #header>
          <div class="sub-header">
            <span class="es-sec-title"><el-icon><Lightning /></el-icon>电力供应与电费账单</span>
            <div v-if="!isPublic" style="display: flex; gap: 8px; align-items: center">
              <el-tag size="small" type="info">
                项目 8760 模拟任务：{{ survey.projectLinkage?.simTaskCount || 0 }} 个 · 表计批次：{{ survey.projectLinkage?.batchCount || 0 }} 批
              </el-tag>
              <el-button
                v-if="authStore.canNavigate('/loadsim/raw-import', 'loadsim:raw:list')"
                link
                type="primary"
                size="small"
                @click="$router.push('/loadsim/raw-import')"
              >
                去导入负荷曲线 →
              </el-button>
            </div>
          </div>
        </template>

        <div class="section-toolbar">
          <div style="display: flex; align-items: center; gap: 8px; flex-wrap: wrap">
            <span style="font-weight: 600; font-size: 13px">变压器台数及容量明细</span>
            <el-tag size="small" type="primary" effect="plain">
              共 {{ liveTransformerStats.count }} 台 · 总装机 {{ fmtNum(liveTransformerStats.totalKva) }} kVA
            </el-tag>
            <el-tag v-if="liveTransformerStats.activeKva !== liveTransformerStats.totalKva" size="small" type="success" effect="plain">
              在用 {{ fmtNum(liveTransformerStats.activeKva) }} kVA
            </el-tag>
          </div>
          <div v-if="canEdit" style="display: flex; gap: 6px; align-items: center; flex-wrap: wrap">
            <el-dropdown @command="quickAddTransformer">
              <el-button size="small" plain>
                快选常用容量 <el-icon class="el-icon--right"><ArrowDown /></el-icon>
              </el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item v-for="cap in QUICK_TRANSFORMER_CAPS" :key="cap" :command="cap">
                    + 1 台 {{ cap }} kVA 变压器
                  </el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
            <el-button size="small" type="primary" @click="addTransformer()">+ 添加变压器</el-button>
          </div>
        </div>

        <el-table :data="survey.surveyData.electricity.transformers" border size="small" style="margin-bottom: 12px">
          <el-table-column label="变压器/配电室名称" min-width="135">
            <template #default="{ row }">
              <el-input v-model="row.name" :disabled="!canEdit" size="small" placeholder="如：1#主变" />
            </template>
          </el-table-column>
          <el-table-column label="类型" width="145">
            <template #default="{ row }">
              <el-select v-model="row.transformerType" :disabled="!canEdit" size="small" allow-create filterable clearable placeholder="选择类型" style="width: 100%">
                <el-option v-for="tp in TRANSFORMER_TYPE_OPTIONS" :key="tp" :label="tp" :value="tp" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="单台容量(kVA)" width="135">
            <template #default="{ row }">
              <el-select
                :model-value="row.capacityKva"
                :disabled="!canEdit"
                size="small"
                allow-create
                filterable
                clearable
                placeholder="选或输容量"
                style="width: 100%"
                @change="(v) => onTransformerCapChange(row, v)"
              >
                <el-option v-for="c in TRANSFORMER_CAPACITY_OPTIONS" :key="c" :label="`${c} kVA`" :value="c" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="台数" width="80">
            <template #default="{ row }">
              <el-input-number v-model="row.count" :disabled="!canEdit" :min="1" :max="99" :precision="0" :controls="false" size="small" style="width: 100%" />
            </template>
          </el-table-column>
          <el-table-column label="小计(kVA)" width="98" align="right">
            <template #default="{ row }">
              <b>{{ fmtNum(Number(row.capacityKva || 0) * Math.max(1, Number(row.count || 1))) }}</b>
            </template>
          </el-table-column>
          <el-table-column label="型号系列" width="130">
            <template #default="{ row }">
              <el-select v-model="row.model" :disabled="!canEdit" size="small" allow-create filterable clearable placeholder="SCB13等" style="width: 100%">
                <el-option v-for="md in TRANSFORMER_MODEL_OPTIONS" :key="md" :label="md" :value="md" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="运行状态" width="105">
            <template #default="{ row }">
              <el-select v-model="row.status" :disabled="!canEdit" size="small" style="width: 100%">
                <el-option v-for="st in TRANSFORMER_STATUS_OPTIONS" :key="st" :label="st" :value="st" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column v-if="canEdit" width="52" align="center">
            <template #default="{ $index }">
              <el-button link type="danger" size="small" @click="survey.surveyData.electricity.transformers.splice($index, 1)">删</el-button>
            </template>
          </el-table-column>
        </el-table>

        <el-form label-width="145px" size="default" :disabled="!canEdit">
          <el-row :gutter="16">
            <el-col :xs="24" :lg="12">
              <el-form-item label="电压等级 (kV)">
                <el-select v-model="survey.surveyData.electricity.voltageLevel" allow-create filterable style="width: 100%">
                  <el-option label="0.4kV" value="0.4kV" />
                  <el-option label="10kV" value="10kV" />
                  <el-option label="35kV" value="35kV" />
                  <el-option label="110kV" value="110kV" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :xs="24" :lg="12">
              <el-form-item label="电户号">
                <el-input v-model="survey.surveyData.electricity.accountNo" placeholder="国网/蒙电户号" />
              </el-form-item>
            </el-col>
            <el-col :xs="24" :lg="12">
              <el-form-item label="8760h 负荷曲线">
                <el-select v-model="survey.surveyData.electricity.load8760Status" style="width: 100%">
                  <el-option label="已调取并入库" value="已调取" />
                  <el-option label="业主配合调取中" value="协调中" />
                  <el-option label="暂无法提供" value="未提供" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :xs="24" :lg="12">
              <el-form-item label="电价及结算方式">
                <el-select v-model="survey.surveyData.electricity.tariffSettlementMode" placeholder="选择结算方式" style="width: 100%" clearable>
                  <el-option label="单一制固定电价" value="单一制固定电价" />
                  <el-option label="单一制分时电价" value="单一制分时电价" />
                  <el-option label="两部制分时电价" value="两部制分时电价" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :span="24">
              <el-form-item label="电价明细 (元/kWh)">
                <div class="tariff-grid">
                  <div v-if="isFixedTariffMode" class="tariff-cell">
                    <span class="tariff-lbl">固定单价</span>
                    <el-input-number v-model="survey.surveyData.electricity.fixedPrice" :min="0" :precision="4" :controls="false" placeholder="元/kWh" style="width: 100%" />
                  </div>
                  <template v-if="isTouTariffMode">
                    <div class="tariff-cell">
                      <span class="tariff-lbl">尖峰(选填)</span>
                      <el-input-number v-model="survey.surveyData.electricity.tipPrice" :min="0" :precision="4" :controls="false" placeholder="元/kWh" style="width: 100%" />
                    </div>
                    <div class="tariff-cell">
                      <span class="tariff-lbl">高峰</span>
                      <el-input-number v-model="survey.surveyData.electricity.peakPrice" :min="0" :precision="4" :controls="false" placeholder="元/kWh" style="width: 100%" />
                    </div>
                    <div class="tariff-cell">
                      <span class="tariff-lbl">平段</span>
                      <el-input-number v-model="survey.surveyData.electricity.flatPrice" :min="0" :precision="4" :controls="false" placeholder="元/kWh" style="width: 100%" />
                    </div>
                    <div class="tariff-cell">
                      <span class="tariff-lbl">低谷</span>
                      <el-input-number v-model="survey.surveyData.electricity.valleyPrice" :min="0" :precision="4" :controls="false" placeholder="元/kWh" style="width: 100%" />
                    </div>
                  </template>
                </div>
              </el-form-item>
            </el-col>

            <el-col v-if="survey.surveyData.electricity.tariffSettlementMode === '两部制分时电价'" :span="24">
              <el-form-item label="基本电费计费方式">
                <div style="display: flex; gap: 8px; flex-wrap: wrap; width: 100%">
                  <el-select v-model="survey.surveyData.electricity.basicDemandMode" placeholder="容量/需量" clearable style="width: 160px">
                    <el-option label="按变压器容量" value="按变压器容量" />
                    <el-option label="按最大需量" value="按最大需量" />
                  </el-select>
                  <el-input-number
                    v-model="survey.surveyData.electricity.basicDemandPrice"
                    :min="0"
                    :precision="2"
                    :controls="false"
                    placeholder="基本电价(元/kVA或kW·月)"
                    style="flex: 1; min-width: 180px"
                  />
                </div>
              </el-form-item>
            </el-col>
            <el-col :xs="24" :lg="12">
              <el-form-item label="电价补充说明">
                <el-input v-model="survey.surveyData.electricity.priceSummaryText" placeholder="如：单一制0.58元/kWh 或 基本电费补充说明" />
              </el-form-item>
            </el-col>
            <el-col :xs="24" :lg="12">
              <el-form-item label="8760h曲线调取备注">
                <el-input v-model="survey.surveyData.electricity.load8760Remark" placeholder="调取渠道、时间范围或联系人备注" />
              </el-form-item>
            </el-col>
            <el-col :span="24">
              <el-form-item label="变压器补充备注(选填)">
                <el-input v-model="survey.surveyData.electricity.transformerText" placeholder="优先在上方表格逐项选择填写以便自动汇总；如有特殊配电说明可在此补充" />
              </el-form-item>
            </el-col>
          </el-row>
        </el-form>

        <div class="bill-divider-bar">
          <span class="bill-divider-title">历年及今年（{{ currentYear }}）已产生电费与用电量账单</span>
          <div v-if="canEdit" style="display: flex; gap: 6px; align-items: center">
            <el-select v-model="addYearDraft.electricity" size="small" placeholder="补加年份" style="width: 105px">
              <el-option v-for="y in availableYearsToAdd('electricity')" :key="y" :label="`${y} 年`" :value="y" />
            </el-select>
            <el-button size="small" plain :disabled="!addYearDraft.electricity" @click="addBillYear('electricity', true, true, false)">
              + 添加年份
            </el-button>
          </div>
        </div>

        <el-alert
          type="info"
          :closable="false"
          style="margin-bottom: 10px"
          :title="`提示：${currentYear} 年可仅填目前已出账月份的电费（万元）和用电量（万kWh），未出账月份留空即可，系统会自动汇总“今年已产生”数据并核算平均电价。`"
        />

        <div class="bill-year-row" :class="{ 'is-current-year': yr === currentYear }" v-for="yr in sortedElecYears" :key="'e-' + yr">
          <div class="bill-year-head">
            <div class="bill-year-top">
              <span class="yr-badge">{{ yr }} 年</span>
              <el-tag v-if="yr === currentYear" size="small" type="warning" effect="dark">今年·已产生</el-tag>
              <el-tag v-if="filledElecMonthCount(yr) > 0" size="small" :type="yr === currentYear && filledElecMonthCount(yr) < 12 ? 'primary' : 'success'" effect="plain">
                {{ yr === currentYear && filledElecMonthCount(yr) < 12 ? `已产生 ${filledElecMonthCount(yr)} 个月` : `已填 ${filledElecMonthCount(yr)}/12 月` }}
              </el-tag>
              <el-tag v-if="calcAvgPrice(survey.surveyData.electricity.annualFees[String(yr)], survey.surveyData.electricity.annualKwhs[String(yr)])" size="small" type="info" effect="plain">
                均价 {{ calcAvgPrice(survey.surveyData.electricity.annualFees[String(yr)], survey.surveyData.electricity.annualKwhs[String(yr)]) }} 元/kWh
              </el-tag>
              <div class="bill-year-actions">
                <el-button v-if="canEdit" link type="primary" size="small" @click="sumElecMonthsToYear(yr, true)">按逐月重新汇总</el-button>
                <el-button
                  size="small"
                  class="month-toggle-btn"
                  :class="{ 'is-open': isMonthExpanded('electricity', yr) }"
                  @click="toggleMonthExpand('electricity', yr)"
                >
                  <span>{{ isMonthExpanded('electricity', yr) ? '收起逐月' : '展开逐月明细' }}</span>
                  <el-icon class="toggle-chevron"><ArrowUp v-if="isMonthExpanded('electricity', yr)" /><ArrowDown v-else /></el-icon>
                </el-button>
              </div>
            </div>
            <div class="bill-year-inputs">
              <div class="bill-field-pair">
                <span class="lbl-sm">{{ yr === currentYear ? '已产生电费(万元)：' : '年度电费(万元)：' }}</span>
                <el-input-number v-model="survey.surveyData.electricity.annualFees[String(yr)]" :disabled="!canEdit" :min="0" :precision="4" :controls="false" size="small" style="width: 120px" />
              </div>
              <div class="bill-field-pair">
                <span class="lbl-sm">{{ yr === currentYear ? '已产生电量(万kWh)：' : '年用电量(万kWh)：' }}</span>
                <el-input-number v-model="survey.surveyData.electricity.annualKwhs[String(yr)]" :disabled="!canEdit" :min="0" :precision="2" :controls="false" size="small" style="width: 120px" />
              </div>
            </div>
          </div>

          <div v-show="isMonthExpanded('electricity', yr)" class="months-grid">
            <div v-for="m in 12" :key="m" class="m-cell dual">
              <span class="m-title">{{ m }}月</span>
              <el-input-number
                v-model="ensureMonthlyList('electricity', 'monthlyFees', yr)[m - 1]"
                :disabled="!canEdit"
                :min="0"
                :precision="3"
                :controls="false"
                size="small"
                placeholder="电费(万)"
                style="width: 100%"
                @change="onElecMonthlyChange(yr)"
              />
              <el-input-number
                v-model="ensureMonthlyList('electricity', 'monthlyKwhs', yr)[m - 1]"
                :disabled="!canEdit"
                :min="0"
                :precision="2"
                :controls="false"
                size="small"
                placeholder="电量(万kWh)"
                style="width: 100%; margin-top: 3px"
                @change="onElecMonthlyChange(yr)"
              />
            </div>
          </div>
        </div>
      </el-card>

      <!-- 3. 燃气情况 -->
      <el-card v-show="activeSection === 'gas'" shadow="never" class="sub-card">
        <template #header>
          <div class="sub-header">
            <span class="es-sec-title"><el-icon><Odometer /></el-icon>燃气使用与费用情况</span>
            <el-switch v-model="survey.surveyData.gas.hasGas" :disabled="!canEdit" active-text="有燃气" inactive-text="无燃气" />
          </div>
        </template>
        <el-form label-width="150px" size="default" :disabled="!canEdit || !survey.surveyData.gas.hasGas">
          <el-row :gutter="16">
            <template v-if="survey.templateType === 'SCHOOL'">
              <el-col :xs="24" :lg="12">
                <el-form-item label="供暖季气价(元/m³)">
                  <el-input-number v-model="survey.surveyData.gas.heatingSeasonPrice" :min="0" :precision="3" controls-position="right" style="width: 100%" />
                </el-form-item>
              </el-col>
              <el-col :xs="24" :lg="12">
                <el-form-item label="非供暖季气价(元/m³)">
                  <el-input-number v-model="survey.surveyData.gas.nonHeatingSeasonPrice" :min="0" :precision="3" controls-position="right" style="width: 100%" />
                </el-form-item>
              </el-col>
            </template>
            <template v-else>
              <el-col :xs="24" :lg="12">
                <el-form-item label="燃气单价 (元/m³)">
                  <el-input-number v-model="survey.surveyData.gas.unitPrice" :min="0" :precision="3" controls-position="right" style="width: 100%" />
                </el-form-item>
              </el-col>
              <el-col :xs="24" :lg="12">
                <el-form-item label="收费形式">
                  <el-select v-model="survey.surveyData.gas.pricingMode" placeholder="选择收费形式" style="width: 100%" clearable>
                    <el-option label="单一制固定气价" value="单一制固定气价" />
                    <el-option label="阶梯气价" value="阶梯气价" />
                  </el-select>
                </el-form-item>
              </el-col>
            </template>
          </el-row>
        </el-form>

        <div class="bill-divider-bar">
          <span class="bill-divider-title">历年及今年（{{ currentYear }}）燃气费用与用气量</span>
          <div v-if="canEdit && survey.surveyData.gas.hasGas" style="display: flex; gap: 6px; align-items: center">
            <el-select v-model="addYearDraft.gas" size="small" placeholder="补加年份" style="width: 105px">
              <el-option v-for="y in availableYearsToAdd('gas')" :key="y" :label="`${y} 年`" :value="y" />
            </el-select>
            <el-button size="small" plain :disabled="!addYearDraft.gas" @click="addBillYear('gas', false, false, false, true)">
              + 添加年份
            </el-button>
          </div>
        </div>

        <div class="gas-year-list">
          <div class="bill-year-row" :class="{ 'is-current-year': yr === currentYear }" v-for="yr in sortedGasYears" :key="'g-' + yr">
            <div class="bill-year-inputs">
              <span class="yr-badge">{{ yr }} 年</span>
              <el-tag v-if="yr === currentYear" size="small" type="warning" effect="dark">今年·已产生</el-tag>
              <div class="bill-field-pair">
                <span class="lbl-sm">燃气费(万元)：</span>
                <el-input-number v-model="survey.surveyData.gas.annualFees[String(yr)]" :disabled="!canEdit || !survey.surveyData.gas.hasGas" :min="0" :precision="4" :controls="false" size="small" style="width: 120px" />
              </div>
              <div class="bill-field-pair">
                <span class="lbl-sm">用气量(万m³)：</span>
                <el-input-number v-model="ensureAnnualVolumesMap()[String(yr)]" :disabled="!canEdit || !survey.surveyData.gas.hasGas" :min="0" :precision="3" :controls="false" size="small" style="width: 120px" />
              </div>
              <el-tag v-if="calcAvgPrice(survey.surveyData.gas.annualFees[String(yr)], ensureAnnualVolumesMap()[String(yr)])" size="small" type="info" effect="plain">
                均价 {{ calcAvgPrice(survey.surveyData.gas.annualFees[String(yr)], ensureAnnualVolumesMap()[String(yr)]) }} 元/m³
              </el-tag>
            </div>
          </div>
        </div>

        <el-form label-width="140px" size="default" :disabled="!canEdit || !survey.surveyData.gas.hasGas" style="margin-top: 8px">
          <el-form-item label="燃气用途及补充">
            <el-input v-model="survey.surveyData.gas.remark" placeholder="如：食堂灶具用气 / 燃气锅炉供暖用气" />
          </el-form-item>
        </el-form>
      </el-card>

      <!-- 4. 用水情况 -->
      <el-card v-show="activeSection === 'water'" shadow="never" class="sub-card">
        <template #header><span class="es-sec-title"><el-icon><Pouring /></el-icon>用水供应、账单、水龙头与中水情况</span></template>
        <el-form label-width="150px" size="default" :disabled="!canEdit">
          <el-row :gutter="16">
            <el-col :xs="24" :lg="12">
              <el-form-item label="供水单位">
                <el-input v-model="survey.surveyData.water.supplier" placeholder="如：市政自来水公司" />
              </el-form-item>
            </el-col>
            <el-col :xs="24" :lg="12">
              <el-form-item label="供水单价 (元/t)">
                <el-input-number v-model="survey.surveyData.water.unitPrice" :min="0" :precision="3" controls-position="right" style="width: 100%" />
              </el-form-item>
            </el-col>
            <el-col :span="24">
              <el-form-item label="绿化用水情况">
                <div style="display: flex; gap: 8px; flex-wrap: wrap; width: 100%">
                  <el-select v-model="survey.surveyData.water.greeningUseDomestic" placeholder="是否用生活水" style="width: 140px" clearable>
                    <el-option label="使用生活用水" value="是" />
                    <el-option label="非生活用水" value="否" />
                    <el-option label="无大面积绿化" value="无绿化" />
                  </el-select>
                  <el-select v-model="survey.surveyData.water.greeningSeparateMeter" placeholder="是否单独计量" style="width: 140px" clearable>
                    <el-option label="有单独计量" value="是" />
                    <el-option label="无单独计量" value="否" />
                  </el-select>
                  <el-input v-model="survey.surveyData.water.greeningDesc" placeholder="绿化面积/灌溉方式补充" style="flex: 1; min-width: 180px" />
                </div>
              </el-form-item>
            </el-col>
            <el-col :span="24">
              <el-form-item label="主要用水方向">
                <el-checkbox-group v-model="survey.surveyData.water.mainUsages">
                  <el-checkbox label="净化后饮用" />
                  <el-checkbox label="卫生间" />
                  <el-checkbox label="洗浴" />
                  <el-checkbox label="食堂厨房" />
                  <el-checkbox label="医疗实验" />
                  <el-checkbox label="绿化" />
                </el-checkbox-group>
              </el-form-item>
            </el-col>
            <el-col v-if="survey.templateType === 'SCHOOL'" :span="24">
              <el-form-item label="中水利用情况">
                <el-input v-model="survey.surveyData.water.reclaimedWaterDesc" placeholder="是否有中水处理设施/雨水回用及回用用途" />
              </el-form-item>
            </el-col>
          </el-row>
        </el-form>

        <div class="section-toolbar">
          <div style="display: flex; align-items: center; gap: 8px">
            <span style="font-weight: 600; font-size: 13px">水龙头形式及数量（现场拍照计数）</span>
            <el-tag size="small" type="info" effect="plain">合计 {{ faucetTotalCount }} 个</el-tag>
          </div>
          <el-button v-if="canEdit" size="small" type="primary" @click="addFaucet">+ 新增水龙头区域</el-button>
        </div>
        <el-table :data="survey.surveyData.water.faucets" border size="small" style="margin-bottom: 10px">
          <el-table-column label="区域(教学楼/卫生间等)" min-width="150"><template #default="{ row }"><el-input v-model="row.area" :disabled="!canEdit" size="small" /></template></el-table-column>
          <el-table-column label="水龙头形式" width="160">
            <template #default="{ row }">
              <el-select v-model="row.type" :disabled="!canEdit" size="small" allow-create filterable style="width: 100%">
                <el-option label="普通螺旋水龙头" value="普通水龙头" />
                <el-option label="快开陶瓷芯" value="快开水龙头" />
                <el-option label="脚踏延时/感应" value="感应/延时节水龙头" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="数量(个)" width="100"><template #default="{ row }"><el-input-number v-model="row.count" :disabled="!canEdit" :min="0" :precision="0" :controls="false" size="small" style="width: 100%" /></template></el-table-column>
          <el-table-column label="备注" min-width="130"><template #default="{ row }"><el-input v-model="row.remark" :disabled="!canEdit" size="small" /></template></el-table-column>
          <el-table-column v-if="canEdit" width="52" align="center"><template #default="{ $index }"><el-button link type="danger" size="small" @click="survey.surveyData.water.faucets.splice($index, 1)">删</el-button></template></el-table-column>
        </el-table>
        <el-input
          v-model="survey.surveyData.water.faucetSummaryText"
          :disabled="!canEdit"
          size="small"
          placeholder="水龙头汇总描述（如：普通螺旋水龙头约120个，冲水阀40个）"
          style="margin-bottom: 12px"
        />

        <div class="bill-divider-bar">
          <span class="bill-divider-title">历年及今年（{{ currentYear }}）水费与逐月水费/水量账单</span>
          <div v-if="canEdit" style="display: flex; gap: 6px; align-items: center">
            <el-select v-model="addYearDraft.water" size="small" placeholder="补加年份" style="width: 105px">
              <el-option v-for="y in availableYearsToAdd('water')" :key="y" :label="`${y} 年`" :value="y" />
            </el-select>
            <el-button size="small" plain :disabled="!addYearDraft.water" @click="addBillYear('water', true, false, true)">
              + 添加年份
            </el-button>
          </div>
        </div>

        <div class="bill-year-row" :class="{ 'is-current-year': yr === currentYear }" v-for="yr in sortedWaterYears" :key="'w-' + yr">
          <div class="bill-year-head">
            <div class="bill-year-top">
              <span class="yr-badge">{{ yr }} 年</span>
              <el-tag v-if="yr === currentYear" size="small" type="warning" effect="dark">今年·已产生</el-tag>
              <el-tag v-if="calcAvgPrice(survey.surveyData.water.annualFees[String(yr)], ensureAnnualTonsMap()[String(yr)])" size="small" type="info" effect="plain">
                均价 {{ calcAvgPrice(survey.surveyData.water.annualFees[String(yr)], ensureAnnualTonsMap()[String(yr)]) }} 元/t
              </el-tag>
              <div class="bill-year-actions">
                <el-button v-if="canEdit" link type="primary" size="small" @click="sumWaterMonthsToYear(yr, true)">按逐月重新汇总</el-button>
                <el-button
                  size="small"
                  class="month-toggle-btn"
                  :class="{ 'is-open': isMonthExpanded('water', yr) }"
                  @click="toggleMonthExpand('water', yr)"
                >
                  <span>{{ isMonthExpanded('water', yr) ? '收起逐月' : '展开逐月明细' }}</span>
                  <el-icon class="toggle-chevron"><ArrowUp v-if="isMonthExpanded('water', yr)" /><ArrowDown v-else /></el-icon>
                </el-button>
              </div>
            </div>
            <div class="bill-year-inputs">
              <div class="bill-field-pair">
                <span class="lbl-sm">{{ yr === currentYear ? '已产生水费(万元)：' : '年度水费(万元)：' }}</span>
                <el-input-number v-model="survey.surveyData.water.annualFees[String(yr)]" :disabled="!canEdit" :min="0" :precision="4" :controls="false" size="small" style="width: 120px" />
              </div>
              <div class="bill-field-pair">
                <span class="lbl-sm">用水量(万t)：</span>
                <el-input-number v-model="ensureAnnualTonsMap()[String(yr)]" :disabled="!canEdit" :min="0" :precision="3" :controls="false" size="small" style="width: 120px" />
              </div>
            </div>
          </div>
          <div v-show="isMonthExpanded('water', yr)" class="months-grid">
            <div v-for="m in 12" :key="m" class="m-cell dual">
              <span class="m-title">{{ m }}月</span>
              <el-input-number
                v-model="ensureMonthlyList('water', 'monthlyFees', yr)[m - 1]"
                :disabled="!canEdit"
                :min="0"
                :precision="3"
                :controls="false"
                size="small"
                placeholder="水费(万)"
                style="width: 100%"
                @change="onWaterMonthlyChange(yr)"
              />
              <el-input-number
                v-model="ensureMonthlyList('water', 'monthlyTons', yr)[m - 1]"
                :disabled="!canEdit"
                :min="0"
                :precision="3"
                :controls="false"
                size="small"
                placeholder="水量(万t)"
                style="width: 100%; margin-top: 3px"
                @change="onWaterMonthlyChange(yr)"
              />
            </div>
          </div>
        </div>
      </el-card>

      <!-- 5. 供暖与建筑 -->
      <SurveySectionHeating
        v-show="activeSection === 'heating'"
        :heating="survey.surveyData.heating"
        :general="survey.surveyData.general"
        :template-type="survey.templateType"
        :can-edit="canEdit"
        @reset-buildings="resetDefaultBuildings"
      />

      <!-- 6/7/8. 热水 / 照明 / 空调 -->
      <SurveySectionHvacLighting
        v-show="activeSection === 'hotWater' || activeSection === 'lighting' || activeSection === 'hvac'"
        :mode="activeSection"
        :hot-water="survey.surveyData.hotWater"
        :lighting="survey.surveyData.lighting"
        :hvac="survey.surveyData.hvac"
        :template-type="survey.templateType"
        :can-edit="canEdit"
      />

      <!-- 9. 运维管理 -->
      <el-card v-show="activeSection === 'operation'" shadow="never" class="sub-card">
        <template #header><span class="es-sec-title"><el-icon><Tools /></el-icon>物业运维与备品备件界面</span></template>
        <el-form label-width="155px" size="default" :disabled="!canEdit">
          <el-row :gutter="16">
            <el-col :xs="24" :lg="12">
              <el-form-item label="物业服务公司">
                <el-input v-model="survey.surveyData.operation.propertyCompany" placeholder="如无不填" />
              </el-form-item>
            </el-col>
            <el-col :xs="24" :lg="12">
              <el-form-item label="物业费 (万元/年)">
                <el-input-number v-model="survey.surveyData.operation.propertyFeeWan" :min="0" :precision="2" controls-position="right" style="width: 100%" />
              </el-form-item>
            </el-col>
            <el-col :span="24">
              <el-form-item label="自主运维情况">
                <div style="display: flex; gap: 8px; flex-wrap: wrap; width: 100%">
                  <el-select v-model="survey.surveyData.operation.selfMaintHas" placeholder="全职运维" style="width: 120px" clearable>
                    <el-option label="有全职运维" value="是" />
                    <el-option label="无全职运维" value="否" />
                  </el-select>
                  <el-input-number v-model="survey.surveyData.operation.selfMaintStaffCount" :min="0" :precision="0" :controls="false" placeholder="人数" style="width: 90px" />
                  <el-input-number v-model="survey.surveyData.operation.selfMaintAnnualFeeWan" :min="0" :precision="2" :controls="false" placeholder="年费用(万元)" style="width: 115px" />
                  <el-input v-model="survey.surveyData.operation.selfMaintScope" placeholder="服务范围(水电气维修等)" style="width: 190px" />
                  <el-input v-model="survey.surveyData.operation.selfMaintDesc" placeholder="补充说明" style="flex: 1; min-width: 150px" />
                </div>
              </el-form-item>
            </el-col>
            <el-col :span="24">
              <el-form-item label="外委维修情况">
                <div style="display: flex; gap: 8px; flex-wrap: wrap; width: 100%">
                  <el-select v-model="survey.surveyData.operation.outsourceHas" placeholder="是否外委" style="width: 120px" clearable>
                    <el-option label="临时外委" value="是" />
                    <el-option label="无外委" value="否" />
                  </el-select>
                  <el-input-number v-model="survey.surveyData.operation.outsourceAnnualFeeWan" :min="0" :precision="2" :controls="false" placeholder="预估年费(万元)" style="width: 130px" />
                  <el-input v-model="survey.surveyData.operation.outsourceScope" placeholder="外委范围" style="width: 200px" />
                  <el-input v-model="survey.surveyData.operation.outsourceDesc" placeholder="说明" style="flex: 1; min-width: 160px" />
                </div>
              </el-form-item>
            </el-col>
            <el-col :xs="24" :md="12" :xl="8">
              <el-form-item label="单件分界金额(元)">
                <el-input-number
                  v-model="survey.surveyData.operation.sparePartsLimitYuan"
                  :min="0"
                  :precision="0"
                  controls-position="right"
                  placeholder="如 500"
                  style="width: 100%"
                />
              </el-form-item>
            </el-col>
            <el-col :xs="24" :md="12" :xl="8">
              <el-form-item label="备品备件价格分界线">
                <el-select
                  v-model="survey.surveyData.operation.sparePartsBoundary"
                  allow-create
                  filterable
                  clearable
                  placeholder="选择或说明分界方式"
                  style="width: 100%"
                >
                  <el-option v-for="b in SPARE_PARTS_BOUNDARY_OPTIONS" :key="b" :label="b" :value="b" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :xs="24" :md="12" :xl="8">
              <el-form-item label="备品备件供应方">
                <el-select
                  v-model="survey.surveyData.operation.sparePartsSupplier"
                  allow-create
                  filterable
                  clearable
                  placeholder="选择供应方"
                  style="width: 100%"
                >
                  <el-option v-for="sp in SPARE_PARTS_SUPPLIER_OPTIONS" :key="sp" :label="sp" :value="sp" />
                </el-select>
              </el-form-item>
            </el-col>
          </el-row>
        </el-form>
      </el-card>

      <!-- 10. 附件与统计 -->
      <SurveyAttachmentsAndStats
        v-show="activeSection === 'attachments'"
        :project-id="projectId"
        :share-token="shareToken"
        :filler-name="fillerName"
        :attachments="survey.attachments || []"
        :completeness="survey.completeness || {}"
        :metrics="survey.metrics || {}"
        :sections="survey.sections || []"
        :can-edit="canEdit && canUpload"
        :can-ai="canAi"
        :can-remove="canRemove"
        @jump-section="selectSection"
        @attachments-changed="$emit('attachments-changed')"
        @attachment-uploaded="$emit('attachment-uploaded', $event)"
        @attachment-deleted="$emit('attachment-deleted', $event)"
        @ai-extract-attachments="$emit('ai-extract-attachments')"
      />
    </div>
  </div>
</template>

<script setup>
import { ref, computed } from 'vue'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/store/authStore'
import SurveySectionHeating from './SurveySectionHeating.vue'
import SurveySectionHvacLighting from './SurveySectionHvacLighting.vue'
import SurveyAttachmentsAndStats from './SurveyAttachmentsAndStats.vue'
import {
  getCurrentYear,
  getDefaultBillYears,
  TRANSFORMER_CAPACITY_OPTIONS,
  QUICK_TRANSFORMER_CAPS,
  TRANSFORMER_TYPE_OPTIONS,
  TRANSFORMER_MODEL_OPTIONS,
  TRANSFORMER_STATUS_OPTIONS,
  ROOF_WATERPROOF_OPTIONS,
  SPARE_PARTS_BOUNDARY_OPTIONS,
  SPARE_PARTS_SUPPLIER_OPTIONS
} from './surveyFieldOptions'

const props = defineProps({
  survey: { type: Object, required: true },
  activeSection: { type: String, default: 'general' },
  projectId: { type: Number, default: 0 },
  canEdit: { type: Boolean, default: true },
  canUpload: { type: Boolean, default: true },
  canAi: { type: Boolean, default: false },
  canRemove: { type: Boolean, default: false },
  isPublic: { type: Boolean, default: false },
  shareToken: { type: String, default: '' },
  fillerName: { type: String, default: '' },
  loading: { type: Boolean, default: false }
})

const emit = defineEmits(['update:activeSection', 'attachments-changed', 'attachment-uploaded', 'attachment-deleted', 'ai-extract-attachments'])

const authStore = useAuthStore()
const currentYear = getCurrentYear()
const addYearDraft = ref({ electricity: null, gas: null, water: null })
const expandedMonths = ref({})

const selectSection = (key) => {
  emit('update:activeSection', key)
}

const currentTemplateShort = computed(() => {
  if (props.survey.templateType === 'SCHOOL') return '学校'
  if (props.survey.templateType === 'HOSPITAL') return '医院'
  return '机关单位'
})

const syncFloorCountText = () => {
  const g = props.survey.surveyData?.general
  if (!g) return
  const parts = []
  if (Number(g.aboveGroundFloors) > 0) parts.push(`地上${g.aboveGroundFloors}层`)
  if (Number(g.undergroundFloors) > 0) parts.push(`地下${g.undergroundFloors}层`)
  if (parts.length > 0) {
    g.floorCount = parts.join('、')
  }
}

const liveTransformerStats = computed(() => {
  const trs = props.survey.surveyData?.electricity?.transformers || []
  let totalKva = 0
  let activeKva = 0
  let count = 0
  for (const t of trs) {
    const cap = Number(t?.capacityKva || 0)
    const cnt = Math.max(1, Number(t?.count || 1))
    if (cap > 0) {
      totalKva += cap * cnt
      count += cnt
      if (t?.status !== '停运' && t?.status !== '报废') {
        activeKva += cap * cnt
      }
    }
  }
  return {
    count,
    totalKva: totalKva > 0 ? totalKva : Number(props.survey.metrics?.transformerTotalKva || 0),
    activeKva: activeKva > 0 ? activeKva : Number(props.survey.metrics?.activeTransformerKva || props.survey.metrics?.transformerTotalKva || 0)
  }
})

const isFixedTariffMode = computed(() => {
  const m = props.survey.surveyData?.electricity?.tariffSettlementMode || ''
  return !m || m.includes('固定')
})

const isTouTariffMode = computed(() => {
  const m = props.survey.surveyData?.electricity?.tariffSettlementMode || ''
  return !m || m.includes('分时')
})

const sortYearsDesc = (years) => {
  const arr = Array.isArray(years) && years.length > 0 ? years : getDefaultBillYears()
  return Array.from(new Set(arr.map((y) => Number(y)).filter((y) => Number.isFinite(y)))).sort((a, b) => b - a)
}

const sortedElecYears = computed(() => sortYearsDesc(props.survey.surveyData?.electricity?.billYears))
const sortedGasYears = computed(() => sortYearsDesc(props.survey.surveyData?.gas?.billYears))
const sortedWaterYears = computed(() => sortYearsDesc(props.survey.surveyData?.water?.billYears))

const availableYearsToAdd = (secKey) => {
  const existing = new Set((props.survey.surveyData?.[secKey]?.billYears || []).map((y) => Number(y)))
  const list = []
  for (let y = currentYear + 1; y >= 2018; y--) {
    if (!existing.has(y)) list.push(y)
  }
  return list
}

const addBillYear = (secKey, withMonthlyFees, withMonthlyKwhs, withMonthlyTons, withAnnualVolumes = false) => {
  const yr = Number(addYearDraft.value[secKey])
  if (!yr) return
  const sec = props.survey.surveyData[secKey]
  if (!Array.isArray(sec.billYears)) sec.billYears = [...getDefaultBillYears()]
  if (!sec.billYears.includes(yr)) {
    sec.billYears.push(yr)
    sec.billYears.sort((a, b) => a - b)
  }
  const k = String(yr)
  if (!sec.annualFees) sec.annualFees = {}
  if (!(k in sec.annualFees)) sec.annualFees[k] = null
  if (withMonthlyFees) ensureMonthlyList(secKey, 'monthlyFees', yr)
  if (withMonthlyKwhs) {
    if (!sec.annualKwhs) sec.annualKwhs = {}
    if (!(k in sec.annualKwhs)) sec.annualKwhs[k] = null
    ensureMonthlyList(secKey, 'monthlyKwhs', yr)
  }
  if (withMonthlyTons) {
    if (!sec.annualTons) sec.annualTons = {}
    if (!(k in sec.annualTons)) sec.annualTons[k] = null
    ensureMonthlyList(secKey, 'monthlyTons', yr)
  }
  if (withAnnualVolumes) {
    if (!sec.annualVolumes) sec.annualVolumes = {}
    if (!(k in sec.annualVolumes)) sec.annualVolumes[k] = null
  }
  expandedMonths.value[`${secKey}-${yr}`] = true
  addYearDraft.value[secKey] = null
}

const ensureMonthlyList = (secKey, mapKey, yr) => {
  const sec = props.survey.surveyData[secKey]
  if (!sec[mapKey]) sec[mapKey] = {}
  const k = String(yr)
  if (!Array.isArray(sec[mapKey][k])) {
    sec[mapKey][k] = new Array(12).fill(null)
  }
  return sec[mapKey][k]
}

const ensureAnnualVolumesMap = () => {
  const gas = props.survey.surveyData.gas
  if (!gas.annualVolumes) gas.annualVolumes = {}
  return gas.annualVolumes
}

const ensureAnnualTonsMap = () => {
  const water = props.survey.surveyData.water
  if (!water.annualTons) water.annualTons = {}
  return water.annualTons
}

const countFilledInArray = (arr) => {
  if (!Array.isArray(arr)) return 0
  return arr.filter((v) => v !== null && v !== undefined && v !== '').length
}

const sumArrayValues = (arr) => {
  if (!Array.isArray(arr)) return 0
  return arr.reduce((s, v) => s + (v !== null && v !== undefined && v !== '' ? Number(v) : 0), 0)
}

const filledElecMonthCount = (yr) => {
  const sec = props.survey.surveyData.electricity
  const fCnt = countFilledInArray(sec?.monthlyFees?.[String(yr)])
  const kCnt = countFilledInArray(sec?.monthlyKwhs?.[String(yr)])
  return Math.max(fCnt, kCnt)
}

const isMonthExpanded = (secKey, yr) => {
  const key = `${secKey}-${yr}`
  if (key in expandedMonths.value) {
    return expandedMonths.value[key]
  }
  if (yr >= currentYear - 1) return true
  const sec = props.survey.surveyData[secKey]
  const fCnt = countFilledInArray(sec?.monthlyFees?.[String(yr)])
  const kCnt = countFilledInArray(sec?.monthlyKwhs?.[String(yr)])
  const tCnt = countFilledInArray(sec?.monthlyTons?.[String(yr)])
  return fCnt > 0 || kCnt > 0 || tCnt > 0
}

const toggleMonthExpand = (secKey, yr) => {
  const key = `${secKey}-${yr}`
  expandedMonths.value[key] = !isMonthExpanded(secKey, yr)
}

const sumElecMonthsToYear = (yr, showToast = false) => {
  const elec = props.survey.surveyData.electricity
  const k = String(yr)
  const feesArr = ensureMonthlyList('electricity', 'monthlyFees', yr)
  const kwhsArr = ensureMonthlyList('electricity', 'monthlyKwhs', yr)
  const feeCnt = countFilledInArray(feesArr)
  const kwhCnt = countFilledInArray(kwhsArr)
  if (!elec.annualFees) elec.annualFees = {}
  if (!elec.annualKwhs) elec.annualKwhs = {}
  if (!elec.ytdMonths) elec.ytdMonths = {}

  if (feeCnt > 0) {
    elec.annualFees[k] = Number(sumArrayValues(feesArr).toFixed(4))
  } else if (showToast) {
    elec.annualFees[k] = 0
  }
  if (kwhCnt > 0) {
    elec.annualKwhs[k] = Number(sumArrayValues(kwhsArr).toFixed(2))
  }
  const mMax = Math.max(feeCnt, kwhCnt)
  if (yr === currentYear && mMax > 0) {
    elec.ytdMonths[k] = mMax
  } else if (mMax === 0) {
    delete elec.ytdMonths[k]
  }
  if (showToast) {
    ElMessage.success(
      `已汇总 ${yr} 年逐月数据：电费 ${Number(elec.annualFees[k] || 0).toFixed(4)} 万元` +
        (kwhCnt > 0 ? `，电量 ${Number(elec.annualKwhs[k] || 0).toFixed(2)} 万kWh` : '')
    )
  }
}

const onElecMonthlyChange = (yr) => {
  sumElecMonthsToYear(yr, false)
}

const sumWaterMonthsToYear = (yr, showToast = false) => {
  const water = props.survey.surveyData.water
  const k = String(yr)
  const feesArr = ensureMonthlyList('water', 'monthlyFees', yr)
  const tonsArr = ensureMonthlyList('water', 'monthlyTons', yr)
  const feeCnt = countFilledInArray(feesArr)
  const tonCnt = countFilledInArray(tonsArr)
  if (!water.annualFees) water.annualFees = {}
  if (!water.annualTons) water.annualTons = {}

  if (feeCnt > 0) {
    water.annualFees[k] = Number(sumArrayValues(feesArr).toFixed(4))
  } else if (showToast) {
    water.annualFees[k] = 0
  }
  if (tonCnt > 0) {
    water.annualTons[k] = Number(sumArrayValues(tonsArr).toFixed(3))
  }
  if (showToast) {
    ElMessage.success(`已汇总 ${yr} 年 12 个月水费：${Number(water.annualFees[k] || 0).toFixed(4)} 万元`)
  }
}

const onWaterMonthlyChange = (yr) => {
  sumWaterMonthsToYear(yr, false)
}

const calcAvgPrice = (feeWan, qtyWan) => {
  const f = Number(feeWan)
  const q = Number(qtyWan)
  if (!Number.isFinite(f) || !Number.isFinite(q) || f <= 0 || q <= 0) return ''
  return (f / q).toFixed(4)
}

const faucetTotalCount = computed(() => {
  return (props.survey.surveyData?.water?.faucets || []).reduce((s, f) => s + Number(f?.count || 0), 0)
})

const onTransformerCapChange = (row, val) => {
  if (val === null || val === undefined || val === '') {
    row.capacityKva = null
    return
  }
  const n = Number(val)
  row.capacityKva = Number.isFinite(n) && n > 0 ? n : null
}

const addTransformer = (presetCap = null) => {
  props.survey.surveyData.electricity.transformers.push({
    name: `${props.survey.surveyData.electricity.transformers.length + 1}#主变`,
    transformerType: '干式变(SCB)',
    capacityKva: presetCap,
    count: 1,
    model: 'SCB13',
    status: '在用'
  })
}

const quickAddTransformer = (cap) => {
  addTransformer(Number(cap))
}

const resetDefaultBuildings = () => {
  const tpl = props.survey.templateType
  const defs =
    tpl === 'SCHOOL'
      ? [
          { name: '教学楼', funcType: '教学', targetTempC: 20 },
          { name: '体育馆', funcType: '体育/场馆', targetTempC: 14 },
          { name: '宿舍楼', funcType: '宿舍', targetTempC: 18 },
          { name: '办公楼', funcType: '办公', targetTempC: 20 }
        ]
      : tpl === 'HOSPITAL'
        ? [
            { name: '门诊楼', funcType: '门诊', targetTempC: 21 },
            { name: '病房楼', funcType: '病房(24h)', targetTempC: 23 },
            { name: '医技楼', funcType: '医技', targetTempC: 19 },
            { name: '宿舍/后勤', funcType: '宿舍/后勤', targetTempC: 18 }
          ]
        : [
            { name: '办公楼', funcType: '办公', targetTempC: 20 },
            { name: '食堂', funcType: '食堂', targetTempC: 18 },
            { name: '宿舍/值班室', funcType: '宿舍/值班', targetTempC: 18 }
          ]
  props.survey.surveyData.heating.buildings = defs.map((d) => ({
    ...d,
    areaM2: null,
    floors: null,
    floorHeightM: null,
    orientation: '',
    buildYear: null,
    energyStandardPct: null,
    radiatorReplaced: '',
    radiatorReplaceYear: null,
    radiatorType: '',
    radiatorCorrosionDesc: '',
    pipeLengthM: null,
    pipeLayMode: '',
    breakRoad: '',
    remark: ''
  }))
}

const addFaucet = () => {
  props.survey.surveyData.water.faucets.push({ area: '', type: '普通水龙头', count: null, remark: '' })
}

const fmtNum = (v) => {
  if (v === null || v === undefined || v === '') return '-'
  const n = Number(v)
  return Number.isFinite(n) ? n.toLocaleString('zh-CN', { maximumFractionDigits: 2 }) : '-'
}

const normalizeSurveyVacDate = (raw, fallbackYear) => {
  if (!raw) return ''
  const s = String(raw).trim()
  if (/^\d{4}-\d{2}-\d{2}$/.test(s)) return s
  const m = s.match(/^(\d{1,2})[-/.月](\d{1,2})日?$/)
  if (m) {
    return `${fallbackYear}-${String(Number(m[1])).padStart(2, '0')}-${String(Number(m[2])).padStart(2, '0')}`
  }
  return ''
}

const buildSurveyVacRange = (startRaw, endRaw, preferCrossYearPrev = false) => {
  const baseYear = currentYear
  let s = normalizeSurveyVacDate(startRaw, baseYear)
  let e = normalizeSurveyVacDate(endRaw, baseYear)
  if (!s || !e) return null
  if (e < s) {
    if (preferCrossYearPrev && !/^\d{4}/.test(String(startRaw || '').trim())) {
      s = `${baseYear - 1}${s.slice(4)}`
    } else if (!/^\d{4}/.test(String(endRaw || '').trim())) {
      e = `${Number(s.slice(0, 4)) + 1}${e.slice(4)}`
    }
  }
  return e >= s ? [s, e] : null
}

const calcSurveyVacDays = (range) => {
  if (!Array.isArray(range) || range.length !== 2 || !range[0] || !range[1]) return 0
  const s = new Date(`${range[0]}T00:00:00`)
  const e = new Date(`${range[1]}T00:00:00`)
  if (Number.isNaN(s.getTime()) || Number.isNaN(e.getTime()) || e < s) return 0
  return Math.round((e.getTime() - s.getTime()) / 86400000) + 1
}

const winterVacationRange = computed({
  get() {
    const g = props.survey?.surveyData?.general || {}
    return buildSurveyVacRange(g.winterVacationStart, g.winterVacationEnd, true)
  },
  set(val) {
    if (!props.survey?.surveyData?.general) return
    if (Array.isArray(val) && val.length === 2) {
      props.survey.surveyData.general.winterVacationStart = val[0]
      props.survey.surveyData.general.winterVacationEnd = val[1]
    } else {
      props.survey.surveyData.general.winterVacationStart = ''
      props.survey.surveyData.general.winterVacationEnd = ''
    }
  }
})

const summerVacationRange = computed({
  get() {
    const g = props.survey?.surveyData?.general || {}
    return buildSurveyVacRange(g.summerVacationStart, g.summerVacationEnd, false)
  },
  set(val) {
    if (!props.survey?.surveyData?.general) return
    if (Array.isArray(val) && val.length === 2) {
      props.survey.surveyData.general.summerVacationStart = val[0]
      props.survey.surveyData.general.summerVacationEnd = val[1]
    } else {
      props.survey.surveyData.general.summerVacationStart = ''
      props.survey.surveyData.general.summerVacationEnd = ''
    }
  }
})

const winterVacationDays = computed(() => calcSurveyVacDays(winterVacationRange.value))
const summerVacationDays = computed(() => calcSurveyVacDays(summerVacationRange.value))
</script>

<style scoped>
.survey-body {
  display: flex;
  gap: 14px;
  align-items: flex-start;
}
.left-nav-col {
  width: 184px;
  flex-shrink: 0;
  position: sticky;
  top: 12px;
}
.right-form-col {
  flex: 1;
  min-width: 0;
  max-width: 100%;
}
.right-form-col :deep(.survey-section),
.right-form-col :deep(.sub-card) {
  min-width: 0;
  max-width: 100%;
}
.nav-item {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 10px 12px;
  border-radius: 10px;
  cursor: pointer;
  margin-bottom: 4px;
  color: #334155;
  font-size: 13.5px;
  font-weight: 500;
  transition: background-color 0.15s ease, color 0.15s ease;
}
.nav-item:hover {
  background: rgba(255, 255, 255, 0.7);
}
.nav-item.active {
  background: rgba(219, 234, 254, 0.72);
  color: #1d4ed8;
  font-weight: 700;
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.9);
}
.survey-vac-range-row {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  flex-wrap: wrap;
}
.sub-card {
  margin-bottom: 14px;
}
.sub-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  font-weight: 600;
}
.section-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 8px;
}
.inline-lbl {
  font-size: 12px;
  color: #64748b;
  white-space: nowrap;
}
.tariff-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(115px, 1fr));
  gap: 8px;
  width: 100%;
}
.tariff-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.tariff-lbl {
  font-size: 11px;
  color: #64748b;
  line-height: 1.2;
}
.bill-divider-bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin: 14px 0 10px;
  padding-bottom: 6px;
  border-bottom: 1px solid #e2e8f0;
}
.bill-divider-title {
  font-size: 13.5px;
  font-weight: 700;
  color: #1e293b;
}
.bill-year-row {
  background: rgba(255, 255, 255, 0.72);
  border: 1px solid rgba(203, 213, 225, 0.72);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.92);
  border-radius: 12px;
  padding: 12px 14px;
  margin-bottom: 10px;
}
.bill-year-row.is-current-year {
  background: linear-gradient(90deg, rgba(255, 251, 235, 0.55) 0%, rgba(255, 255, 255, 0.78) 38%);
  border-color: rgba(245, 158, 11, 0.42);
  border-left: 3px solid #f59e0b;
}
.bill-year-head {
  display: flex;
  flex-direction: column;
  gap: 8px;
  font-size: 12.5px;
}
.bill-year-top {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.bill-year-actions {
  margin-left: auto;
  display: inline-flex;
  gap: 8px;
  align-items: center;
  flex-wrap: wrap;
}
.month-toggle-btn {
  height: 26px !important;
  padding: 0 10px !important;
  border-radius: 999px !important;
  font-size: 12px !important;
  color: #1d4ed8 !important;
  background: rgba(239, 246, 255, 0.85) !important;
  border: 1px solid rgba(147, 197, 253, 0.65) !important;
}
.month-toggle-btn.is-open {
  background: rgba(219, 234, 254, 0.92) !important;
  border-color: rgba(96, 165, 250, 0.85) !important;
}
.toggle-chevron {
  margin-left: 3px;
  font-size: 12px;
}
.bill-year-inputs {
  display: flex;
  align-items: center;
  gap: 10px 16px;
  flex-wrap: wrap;
}
.bill-field-pair {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.lbl-sm {
  color: #475569;
  font-size: 12px;
  white-space: nowrap;
}
.yr-badge {
  font-weight: 700;
  color: #1e3a8a;
  background: rgba(219, 234, 254, 0.85);
  padding: 2px 8px;
  border-radius: 6px;
}
.months-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(136px, 1fr));
  gap: 8px;
  margin-top: 10px;
  padding: 10px;
  border-radius: 10px;
  background: rgba(241, 246, 253, 0.66);
  border: 1px solid rgba(203, 213, 225, 0.56);
}
.m-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
  font-size: 11px;
  color: #64748b;
}
.m-cell.dual {
  background: rgba(255, 255, 255, 0.9);
  border: 1px solid rgba(226, 232, 240, 0.92);
  border-radius: 9px;
  padding: 7px;
}
.m-title {
  font-weight: 600;
  color: #334155;
  margin-bottom: 2px;
}
@media (max-width: 1180px) {
  .survey-body {
    flex-direction: column;
    align-items: stretch;
  }
  .right-form-col {
    width: 100%;
  }
  .left-nav-col {
    width: 100%;
    position: sticky;
    top: 0;
    z-index: 15;
  }
  .left-nav-col.is-public-nav {
    position: static;
  }
  .nav-list {
    display: flex;
    gap: 6px;
    overflow-x: auto;
    scrollbar-width: none;
    padding-bottom: 2px;
    -webkit-overflow-scrolling: touch;
  }
  .nav-list::-webkit-scrollbar {
    display: none;
  }
  .nav-item {
    flex-shrink: 0;
    gap: 6px;
    margin-bottom: 0;
    padding: 7px 10px;
    border: 1px solid #e2e8f0;
    background: #ffffff;
    white-space: nowrap;
  }
  .nav-item.active {
    border-color: #3b82f6;
  }
  .months-grid {
    grid-template-columns: repeat(auto-fill, minmax(126px, 1fr));
  }
}

@media (max-width: 640px) {
  .year-fee-grid {
    grid-template-columns: minmax(0, 1fr);
  }
  .months-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 6px;
    padding: 8px;
  }
  .bill-year-row {
    padding: 10px;
  }
  .bill-year-actions {
    margin-left: 0;
    width: 100%;
    justify-content: flex-end;
  }
  .bill-field-pair {
    width: 100%;
    justify-content: space-between;
  }
  .bill-field-pair :deep(.el-input-number) {
    flex: 1;
    max-width: 160px;
  }
}
</style>

<template>
  <div class="survey-section">
    <!-- 1. 供暖基本参数与围护结构 -->
    <el-card shadow="never" class="sub-card">
      <template #header>
        <div class="sub-header">
          <span class="es-sec-title"><el-icon><Odometer /></el-icon>供暖现状与围护结构摸底</span>
          <el-tag v-if="extraHighArea > 0" type="warning" size="small">
            超高(&gt;3m)体积折算新增面积：+{{ extraHighArea.toFixed(2) }} ㎡
          </el-tag>
        </div>
      </template>

      <el-form label-width="150px" size="default" :disabled="!canEdit">
        <el-row :gutter="16">
          <el-col :xs="24" :lg="12">
            <el-form-item label="供暖方式">
              <el-select v-model="heating.heatingMode" allow-create filterable clearable placeholder="选择或填写供暖方式" style="width: 100%">
                <el-option label="市政集中供暖" value="市政集中供暖" />
                <el-option label="自备燃煤锅炉" value="自备燃煤锅炉" />
                <el-option label="自备燃气锅炉" value="自备燃气锅炉" />
                <el-option label="电锅炉" value="电锅炉" />
                <el-option label="空气源热泵" value="空气源热泵" />
                <el-option label="地源/水源热泵" value="地源/水源热泵" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :lg="12">
            <el-form-item :label="templateType === 'SCHOOL' ? '集中供暖单价(元/㎡·季)' : '供暖单价(元/㎡·季)'">
              <el-input-number v-model="heating.unitPrice" :min="0" :precision="2" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col v-if="templateType === 'GOV_AGENCY'" :xs="24" :lg="12">
            <el-form-item label="能源单价补充说明">
              <el-input v-model="heating.priceRemark" placeholder="如用燃气、燃煤，分别记录能源单价" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :lg="12">
            <el-form-item label="供暖面积 (m²)">
              <div style="display: flex; align-items: center; gap: 8px; width: 100%; flex-wrap: wrap">
                <el-input-number v-model="heating.heatingAreaM2" :min="0" :precision="2" controls-position="right" style="flex: 1; min-width: 120px" />
                <el-tag v-if="adjustedArea > 0" type="success" size="small" style="flex-shrink: 0">
                  折算后 {{ adjustedArea.toFixed(1) }} ㎡
                </el-tag>
              </div>
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="供暖起止时间">
              <div style="display: flex; gap: 6px; width: 100%; align-items: center; flex-wrap: wrap">
                <el-date-picker
                  v-model="heating.heatingStartMmDd"
                  type="date"
                  value-format="MM-DD"
                  format="MM月DD日"
                  :default-value="defaultHeatStart"
                  placeholder="开始月日"
                  clearable
                  style="width: 125px"
                />
                <span>至次年</span>
                <el-date-picker
                  v-model="heating.heatingEndMmDd"
                  type="date"
                  value-format="MM-DD"
                  format="MM月DD日"
                  :default-value="defaultHeatEnd"
                  placeholder="结束月日"
                  clearable
                  style="width: 125px"
                />
                <el-tag v-if="heatingSeasonDays" size="small" type="info" effect="plain">
                  约 {{ heatingSeasonDays }} 天
                </el-tag>
                <el-input v-model="heating.heatingPeriodText" placeholder="补充说明(选填)" style="flex: 1; min-width: 140px" />
              </div>
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="末端散热形式">
              <el-checkbox-group v-model="heating.terminalTypes">
                <el-checkbox label="暖气片" />
                <el-checkbox label="地暖" />
                <el-checkbox label="风机盘管" />
                <el-checkbox label="空调箱" />
              </el-checkbox-group>
            </el-form-item>
          </el-col>

          <el-col :span="24">
            <el-form-item label="历年及今年供暖费(万元)">
              <div style="width: 100%">
                <div class="year-fee-grid">
                  <div v-for="yr in sortedHeatingYears" :key="yr" class="year-fee-cell">
                    <span class="yr-tag">{{ yr }}年</span>
                    <el-tag v-if="yr === currentYear" size="small" type="warning" effect="dark" style="flex-shrink: 0">今年</el-tag>
                    <el-input-number
                      v-model="heating.annualFees[String(yr)]"
                      :min="0"
                      :precision="4"
                      :controls="false"
                      placeholder="万元"
                      style="width: 100%"
                    />
                  </div>
                </div>
                <div v-if="canEdit && availableHeatingYears.length > 0" style="margin-top: 6px; display: flex; gap: 6px; align-items: center">
                  <el-select v-model="addYearVal" size="small" placeholder="补加年份" style="width: 105px">
                    <el-option v-for="y in availableHeatingYears" :key="y" :label="`${y} 年`" :value="y" />
                  </el-select>
                  <el-button size="small" plain :disabled="!addYearVal" @click="addHeatingBillYear">+ 添加年份</el-button>
                </div>
              </div>
            </el-form-item>
          </el-col>

          <el-col :span="24">
            <el-form-item label="墙体保温情况">
              <div style="display: flex; gap: 8px; flex-wrap: wrap; width: 100%">
                <el-select v-model="heating.wallInsulationHas" placeholder="有无保温" style="width: 105px" clearable>
                  <el-option label="有外保温" value="有" />
                  <el-option label="无外保温" value="无" />
                  <el-option label="部分楼栋有" value="部分" />
                </el-select>
                <el-select v-model="heating.wallInsulationType" placeholder="保温做法" style="width: 120px" clearable allow-create filterable>
                  <el-option label="EPS聚苯板" value="EPS" />
                  <el-option label="XPS挤塑板" value="XPS" />
                  <el-option label="岩棉板" value="岩棉" />
                  <el-option label="聚氨酯" value="聚氨酯" />
                </el-select>
                <el-date-picker
                  v-model="heating.wallInsulationYear"
                  type="year"
                  value-format="YYYY"
                  format="YYYY年"
                  placeholder="施工年份"
                  clearable
                  style="width: 115px"
                />
                <el-input v-model="heating.wallInsulationDesc" placeholder="现场拍照备注" style="flex: 1; min-width: 140px" />
              </div>
            </el-form-item>
          </el-col>

          <el-col :xs="24" :lg="12">
            <el-form-item label="门窗形式">
              <el-select
                v-model="heating.windowDoorType"
                allow-create
                filterable
                clearable
                placeholder="选择或输入门窗形式"
                style="width: 100%"
              >
                <el-option v-for="w in WINDOW_DOOR_OPTIONS" :key="w" :label="w" :value="w" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :lg="12">
            <el-form-item label="门窗密封情况">
              <div style="display: flex; gap: 8px; flex-wrap: wrap; width: 100%">
                <el-select v-model="heating.windowDoorSeal" placeholder="密封等级" style="width: 120px" clearable>
                  <el-option label="良好" value="良好" />
                  <el-option label="一般" value="一般" />
                  <el-option label="较差漏风" value="较差" />
                </el-select>
                <el-input v-model="heating.windowDoorSealDesc" placeholder="胶条老化/漏风部位说明" style="flex: 1; min-width: 120px" />
              </div>
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>
    </el-card>

    <!-- 2. 分栋建筑清单、节能标准、暖气片、温度与主管长度（核心一体化台账） -->
    <el-card shadow="never" class="sub-card">
      <template #header>
        <div class="sub-header">
          <span class="es-sec-title"><el-icon><OfficeBuilding /></el-icon>分栋建筑清单、节能标准、暖气片、温度与主管道一体化台账</span>
          <div style="display: flex; gap: 8px; align-items: center; flex-wrap: wrap">
            <el-tag size="small" type="info">
              合计 {{ heating.buildings.length }} 栋 · 面积 {{ buildingsAreaSum.toFixed(1) }} ㎡ · 主管道 {{ totalPipeLength.toFixed(1) }} m
            </el-tag>
            <el-button
              v-if="canEdit && buildingsAreaSum > 0"
              size="small"
              type="success"
              plain
              @click="applyBuildingsAreaToHeating"
            >
              同步合计面积至供暖面积
            </el-button>
            <el-button v-if="canEdit" size="small" plain @click="$emit('reset-buildings')">按模板重置预设楼栋</el-button>
            <el-button v-if="canEdit" size="small" type="primary" @click="addBuildingRow">+ 新增楼栋</el-button>
          </div>
        </div>
      </template>

      <el-alert
        type="info"
        :closable="false"
        show-icon
        style="margin-bottom: 10px"
        title="本表已将原表「分栋建筑清单」「建成年代及节能标准」「暖气片更换情况」「室内温度要求」「热泵站至各栋主管道长度」整合为分栋台账，保存与导出时自动同步生成对应标准行。"
      />

      <el-table :data="heating.buildings" border stripe size="small">
        <el-table-column label="楼栋名称" min-width="115" fixed="left">
          <template #default="{ row }">
            <el-input v-model="row.name" :disabled="!canEdit" size="small" placeholder="楼栋名" />
          </template>
        </el-table-column>
        <el-table-column label="功能" min-width="95">
          <template #default="{ row }">
            <el-input v-model="row.funcType" :disabled="!canEdit" size="small" placeholder="教学/病房等" />
          </template>
        </el-table-column>
        <el-table-column label="建筑面积(㎡)" width="115">
          <template #default="{ row }">
            <el-input-number v-model="row.areaM2" :disabled="!canEdit" :min="0" :controls="false" size="small" style="width: 100%" />
          </template>
        </el-table-column>
        <el-table-column label="层数" width="80">
          <template #default="{ row }">
            <el-input-number v-model="row.floors" :disabled="!canEdit" :min="1" :controls="false" size="small" style="width: 100%" />
          </template>
        </el-table-column>
        <el-table-column label="层高(m)" width="85">
          <template #default="{ row }">
            <el-input-number v-model="row.floorHeightM" :disabled="!canEdit" :min="0" :precision="1" :controls="false" size="small" style="width: 100%" />
          </template>
        </el-table-column>
        <el-table-column label="朝向" width="110">
          <template #default="{ row }">
            <el-select v-model="row.orientation" :disabled="!canEdit" size="small" allow-create filterable clearable placeholder="朝向" style="width: 100%">
              <el-option v-for="o in BUILDING_ORIENTATION_OPTIONS" :key="o" :label="o" :value="o" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="建成年份" width="100">
          <template #default="{ row }">
            <el-select v-model="row.buildYear" :disabled="!canEdit" size="small" filterable clearable placeholder="年份" style="width: 100%">
              <el-option v-for="y in YEAR_OPTIONS" :key="y" :label="`${y}年`" :value="y" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="节能标准(%)" width="120">
          <template #default="{ row }">
            <el-select
              :model-value="row.energyStandardPct"
              :disabled="!canEdit"
              size="small"
              allow-create
              filterable
              clearable
              placeholder="节能标准"
              style="width: 100%"
              @change="(v) => onEnergyStandardChange(row, v)"
            >
              <el-option v-for="e in ENERGY_STANDARD_OPTIONS" :key="e.value" :label="e.label" :value="e.value" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="暖气片更换" width="98">
          <template #default="{ row }">
            <el-select v-model="row.radiatorReplaced" :disabled="!canEdit" size="small" clearable style="width: 100%">
              <el-option label="未换" value="未换" />
              <el-option label="已换" value="已换" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="更换年" width="100">
          <template #default="{ row }">
            <el-select
              v-model="row.radiatorReplaceYear"
              :disabled="!canEdit || row.radiatorReplaced !== '已换'"
              size="small"
              filterable
              clearable
              placeholder="年份"
              style="width: 100%"
            >
              <el-option v-for="y in YEAR_OPTIONS" :key="y" :label="`${y}年`" :value="y" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="暖气片形式" width="130">
          <template #default="{ row }">
            <el-select v-model="row.radiatorType" :disabled="!canEdit" size="small" allow-create filterable clearable placeholder="形式" style="width: 100%">
              <el-option v-for="rt in RADIATOR_TYPE_OPTIONS" :key="rt" :label="rt" :value="rt" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="片型/锈蚀说明" min-width="140">
          <template #default="{ row }">
            <el-input v-model="row.radiatorCorrosionDesc" :disabled="!canEdit" size="small" placeholder="锈蚀/漏水情况" />
          </template>
        </el-table-column>
        <el-table-column label="验收温度(℃)" width="95">
          <template #default="{ row }">
            <el-input-number v-model="row.targetTempC" :disabled="!canEdit" :min="5" :max="32" :precision="1" :controls="false" size="small" style="width: 100%" />
          </template>
        </el-table-column>
        <el-table-column label="主管距离(m)" width="98">
          <template #default="{ row }">
            <el-input-number v-model="row.pipeLengthM" :disabled="!canEdit" :min="0" :controls="false" size="small" style="width: 100%" />
          </template>
        </el-table-column>
        <el-table-column label="敷设方式" width="115">
          <template #default="{ row }">
            <el-select v-model="row.pipeLayMode" :disabled="!canEdit" size="small" allow-create filterable clearable placeholder="敷设" style="width: 100%">
              <el-option v-for="pm in PIPE_LAY_MODE_OPTIONS" :key="pm" :label="pm" :value="pm" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="是否破路" width="105">
          <template #default="{ row }">
            <el-select v-model="row.breakRoad" :disabled="!canEdit" size="small" clearable placeholder="破路" style="width: 100%">
              <el-option v-for="br in BREAK_ROAD_OPTIONS" :key="br" :label="br" :value="br" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column v-if="canEdit" label="操作" width="60" align="center" fixed="right">
          <template #default="{ $index }">
            <el-button link type="danger" size="small" :disabled="heating.buildings.length <= 1" @click="heating.buildings.splice($index, 1)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 3. 作息、温度要求、超高空间与热泵站址/电缆/匹数 -->
    <el-row :gutter="16">
      <el-col :xs="24" :xl="12">
        <el-card shadow="never" class="sub-card">
          <template #header><span class="es-sec-title"><el-icon><Clock /></el-icon>供暖作息、验收温度与超高(&gt;3m)折算</span></template>
          <el-form label-width="145px" size="small" :disabled="!canEdit">
            <template v-if="templateType === 'HOSPITAL'">
              <el-form-item label="门诊每日作息">
                <div style="display: flex; gap: 6px; align-items: center; width: 100%; flex-wrap: wrap">
                  <el-time-picker
                    is-range
                    value-format="HH:mm"
                    format="HH:mm"
                    range-separator="至"
                    start-placeholder="开始"
                    end-placeholder="结束"
                    :model-value="parseTimeRangeStr(heating.dailySchedule.hospitalOutpatient)"
                    @update:model-value="(v) => (heating.dailySchedule.hospitalOutpatient = formatTimeRangeArr(v))"
                    style="flex: 1; min-width: 190px"
                  />
                  <el-tag v-if="heating.dailySchedule.hospitalOutpatient && !parseTimeRangeStr(heating.dailySchedule.hospitalOutpatient)" size="small" type="info">
                    {{ heating.dailySchedule.hospitalOutpatient }}
                  </el-tag>
                </div>
              </el-form-item>
              <el-form-item label="病房每日作息">
                <el-select v-model="heating.dailySchedule.hospitalWard" allow-create filterable clearable style="width: 100%">
                  <el-option v-for="op in HOSPITAL_WARD_SCHEDULE_OPTIONS" :key="op" :label="op" :value="op" />
                </el-select>
              </el-form-item>
              <el-form-item label="行政/后勤作息">
                <div style="display: flex; gap: 6px; align-items: center; width: 100%; flex-wrap: wrap">
                  <el-time-picker
                    is-range
                    value-format="HH:mm"
                    format="HH:mm"
                    range-separator="至"
                    start-placeholder="开始"
                    end-placeholder="结束"
                    :model-value="parseTimeRangeStr(heating.dailySchedule.hospitalAdmin)"
                    @update:model-value="(v) => (heating.dailySchedule.hospitalAdmin = formatTimeRangeArr(v))"
                    style="flex: 1; min-width: 190px"
                  />
                  <el-tag v-if="heating.dailySchedule.hospitalAdmin && !parseTimeRangeStr(heating.dailySchedule.hospitalAdmin)" size="small" type="info">
                    {{ heating.dailySchedule.hospitalAdmin }}
                  </el-tag>
                </div>
              </el-form-item>
              <el-form-item label="夜间/周末降负荷">
                <el-input v-model="heating.dailySchedule.nightWeekendReduceDesc" placeholder="夜间与周末是否低温运行或关闭" />
              </el-form-item>
              <el-form-item label="手术/ICU 温度要求">
                <el-input v-model="heating.hospitalIcuTempDesc" placeholder="如 手术室22-25℃ / ICU按院感规范" />
              </el-form-item>
            </template>
            <template v-else>
              <el-form-item label="工作日供暖时段">
                <div style="display: flex; gap: 6px; align-items: center; width: 100%; flex-wrap: wrap">
                  <el-time-picker
                    is-range
                    value-format="HH:mm"
                    format="HH:mm"
                    range-separator="至"
                    start-placeholder="开始"
                    end-placeholder="结束"
                    :model-value="parseTimeRangeStr(heating.dailySchedule.workday)"
                    @update:model-value="(v) => (heating.dailySchedule.workday = formatTimeRangeArr(v))"
                    style="flex: 1; min-width: 190px"
                  />
                  <el-button v-if="canEdit" link type="primary" size="small" @click="heating.dailySchedule.workday = '08:00-18:00'">08:00-18:00</el-button>
                  <el-tag v-if="heating.dailySchedule.workday && !parseTimeRangeStr(heating.dailySchedule.workday)" size="small" type="info">
                    {{ heating.dailySchedule.workday }}
                  </el-tag>
                </div>
              </el-form-item>
              <el-form-item label="周末供暖时段">
                <el-select v-model="heating.dailySchedule.weekend" allow-create filterable clearable placeholder="选择或填写周末策略" style="width: 100%">
                  <el-option v-for="w in SCHEDULE_WEEKEND_OPTIONS" :key="w" :label="w" :value="w" />
                </el-select>
              </el-form-item>
              <el-form-item v-if="templateType === 'SCHOOL'" label="寒暑假供暖时段">
                <el-select v-model="heating.dailySchedule.holiday" allow-create filterable clearable placeholder="选择或填写假期策略" style="width: 100%">
                  <el-option v-for="h in SCHEDULE_HOLIDAY_OPTIONS" :key="h" :label="h" :value="h" />
                </el-select>
              </el-form-item>
            </template>

            <el-form-item label="硬性验收温度线">
              <el-input v-model="heating.hardAcceptanceLine" placeholder="如：教室不低于20℃、是否签入托管考核线" />
            </el-form-item>
            <el-form-item label="温度补充说明">
              <el-input v-model="heating.tempRequirementSummary" placeholder="其他功能区温度补充" />
            </el-form-item>
          </el-form>

          <el-divider content-position="left">层高超 3 米建筑面积明细（按体积折算供暖面积）</el-divider>
          <div style="display: flex; justify-content: space-between; margin-bottom: 8px">
            <span style="font-size: 12px; color: #64748b">折算增量 = 超高面积 × (层高 / 3 - 1)</span>
            <el-button v-if="canEdit" size="small" type="primary" link @click="addHighCeilingRow">+ 添加超高区域</el-button>
          </div>
          <el-table :data="heating.highCeilingSpaces" border size="small">
            <el-table-column label="区域名称(如体育馆/大厅)">
              <template #default="{ row }">
                <el-input v-model="row.name" :disabled="!canEdit" size="small" placeholder="体育馆/报告厅" />
              </template>
            </el-table-column>
            <el-table-column label="超高面积(㎡)" width="110">
              <template #default="{ row }">
                <el-input-number v-model="row.areaM2" :disabled="!canEdit" :min="0" :controls="false" size="small" style="width: 100%" />
              </template>
            </el-table-column>
            <el-table-column label="层高(m)" width="90">
              <template #default="{ row }">
                <el-input-number v-model="row.heightM" :disabled="!canEdit" :min="3" :precision="1" :controls="false" size="small" style="width: 100%" />
              </template>
            </el-table-column>
            <el-table-column label="折算增面积" width="95" align="right">
              <template #default="{ row }">
                <span style="color: #d97706; font-weight: 600">+{{ calcExtraArea(row).toFixed(1) }}</span>
              </template>
            </el-table-column>
            <el-table-column v-if="canEdit" width="52" align="center">
              <template #default="{ $index }">
                <el-button link type="danger" size="small" @click="heating.highCeilingSpaces.splice($index, 1)">删</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-card>
      </el-col>

      <el-col :xs="24" :xl="12">
        <el-card shadow="never" class="sub-card">
          <template #header>
            <div class="sub-header">
              <span class="es-sec-title"><el-icon><Location /></el-icon>热泵站址、电缆/主管长度与 30/60 匹初判</span>
              <el-tag :type="autoSuggestedHp === '30匹' ? 'success' : 'warning'" size="small">
                智能初判：{{ autoSuggestedHp || '待填面积' }}
              </el-tag>
            </div>
          </template>

          <el-alert
            v-if="templateType === 'HOSPITAL'"
            type="warning"
            show-icon
            :closable="false"
            style="margin-bottom: 10px"
            title="医院噪声敏感提醒：拟建热泵站须避开门诊/病房噪声敏感侧，并预留减振降噪措施。"
          />

          <el-form label-width="140px" size="small" :disabled="!canEdit">
            <el-form-item label="热泵拟安装位置">
              <div style="display: flex; gap: 6px; width: 100%; flex-wrap: wrap">
                <el-select v-model="heating.heatPumpSite.locationType" placeholder="位置类型" style="width: 120px" clearable>
                  <el-option label="原锅炉房" value="锅炉房原址" />
                  <el-option label="屋顶" value="屋顶" />
                  <el-option label="地面/庭院" value="地面庭院" />
                  <el-option label="其他" value="其他" />
                </el-select>
                <el-input v-model="heating.heatPumpSite.locationDesc" placeholder="具体方位、承重及现场说明" style="flex: 1; min-width: 140px" />
              </div>
            </el-form-item>
            <el-form-item label="站址可用面积/楼距">
              <div style="display: flex; gap: 8px; align-items: center; width: 100%; flex-wrap: wrap">
                <el-input-number v-model="heating.heatPumpSite.availableAreaM2" :min="0" placeholder="㎡" style="width: 115px" />
                <span>㎡ · 距最近楼</span>
                <el-input-number v-model="heating.heatPumpSite.nearestBuildingDistM" :min="0" placeholder="m" style="width: 110px" />
                <span>m</span>
              </div>
            </el-form-item>
            <el-form-item v-if="templateType === 'HOSPITAL'" label="噪声敏感与降噪备注">
              <el-input v-model="heating.heatPumpSite.noiseSensitiveNote" placeholder="距病房楼距离、是否需隔声屏障" />
            </el-form-item>
            <el-form-item label="配电柜至热泵电缆">
              <div style="display: flex; gap: 8px; align-items: center; width: 100%; flex-wrap: wrap">
                <el-input-number v-model="heating.cableToHeatPump.lengthM" :min="0" placeholder="长度m" style="width: 110px" />
                <span>m</span>
                <el-select v-model="heating.cableToHeatPump.needNewTray" placeholder="是否需新桥架" style="width: 130px" clearable>
                  <el-option label="需新敷桥架" value="需新敷桥架" />
                  <el-option label="利用现有桥架" value="利用现有桥架" />
                  <el-option label="穿管直埋" value="穿管直埋" />
                </el-select>
                <el-input v-model="heating.cableToHeatPump.routeDesc" placeholder="走向说明" style="flex: 1; min-width: 120px" />
              </div>
            </el-form-item>
            <el-form-item label="主管道总体说明">
              <el-input v-model="heating.pipeToBuildingsNote" placeholder="各栋长度可在上方分栋台账直接填写；此处可补总路径/破路说明" />
            </el-form-item>
            <el-form-item label="拟选热泵主机匹数">
              <el-radio-group v-model="heating.recommendedHpUnit">
                <el-radio-button label="30匹" />
                <el-radio-button label="60匹" />
                <el-radio-button label="30匹+60匹组合" />
              </el-radio-group>
            </el-form-item>
            <el-form-item label="初判依据面积(㎡)">
              <div style="display: flex; gap: 8px; align-items: center; width: 100%; flex-wrap: wrap">
                <el-input-number v-model="heating.hpBasisAreaM2" :min="0" style="width: 140px" />
                <span style="font-size: 12px; color: #64748b">&lt;6000㎡建议30匹，≥6000㎡建议60匹</span>
              </div>
            </el-form-item>
            <el-form-item label="选型备注">
              <el-input v-model="heating.hpSelectionRemark" placeholder="最终以热负荷复核为准" />
            </el-form-item>
          </el-form>
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script setup>
import { ref, computed } from 'vue'
import { ElMessage } from 'element-plus'
import {
  getCurrentYear,
  getDefaultBillYears,
  WINDOW_DOOR_OPTIONS,
  BUILDING_ORIENTATION_OPTIONS,
  ENERGY_STANDARD_OPTIONS,
  RADIATOR_TYPE_OPTIONS,
  PIPE_LAY_MODE_OPTIONS,
  BREAK_ROAD_OPTIONS,
  SCHEDULE_WEEKEND_OPTIONS,
  SCHEDULE_HOLIDAY_OPTIONS,
  HOSPITAL_WARD_SCHEDULE_OPTIONS,
  YEAR_OPTIONS,
  calcHeatingSeasonDays,
  parseTimeRangeStr,
  formatTimeRangeArr
} from './surveyFieldOptions'

const props = defineProps({
  heating: { type: Object, required: true },
  general: { type: Object, required: true },
  templateType: { type: String, required: true },
  canEdit: { type: Boolean, default: true }
})

defineEmits(['reset-buildings'])

const currentYear = getCurrentYear()
const defaultHeatStart = new Date(2025, 9, 15)
const defaultHeatEnd = new Date(2026, 3, 15)
const addYearVal = ref(null)

const sortedHeatingYears = computed(() => {
  const arr = Array.isArray(props.heating.billYears) && props.heating.billYears.length > 0
    ? props.heating.billYears
    : getDefaultBillYears()
  return Array.from(new Set(arr.map((y) => Number(y)).filter((y) => Number.isFinite(y)))).sort((a, b) => b - a)
})

const availableHeatingYears = computed(() => {
  const existing = new Set(sortedHeatingYears.value)
  const list = []
  for (let y = currentYear + 1; y >= 2018; y--) {
    if (!existing.has(y)) list.push(y)
  }
  return list
})

const addHeatingBillYear = () => {
  const yr = Number(addYearVal.value)
  if (!yr) return
  if (!Array.isArray(props.heating.billYears)) props.heating.billYears = [...getDefaultBillYears()]
  if (!props.heating.billYears.includes(yr)) {
    props.heating.billYears.push(yr)
    props.heating.billYears.sort((a, b) => a - b)
  }
  if (!props.heating.annualFees) props.heating.annualFees = {}
  if (!(String(yr) in props.heating.annualFees)) {
    props.heating.annualFees[String(yr)] = null
  }
  addYearVal.value = null
}

const heatingSeasonDays = computed(() =>
  calcHeatingSeasonDays(props.heating.heatingStartMmDd, props.heating.heatingEndMmDd)
)

const onEnergyStandardChange = (row, val) => {
  if (val === null || val === undefined || val === '') {
    row.energyStandardPct = null
    return
  }
  const n = Number(String(val).replace(/[^\d.]/g, ''))
  row.energyStandardPct = Number.isFinite(n) ? Math.min(100, Math.max(0, n)) : null
}

const applyBuildingsAreaToHeating = () => {
  if (buildingsAreaSum.value <= 0) return
  props.heating.heatingAreaM2 = Number(buildingsAreaSum.value.toFixed(2))
  ElMessage.success(`已同步分栋面积合计：${props.heating.heatingAreaM2} ㎡`)
}

const calcExtraArea = (row) => {
  const a = Number(row?.areaM2 || 0)
  const h = Number(row?.heightM || 0)
  if (a > 0 && h > 3) {
    return a * (h / 3 - 1)
  }
  return 0
}

const extraHighArea = computed(() => {
  return (props.heating.highCeilingSpaces || []).reduce((sum, r) => sum + calcExtraArea(r), 0)
})

const adjustedArea = computed(() => {
  const base = Number(props.heating.heatingAreaM2 || 0)
  return base > 0 ? base + extraHighArea.value : extraHighArea.value
})

const buildingsAreaSum = computed(() => {
  return (props.heating.buildings || []).reduce((sum, b) => sum + Number(b?.areaM2 || 0), 0)
})

const totalPipeLength = computed(() => {
  return (props.heating.buildings || []).reduce((sum, b) => sum + Number(b?.pipeLengthM || 0), 0)
})

const autoSuggestedHp = computed(() => {
  const area = Number(
    props.heating.hpBasisAreaM2 ||
      adjustedArea.value ||
      props.heating.heatingAreaM2 ||
      props.general.buildingAreaM2 ||
      0
  )
  if (!area || area <= 0) return ''
  return area < 6000 ? '30匹' : '60匹'
})

const addBuildingRow = () => {
  if (!Array.isArray(props.heating.buildings)) {
    props.heating.buildings = []
  }
  props.heating.buildings.push({
    name: '',
    funcType: '',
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
    targetTempC: 20,
    pipeLengthM: null,
    pipeLayMode: '',
    breakRoad: '',
    remark: ''
  })
}

const addHighCeilingRow = () => {
  if (!Array.isArray(props.heating.highCeilingSpaces)) {
    props.heating.highCeilingSpaces = []
  }
  props.heating.highCeilingSpaces.push({ name: '', areaM2: null, heightM: 6.0, extraEquivAreaM2: 0 })
}
</script>

<style scoped>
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
.year-fee-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(195px, 1fr));
  gap: 8px;
  width: 100%;
}
.year-fee-cell {
  display: flex;
  align-items: center;
  gap: 4px;
}
.yr-tag {
  font-size: 12px;
  color: #475569;
  white-space: nowrap;
}
@media (max-width: 640px) {
  .year-fee-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>

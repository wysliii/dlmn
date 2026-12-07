<template>
  <div class="survey-section">
    <!-- 生活热水（当 section === 'hotWater' 或全量展示） -->
    <el-card v-if="mode === 'hotWater'" shadow="never" class="sub-card">
      <template #header>
        <div class="sub-header">
          <span class="es-sec-title"><el-icon><Sunny /></el-icon>生活热水供应系统摸底</span>
          <el-switch v-model="hotWater.enabled" :disabled="!canEdit" active-text="供应生活热水" inactive-text="无生活热水" />
        </div>
      </template>

      <el-alert
        v-if="!hotWater.enabled"
        type="info"
        :closable="false"
        show-icon
        title="当前项目标记为【不供应生活热水】，下方明细无需填写；如食堂/宿舍/病房楼有热水需求，请打开右上角开关。"
      />

      <template v-else>
        <el-form label-width="140px" size="default" :disabled="!canEdit">
          <el-row :gutter="16">
            <el-col :xs="24" :md="8">
              <el-form-item label="年供应吨数 (t/年)">
                <el-input-number v-model="hotWater.annualTons" :min="0" controls-position="right" style="width: 100%" />
              </el-form-item>
            </el-col>
            <el-col :xs="24" :md="16">
              <el-form-item label="供应方式">
                <el-checkbox-group v-model="hotWater.supplyModes">
                  <el-checkbox label="电锅炉" />
                  <el-checkbox label="燃煤锅炉" />
                  <el-checkbox label="天然气锅炉" />
                  <el-checkbox label="空气源热泵" />
                  <el-checkbox label="太阳能热水器" />
                </el-checkbox-group>
              </el-form-item>
            </el-col>
            <el-col :span="24">
              <el-form-item label="补充说明">
                <el-input v-model="hotWater.remark" placeholder="热水供水时段、储热水箱容积或铭牌说明" />
              </el-form-item>
            </el-col>
          </el-row>
        </el-form>

        <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 8px; gap: 8px; flex-wrap: wrap">
          <div style="display: flex; align-items: center; gap: 8px">
            <span style="font-weight: 600; font-size: 13px">热水设备清单（锅炉 / 空气源热泵 / 太阳能热水器）</span>
            <el-tag v-if="hotWaterSum.count > 0" size="small" type="info" effect="plain">
              合计 {{ hotWaterSum.count }} 台 · {{ hotWaterSum.powerKw.toFixed(2) }} kW
            </el-tag>
          </div>
          <el-button v-if="canEdit" size="small" type="primary" @click="addHotWaterEquip">+ 新增热水设备</el-button>
        </div>
        <el-table :data="hotWater.equipments" border size="small">
          <el-table-column label="设备类型" width="150">
            <template #default="{ row }">
              <el-select v-model="row.equipType" :disabled="!canEdit" size="small" allow-create filterable style="width: 100%">
                <el-option label="热水锅炉" value="热水锅炉" />
                <el-option label="空气源热泵热水机" value="空气源热泵" />
                <el-option label="太阳能热水器" value="太阳能热水器" />
                <el-option label="电热水器" value="电热水器" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="型号/品牌" min-width="140">
            <template #default="{ row }">
              <el-input v-model="row.model" :disabled="!canEdit" size="small" placeholder="铭牌型号" />
            </template>
          </el-table-column>
          <el-table-column label="台数" width="85">
            <template #default="{ row }">
              <el-input-number v-model="row.count" :disabled="!canEdit" :min="1" :precision="0" :controls="false" size="small" style="width: 100%" />
            </template>
          </el-table-column>
          <el-table-column label="单台功率(kW)" width="110">
            <template #default="{ row }">
              <el-input-number v-model="row.powerKw" :disabled="!canEdit" :min="0" :precision="2" :controls="false" size="small" style="width: 100%" />
            </template>
          </el-table-column>
          <el-table-column label="合计功率(kW)" width="105" align="right">
            <template #default="{ row }">
              <b>{{ (Number(row.powerKw || 0) * Number(row.count || 0)).toFixed(2) }}</b>
            </template>
          </el-table-column>
          <el-table-column label="投运年份" width="105">
            <template #default="{ row }">
              <el-select v-model="row.installYear" :disabled="!canEdit" size="small" allow-create filterable clearable placeholder="年份" style="width: 100%">
                <el-option v-for="y in STRING_YEAR_OPTIONS" :key="y" :label="`${y}年`" :value="y" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column v-if="canEdit" width="55" align="center">
            <template #default="{ $index }">
              <el-button link type="danger" size="small" @click="hotWater.equipments.splice($index, 1)">删</el-button>
            </template>
          </el-table-column>
        </el-table>
      </template>
    </el-card>

    <!-- 照明系统 -->
    <el-card v-if="mode === 'lighting'" shadow="never" class="sub-card">
      <template #header>
        <div class="sub-header">
          <span class="es-sec-title"><el-icon><Opportunity /></el-icon>照明系统清查（功率统一以 kW 计）</span>
          <el-tag type="warning" size="small">
            老旧灯具清查合计：{{ oldLampSum.count }} 盏 · {{ oldLampSum.powerKw.toFixed(2) }} kW
          </el-tag>
        </div>
      </template>

      <el-form label-width="150px" size="default" :disabled="!canEdit">
        <el-row :gutter="16">
          <el-col :xs="24" :lg="12">
            <el-form-item label="节能灯具更换情况">
              <el-input v-model="lighting.ledRetrofitDesc" placeholder="节能灯具更换时间及覆盖范围（定性描述）" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :lg="12">
            <el-form-item label="每日开灯时长 (h)">
              <div style="display: flex; gap: 8px; width: 100%; flex-wrap: wrap">
                <el-input-number v-model="lighting.dailyHours" :min="0" :max="24" :precision="1" style="width: 115px" />
                <el-input v-model="lighting.dailyHoursRemark" placeholder="分区域时长补充" style="flex: 1; min-width: 120px" />
              </div>
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>

      <div style="display: flex; justify-content: space-between; align-items: center; margin: 6px 0 8px">
        <span style="font-weight: 600; font-size: 13px">现有老旧灯管逐区排查表（注：18W = 0.018 kW，36W = 0.036 kW，40W = 0.040 kW）</span>
        <el-button v-if="canEdit" size="small" type="primary" @click="addOldLamp">+ 新增灯具区域</el-button>
      </div>
      <el-table :data="lighting.oldLamps" border size="small" style="margin-bottom: 14px">
        <el-table-column label="区域(教室/走廊/办公)" min-width="120">
          <template #default="{ row }">
            <el-input v-model="row.area" :disabled="!canEdit" size="small" placeholder="区域" />
          </template>
        </el-table-column>
        <el-table-column label="灯具形式(选后自动填功率)" width="185">
          <template #default="{ row }">
            <el-select
              v-model="row.lampType"
              :disabled="!canEdit"
              size="small"
              allow-create
              filterable
              clearable
              placeholder="选择灯具预设"
              style="width: 100%"
              @change="(val) => onLampTypeChange(row, val)"
            >
              <el-option v-for="lp in LAMP_PRESETS" :key="lp.value" :label="lp.label" :value="lp.value" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="单灯功率(kW)" width="130">
          <template #default="{ row }">
            <el-input-number v-model="row.powerKw" :disabled="!canEdit" :min="0" :step="0.005" :precision="3" size="small" style="width: 100%" />
          </template>
        </el-table-column>
        <el-table-column label="数量(盏)" width="90">
          <template #default="{ row }">
            <el-input-number v-model="row.count" :disabled="!canEdit" :min="0" :precision="0" :controls="false" size="small" style="width: 100%" />
          </template>
        </el-table-column>
        <el-table-column label="合计功率(kW)" width="102" align="right">
          <template #default="{ row }">
            <b>{{ ((Number(row.powerKw || 0)) * (Number(row.count || 0))).toFixed(3) }}</b>
          </template>
        </el-table-column>
        <el-table-column label="日均时长(h)" width="95">
          <template #default="{ row }">
            <el-input-number v-model="row.dailyHours" :disabled="!canEdit" :min="0" :max="24" :precision="1" :controls="false" size="small" style="width: 100%" />
          </template>
        </el-table-column>
        <el-table-column label="备注" min-width="110">
          <template #default="{ row }">
            <el-input v-model="row.remark" :disabled="!canEdit" size="small" />
          </template>
        </el-table-column>
        <el-table-column v-if="canEdit" width="52" align="center">
          <template #default="{ $index }">
            <el-button link type="danger" size="small" @click="lighting.oldLamps.splice($index, 1)">删</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-divider content-position="left">地下停车场照明情况</el-divider>
      <el-form label-width="150px" size="small" :disabled="!canEdit">
        <el-row :gutter="16">
          <el-col :xs="24" :lg="12">
            <el-form-item label="是否有地下停车场">
              <el-switch v-model="lighting.hasUndergroundParking" active-text="有" inactive-text="无" />
            </el-form-item>
          </el-col>
          <template v-if="lighting.hasUndergroundParking">
            <el-col :xs="24" :lg="12">
              <el-form-item label="感应控制/亮度调节">
                <el-select v-model="lighting.parkingSensorControl" placeholder="请选择" style="width: 100%" clearable>
                  <el-option label="有雷达/红外感应调光" value="有感应调光" />
                  <el-option label="无感应(常亮)" value="无感应常亮" />
                  <el-option label="分路手动控制" value="分路手动控制" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :span="24">
              <el-form-item label="停车场灯管功率/数量">
                <div style="display: flex; gap: 6px; align-items: center; width: 100%; flex-wrap: wrap">
                  <el-input-number v-model="lighting.parkingLampPowerKw" :min="0" :precision="3" :controls="false" placeholder="kW/盏" style="width: 95px" />
                  <span>kW ×</span>
                  <el-input-number v-model="lighting.parkingLampCount" :min="0" :controls="false" placeholder="盏" style="width: 90px" />
                  <span>盏</span>
                </div>
              </el-form-item>
            </el-col>
            <el-col :span="24">
              <el-form-item label="停车场照明补充描述">
                <el-input v-model="lighting.parkingLightingDesc" placeholder="如：24小时常亮、区域分布、车位照明改造潜力" />
              </el-form-item>
            </el-col>
          </template>
        </el-row>
      </el-form>
    </el-card>

    <!-- 空调系统 -->
    <el-card v-if="mode === 'hvac'" shadow="never" class="sub-card">
      <template #header>
        <div class="sub-header">
          <span class="es-sec-title"><el-icon><Operation /></el-icon>空调系统清查（分体空调 / 中央空调 / 多联机 / 医院净化机组）</span>
        </div>
      </template>

      <el-form label-width="150px" size="default" :disabled="!canEdit">
        <el-row :gutter="16">
          <el-col :xs="24" :lg="12">
            <el-form-item label="空调形式">
              <el-checkbox-group v-model="hvac.hvacTypes">
                <el-checkbox label="分体空调" />
                <el-checkbox label="中央空调" />
                <el-checkbox label="多联机VRF" />
                <el-checkbox v-if="templateType === 'HOSPITAL'" label="净化空调" />
              </el-checkbox-group>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :lg="12">
            <el-form-item label="分体空调总台数">
              <el-input-number v-model="hvac.splitAcTotalCount" :min="0" style="width: 160px" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="空调总体运行情况">
              <el-input v-model="hvac.operationDesc" placeholder="现场询问运维人员空调开机、关机时段及管理制度" />
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>

      <!-- 分体空调明细 -->
      <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 6px; gap: 8px; flex-wrap: wrap">
        <div style="display: flex; align-items: center; gap: 8px; flex-wrap: wrap">
          <span style="font-weight: 600; font-size: 13px">分体空调功率与台数统计</span>
          <el-tag v-if="splitAcSum.count > 0" size="small" type="info" effect="plain">
            明细合计 {{ splitAcSum.count }} 台 · {{ splitAcSum.powerKw.toFixed(2) }} kW
          </el-tag>
          <el-button
            v-if="canEdit && splitAcSum.count > 0"
            size="small"
            link
            type="primary"
            @click="hvac.splitAcTotalCount = splitAcSum.count"
          >
            同步台数至总台数
          </el-button>
        </div>
        <el-button v-if="canEdit" size="small" type="primary" @click="addSplitAc">+ 新增分体规格</el-button>
      </div>
      <el-table :data="hvac.splitAcList" border size="small" style="margin-bottom: 14px">
        <el-table-column label="安装区域" min-width="120">
          <template #default="{ row }"><el-input v-model="row.area" :disabled="!canEdit" size="small" placeholder="办公区/教室" /></template>
        </el-table-column>
        <el-table-column label="匹数/机型(选后自动填功率)" width="175">
          <template #default="{ row }">
            <el-select
              v-model="row.horsePower"
              :disabled="!canEdit"
              size="small"
              allow-create
              filterable
              clearable
              placeholder="选匹数预设"
              style="width: 100%"
              @change="(val) => onSplitAcPresetChange(row, val)"
            >
              <el-option v-for="sp in SPLIT_AC_PRESETS" :key="sp.value" :label="sp.label" :value="sp.value" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="输入功率(kW)" width="110">
          <template #default="{ row }"><el-input-number v-model="row.powerKw" :disabled="!canEdit" :min="0" :precision="2" :controls="false" size="small" style="width: 100%" /></template>
        </el-table-column>
        <el-table-column label="台数" width="80">
          <template #default="{ row }"><el-input-number v-model="row.count" :disabled="!canEdit" :min="0" :precision="0" :controls="false" size="small" style="width: 100%" /></template>
        </el-table-column>
        <el-table-column label="合计功率(kW)" width="102" align="right">
          <template #default="{ row }">
            <b>{{ (Number(row.powerKw || 0) * Number(row.count || 0)).toFixed(2) }}</b>
          </template>
        </el-table-column>
        <el-table-column label="备注" min-width="120">
          <template #default="{ row }"><el-input v-model="row.remark" :disabled="!canEdit" size="small" /></template>
        </el-table-column>
        <el-table-column v-if="canEdit" width="52" align="center">
          <template #default="{ $index }"><el-button link type="danger" size="small" @click="hvac.splitAcList.splice($index, 1)">删</el-button></template>
        </el-table-column>
      </el-table>

      <!-- 中央空调台账 -->
      <el-divider content-position="left">中央空调详查台账</el-divider>

      <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 6px; gap: 8px; flex-wrap: wrap">
        <div style="display: flex; align-items: center; gap: 8px">
          <span style="font-weight: 600; font-size: 13px">1. 冷热源主机（冷水机组 / 热泵机组）</span>
          <el-tag v-if="chillerSum.count > 0" size="small" type="info" effect="plain">
            {{ chillerSum.count }} 台 · 制冷量 {{ chillerSum.coolingKw.toFixed(0) }} kW · 功率 {{ chillerSum.powerKw.toFixed(1) }} kW
          </el-tag>
        </div>
        <el-button v-if="canEdit" size="small" type="primary" link @click="addChiller">+ 添加主机</el-button>
      </div>
      <el-table :data="hvac.centralChillers" border size="small" style="margin-bottom: 10px">
        <el-table-column label="台数" width="75"><template #default="{ row }"><el-input-number v-model="row.count" :disabled="!canEdit" :min="1" :precision="0" :controls="false" size="small" style="width: 100%" /></template></el-table-column>
        <el-table-column label="型号" min-width="120"><template #default="{ row }"><el-input v-model="row.model" :disabled="!canEdit" size="small" /></template></el-table-column>
        <el-table-column label="制冷量(kW)" width="105"><template #default="{ row }"><el-input-number v-model="row.coolingCapKw" :disabled="!canEdit" :min="0" :controls="false" size="small" style="width: 100%" /></template></el-table-column>
        <el-table-column label="功率(kW/台)" width="105"><template #default="{ row }"><el-input-number v-model="row.powerKw" :disabled="!canEdit" :min="0" :controls="false" size="small" style="width: 100%" /></template></el-table-column>
        <el-table-column label="品牌" width="110"><template #default="{ row }"><el-input v-model="row.brand" :disabled="!canEdit" size="small" /></template></el-table-column>
        <el-table-column label="使用年限(年)" width="100"><template #default="{ row }"><el-input-number v-model="row.serviceYears" :disabled="!canEdit" :min="0" :max="50" :precision="0" :controls="false" size="small" style="width: 100%" /></template></el-table-column>
        <el-table-column v-if="canEdit" width="52" align="center"><template #default="{ $index }"><el-button link type="danger" size="small" @click="hvac.centralChillers.splice($index, 1)">删</el-button></template></el-table-column>
      </el-table>

      <el-row :gutter="12" style="margin-bottom: 10px">
        <el-col :xs="24" :xl="12">
          <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 6px">
            <span style="font-weight: 600; font-size: 13px">2. 冷却塔</span>
            <el-button v-if="canEdit" size="small" type="primary" link @click="addTower">+ 添加冷却塔</el-button>
          </div>
          <el-table :data="hvac.coolingTowers" border size="small">
            <el-table-column label="台数" width="70"><template #default="{ row }"><el-input-number v-model="row.count" :disabled="!canEdit" :min="1" :controls="false" size="small" style="width: 100%" /></template></el-table-column>
            <el-table-column label="型号" min-width="120"><template #default="{ row }"><el-input v-model="row.model" :disabled="!canEdit" size="small" /></template></el-table-column>
            <el-table-column label="水量(t/h)" width="95"><template #default="{ row }"><el-input-number v-model="row.waterFlowTph" :disabled="!canEdit" :min="0" :controls="false" size="small" style="width: 100%" /></template></el-table-column>
            <el-table-column v-if="canEdit" width="50" align="center"><template #default="{ $index }"><el-button link type="danger" size="small" @click="hvac.coolingTowers.splice($index, 1)">删</el-button></template></el-table-column>
          </el-table>
        </el-col>
        <el-col :xs="24" :xl="12">
          <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 6px">
            <span style="font-weight: 600; font-size: 13px">3. 冷冻 / 冷却水泵</span>
            <el-button v-if="canEdit" size="small" type="primary" link @click="addPump">+ 添加水泵</el-button>
          </div>
          <el-table :data="hvac.waterPumps" border size="small">
            <el-table-column label="用途" width="105">
              <template #default="{ row }">
                <el-select v-model="row.usageType" :disabled="!canEdit" size="small">
                  <el-option label="冷冻水泵" value="冷冻水泵" />
                  <el-option label="冷却水泵" value="冷却水泵" />
                  <el-option label="补水泵" value="补水泵" />
                </el-select>
              </template>
            </el-table-column>
            <el-table-column label="台数" width="65"><template #default="{ row }"><el-input-number v-model="row.count" :disabled="!canEdit" :min="1" :controls="false" size="small" style="width: 100%" /></template></el-table-column>
            <el-table-column label="功率(kW/台)" width="95"><template #default="{ row }"><el-input-number v-model="row.powerKw" :disabled="!canEdit" :min="0" :controls="false" size="small" style="width: 100%" /></template></el-table-column>
            <el-table-column label="变频" min-width="110">
              <template #default="{ row }">
                <el-select v-model="row.hasVfd" :disabled="!canEdit" size="small" clearable>
                  <el-option label="有变频" value="有变频" />
                  <el-option label="无变频" value="无变频" />
                </el-select>
              </template>
            </el-table-column>
            <el-table-column v-if="canEdit" width="48" align="center"><template #default="{ $index }"><el-button link type="danger" size="small" @click="hvac.waterPumps.splice($index, 1)">删</el-button></template></el-table-column>
          </el-table>
        </el-col>
      </el-row>

      <el-form label-width="145px" size="small" :disabled="!canEdit">
        <el-row :gutter="12">
          <el-col :xs="24" :xl="12">
            <el-form-item label="4. 末端设备台数">
              <div style="display: flex; gap: 6px; align-items: center; width: 100%; flex-wrap: wrap">
                <span>风盘</span><el-input-number v-model="hvac.terminals.fcuCount" :min="0" :controls="false" style="width: 72px" />
                <span>空调箱</span><el-input-number v-model="hvac.terminals.ahuCount" :min="0" :controls="false" style="width: 72px" />
                <span>新风</span><el-input-number v-model="hvac.terminals.fauCount" :min="0" :controls="false" style="width: 72px" />
              </div>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :xl="12">
            <el-form-item label="5. 多联机 (VRF)">
              <div style="display: flex; gap: 6px; align-items: center; width: 100%; flex-wrap: wrap">
                <el-switch v-model="hvac.vrf.hasVrf" active-text="有" inactive-text="无" />
                <template v-if="hvac.vrf.hasVrf">
                  <span>外机</span><el-input-number v-model="hvac.vrf.outdoorCount" :min="0" :controls="false" style="width: 65px" />
                  <span>内机</span><el-input-number v-model="hvac.vrf.indoorCount" :min="0" :controls="false" style="width: 65px" />
                  <el-input v-model="hvac.vrf.brand" placeholder="品牌" style="width: 95px" />
                </template>
              </div>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :xl="12">
            <el-form-item label="6. 群控系统">
              <div style="display: flex; gap: 6px; align-items: center; width: 100%; flex-wrap: wrap">
                <el-switch v-model="hvac.groupControl.hasGroupControl" active-text="有" inactive-text="无" />
                <el-input v-if="hvac.groupControl.hasGroupControl" v-model="hvac.groupControl.brand" placeholder="群控品牌" style="flex: 1; min-width: 120px" />
              </div>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :xl="12">
            <el-form-item label="7. 服务范围及月份">
              <div style="display: flex; gap: 6px; align-items: center; width: 100%; flex-wrap: wrap">
                <el-input v-model="hvac.serviceScope.buildingsDesc" placeholder="服务楼宇" style="flex: 1; min-width: 120px" />
                <el-select v-model="hvac.serviceScope.startMonth" clearable placeholder="起始月" style="width: 92px">
                  <el-option v-for="m in MONTH_OPTIONS" :key="m.value" :label="m.label" :value="m.value" />
                </el-select>
                <span>~</span>
                <el-select v-model="hvac.serviceScope.endMonth" clearable placeholder="结束月" style="width: 92px">
                  <el-option v-for="m in MONTH_OPTIONS" :key="m.value" :label="m.label" :value="m.value" />
                </el-select>
              </div>
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>

      <!-- 医院专属：净化空调机组 -->
      <template v-if="templateType === 'HOSPITAL'">
        <div style="display: flex; justify-content: space-between; align-items: center; margin: 8px 0 6px">
          <span style="font-weight: 600; font-size: 13px; color: #b91c1c">8. 医院专属：净化空调机组（手术室 / ICU）</span>
          <el-button v-if="canEdit" size="small" type="danger" plain @click="addPurification">+ 添加净化机组</el-button>
        </div>
        <el-table :data="hvac.purificationUnits" border size="small">
          <el-table-column label="台数" width="75"><template #default="{ row }"><el-input-number v-model="row.count" :disabled="!canEdit" :min="1" :controls="false" size="small" style="width: 100%" /></template></el-table-column>
          <el-table-column label="洁净级别" width="120">
            <template #default="{ row }">
              <el-select v-model="row.cleanLevel" :disabled="!canEdit" size="small" clearable>
                <el-option label="百级" value="百级" />
                <el-option label="千级" value="千级" />
                <el-option label="万级" value="万级" />
                <el-option label="十万级" value="十万级" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="带排风" width="105">
            <template #default="{ row }">
              <el-select v-model="row.hasExhaust" :disabled="!canEdit" size="small" clearable>
                <el-option label="带排风" value="带排风" />
                <el-option label="不带排风" value="不带排风" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="过滤器级别" min-width="150"><template #default="{ row }"><el-input v-model="row.filterLevel" :disabled="!canEdit" size="small" placeholder="初/中/高效过滤器级别" /></template></el-table-column>
          <el-table-column label="服务区域" min-width="120"><template #default="{ row }"><el-input v-model="row.area" :disabled="!canEdit" size="small" placeholder="手术部/ICU" /></template></el-table-column>
          <el-table-column v-if="canEdit" width="52" align="center"><template #default="{ $index }"><el-button link type="danger" size="small" @click="hvac.purificationUnits.splice($index, 1)">删</el-button></template></el-table-column>
        </el-table>
      </template>
    </el-card>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { LAMP_PRESETS, SPLIT_AC_PRESETS, STRING_YEAR_OPTIONS, MONTH_OPTIONS } from './surveyFieldOptions'

const props = defineProps({
  mode: { type: String, required: true }, // 'hotWater' | 'lighting' | 'hvac'
  hotWater: { type: Object, required: true },
  lighting: { type: Object, required: true },
  hvac: { type: Object, required: true },
  templateType: { type: String, required: true },
  canEdit: { type: Boolean, default: true }
})

const hotWaterSum = computed(() => {
  let count = 0
  let powerKw = 0
  for (const eq of props.hotWater.equipments || []) {
    const c = Number(eq.count || 0)
    const p = Number(eq.powerKw || 0)
    count += c
    powerKw += c * p
  }
  return { count, powerKw }
})

const oldLampSum = computed(() => {
  let count = 0
  let powerKw = 0
  for (const l of props.lighting.oldLamps || []) {
    const c = Number(l.count || 0)
    const p = Number(l.powerKw || 0)
    count += c
    powerKw += c * p
  }
  return { count, powerKw }
})

const splitAcSum = computed(() => {
  let count = 0
  let powerKw = 0
  for (const ac of props.hvac.splitAcList || []) {
    const c = Number(ac.count || 0)
    const p = Number(ac.powerKw || 0)
    count += c
    powerKw += c * p
  }
  return { count, powerKw }
})

const chillerSum = computed(() => {
  let count = 0
  let coolingKw = 0
  let powerKw = 0
  for (const ch of props.hvac.centralChillers || []) {
    const c = Math.max(1, Number(ch.count || 1))
    count += c
    coolingKw += c * Number(ch.coolingCapKw || 0)
    powerKw += c * Number(ch.powerKw || 0)
  }
  return { count, coolingKw, powerKw }
})

const onLampTypeChange = (row, val) => {
  const preset = LAMP_PRESETS.find((p) => p.value === val || p.label === val)
  if (preset) {
    row.powerKw = preset.powerKw
  }
}

const onSplitAcPresetChange = (row, val) => {
  const preset = SPLIT_AC_PRESETS.find((p) => p.value === val || p.label === val)
  if (preset) {
    row.powerKw = preset.powerKw
  }
}

const addHotWaterEquip = () => {
  props.hotWater.equipments.push({ equipType: '空气源热泵', model: '', count: 1, powerKw: null, installYear: '', remark: '' })
}
const addOldLamp = () => {
  props.lighting.oldLamps.push({ area: '', lampType: 'T8荧光灯管(36W)', powerKw: 0.036, count: null, dailyHours: null, remark: '' })
}
const addSplitAc = () => {
  props.hvac.splitAcList.push({ area: '', horsePower: '1.5匹挂机', powerKw: 1.2, count: 1, remark: '' })
}
const addChiller = () => {
  props.hvac.centralChillers.push({ count: 1, model: '', coolingCapKw: null, powerKw: null, brand: '', serviceYears: null })
}
const addTower = () => {
  props.hvac.coolingTowers.push({ count: 1, model: '', waterFlowTph: null })
}
const addPump = () => {
  props.hvac.waterPumps.push({ usageType: '冷冻水泵', count: 1, powerKw: null, hasVfd: '无变频' })
}
const addPurification = () => {
  props.hvac.purificationUnits.push({ count: 1, cleanLevel: '千级', hasExhaust: '带排风', filterLevel: '', area: '手术室' })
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
</style>

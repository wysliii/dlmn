<template>
  <div class="es-page-shell project-manage-page">
    <!-- 画布级旗舰页头（一页一主按钮，中性描边辅按钮） -->
    <PageHeader
      title="项目树级管理中心"
      subtitle="多级树形组织架构管理，支持各项目负荷/光伏测算独立隔离与分组目录向下归集统计。"
    >
      <template #badge>
        <span class="es-meta-pill">{{ projectStore.leafProjects.length }} 个测算项目</span>
      </template>
      <template #actions>
        <el-button
          v-if="authStore.hasPermi('loadsim:project:summary')"
          @click="goToSummary(projectStore.rootGroupNode?.projectId)"
        >
          <el-icon><DataAnalysis /></el-icon> 树级统计与总表
        </el-button>
        <el-button
          v-if="authStore.hasPermi('loadsim:project:add')"
          @click="openCreateDialog(0, 'GROUP')"
        >
          <el-icon><FolderAdd /></el-icon> 新建分组目录
        </el-button>
        <el-button
          v-if="authStore.hasPermi('loadsim:project:add')"
          type="primary"
          @click="openCreateDialog(defaultParentId, 'PROJECT')"
        >
          <el-icon><Plus /></el-icon> 新建负荷项目
        </el-button>
      </template>
    </PageHeader>

    <!-- 树形项目列表 -->
    <el-card class="box-card" shadow="never">
      <template #header>
        <div class="card-header">
          <div class="tree-toolbar-left">
            <span class="es-card-title">项目层级结构树</span>
            <span class="es-meta-pill">{{ totalNodeCount }} 个节点</span>
            <el-input
              v-model="searchKeyword"
              placeholder="按名称 / 编码 / 区域过滤..."
              clearable
              size="small"
              style="width: 220px"
            >
              <template #prefix><el-icon><Search /></el-icon></template>
            </el-input>
            <el-button size="small" @click="toggleExpandAll">
              {{ isExpandedAll ? '全部折叠' : '全部展开' }}
            </el-button>
          </div>
          <div class="tree-toolbar-right">
            <el-button
              v-if="authStore.hasPermi('loadsim:project:edit')"
              size="small"
              :disabled="selectedRowIds.length === 0"
              @click="openBatchMoveDialog"
            >
              <el-icon><Rank /></el-icon> 批量调整分组 ({{ selectedRowIds.length }})
            </el-button>
            <el-button size="small" @click="projectStore.fetchProjects()">
              <el-icon><Refresh /></el-icon> 刷新
            </el-button>
          </div>
        </div>
      </template>

      <el-table
        ref="treeTableRef"
        :key="tableKey"
        :data="filteredTree"
        row-key="projectId"
        :tree-props="{ children: 'children' }"
        :default-expand-all="isExpandedAll"
        :row-class-name="tableRowClassName"
        size="default"
        @selection-change="handleSelectionChange"
      >
        <el-table-column type="selection" width="44" align="center" :selectable="(row) => !row.readOnlyNavGroup" />
        <el-table-column prop="projectName" label="项目 / 分组层级名称" min-width="260">
          <template #default="{ row }">
            <span class="node-name-cell">
              <el-icon v-if="row.nodeType === 'GROUP'" color="#d97706" style="margin-right: 7px"><Folder /></el-icon>
              <el-icon v-else color="var(--es-primary)" style="margin-right: 7px"><Document /></el-icon>
              <span :class="['node-title-text', { 'is-group': row.nodeType === 'GROUP' }]">
                {{ row.projectName }}
              </span>
              <span v-if="row.nodeType === 'GROUP'" class="node-sub-pill">
                分组 · {{ row.descendantProjectCount || 0 }}
              </span>
              <span v-if="row.readOnlyNavGroup" class="node-sub-pill">
                只读目录
              </span>
              <span v-if="row.hasStaleModules" class="es-dot-badge is-danger" style="margin-left: 6px">
                待重算({{ row.staleModuleCount || 1 }})
              </span>
            </span>
          </template>
        </el-table-column>
        <el-table-column label="工作状态" width="136" align="center">
          <template #default="{ row }">
            <template v-if="row.nodeType === 'GROUP'">
              <el-button
                v-if="authStore.hasPermi('loadsim:project:summary')"
                size="small"
                @click="goToSummary(row.projectId)"
              >
                查看汇总
              </el-button>
              <span v-else class="es-dot-badge is-muted">目录节点</span>
            </template>
            <template v-else>
              <span v-if="row.projectId === projectStore.currentProjectId" class="es-dot-badge is-success">
                当前工作项目
              </span>
              <el-button v-else size="small" plain type="primary" @click="selectProject(row)">
                切换至此
              </el-button>
            </template>
          </template>
        </el-table-column>
        <el-table-column prop="projectCode" label="编码" width="130" align="center">
          <template #default="{ row }">
            <span class="mono-code">{{ row.projectCode || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="所在位置 / 台区" min-width="190" show-overflow-tooltip>
          <template #default="{ row }">
            <div class="location-cell">
              <span class="location-text">{{ formatProjectLocationSummary(row) || row.regionName || '-' }}</span>
              <el-tooltip
                v-if="hasValidProjectCoords(row)"
                :content="`WGS-84: ${Number(row.longitude).toFixed(4)}°E, ${Number(row.latitude).toFixed(4)}°N${row.locationAddress ? ' | ' + row.locationAddress : ''}`"
                placement="top"
              >
                <span class="es-dot-badge is-success">已定位</span>
              </el-tooltip>
              <span
                v-else
                class="es-dot-badge is-muted"
                :style="{ cursor: !row.readOnlyNavGroup && authStore.hasPermi('loadsim:project:edit') ? 'pointer' : 'default' }"
                @click="!row.readOnlyNavGroup && authStore.hasPermi('loadsim:project:edit') && openEditDialog(row)"
              >
                未定位
              </span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="电压 / 场景" width="150" align="center">
          <template #default="{ row }">
            <span class="meta-pair">
              <b>{{ row.voltageLevel || '10kV' }}</b>
              <template v-if="row.nodeType !== 'GROUP'"> · {{ sceneLabel(row.sceneType) }}</template>
            </span>
          </template>
        </el-table-column>
        <el-table-column label="收资进度" width="115" align="center">
          <template #default="{ row }">
            <span v-if="row.nodeType === 'GROUP'" class="muted-dash">—</span>
            <span
              v-else
              class="es-dot-badge clickable-badge"
              :class="row.surveyStatus === 'REVIEWED' ? 'is-success' : (row.surveyStatus === 'COMPLETED' ? 'is-primary' : (row.surveyStatus === 'DRAFT' ? 'is-warning' : 'is-muted'))"
              @click="goToSurvey(row)"
            >
              {{ row.surveyStatus && row.surveyStatus !== 'NOT_STARTED' ? `收资 ${row.surveyCompletenessPct || 0}%` : '待收资' }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="源网荷储 / 屋面光伏" width="175" align="center">
          <template #default="{ row }">
            <div v-if="row.nodeType === 'GROUP'" class="badge-pair">
              <span class="es-dot-badge" :class="row.rollupPvStorageCount > 0 ? 'is-success' : 'is-muted'">
                联合 {{ row.rollupPvStorageCount || 0 }}/{{ row.descendantProjectCount || 0 }}
              </span>
              <span class="es-dot-badge" :class="row.rollupRooftopPvCount > 0 ? 'is-primary' : 'is-muted'">
                屋面 {{ row.rollupRooftopPvCount || 0 }}
              </span>
            </div>
            <div v-else class="badge-pair">
              <span class="es-dot-badge" :class="row.hasPvStorage ? 'is-success' : 'is-muted'">
                {{ row.hasPvStorage ? '联合已配' : '联合未配' }}
              </span>
              <span class="es-dot-badge" :class="row.hasRooftopPv ? 'is-primary' : 'is-muted'">
                {{ row.hasRooftopPv ? '屋面已评' : '屋面未评' }}
              </span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="负荷表 / 实测 / 8760" width="165" align="center">
          <template #default="{ row }">
            <span v-if="row.nodeType === 'GROUP'" class="stat-triple">
              {{ row.rollupBatchCount || 0 }} 表 · {{ row.rollupAggregatedDayCount || 0 }} 天 · {{ row.rollupSimTaskCount || 0 }} 务
            </span>
            <span v-else class="stat-triple">
              {{ row.batchCount || 0 }} 表 · {{ row.aggregatedDayCount || 0 }} 天 · {{ row.simTaskCount || 0 }} 务
            </span>
          </template>
        </el-table-column>
        <el-table-column prop="orderNum" label="排序" width="64" align="center" />
        <el-table-column label="操作" width="235" align="center" fixed="right">
          <template #default="{ row }">
            <div class="row-action-strip">
              <el-button
                v-if="row.nodeType !== 'GROUP' && authStore.canNavigate('/project/survey', 'loadsim:survey:view')"
                type="primary"
                link
                size="small"
                @click="goToSurvey(row)"
              >
                收资表
              </el-button>
              <el-button
                v-if="row.nodeType !== 'GROUP' && authStore.canNavigate('/loadsim/pv-storage', 'loadsim:pvstorage:view')"
                type="primary"
                link
                size="small"
                @click="goToPvStorage(row)"
              >
                源网荷储
              </el-button>
              <el-button
                v-if="row.nodeType !== 'GROUP' && authStore.canNavigate('/loadsim/simulation-8760', 'loadsim:sim:list')"
                type="primary"
                link
                size="small"
                @click="goToSim8760(row)"
              >
                8760
              </el-button>
              <el-button
                v-if="row.nodeType === 'GROUP' && authStore.canNavigate('/loadsim/tree-summary', 'loadsim:project:summary')"
                type="primary"
                link
                size="small"
                @click="goToSummary(row.projectId)"
              >
                查看汇总
              </el-button>
              <el-button
                v-if="row.nodeType === 'GROUP' && !row.readOnlyNavGroup && authStore.hasPermi('loadsim:project:add')"
                type="primary"
                link
                size="small"
                @click="openCreateDialog(row.projectId, 'PROJECT')"
              >
                加子项
              </el-button>
              <el-button
                v-if="row.nodeType === 'GROUP' && !row.readOnlyNavGroup && authStore.hasPermi('loadsim:project:edit')"
                type="primary"
                link
                size="small"
                @click="openGroupConfigDialog(row)"
              >
                共享配置
              </el-button>
              <el-dropdown
                v-if="hasRowMoreActions(row)"
                trigger="click"
                @command="(cmd) => handleRowMoreAction(cmd, row)"
              >
                <el-button type="info" link size="small">
                  更多 <el-icon style="margin-left: 2px"><ArrowDown /></el-icon>
                </el-button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item
                      v-if="row.nodeType !== 'GROUP' && authStore.canNavigate('/loadsim/raw-import', 'loadsim:raw:list')"
                      command="import"
                    >
                      负荷数据导入
                    </el-dropdown-item>
                    <el-dropdown-item
                      v-if="row.nodeType !== 'GROUP' && authStore.canNavigate('/loadsim/tree-summary', 'loadsim:project:summary')"
                      command="summary"
                    >
                      节点综合汇总
                    </el-dropdown-item>
                    <el-dropdown-item
                      v-if="!row.readOnlyNavGroup && authStore.hasPermi('loadsim:project:edit')"
                      command="edit"
                    >
                      编辑节点属性
                    </el-dropdown-item>
                    <el-dropdown-item
                      v-if="!row.readOnlyNavGroup && authStore.hasPermi('loadsim:project:remove')"
                      divided
                      command="delete"
                    >
                      <span style="color: var(--es-danger)">删除节点</span>
                    </el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </div>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 新建/编辑项目或分组弹窗 -->
    <el-dialog
      v-model="dialogVisible"
      :title="form.projectId ? '编辑项目/分组节点' : '新建项目/分组节点'"
      width="760px"
      top="4vh"
      destroy-on-close
    >
      <el-form :model="form" label-width="110px">
        <el-form-item label="节点类型">
          <el-radio-group v-model="form.nodeType">
            <el-radio-button label="PROJECT">具体测算项目</el-radio-button>
            <el-radio-button label="GROUP">区域/分组目录</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="上级分组/父节点">
          <el-tree-select
            v-model="form.parentId"
            :data="parentSelectOptions"
            node-key="projectId"
            :props="parentTreeProps"
            check-strictly
            default-expand-all
            filterable
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item :label="form.nodeType === 'GROUP' ? '分组名称' : '项目名称'" required>
          <el-input v-model="form.projectName" placeholder="请输入名称，如：乌拉特后旗教育系统 / 第一中学" />
        </el-form-item>
        <el-form-item label="项目编码">
          <el-input v-model="form.projectCode" placeholder="选填，不填自动生成" />
        </el-form-item>
        <el-form-item label="项目所在位置">
          <ProjectLocationPicker
            v-model="formLocationModel"
            :inherited-hint="locationInheritedHint"
            :default-open-map="!form.projectId"
            @location-picked="handleLocationPicked"
            @location-cleared="handleFormLocationCleared"
          />
        </el-form-item>
        <el-form-item label="所属园区/台区">
          <el-input v-model="form.regionName" placeholder="如：乌拉特后旗（选定位置后将自动填入）" />
        </el-form-item>
        <template v-if="form.nodeType !== 'GROUP'">
          <el-form-item label="电压等级">
            <el-select v-model="form.voltageLevel" style="width: 100%">
              <el-option label="0.4kV 低压台区" value="0.4kV" />
              <el-option label="10kV 配电线路/专变" value="10kV" />
              <el-option label="35kV 变电站" value="35kV" />
              <el-option label="110kV 变电站" value="110kV" />
              <el-option label="220kV 区域电网" value="220kV" />
            </el-select>
          </el-form-item>
          <el-form-item label="负荷场景画像">
            <el-select v-model="form.sceneType" style="width: 100%">
              <el-option label="通用综合负荷 (GENERAL)" value="GENERAL" />
              <el-option label="办公楼/政务建筑 (OFFICE - 上下班陡变/节假日低谷)" value="OFFICE" />
              <el-option label="学校/高校园区 (SCHOOL - 寒暑假基荷/作息陡变)" value="SCHOOL" />
              <el-option label="医院/24小时连续 (HOSPITAL_24H - 全天候放宽昼夜核查)" value="HOSPITAL_24H" />
              <el-option label="北方电采暖建筑 (NORTH_HEATING - 冬夏双峰/冬季夜间采暖)" value="NORTH_HEATING" />
              <el-option label="市政路灯照明 (MUNICIPAL_STREETLIGHT - 夜间照明普查与智慧路灯)" value="MUNICIPAL_STREETLIGHT" />
            </el-select>
          </el-form-item>
          <el-form-item label="默认模拟年份">
            <el-input-number v-model="form.defaultYear" :min="2020" :max="2035" />
          </el-form-item>
        </template>
        <el-form-item label="同级显示排序">
          <el-input-number v-model="form.orderNum" :min="0" :max="9999" />
        </el-form-item>
        <el-form-item label="备注说明">
          <el-input v-model="form.remark" type="textarea" :rows="3" placeholder="备注信息" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitForm">保存</el-button>
      </template>
    </el-dialog>

    <!-- 批量调整归属分组弹窗 -->
    <el-dialog v-model="batchMoveVisible" title="批量调整项目/分组归属层级" width="480px">
      <el-alert
        :title="`已勾选 ${selectedRowIds.length} 个节点，将统一移动到所选目标父节点之下（不改变原有负荷与测算数据）。`"
        type="info"
        :closable="false"
        style="margin-bottom: 14px"
      />
      <el-form label-width="115px">
        <el-form-item label="目标上级节点">
          <el-tree-select
            v-model="batchTargetParentId"
            :data="batchParentOptions"
            node-key="projectId"
            :props="batchParentProps"
            check-strictly
            default-expand-all
            filterable
            style="width: 100%"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="batchMoveVisible = false">取消</el-button>
        <el-button type="primary" :loading="batchMoving" @click="submitBatchMove">确认移动</el-button>
      </template>
    </el-dialog>

    <!-- 分组共享参数配置弹窗 -->
    <el-dialog
      v-model="groupConfigVisible"
      :title="`分组共享参数配置 - ${groupConfigForm.groupName}`"
      width="700px"
      top="5vh"
      destroy-on-close
    >
      <div v-loading="groupConfigLoading">
        <el-alert
          title="分组共享配置可向下继承到未单独覆写的子项目（如默认位置/区域/电压/电价规则/基准光伏参考），保存后会标记下级测算为待重算。"
          type="info"
          :closable="false"
          style="margin-bottom: 14px"
        />
        <el-form :model="groupConfigForm" label-width="135px">
          <el-form-item label="分组默认位置">
            <ProjectLocationPicker
              v-model="groupLocationModel"
              compact
              @location-cleared="handleGroupLocationCleared"
            />
          </el-form-item>
          <el-form-item label="分组区域/园区名称">
            <el-input v-model="groupConfigForm.regionName" placeholder="如：乌拉特后旗" />
          </el-form-item>
          <el-form-item label="默认电压等级">
            <el-select v-model="groupConfigForm.voltageLevel" style="width: 100%">
              <el-option label="0.4kV 低压台区" value="0.4kV" />
              <el-option label="10kV 配电线路/专变" value="10kV" />
              <el-option label="35kV 变电站" value="35kV" />
              <el-option label="110kV 变电站" value="110kV" />
              <el-option label="220kV 区域电网" value="220kV" />
            </el-select>
          </el-form-item>
          <el-form-item label="默认负荷场景画像">
            <el-select v-model="groupConfigForm.sceneType" style="width: 100%">
              <el-option label="通用综合负荷 (GENERAL)" value="GENERAL" />
              <el-option label="办公楼/政务建筑 (OFFICE)" value="OFFICE" />
              <el-option label="学校/高校园区 (SCHOOL)" value="SCHOOL" />
              <el-option label="医院/24小时连续 (HOSPITAL_24H)" value="HOSPITAL_24H" />
              <el-option label="北方电采暖建筑 (NORTH_HEATING)" value="NORTH_HEATING" />
              <el-option label="市政路灯照明 (MUNICIPAL_STREETLIGHT)" value="MUNICIPAL_STREETLIGHT" />
            </el-select>
          </el-form-item>
          <el-form-item label="默认模拟年份">
            <el-input-number v-model="groupConfigForm.defaultYear" :min="2020" :max="2035" />
          </el-form-item>
          <el-form-item label="分组电价计费模式">
            <el-radio-group v-model="groupConfigForm.pricingMode">
              <el-radio-button label="TOU">分时电价 (TOU)</el-radio-button>
              <el-radio-button label="FIXED">固定电价 (FIXED)</el-radio-button>
            </el-radio-group>
          </el-form-item>
          <el-form-item v-if="groupConfigForm.pricingMode === 'FIXED'" label="统一固定电价(元)">
            <el-input-number v-model="groupConfigForm.fixedPrice" :min="0.01" :max="5" :step="0.01" :precision="4" />
          </el-form-item>
          <el-form-item label="共享光伏基准曲线">
            <el-switch v-model="groupConfigForm.sharePvBaseline" active-text="向下级提供基准参考" />
          </el-form-item>
          <el-form-item label="级联下发基础属性">
            <el-switch v-model="groupConfigForm.cascadeBasicAttrsToChildren" active-text="同步覆盖现有子项目基础属性" />
          </el-form-item>
          <el-form-item label="级联下发电价配置">
            <el-switch v-model="groupConfigForm.cascadeTariffToChildren" active-text="同步覆盖已配置子项目电价" />
          </el-form-item>
        </el-form>
      </div>
      <template #footer>
        <el-button @click="groupConfigVisible = false">取消</el-button>
        <el-button type="primary" :loading="groupConfigSaving" @click="submitGroupConfig">保存并下发</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, computed, watch, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useProjectStore } from '@/store/projectStore'
import { useAuthStore } from '@/store/authStore'
import { projectApi } from '@/api/loadsim'
import PageHeader from '@/components/PageHeader.vue'
import ProjectLocationPicker from '@/components/ProjectLocationPicker.vue'
import { formatProjectLocationSummary, hasValidProjectCoords } from '@/utils/projectLocationUtils'

const router = useRouter()
const projectStore = useProjectStore()
const authStore = useAuthStore()

const searchKeyword = ref('')
const isExpandedAll = ref(true)
const tableKey = ref(0)
const selectedRowIds = ref([])

const dialogVisible = ref(false)
const saving = ref(false)
const batchMoveVisible = ref(false)
const batchMoving = ref(false)
const batchTargetParentId = ref(0)
const groupConfigVisible = ref(false)
const groupConfigLoading = ref(false)
const groupConfigSaving = ref(false)
const groupConfigForm = ref({
  groupId: null,
  groupName: '',
  regionName: '',
  provinceName: '',
  cityName: '',
  districtName: '',
  locationAddress: '',
  longitude: null,
  latitude: null,
  voltageLevel: '10kV',
  sceneType: 'GENERAL',
  defaultYear: 2026,
  pricingMode: 'TOU',
  fixedPrice: 0.55,
  sharePvBaseline: true,
  cascadeBasicAttrsToChildren: false,
  cascadeTariffToChildren: false
})

const form = ref({
  projectId: null,
  parentId: 0,
  nodeType: 'PROJECT',
  orderNum: 0,
  projectName: '',
  projectCode: '',
  regionName: '',
  provinceName: '',
  cityName: '',
  districtName: '',
  locationAddress: '',
  longitude: null,
  latitude: null,
  voltageLevel: '10kV',
  sceneType: 'GENERAL',
  defaultYear: 2026,
  remark: ''
})

const userEditedLocation = ref(false)
const locationInheritedHint = ref('')
const lastAutoRegionName = ref('')

const formLocationModel = computed({
  get: () => ({
    provinceName: form.value.provinceName || '',
    cityName: form.value.cityName || '',
    districtName: form.value.districtName || '',
    locationAddress: form.value.locationAddress || '',
    longitude: form.value.longitude ?? null,
    latitude: form.value.latitude ?? null
  }),
  set: (val) => {
    form.value.provinceName = val?.provinceName || ''
    form.value.cityName = val?.cityName || ''
    form.value.districtName = val?.districtName || ''
    form.value.locationAddress = val?.locationAddress || ''
    form.value.longitude = val?.longitude ?? null
    form.value.latitude = val?.latitude ?? null
    const hasAnyLoc = Boolean(
      form.value.provinceName ||
        form.value.cityName ||
        form.value.districtName ||
        form.value.locationAddress ||
        hasValidProjectCoords(form.value)
    )
    if (hasAnyLoc) {
      form.value.clearLocation = false
    }
  }
})

const groupLocationModel = computed({
  get: () => ({
    provinceName: groupConfigForm.value.provinceName || '',
    cityName: groupConfigForm.value.cityName || '',
    districtName: groupConfigForm.value.districtName || '',
    locationAddress: groupConfigForm.value.locationAddress || '',
    longitude: groupConfigForm.value.longitude ?? null,
    latitude: groupConfigForm.value.latitude ?? null
  }),
  set: (val) => {
    groupConfigForm.value.provinceName = val?.provinceName || ''
    groupConfigForm.value.cityName = val?.cityName || ''
    groupConfigForm.value.districtName = val?.districtName || ''
    groupConfigForm.value.locationAddress = val?.locationAddress || ''
    groupConfigForm.value.longitude = val?.longitude ?? null
    groupConfigForm.value.latitude = val?.latitude ?? null
    const hasAnyLoc = Boolean(
      groupConfigForm.value.provinceName ||
        groupConfigForm.value.cityName ||
        groupConfigForm.value.districtName ||
        groupConfigForm.value.locationAddress ||
        hasValidProjectCoords(groupConfigForm.value)
    )
    if (hasAnyLoc) {
      groupConfigForm.value.clearLocation = false
    }
    if (!groupConfigForm.value.regionName && (val?.districtName || val?.cityName || val?.provinceName)) {
      groupConfigForm.value.regionName = val.districtName || val.cityName || val.provinceName
    }
  }
})

const sceneMeta = {
  GENERAL: { label: '通用综合', type: 'info' },
  OFFICE: { label: '办公楼/政务', type: 'primary' },
  SCHOOL: { label: '学校/寒暑假', type: 'warning' },
  HOSPITAL_24H: { label: '医院24小时', type: 'success' },
  NORTH_HEATING: { label: '北方电采暖', type: 'danger' },
  MUNICIPAL_STREETLIGHT: { label: '市政路灯', type: 'warning' }
}
const sceneLabel = (code) => (sceneMeta[code] || sceneMeta.GENERAL).label
const sceneTagType = (code) => (sceneMeta[code] || sceneMeta.GENERAL).type

const totalNodeCount = computed(() => projectStore.projects.length)
const defaultParentId = computed(() => {
  const writableGroup = projectStore.projects.find((p) => p.nodeType === 'GROUP' && !p.readOnlyNavGroup)
  return writableGroup?.projectId || 0
})

const filterTreeNodes = (nodes, kw) => {
  if (!kw) return nodes || []
  const lower = kw.toLowerCase()
  const out = []
  for (const node of nodes || []) {
    const matchedSelf =
      String(node.projectName || '').toLowerCase().includes(lower) ||
      String(node.projectCode || '').toLowerCase().includes(lower) ||
      String(node.regionName || '').toLowerCase().includes(lower) ||
      String(node.provinceName || '').toLowerCase().includes(lower) ||
      String(node.cityName || '').toLowerCase().includes(lower) ||
      String(node.districtName || '').toLowerCase().includes(lower) ||
      String(node.locationAddress || '').toLowerCase().includes(lower)
    const filteredChildren = filterTreeNodes(node.children || [], kw)
    if (matchedSelf || filteredChildren.length > 0) {
      out.push({
        ...node,
        children: matchedSelf && filteredChildren.length === 0 ? node.children : filteredChildren
      })
    }
  }
  return out
}

const filteredTree = computed(() => {
  const tree = projectStore.projectTree?.length ? projectStore.projectTree : projectStore.projects
  return filterTreeNodes(tree, searchKeyword.value.trim())
})

const collectSubtreeIds = (nodes, targetId, outSet) => {
  for (const n of nodes || []) {
    if (n.projectId === targetId) {
      const addAll = (cur) => {
        outSet.add(cur.projectId)
        for (const c of cur.children || []) addAll(c)
      }
      addAll(n)
      return true
    }
    if (collectSubtreeIds(n.children || [], targetId, outSet)) return true
  }
  return false
}

const excludedParentIdsForEdit = computed(() => {
  const set = new Set()
  if (form.value.projectId) {
    collectSubtreeIds(projectStore.projectTree || [], form.value.projectId, set)
  }
  return set
})

const excludedParentIdsForBatch = computed(() => {
  const set = new Set()
  for (const id of selectedRowIds.value) {
    collectSubtreeIds(projectStore.projectTree || [], id, set)
  }
  return set
})

const parentSelectOptions = computed(() => [
  {
    projectId: 0,
    projectName: '顶级根节点 (无上级)',
    children: projectStore.projectTree || []
  }
])

const batchParentOptions = parentSelectOptions

const parentTreeProps = {
  label: 'projectName',
  children: 'children',
  value: 'projectId',
  disabled: (data) =>
    data.projectId !== 0 &&
    (data.nodeType !== 'GROUP' || Boolean(data.readOnlyNavGroup) || excludedParentIdsForEdit.value.has(data.projectId))
}

const batchParentProps = {
  label: 'projectName',
  children: 'children',
  value: 'projectId',
  disabled: (data) =>
    data.projectId !== 0 &&
    (data.nodeType !== 'GROUP' || Boolean(data.readOnlyNavGroup) || excludedParentIdsForBatch.value.has(data.projectId))
}

const tableRowClassName = ({ row }) => (row.nodeType === 'GROUP' ? 'group-tree-row' : '')

const toggleExpandAll = () => {
  isExpandedAll.value = !isExpandedAll.value
  tableKey.value++
}

const handleSelectionChange = (rows) => {
  selectedRowIds.value = (rows || []).map((r) => r.projectId)
}

const selectProject = (row) => {
  if (row.nodeType === 'GROUP') return
  projectStore.setCurrentProjectId(row.projectId)
  ElMessage.success(`已切换当前工作项目为：${row.projectName}`)
}

const goToSurvey = (row) => {
  projectStore.setCurrentProjectId(row.projectId)
  router.push('/project/survey')
}

const goToImport = (row) => {
  projectStore.setCurrentProjectId(row.projectId)
  router.push('/loadsim/raw-import')
}

const goToPvStorage = (row) => {
  projectStore.setCurrentProjectId(row.projectId)
  router.push('/loadsim/pv-storage')
}

const goToSim8760 = (row) => {
  projectStore.setCurrentProjectId(row.projectId)
  router.push('/loadsim/simulation-8760')
}

const goToSummary = (projectId) => {
  router.push({
    path: '/loadsim/tree-summary',
    query: projectId ? { projectId: String(projectId) } : {}
  })
}

const hasRowMoreActions = (row) => {
  if (!row) return false
  if (
    row.nodeType !== 'GROUP' &&
    (authStore.canNavigate('/loadsim/raw-import', 'loadsim:raw:list') ||
      authStore.canNavigate('/loadsim/tree-summary', 'loadsim:project:summary'))
  ) {
    return true
  }
  if (!row.readOnlyNavGroup && (authStore.hasPermi('loadsim:project:edit') || authStore.hasPermi('loadsim:project:remove'))) {
    return true
  }
  return false
}

const handleRowMoreAction = (cmd, row) => {
  if (cmd === 'import') goToImport(row)
  else if (cmd === 'summary') goToSummary(row.projectId)
  else if (cmd === 'edit') openEditDialog(row)
  else if (cmd === 'delete') handleDelete(row)
}

const applyInheritedLocationFromParent = (parentId) => {
  const parent = projectStore.projects.find((p) => Number(p.projectId) === Number(parentId))
  if (
    parent &&
    (hasValidProjectCoords(parent) ||
      parent.provinceName ||
      parent.cityName ||
      parent.districtName ||
      parent.locationAddress)
  ) {
    form.value.provinceName = parent.provinceName || ''
    form.value.cityName = parent.cityName || ''
    form.value.districtName = parent.districtName || ''
    form.value.locationAddress = parent.locationAddress || ''
    form.value.longitude = parent.longitude ?? null
    form.value.latitude = parent.latitude ?? null
    const autoRegion = parent.districtName || parent.cityName || parent.provinceName || parent.regionName || ''
    if (autoRegion && (!form.value.regionName || form.value.regionName === lastAutoRegionName.value)) {
      form.value.regionName = autoRegion
      lastAutoRegionName.value = autoRegion
    }
    locationInheritedHint.value = `已继承上级分组「${parent.projectName}」位置，可在地图微调至本项目精确坐标`
  } else {
    form.value.provinceName = ''
    form.value.cityName = ''
    form.value.districtName = ''
    form.value.locationAddress = ''
    form.value.longitude = null
    form.value.latitude = null
    locationInheritedHint.value = ''
  }
}

watch(
  () => form.value.parentId,
  (nextParentId) => {
    if (dialogVisible.value && !form.value.projectId && !userEditedLocation.value) {
      applyInheritedLocationFromParent(nextParentId)
    }
  }
)

const handleLocationPicked = (loc) => {
  userEditedLocation.value = true
  locationInheritedHint.value = ''
  const nextRegion = loc?.districtName || loc?.cityName || loc?.provinceName || ''
  if (
    nextRegion &&
    (!form.value.regionName ||
      form.value.regionName === lastAutoRegionName.value ||
      form.value.regionName === projectStore.rootGroupNode?.regionName)
  ) {
    form.value.regionName = nextRegion
    lastAutoRegionName.value = nextRegion
  }
}

const handleFormLocationCleared = () => {
  userEditedLocation.value = true
  locationInheritedHint.value = ''
  form.value.clearLocation = true
}

const handleGroupLocationCleared = () => {
  groupConfigForm.value.clearLocation = true
}

const openCreateDialog = (parentId = 0, nodeType = 'PROJECT') => {
  userEditedLocation.value = false
  lastAutoRegionName.value = projectStore.rootGroupNode?.regionName || ''
  form.value = {
    projectId: null,
    parentId: parentId || 0,
    nodeType,
    orderNum: 0,
    projectName: '',
    projectCode: '',
    regionName: projectStore.rootGroupNode?.regionName || '乌拉特后旗',
    provinceName: '',
    cityName: '',
    districtName: '',
    locationAddress: '',
    longitude: null,
    latitude: null,
    clearLocation: false,
    voltageLevel: nodeType === 'GROUP' ? '汇总目录' : '10kV',
    sceneType: 'GENERAL',
    defaultYear: 2026,
    remark: ''
  }
  applyInheritedLocationFromParent(parentId || 0)
  dialogVisible.value = true
}

const openEditDialog = (row) => {
  userEditedLocation.value = false
  locationInheritedHint.value = ''
  lastAutoRegionName.value = row.regionName || ''
  form.value = {
    projectId: row.projectId,
    parentId: row.parentId ?? 0,
    nodeType: row.nodeType || 'PROJECT',
    orderNum: row.orderNum ?? 0,
    projectName: row.projectName,
    projectCode: row.projectCode,
    regionName: row.regionName,
    provinceName: row.provinceName || '',
    cityName: row.cityName || '',
    districtName: row.districtName || '',
    locationAddress: row.locationAddress || '',
    longitude: row.longitude ?? null,
    latitude: row.latitude ?? null,
    clearLocation: false,
    voltageLevel: row.voltageLevel,
    sceneType: row.sceneType || 'GENERAL',
    defaultYear: row.defaultYear || 2026,
    remark: row.remark || ''
  }
  dialogVisible.value = true
}

const submitForm = async () => {
  if (!form.value.projectName || !form.value.projectName.trim()) {
    ElMessage.warning('名称不能为空！')
    return
  }
  const hasLon = form.value.longitude !== null && form.value.longitude !== undefined && form.value.longitude !== ''
  const hasLat = form.value.latitude !== null && form.value.latitude !== undefined && form.value.latitude !== ''
  if (hasLon !== hasLat) {
    ElMessage.warning('请同时填写合法的经度与纬度坐标，或清空坐标！')
    return
  }
  saving.value = true
  try {
    if (form.value.projectId) {
      const res = await projectApi.update(form.value)
      ElMessage.success(res.msg)
    } else {
      const res = await projectApi.create(form.value)
      ElMessage.success(res.msg)
      if (res.data?.projectId && res.data.nodeType !== 'GROUP') {
        projectStore.setCurrentProjectId(res.data.projectId)
      }
    }
    dialogVisible.value = false
    await projectStore.fetchProjects()
  } finally {
    saving.value = false
  }
}

const openBatchMoveDialog = () => {
  if (selectedRowIds.value.length === 0) return
  batchTargetParentId.value = defaultParentId.value || 0
  batchMoveVisible.value = true
}

const submitBatchMove = async () => {
  batchMoving.value = true
  try {
    const res = await projectApi.batchMove({
      projectIds: selectedRowIds.value,
      targetParentId: batchTargetParentId.value
    })
    ElMessage.success(res.msg || '批量调整分组成功！')
    batchMoveVisible.value = false
    selectedRowIds.value = []
    await projectStore.fetchProjects()
  } finally {
    batchMoving.value = false
  }
}

const openGroupConfigDialog = async (row) => {
  groupConfigForm.value = {
    groupId: row.projectId,
    groupName: row.projectName,
    regionName: row.regionName || '',
    provinceName: row.provinceName || '',
    cityName: row.cityName || '',
    districtName: row.districtName || '',
    locationAddress: row.locationAddress || '',
    longitude: row.longitude ?? null,
    latitude: row.latitude ?? null,
    clearLocation: false,
    voltageLevel: row.voltageLevel && row.voltageLevel !== '汇总目录' ? row.voltageLevel : '10kV',
    sceneType: row.sceneType || 'GENERAL',
    defaultYear: row.defaultYear || 2026,
    pricingMode: 'TOU',
    fixedPrice: 0.55,
    sharePvBaseline: true,
    cascadeBasicAttrsToChildren: false,
    cascadeTariffToChildren: false
  }
  groupConfigVisible.value = true
  groupConfigLoading.value = true
  try {
    const res = await projectApi.getGroupConfig(row.projectId)
    const cfg = res.data?.config || {}
    groupConfigForm.value.regionName = cfg.regionName || groupConfigForm.value.regionName
    groupConfigForm.value.provinceName = cfg.provinceName ?? groupConfigForm.value.provinceName
    groupConfigForm.value.cityName = cfg.cityName ?? groupConfigForm.value.cityName
    groupConfigForm.value.districtName = cfg.districtName ?? groupConfigForm.value.districtName
    groupConfigForm.value.locationAddress = cfg.locationAddress ?? groupConfigForm.value.locationAddress
    groupConfigForm.value.longitude = cfg.longitude ?? groupConfigForm.value.longitude
    groupConfigForm.value.latitude = cfg.latitude ?? groupConfigForm.value.latitude
    groupConfigForm.value.voltageLevel = cfg.voltageLevel || groupConfigForm.value.voltageLevel
    groupConfigForm.value.sceneType = cfg.sceneType || groupConfigForm.value.sceneType
    groupConfigForm.value.defaultYear = cfg.defaultYear || groupConfigForm.value.defaultYear
    groupConfigForm.value.pricingMode = cfg.tariffConfig?.pricingMode || 'TOU'
    groupConfigForm.value.fixedPrice = cfg.tariffConfig?.fixedPrice ?? 0.55
    groupConfigForm.value.sharePvBaseline = cfg.sharePvBaseline !== false
    groupConfigForm.value.cascadeBasicAttrsToChildren = Boolean(cfg.cascadeBasicAttrsToChildren)
    groupConfigForm.value.cascadeTariffToChildren = Boolean(cfg.cascadeTariffToChildren)
  } finally {
    groupConfigLoading.value = false
  }
}

const submitGroupConfig = async () => {
  groupConfigSaving.value = true
  try {
    const f = groupConfigForm.value
    const payload = {
      config: {
        regionName: f.regionName,
        provinceName: f.provinceName,
        cityName: f.cityName,
        districtName: f.districtName,
        locationAddress: f.locationAddress,
        longitude: f.longitude,
        latitude: f.latitude,
        clearLocation: Boolean(f.clearLocation),
        voltageLevel: f.voltageLevel,
        sceneType: f.sceneType,
        defaultYear: f.defaultYear,
        sharePvBaseline: f.sharePvBaseline,
        tariffConfig: {
          pricingMode: f.pricingMode,
          fixedPrice: f.fixedPrice
        },
        cascadeBasicAttrsToChildren: f.cascadeBasicAttrsToChildren,
        cascadeTariffToChildren: f.cascadeTariffToChildren
      }
    }
    const res = await projectApi.saveGroupConfig(f.groupId, payload)
    const d = res.data || {}
    ElMessage.success(
      `已保存分组共享配置（影响子项目 ${d.affectedChildCount || 0} 个，基础属性级联 ${d.cascadedBasicCount || 0} 个，电价级联 ${d.cascadedTariffCount || 0} 个）`
    )
    groupConfigVisible.value = false
    await projectStore.fetchProjects()
  } finally {
    groupConfigSaving.value = false
  }
}

const handleDelete = (row) => {
  ElMessageBox.confirm(
    `确定要删除节点 [${row.projectName}] 及其关联负荷与测算数据吗？`,
    '删除确认',
    { type: 'warning' }
  )
    .then(async () => {
      await projectApi.delete(row.projectId)
      try {
        localStorage.removeItem(`ry_loadsim_pv_storage_${row.projectId}`)
        localStorage.removeItem(`ry_loadsim_rooftop_pv_${row.projectId}`)
        localStorage.removeItem(`scada_diagram_project_${row.projectId}`)
      } catch (_) {}
      ElMessage.success('已删除节点')
      await projectStore.fetchProjects()
    })
    .catch(() => {})
}

onMounted(() => {
  projectStore.fetchProjects()
})
</script>

<style scoped>
.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
  font-weight: 600;
}
.tree-toolbar-left,
.tree-toolbar-right {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.node-name-cell {
  display: inline-flex;
  align-items: center;
  flex-wrap: nowrap;
  white-space: nowrap;
  max-width: calc(100% - 26px);
  vertical-align: middle;
  gap: 2px;
}
.node-title-text {
  font-weight: 600;
  color: var(--es-text-primary);
}
.node-title-text.is-group {
  font-weight: 700;
}
.node-sub-pill {
  margin-left: 6px;
  padding: 1px 7px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 500;
  color: #475569;
  background: rgba(255, 255, 255, 0.68);
  border: 1px solid rgba(255, 255, 255, 0.82);
}
.mono-code {
  font-family: var(--es-font-mono, monospace);
  font-size: 12px;
  color: #475569;
}
.location-cell {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}
.location-text {
  color: #334155;
}
.meta-pair {
  font-size: 12.5px;
  color: #475569;
}
.meta-pair b {
  color: #0f172a;
  font-weight: 600;
}
.muted-dash {
  color: #94a3b8;
  font-size: 12px;
}
.clickable-badge {
  cursor: pointer;
}
.badge-pair {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  flex-wrap: wrap;
  justify-content: center;
}
.stat-triple {
  font-size: 12px;
  color: #475569;
  font-variant-numeric: tabular-nums;
}
.row-action-strip {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  flex-wrap: wrap;
}
:deep(.group-tree-row) {
  background-color: rgba(241, 246, 252, 0.66) !important;
}

@media (max-width: 768px) {
  .card-header .el-input {
    width: 100% !important;
  }
}
</style>

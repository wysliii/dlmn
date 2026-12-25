<template>
  <div class="ai-page">
    <el-card shadow="never">
      <template #header>
        <div class="card-header-row">
          <div>
            <span class="card-title">业务场景与两段式 Prompt 管理</span>
            <span class="sub-tip">
              结构化抽取类场景自动锁定输出 JSON 格式约束，运维仅调整业务指令；所有修改自动留存最近 10 版可一键回滚。
            </span>
          </div>
          <el-button size="small" :loading="loading" @click="loadAll">刷新</el-button>
        </div>
      </template>

      <el-table v-loading="loading" :data="scenes" size="small" border stripe>
        <el-table-column label="场景名称 / 编码" min-width="220">
          <template #default="{ row }">
            <div class="scene-name-row">
              <strong>{{ row.sceneName }}</strong>
              <el-tag size="small" type="primary" effect="plain">{{ row.sceneGroup }}</el-tag>
              <el-tag size="small" :type="row.implemented ? 'success' : 'info'">
                {{ row.implemented ? '页面已接入' : '待页面接入' }}
              </el-tag>
            </div>
            <div class="scene-sub">{{ row.sceneCode }} · {{ row.description }}</div>
          </template>
        </el-table-column>

        <el-table-column label="模式 / 能力" width="135">
          <template #default="{ row }">
            <div>{{ row.sceneMode }}</div>
            <el-tag size="small" :type="getCapabilityMeta(row.requiredCapability).tagType" effect="plain" style="margin-top: 3px">
              需 {{ getCapabilityMeta(row.requiredCapability).label }}
            </el-tag>
          </template>
        </el-table-column>

        <el-table-column label="生效模型与健康度" min-width="200">
          <template #default="{ row }">
            <div class="model-line">
              <span>{{ row.effectiveModelId || '未指定模型' }}</span>
              <el-tag size="small" :type="getSceneHealthTag(row.modelHealth).type">
                {{ getSceneHealthTag(row.modelHealth).text }}
              </el-tag>
            </div>
            <div class="scene-sub">
              来源：{{ formatParamSourceLabel(row.modelSource) }}
              <template v-if="row.fallbackModelId"> · 备用：{{ row.fallbackModelId }}</template>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="Prompt 版本" width="120" align="center">
          <template #default="{ row }">
            <el-tag size="small">v{{ row.promptVersion }}</el-tag>
            <div v-if="row.hasLockedSchema" class="lock-hint">已锁输出格式</div>
          </template>
        </el-table-column>

        <el-table-column label="启用" width="76" align="center">
          <template #default="{ row }">
            <el-switch
              :model-value="row.enabled"
              :disabled="!canEdit"
              size="small"
              @change="(val) => handleToggleScene(row, val)"
            />
          </template>
        </el-table-column>

        <el-table-column label="操作" width="180" fixed="right">
          <template #default="{ row }">
            <el-button size="small" link type="primary" @click="editDrawerRef?.open(row)">
              {{ canEdit ? '配置与 Prompt' : '查看详情' }}
            </el-button>
            <el-button
              v-if="authStore.canNavigate('/ai/playground', 'ai:playground:use')"
              size="small"
              link
              type="success"
              @click="goPlayground(row.sceneCode)"
            >
              调测台试跑
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <AiSceneEditDrawer ref="editDrawerRef" :models="models" :can-edit="canEdit" @saved="loadAll" />
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { aiApi } from '@/api/ai'
import { useAuthStore } from '@/store/authStore'
import { useAiStore } from '@/store/aiStore'
import { getCapabilityMeta, getSceneHealthTag, formatParamSourceLabel } from '@/utils/aiConfigUtils'
import AiSceneEditDrawer from './components/AiSceneEditDrawer.vue'

const router = useRouter()
const authStore = useAuthStore()
const aiStore = useAiStore()
const canEdit = computed(() => authStore.hasPermi('ai:scene:edit'))

const loading = ref(false)
const scenes = ref([])
const models = ref([])
const editDrawerRef = ref(null)

const loadAll = async () => {
  loading.value = true
  try {
    const [sRes, mRes] = await Promise.all([aiApi.listScenes(), aiApi.listModels()])
    scenes.value = Array.isArray(sRes?.data) ? sRes.data : []
    models.value = Array.isArray(mRes?.data) ? mRes.data : []
  } finally {
    loading.value = false
  }
}

const handleToggleScene = async (row, enabled) => {
  await aiApi.updateScene(row.sceneCode, { enabled })
  row.enabled = enabled
  ElMessage.success(enabled ? `已启用场景 [${row.sceneName}]` : `已停用场景 [${row.sceneName}]`)
  aiStore.ensureLoaded(true)
}

const goPlayground = (sceneCode) => {
  router.push({ path: '/ai/playground', query: { scene: sceneCode } })
}

onMounted(loadAll)
</script>

<style scoped>
.card-header-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
.card-title {
  font-weight: 600;
  color: #1e293b;
  margin-right: 10px;
}
.sub-tip {
  font-size: 12px;
  color: #64748b;
}
.scene-name-row {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}
.scene-sub {
  font-size: 11.5px;
  color: #64748b;
  margin-top: 3px;
}
.model-line {
  display: flex;
  align-items: center;
  gap: 6px;
  font-weight: 500;
}
.lock-hint {
  font-size: 11px;
  color: #dc2626;
  margin-top: 2px;
}
</style>

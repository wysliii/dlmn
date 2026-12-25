<template>
  <div>
    <!-- 页头概览与策略联动 -->
    <el-card class="box-card" shadow="never">
      <div class="es-page-banner">
        <div class="es-banner-left">
          <div class="es-banner-icon">
            <el-icon :size="20"><User /></el-icon>
          </div>
          <div>
            <h3 class="es-banner-title">
              系统用户与安全管控中心
              <el-tag size="small" type="primary" effect="plain">共 {{ stats.totalUsers || 0 }} 名用户</el-tag>
              <el-tag
                size="small"
                :type="policy.loginLockEnabled ? (policy.lockMode === 'PERMANENT' ? 'danger' : 'warning') : 'info'"
                effect="light"
              >
                {{ policy.policySummary || '加载安全策略中...' }}
              </el-tag>
            </h3>
            <p class="es-banner-desc">
              支持精细化用户档案与生命周期管理、动态登录失败防爆破策略（定时/永久锁定）、强制改密、一键解锁/踢下线及多维项目数据范围授权。
            </p>
          </div>
        </div>
        <div class="es-banner-actions">
          <el-button
            v-if="authStore.hasPermi('system:user:policy')"
            type="warning"
            plain
            @click="openPolicyDialog"
          >
            <el-icon><Setting /></el-icon> 安全策略设置
          </el-button>
          <el-button
            v-if="authStore.hasPermi('system:user:add')"
            type="primary"
            @click="openCreateDialog"
          >
            <el-icon><Plus /></el-icon> 新增用户
          </el-button>
        </div>
      </div>

      <!-- KPI 统计卡片 -->
      <div class="es-kpi-grid">
        <div class="es-kpi-card is-info kpi-clickable" @click="quickFilterLock('')">
          <div class="es-kpi-label"><span>系统用户总数</span></div>
          <div class="es-kpi-value">{{ stats.totalUsers || 0 }}</div>
        </div>
        <div class="es-kpi-card is-success kpi-clickable" @click="quickFilterStatus('0')">
          <div class="es-kpi-label"><span>正常可用账号</span></div>
          <div class="es-kpi-value">{{ stats.activeUsers || 0 }}</div>
        </div>
        <div class="es-kpi-card is-warning kpi-clickable" @click="quickFilterLock('LOCKED')">
          <div class="es-kpi-label"><span>当前防爆破锁定</span></div>
          <div class="es-kpi-value">{{ stats.lockedUsers || 0 }}</div>
        </div>
        <div class="es-kpi-card is-danger kpi-clickable" @click="quickFilterStatus('1')">
          <div class="es-kpi-label"><span>停用 / 过期账号</span></div>
          <div class="es-kpi-value">{{ (stats.disabledUsers || 0) + (stats.expiredUsers || 0) }}</div>
        </div>
      </div>
    </el-card>

    <!-- 多维筛选 + 批量工具栏 + 用户列表 -->
    <el-card class="box-card" shadow="never">
      <el-form :inline="true" :model="queryForm" class="filter-form">
        <el-form-item label="关键词">
          <el-input
            v-model="queryForm.keyword"
            placeholder="账号/昵称/部门/手机/邮箱"
            clearable
            style="width: 210px"
            @keyup.enter="handleSearch"
          />
        </el-form-item>
        <el-form-item label="所属角色">
          <el-select v-model="queryForm.roleKey" placeholder="全部角色" clearable style="width: 145px">
            <el-option v-for="r in roles" :key="r.roleKey" :label="r.roleName" :value="r.roleKey" />
          </el-select>
        </el-form-item>
        <el-form-item label="所属部门">
          <el-select v-model="queryForm.department" placeholder="全部部门" clearable filterable style="width: 150px">
            <el-option v-for="dept in departments" :key="dept" :label="dept" :value="dept" />
          </el-select>
        </el-form-item>
        <el-form-item label="账号状态">
          <el-select v-model="queryForm.status" placeholder="全部" clearable style="width: 110px">
            <el-option label="正常" value="0" />
            <el-option label="停用" value="1" />
          </el-select>
        </el-form-item>
        <el-form-item label="安全状态">
          <el-select v-model="queryForm.lockStatus" placeholder="全部" clearable style="width: 145px">
            <el-option label="已锁定账号" value="LOCKED" />
            <el-option label="存在失败预警" value="WARN" />
            <el-option label="未锁定" value="UNLOCKED" />
            <el-option label="已过有效期" value="EXPIRED" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch">
            <el-icon><Search /></el-icon> 查询
          </el-button>
          <el-button @click="handleReset">
            <el-icon><Refresh /></el-icon> 重置
          </el-button>
        </el-form-item>
      </el-form>

      <div v-if="selectedIds.length > 0" class="batch-bar">
        <span class="batch-info">已勾选 <strong>{{ selectedIds.length }}</strong> 名用户：</span>
        <div class="batch-actions">
          <el-button
            v-if="authStore.hasPermi('system:user:edit')"
            size="small"
            type="success"
            plain
            @click="handleBatch('ENABLE')"
          >
            批量启用
          </el-button>
          <el-button
            v-if="authStore.hasPermi('system:user:edit')"
            size="small"
            type="warning"
            plain
            @click="handleBatch('DISABLE')"
          >
            批量停用
          </el-button>
          <el-button
            v-if="authStore.hasPermi(['system:user:edit', 'system:loginlog:unlock'])"
            size="small"
            type="primary"
            plain
            @click="handleBatch('UNLOCK')"
          >
            批量解锁
          </el-button>
          <el-button
            v-if="authStore.hasPermi('system:user:edit')"
            size="small"
            plain
            @click="handleBatch('FORCE_LOGOUT')"
          >
            批量踢下线
          </el-button>
          <el-button
            v-if="authStore.hasPermi('system:user:remove')"
            size="small"
            type="danger"
            plain
            @click="handleBatch('DELETE')"
          >
            批量删除
          </el-button>
        </div>
      </div>

      <el-table
        v-loading="loading"
        :data="users"
        border
        stripe
        size="default"
        @selection-change="handleSelectionChange"
      >
        <el-table-column type="selection" width="46" align="center" />
        <el-table-column label="账号 / 昵称" min-width="180">
          <template #default="{ row }">
            <div class="user-cell">
              <span class="user-avatar-chip">{{ (row.nickName || row.username || 'U').charAt(0).toUpperCase() }}</span>
              <div class="user-meta">
                <div class="user-name-line">
                  <span class="user-username">{{ row.username }}</span>
                  <el-tag v-if="row.mustChangePwd === 1" size="small" type="warning" effect="plain">待改密</el-tag>
                </div>
                <div class="user-nickname">{{ row.nickName || '-' }}</div>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="部门 / 岗位" min-width="145" show-overflow-tooltip>
          <template #default="{ row }">
            <div v-if="row.department || row.postName">
              <div style="font-weight: 500">{{ row.department || '-' }}</div>
              <div style="font-size: 12px; color: #909399">{{ row.postName || '' }}</div>
            </div>
            <span v-else class="text-muted">-</span>
          </template>
        </el-table-column>
        <el-table-column label="联系方式" min-width="155" show-overflow-tooltip>
          <template #default="{ row }">
            <div v-if="row.phone || row.email" style="font-size: 12.5px">
              <div v-if="row.phone">{{ row.phone }}</div>
              <div v-if="row.email" style="color: #64748b">{{ row.email }}</div>
            </div>
            <span v-else class="text-muted">未登记</span>
          </template>
        </el-table-column>
        <el-table-column prop="roleName" label="所属角色" width="130" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.roleKey === 'admin'" type="danger" effect="dark" size="small">{{ row.roleName }}</el-tag>
            <el-tag v-else-if="row.roleKey === 'operator'" type="primary" size="small">{{ row.roleName }}</el-tag>
            <el-tag v-else type="info" size="small">{{ row.roleName }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="项目范围" width="135" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.dataScope === '2'" type="warning" size="small">
              指定项目 ({{ Array.isArray(row.projectIds) ? row.projectIds.length : 0 }})
            </el-tag>
            <el-tag v-else-if="row.dataScope === '3'" type="info" size="small">仅本人创建</el-tag>
            <el-tag v-else-if="row.dataScope === '1'" type="success" size="small">全部项目</el-tag>
            <el-tag v-else size="small" effect="plain">继承角色</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="账号状态" width="118" align="center">
          <template #default="{ row }">
            <div class="status-cell">
              <el-switch
                :model-value="row.status === '0'"
                size="small"
                inline-prompt
                active-text="启用"
                inactive-text="停用"
                :disabled="!canEditUser(row)"
                @change="(val) => handleToggleStatus(row, val)"
              />
              <el-tag v-if="row.expired" size="small" type="danger" effect="plain">已过期</el-tag>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="登录安全状态" min-width="175" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.locked && row.permanentLocked" type="danger" effect="dark" size="small">
              永久锁定（需手动解锁）
            </el-tag>
            <el-tag v-else-if="row.locked" type="warning" effect="dark" size="small">
              定时锁定（剩 {{ formatRemainTime(row.lockRemainSeconds) }}）
            </el-tag>
            <el-tag v-else-if="(row.loginFailCount || 0) > 0" type="warning" effect="plain" size="small">
              已失败 {{ row.loginFailCount }}/{{ policy.maxLoginAttempts || 5 }} 次
            </el-tag>
            <el-tag v-else type="success" effect="plain" size="small">正常</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="最近登录" min-width="155" align="center">
          <template #default="{ row }">
            <div v-if="row.lastLoginTime" style="font-size: 12px">
              <div>{{ row.lastLoginTime }}</div>
              <div style="color: #909399; font-family: monospace">{{ row.lastLoginIp || '-' }}</div>
            </div>
            <span v-else class="text-muted">暂未登录</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="215" align="center" fixed="right">
          <template #default="{ row }">
            <div class="row-actions-inline">
              <el-button type="primary" link size="small" @click="openDetailDrawer(row)">详情</el-button>
              <el-button
                v-if="authStore.hasPermi('system:user:edit') && canModifyAdminRow(row)"
                type="primary"
                link
                size="small"
                @click="openEditDialog(row)"
              >
                编辑
              </el-button>
              <el-button
                v-if="(row.locked || (row.loginFailCount || 0) > 0) && authStore.hasPermi(['system:user:edit', 'system:loginlog:unlock'])"
                type="success"
                link
                size="small"
                @click="handleUnlock(row)"
              >
                解锁
              </el-button>
              <el-dropdown
                v-if="authStore.hasPermi(['system:user:edit', 'system:user:remove']) && canModifyAdminRow(row)"
                trigger="click"
                @command="(cmd) => handleRowCommand(cmd, row)"
              >
                <el-button type="info" link size="small">
                  更多<el-icon class="el-icon--right"><ArrowDown /></el-icon>
                </el-button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item v-if="authStore.hasPermi('system:user:edit')" command="resetPwd">
                      重置密码
                    </el-dropdown-item>
                    <el-dropdown-item
                      v-if="!row.locked && row.username !== 'admin' && !isSelf(row) && authStore.hasPermi('system:user:edit')"
                      command="lock"
                    >
                      手动锁定
                    </el-dropdown-item>
                    <el-dropdown-item
                      v-if="!isSelf(row) && authStore.hasPermi('system:user:edit')"
                      command="forceLogout"
                    >
                      强制下线
                    </el-dropdown-item>
                    <el-dropdown-item
                      v-if="row.username !== 'admin' && !isSelf(row) && authStore.hasPermi('system:user:remove')"
                      divided
                      command="delete"
                    >
                      <span style="color: #f56c6c">删除用户</span>
                    </el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </div>
          </template>
        </el-table-column>
      </el-table>

      <div class="pagination-wrap">
        <el-pagination
          v-model:current-page="queryForm.pageNum"
          v-model:page-size="queryForm.pageSize"
          :page-sizes="[10, 15, 30, 50]"
          :total="total"
          layout="total, sizes, prev, pager, next, jumper"
          @size-change="fetchData"
          @current-change="fetchData"
        />
      </div>
    </el-card>

    <!-- 新增/编辑用户弹窗 -->
    <el-dialog v-model="dialogVisible" :title="form.userId ? '编辑用户档案与权限' : '新增系统用户'" width="660px">
      <el-form :model="form" label-width="100px">
        <el-row :gutter="16">
          <el-col :xs="24" :sm="12">
            <el-form-item label="登录账号" required>
              <el-input v-model="form.username" :disabled="Boolean(form.userId)" placeholder="2~64位字母/数字/下划线" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="用户昵称" required>
              <el-input v-model="form.nickName" placeholder="请输入用户昵称" />
            </el-form-item>
          </el-col>
          <el-col v-if="!form.userId" :xs="24" :sm="12">
            <el-form-item label="初始密码" required>
              <el-input v-model="form.password" type="password" show-password placeholder="请输入初始密码" />
              <div v-if="form.password" class="pwd-strength-row">
                <el-progress :percentage="pwdStrength(form.password).percent" :status="pwdStrength(form.password).status" :show-text="false" style="flex: 1" />
                <span class="pwd-strength-label">{{ pwdStrength(form.password).label }}</span>
              </div>
              <div class="form-help">{{ policy.passwordRuleHint || '至少 6 位' }}</div>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="分配角色" required>
              <el-select v-model="form.roleKey" :disabled="form.username === 'admin'" style="width: 100%">
                <el-option v-for="r in roles" :key="r.roleKey" :label="`${r.roleName} (${r.roleKey})`" :value="r.roleKey" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="所属部门">
              <el-input v-model="form.department" placeholder="例如：综合能源部" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="岗位职务">
              <el-input v-model="form.postName" placeholder="例如：负荷分析专员" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="联系电话">
              <el-input v-model="form.phone" placeholder="选填" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="电子邮箱">
              <el-input v-model="form.email" placeholder="选填" />
            </el-form-item>
          </el-col>
          <el-col v-if="form.username !== 'admin'" :xs="24" :sm="12">
            <el-form-item label="账号有效期">
              <el-date-picker
                v-model="form.accountExpireTime"
                type="datetime"
                value-format="YYYY-MM-DD HH:mm:ss"
                placeholder="留空代表永久有效"
                clearable
                style="width: 100%"
              />
            </el-form-item>
          </el-col>
          <el-col v-if="form.userId" :xs="24" :sm="12">
            <el-form-item label="账号状态">
              <el-radio-group v-model="form.status" :disabled="form.username === 'admin' || isSelf(form)">
                <el-radio label="0">正常</el-radio>
                <el-radio label="1">停用</el-radio>
              </el-radio-group>
            </el-form-item>
          </el-col>
        </el-row>

        <el-form-item v-if="form.username !== 'admin'" label="登录改密">
          <el-checkbox v-model="form.mustChangePwd">要求该用户下次登录时强制修改密码</el-checkbox>
        </el-form-item>

        <el-form-item v-if="form.username !== 'admin'" label="项目范围">
          <el-select v-model="form.dataScope" style="width: 100%">
            <el-option label="继承所属角色范围（默认）" value="0" />
            <el-option label="全部项目" value="1" />
            <el-option label="精细授权到单个子项目 / 分组" value="2" />
            <el-option label="仅本人创建的项目" value="3" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="form.username !== 'admin' && form.dataScope === '2'" label="授权子项目">
          <div class="user-project-tree-box">
            <el-tree
              ref="userProjectTreeRef"
              :data="projectStore.projectTree"
              show-checkbox
              node-key="projectId"
              default-expand-all
              check-strictly
              :props="{ label: 'projectName', children: 'children' }"
            >
              <template #default="{ data }">
                <span>
                  {{ data.projectName }}
                  <el-tag v-if="data.nodeType === 'GROUP'" size="small" type="warning" style="margin-left: 6px">目录(含子孙)</el-tag>
                  <el-tag v-else size="small" type="success" style="margin-left: 6px">子项目</el-tag>
                </span>
              </template>
            </el-tree>
          </div>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="2" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitForm">保存</el-button>
      </template>
    </el-dialog>

    <!-- 重置密码弹窗 -->
    <el-dialog v-model="resetPwdVisible" :title="`重置用户 [${resetPwdForm.username}] 登录密码`" width="460px">
      <el-alert :title="`密码策略要求：${policy.passwordRuleHint || '至少 6 位'}`" type="info" :closable="false" style="margin-bottom: 14px" />
      <el-form :model="resetPwdForm" label-width="95px">
        <el-form-item label="新密码" required>
          <el-input v-model="resetPwdForm.password" type="password" show-password placeholder="请输入新密码" />
          <div v-if="resetPwdForm.password" class="pwd-strength-row">
            <el-progress :percentage="pwdStrength(resetPwdForm.password).percent" :status="pwdStrength(resetPwdForm.password).status" :show-text="false" style="flex: 1" />
            <span class="pwd-strength-label">{{ pwdStrength(resetPwdForm.password).label }}</span>
          </div>
        </el-form-item>
        <el-form-item label="确认新密码" required>
          <el-input v-model="resetPwdForm.confirmPassword" type="password" show-password placeholder="请再次输入新密码" />
        </el-form-item>
        <el-form-item label="安全选项">
          <div style="display: flex; flex-direction: column; gap: 6px">
            <el-checkbox v-model="resetPwdForm.mustChangePwd">要求用户下次登录强制修改密码</el-checkbox>
            <el-checkbox v-model="resetPwdForm.autoUnlock">同步解除账号锁定并清零失败次数</el-checkbox>
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="resetPwdVisible = false">取消</el-button>
        <el-button type="primary" :loading="savingResetPwd" @click="submitResetPwd">确认重置</el-button>
      </template>
    </el-dialog>

    <!-- 手动锁定弹窗 -->
    <el-dialog v-model="lockVisible" :title="`手动锁定账号 [${lockForm.username}]`" width="450px">
      <el-alert title="手动锁定将立即踢出该用户当前所有活跃会话。" type="warning" show-icon :closable="false" style="margin-bottom: 14px" />
      <el-form :model="lockForm" label-width="90px">
        <el-form-item label="锁定方式">
          <el-radio-group v-model="lockForm.lockMode">
            <el-radio label="TIMED">定时锁定（到期自动解锁）</el-radio>
            <el-radio label="PERMANENT">永久锁定（需手动解锁）</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="lockForm.lockMode === 'TIMED'" label="锁定时长">
          <el-input-number v-model="lockForm.durationMinutes" :min="1" :max="10080" />
          <span style="margin-left: 8px; color: #64748b">分钟</span>
        </el-form-item>
        <el-form-item label="锁定原因">
          <el-input v-model="lockForm.reason" type="textarea" :rows="2" maxlength="200" placeholder="例如：临时冻结核查" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="lockVisible = false">取消</el-button>
        <el-button type="danger" :loading="savingLock" @click="submitManualLock">确认锁定</el-button>
      </template>
    </el-dialog>

    <!-- 安全策略设置弹窗 -->
    <el-dialog v-model="policyDialogVisible" title="登录安全与密码策略设置" width="640px">
      <el-form v-loading="loadingPolicy" :model="policyForm" label-width="155px">
        <el-divider content-position="left">登录失败防爆破锁定策略</el-divider>
        <el-form-item label="启用失败锁定">
          <el-switch v-model="policyForm.loginLockEnabled" active-text="开启" inactive-text="关闭" />
        </el-form-item>
        <template v-if="policyForm.loginLockEnabled">
          <el-form-item label="最大失败次数">
            <el-input-number v-model="policyForm.maxLoginAttempts" :min="1" :max="20" />
            <span class="inline-unit">次（连续输错达到上限后立即锁定账号）</span>
          </el-form-item>
          <el-form-item label="锁定后处置方式">
            <el-radio-group v-model="policyForm.lockMode">
              <el-radio label="TIMED">定时自动解锁</el-radio>
              <el-radio label="PERMANENT">永久锁定（需管理员手动解锁）</el-radio>
            </el-radio-group>
          </el-form-item>
          <el-form-item v-if="policyForm.lockMode === 'TIMED'" label="自动锁定时长">
            <el-input-number v-model="policyForm.lockDurationMinutes" :min="1" :max="10080" />
            <span class="inline-unit">分钟</span>
            <div class="preset-chips">
              <el-button size="small" text bg @click="policyForm.lockDurationMinutes = 5">5 分钟</el-button>
              <el-button size="small" text bg @click="policyForm.lockDurationMinutes = 10">10 分钟</el-button>
              <el-button size="small" text bg @click="policyForm.lockDurationMinutes = 30">30 分钟</el-button>
              <el-button size="small" text bg @click="policyForm.lockDurationMinutes = 60">1 小时</el-button>
              <el-button size="small" text bg @click="policyForm.lockDurationMinutes = 1440">24 小时</el-button>
            </div>
          </el-form-item>
        </template>

        <el-form-item label="来源 IP 防爆破">
          <el-switch v-model="policyForm.ipLockEnabled" active-text="开启" inactive-text="关闭" />
          <div v-if="policyForm.ipLockEnabled" class="ip-policy-row">
            同一 IP 连续失败
            <el-input-number v-model="policyForm.ipMaxAttempts" :min="5" :max="500" size="small" style="width: 105px" />
            次后封禁
            <el-input-number v-model="policyForm.ipLockMinutes" :min="1" :max="1440" size="small" style="width: 105px" />
            分钟
          </div>
        </el-form-item>

        <el-divider content-position="left">密码复杂度与生命周期策略</el-divider>
        <el-form-item label="密码最小长度">
          <el-input-number v-model="policyForm.pwdMinLength" :min="6" :max="32" />
          <span class="inline-unit">位（范围 6~32）</span>
        </el-form-item>
        <el-form-item label="字符复杂度要求">
          <div class="complexity-grid">
            <el-checkbox v-model="policyForm.pwdRequireUppercase">必须包含大写字母 (A-Z)</el-checkbox>
            <el-checkbox v-model="policyForm.pwdRequireLowercase">必须包含小写字母 (a-z)</el-checkbox>
            <el-checkbox v-model="policyForm.pwdRequireDigit">必须包含数字 (0-9)</el-checkbox>
            <el-checkbox v-model="policyForm.pwdRequireSpecial">必须包含特殊字符 (!@#$...)</el-checkbox>
          </div>
        </el-form-item>
        <el-form-item label="默认强制改密">
          <el-checkbox v-model="policyForm.forcePwdChangeOnReset">
            新增用户或重置密码时默认强制用户下次登录修改密码
          </el-checkbox>
        </el-form-item>
        <el-form-item label="策略备注">
          <el-input v-model="policyForm.remark" type="textarea" :rows="2" maxlength="500" placeholder="例如：等保三级密码与防爆破基线" />
        </el-form-item>
      </el-form>
      <div v-if="policy.updateTime" class="policy-meta-footer">
        最近更新：{{ policy.updateBy || 'admin' }} · {{ policy.updateTime }}
      </div>
      <template #footer>
        <el-button @click="policyDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="savingPolicy" @click="submitPolicy">保存并立即生效</el-button>
      </template>
    </el-dialog>

    <!-- 用户详情抽屉 -->
    <el-drawer v-model="detailVisible" title="用户档案与安全详情" :size="isPhone ? '94vw' : '560px'">
      <div v-if="detailData.user" v-loading="detailLoading">
        <div class="drawer-header-card">
          <span class="user-avatar-chip is-lg">{{ (detailData.user.nickName || detailData.user.username).charAt(0).toUpperCase() }}</span>
          <div style="flex: 1; min-width: 0">
            <div style="display: flex; align-items: center; gap: 8px; flex-wrap: wrap">
              <strong style="font-size: 16px">{{ detailData.user.nickName }}</strong>
              <span style="color: #64748b">@{{ detailData.user.username }}</span>
              <el-tag size="small" :type="detailData.user.roleKey === 'admin' ? 'danger' : 'primary'">
                {{ detailData.user.roleName }}
              </el-tag>
            </div>
            <div style="margin-top: 6px; font-size: 12.5px; color: #64748b">
              {{ detailData.user.department || '未设置部门' }} · {{ detailData.user.postName || '未设置岗位' }}
            </div>
          </div>
        </div>

        <el-alert
          v-if="detailData.user.locked"
          :title="detailData.user.permanentLocked ? '当前账号处于永久锁定状态' : `当前账号处于定时锁定状态（剩余 ${formatRemainTime(detailData.user.lockRemainSeconds)}）`"
          :description="detailData.user.lockReason || '连续输错密码触发安全锁定'"
          type="error"
          show-icon
          :closable="false"
          style="margin: 12px 0"
        />

        <div v-if="authStore.hasPermi(['system:user:edit', 'system:loginlog:unlock'])" class="drawer-quick-actions">
          <el-button
            v-if="detailData.user.locked || (detailData.user.loginFailCount || 0) > 0"
            size="small"
            type="success"
            @click="handleUnlock(detailData.user, true)"
          >
            立即解锁
          </el-button>
          <el-button
            v-if="canModifyAdminRow(detailData.user) && authStore.hasPermi('system:user:edit')"
            size="small"
            type="warning"
            plain
            @click="openResetPwdDialog(detailData.user)"
          >
            重置密码
          </el-button>
          <el-button
            v-if="!detailData.user.locked && detailData.user.username !== 'admin' && !isSelf(detailData.user) && authStore.hasPermi('system:user:edit')"
            size="small"
            type="danger"
            plain
            @click="openLockDialog(detailData.user)"
          >
            手动锁定
          </el-button>
          <el-button
            v-if="!isSelf(detailData.user) && canModifyAdminRow(detailData.user) && authStore.hasPermi('system:user:edit')"
            size="small"
            plain
            @click="handleForceLogout(detailData.user)"
          >
            强制下线
          </el-button>
        </div>

        <el-descriptions :column="isPhone ? 1 : 2" border size="small" style="margin-top: 12px">
          <el-descriptions-item label="用户 ID">{{ detailData.user.userId }}</el-descriptions-item>
          <el-descriptions-item label="账号状态">
            <el-tag size="small" :type="detailData.user.status === '0' ? 'success' : 'danger'">
              {{ detailData.user.status === '0' ? '正常' : '停用' }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="联系电话">{{ detailData.user.phone || '-' }}</el-descriptions-item>
          <el-descriptions-item label="电子邮箱">{{ detailData.user.email || '-' }}</el-descriptions-item>
          <el-descriptions-item label="连续失败">{{ detailData.user.loginFailCount || 0 }} 次</el-descriptions-item>
          <el-descriptions-item label="强制改密">{{ detailData.user.mustChangePwd === 1 ? '是' : '否' }}</el-descriptions-item>
          <el-descriptions-item label="最后登录时间">{{ detailData.user.lastLoginTime || '-' }}</el-descriptions-item>
          <el-descriptions-item label="最后登录 IP">{{ detailData.user.lastLoginIp || '-' }}</el-descriptions-item>
          <el-descriptions-item label="密码更新时间">{{ detailData.user.pwdUpdateTime || '-' }}</el-descriptions-item>
          <el-descriptions-item label="账号有效期">{{ detailData.user.accountExpireTime || '永久有效' }}</el-descriptions-item>
          <el-descriptions-item label="创建信息" :span="2">
            {{ detailData.user.createBy || 'admin' }} · {{ detailData.user.createTime || '-' }}
          </el-descriptions-item>
          <el-descriptions-item label="授权项目" :span="2">
            <template v-if="detailData.user.dataScope === '2'">
              <span v-if="!detailData.user.projectIds || detailData.user.projectIds.length === 0">未指定</span>
              <el-tag
                v-for="pid in detailData.user.projectIds"
                :key="pid"
                size="small"
                style="margin: 2px 4px 2px 0"
              >
                {{ projectNameById(pid) }}
              </el-tag>
            </template>
            <span v-else-if="detailData.user.dataScope === '1'">全部项目</span>
            <span v-else-if="detailData.user.dataScope === '3'">仅本人创建的项目</span>
            <span v-else>继承所属角色范围</span>
          </el-descriptions-item>
          <el-descriptions-item label="备注说明" :span="2">{{ detailData.user.remark || '-' }}</el-descriptions-item>
        </el-descriptions>

        <h4 style="margin: 18px 0 8px 0; font-size: 14px">最近登录 / 审计记录</h4>
        <el-table :data="detailData.recentLoginLogs || []" border stripe size="small" max-height="280">
          <el-table-column prop="loginTime" label="时间" width="150" />
          <el-table-column label="类型" width="72" align="center">
            <template #default="{ row }">
              <span>{{ row.loginType === 'LOGOUT' ? '退出' : '登录' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="结果" width="64" align="center">
            <template #default="{ row }">
              <el-tag :type="row.status === '0' ? 'success' : 'danger'" size="small">
                {{ row.status === '0' ? '成功' : '失败' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="ipaddr" label="IP" width="115" />
          <el-table-column prop="msg" label="提示消息" show-overflow-tooltip />
        </el-table>
      </div>
    </el-drawer>
  </div>
</template>

<script setup>
import { ref, onMounted, nextTick } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { userApi } from '@/api/loadsim'
import { useAuthStore } from '@/store/authStore'
import { useProjectStore } from '@/store/projectStore'
import { useViewport } from '@/composables/useViewport'

const authStore = useAuthStore()
const projectStore = useProjectStore()
const { isPhone } = useViewport()

const loading = ref(false)
const users = ref([])
const total = ref(0)
const stats = ref({})
const departments = ref([])
const roles = ref([])
const policy = ref({
  loginLockEnabled: true,
  maxLoginAttempts: 5,
  lockMode: 'TIMED',
  lockDurationMinutes: 10,
  ipLockEnabled: true,
  ipMaxAttempts: 30,
  ipLockMinutes: 5,
  pwdMinLength: 6,
  pwdRequireUppercase: false,
  pwdRequireLowercase: false,
  pwdRequireDigit: false,
  pwdRequireSpecial: false,
  forcePwdChangeOnReset: false,
  policySummary: '',
  passwordRuleHint: '至少 6 位'
})

const selectedIds = ref([])
const queryForm = ref({
  keyword: '',
  roleKey: '',
  department: '',
  status: '',
  lockStatus: '',
  pageNum: 1,
  pageSize: 15
})

const dialogVisible = ref(false)
const saving = ref(false)
const userProjectTreeRef = ref(null)
const pendingUserProjectIds = ref([])

const form = ref({
  userId: null,
  username: '',
  nickName: '',
  password: '',
  roleKey: 'operator',
  dataScope: '0',
  status: '0',
  department: '',
  postName: '',
  phone: '',
  email: '',
  accountExpireTime: '',
  mustChangePwd: false,
  remark: ''
})

const resetPwdVisible = ref(false)
const savingResetPwd = ref(false)
const resetPwdForm = ref({
  userId: null,
  username: '',
  password: '',
  confirmPassword: '',
  mustChangePwd: false,
  autoUnlock: true
})

const lockVisible = ref(false)
const savingLock = ref(false)
const lockForm = ref({
  userId: null,
  username: '',
  lockMode: 'TIMED',
  durationMinutes: 30,
  reason: ''
})

const policyDialogVisible = ref(false)
const loadingPolicy = ref(false)
const savingPolicy = ref(false)
const policyForm = ref({ ...policy.value, remark: '' })

const detailVisible = ref(false)
const detailLoading = ref(false)
const detailData = ref({ user: null, recentLoginLogs: [] })

const isSelf = (row) => {
  const curId = authStore.user?.userId
  const curName = authStore.user?.username
  return (curId && row?.userId === curId) || (curName && row?.username === curName)
}

const canModifyAdminRow = (row) => {
  if (!row) return false
  if (row.username === 'admin') {
    return authStore.roleKey === 'admin'
  }
  return true
}

const canEditUser = (row) => {
  if (!authStore.hasPermi('system:user:edit')) return false
  if (row.username === 'admin' || isSelf(row)) return false
  return true
}

const formatRemainTime = (sec) => {
  const s = Number(sec || 0)
  if (s < 0) return '永久'
  if (s < 60) return `${s}s`
  const min = Math.floor(s / 60)
  const rem = s % 60
  return rem > 0 ? `${min}分${rem}秒` : `${min}分钟`
}

const pwdStrength = (pwd) => {
  const s = String(pwd || '')
  let score = 0
  if (s.length >= (policy.value.pwdMinLength || 6)) score += 25
  if (/[A-Z]/.test(s)) score += 20
  if (/[a-z]/.test(s)) score += 20
  if (/[0-9]/.test(s)) score += 15
  if (/[^A-Za-z0-9\s]/.test(s)) score += 20
  if (score < 45) return { percent: 30, status: 'exception', label: '弱' }
  if (score < 75) return { percent: 65, status: 'warning', label: '中' }
  return { percent: 100, status: 'success', label: '强' }
}

const projectNameById = (pid) => {
  const hit = (projectStore.projects || []).find((p) => p.projectId === pid)
  return hit ? hit.projectName : `项目 #${pid}`
}

const fetchData = async () => {
  loading.value = true
  try {
    const params = {
      pageNum: queryForm.value.pageNum,
      pageSize: queryForm.value.pageSize
    }
    if (queryForm.value.keyword?.trim()) params.keyword = queryForm.value.keyword.trim()
    if (queryForm.value.roleKey) params.roleKey = queryForm.value.roleKey
    if (queryForm.value.department) params.department = queryForm.value.department
    if (queryForm.value.status !== '') params.status = queryForm.value.status
    if (queryForm.value.lockStatus) params.lockStatus = queryForm.value.lockStatus

    const [pageRes, rRes] = await Promise.all([
      userApi.queryUsersPage(params),
      userApi.listRoles(),
      projectStore.fetchProjects().catch(() => [])
    ])
    const data = pageRes.data || {}
    users.value = data.rows || []
    total.value = Number(data.total || 0)
    stats.value = data.stats || {}
    departments.value = data.departments || []
    if (data.policy) {
      policy.value = data.policy
    }
    roles.value = rRes.data || []
  } finally {
    loading.value = false
  }
}

const handleSearch = () => {
  queryForm.value.pageNum = 1
  fetchData()
}

const handleReset = () => {
  queryForm.value = {
    keyword: '',
    roleKey: '',
    department: '',
    status: '',
    lockStatus: '',
    pageNum: 1,
    pageSize: 15
  }
  fetchData()
}

const quickFilterLock = (lockStatus) => {
  queryForm.value.lockStatus = lockStatus
  queryForm.value.status = ''
  queryForm.value.pageNum = 1
  fetchData()
}

const quickFilterStatus = (status) => {
  queryForm.value.status = status
  queryForm.value.lockStatus = ''
  queryForm.value.pageNum = 1
  fetchData()
}

const handleSelectionChange = (selection) => {
  selectedIds.value = (selection || []).map((r) => r.userId)
}

const syncUserProjectTree = () => {
  nextTick(() => {
    userProjectTreeRef.value?.setCheckedKeys(pendingUserProjectIds.value || [])
  })
}

const openCreateDialog = () => {
  form.value = {
    userId: null,
    username: '',
    nickName: '',
    password: '',
    roleKey: 'operator',
    dataScope: '0',
    status: '0',
    department: '',
    postName: '',
    phone: '',
    email: '',
    accountExpireTime: '',
    mustChangePwd: Boolean(policy.value.forcePwdChangeOnReset),
    remark: ''
  }
  pendingUserProjectIds.value = []
  dialogVisible.value = true
  syncUserProjectTree()
}

const openEditDialog = (row) => {
  form.value = {
    dataScope: '0',
    ...row,
    department: row.department || '',
    postName: row.postName || '',
    phone: row.phone || '',
    email: row.email || '',
    accountExpireTime: row.accountExpireTime || '',
    mustChangePwd: row.mustChangePwd === 1
  }
  pendingUserProjectIds.value = Array.isArray(row.projectIds) ? [...row.projectIds] : []
  dialogVisible.value = true
  syncUserProjectTree()
}

const submitForm = async () => {
  saving.value = true
  try {
    const projectIds = form.value.dataScope === '2'
      ? (userProjectTreeRef.value?.getCheckedKeys() || pendingUserProjectIds.value || [])
      : []
    const payload = {
      ...form.value,
      accountExpireTime: form.value.accountExpireTime || null,
      projectIds
    }
    if (form.value.userId) {
      await userApi.updateUser(payload)
      ElMessage.success('用户信息更新成功！')
    } else {
      await userApi.createUser(payload)
      ElMessage.success('新增用户成功！')
    }
    dialogVisible.value = false
    await fetchData()
  } finally {
    saving.value = false
  }
}

const handleToggleStatus = async (row, enable) => {
  const nextStatus = enable ? '0' : '1'
  const label = enable ? '启用' : '停用'
  try {
    await ElMessageBox.confirm(`确认${label}账号 [${row.username}] 吗？`, '状态变更确认', { type: 'warning' })
    await userApi.updateStatus(row.userId, nextStatus)
    ElMessage.success(`已${label}账号 [${row.username}]`)
    await fetchData()
  } catch {
    // cancelled
  }
}

const handleUnlock = async (row, refreshDrawer = false) => {
  const res = await userApi.unlockUser(row.userId)
  ElMessage.success(res.msg || `已解锁账号 [${row.username}]`)
  await fetchData()
  if (refreshDrawer && detailVisible.value) {
    await openDetailDrawer(row)
  }
}

const openResetPwdDialog = (row) => {
  resetPwdForm.value = {
    userId: row.userId,
    username: row.username,
    password: '',
    confirmPassword: '',
    mustChangePwd: Boolean(policy.value.forcePwdChangeOnReset),
    autoUnlock: true
  }
  resetPwdVisible.value = true
}

const submitResetPwd = async () => {
  if (!resetPwdForm.value.password) {
    ElMessage.warning('请输入新密码！')
    return
  }
  if (resetPwdForm.value.password !== resetPwdForm.value.confirmPassword) {
    ElMessage.warning('两次输入的新密码不一致！')
    return
  }
  savingResetPwd.value = true
  try {
    await userApi.resetPwd({
      userId: resetPwdForm.value.userId,
      password: resetPwdForm.value.password,
      mustChangePwd: resetPwdForm.value.mustChangePwd,
      autoUnlock: resetPwdForm.value.autoUnlock
    })
    ElMessage.success('密码重置成功！')
    resetPwdVisible.value = false
    await fetchData()
    if (detailVisible.value && detailData.value.user?.userId === resetPwdForm.value.userId) {
      await openDetailDrawer({ userId: resetPwdForm.value.userId })
    }
  } finally {
    savingResetPwd.value = false
  }
}

const openLockDialog = (row) => {
  lockForm.value = {
    userId: row.userId,
    username: row.username,
    lockMode: 'TIMED',
    durationMinutes: 30,
    reason: ''
  }
  lockVisible.value = true
}

const submitManualLock = async () => {
  savingLock.value = true
  try {
    await userApi.lockUser(lockForm.value.userId, {
      lockMode: lockForm.value.lockMode,
      durationMinutes: lockForm.value.durationMinutes,
      reason: lockForm.value.reason
    })
    ElMessage.success(`已锁定账号 [${lockForm.value.username}]`)
    lockVisible.value = false
    await fetchData()
    if (detailVisible.value && detailData.value.user?.userId === lockForm.value.userId) {
      await openDetailDrawer({ userId: lockForm.value.userId })
    }
  } finally {
    savingLock.value = false
  }
}

const handleForceLogout = (row) => {
  ElMessageBox.confirm(`确认强制下线 [${row.username}] 的所有在线会话吗？`, '强制下线确认', { type: 'warning' })
    .then(async () => {
      await userApi.forceLogout(row.userId)
      ElMessage.success(`已强制 [${row.username}] 下线`)
    })
    .catch(() => {})
}

const handleDelete = (row) => {
  ElMessageBox.confirm(`确认删除用户 [${row.username}] 吗？`, '删除确认', { type: 'warning' })
    .then(async () => {
      await userApi.deleteUser(row.userId)
      ElMessage.success('已删除用户')
      await fetchData()
    })
    .catch(() => {})
}

const handleRowCommand = (cmd, row) => {
  if (cmd === 'resetPwd') openResetPwdDialog(row)
  else if (cmd === 'lock') openLockDialog(row)
  else if (cmd === 'forceLogout') handleForceLogout(row)
  else if (cmd === 'delete') handleDelete(row)
}

const handleBatch = (action) => {
  const labels = {
    ENABLE: '批量启用',
    DISABLE: '批量停用',
    UNLOCK: '批量解锁',
    FORCE_LOGOUT: '批量强制下线',
    DELETE: '批量删除'
  }
  const label = labels[action] || action
  ElMessageBox.confirm(`确认对选中的 ${selectedIds.value.length} 名用户执行「${label}」吗？（系统会自动保护 admin 与当前自身账号）`, label, {
    type: action === 'DELETE' || action === 'DISABLE' ? 'warning' : 'info'
  }).then(async () => {
    const res = await userApi.batchAction({ userIds: selectedIds.value, action })
    const skipped = res?.data?.skippedReasons || []
    if (skipped.length > 0) {
      ElMessage.warning(`${res.msg}（跳过明细：${skipped.slice(0, 3).join('；')}）`)
    } else {
      ElMessage.success(res.msg || '批量操作成功')
    }
    await fetchData()
  }).catch(() => {})
}

const openPolicyDialog = async () => {
  policyDialogVisible.value = true
  loadingPolicy.value = true
  try {
    const res = await userApi.getSecurityPolicy()
    if (res?.data) {
      policy.value = res.data
      policyForm.value = { ...res.data }
    }
  } finally {
    loadingPolicy.value = false
  }
}

const submitPolicy = async () => {
  savingPolicy.value = true
  try {
    const res = await userApi.saveSecurityPolicy(policyForm.value)
    if (res?.data) {
      policy.value = res.data
    }
    ElMessage.success('安全策略已保存并生效！')
    policyDialogVisible.value = false
    await fetchData()
  } finally {
    savingPolicy.value = false
  }
}

const openDetailDrawer = async (row) => {
  detailVisible.value = true
  detailLoading.value = true
  try {
    const res = await userApi.getUserDetail(row.userId)
    detailData.value = res.data || { user: row, recentLoginLogs: [] }
  } finally {
    detailLoading.value = false
  }
}

onMounted(() => {
  fetchData()
})
</script>

<style scoped>
.kpi-clickable {
  cursor: pointer;
  transition: transform 0.15s ease;
}
.kpi-clickable:hover {
  transform: translateY(-2px);
}
.filter-form {
  margin-bottom: 10px;
}
.batch-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
  padding: 10px 14px;
  margin-bottom: 12px;
  border-radius: 8px;
  background: rgba(59, 130, 246, 0.08);
  border: 1px solid rgba(59, 130, 246, 0.25);
}
.batch-info {
  font-size: 13px;
}
.batch-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
.user-cell {
  display: flex;
  align-items: center;
  gap: 10px;
}
.user-avatar-chip {
  width: 32px;
  height: 32px;
  border-radius: 50%;
  background: linear-gradient(135deg, #2563eb, #0284c7);
  color: #ffffff;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-weight: 700;
  font-size: 13px;
  flex-shrink: 0;
}
.user-avatar-chip.is-lg {
  width: 44px;
  height: 44px;
  font-size: 18px;
}
.user-meta {
  min-width: 0;
}
.user-name-line {
  display: flex;
  align-items: center;
  gap: 6px;
}
.user-username {
  font-weight: 600;
}
.user-nickname {
  font-size: 12px;
  color: #64748b;
}
.status-cell {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
}
.text-muted {
  color: #94a3b8;
  font-size: 12px;
}
.pagination-wrap {
  margin-top: 14px;
  display: flex;
  justify-content: flex-end;
}
.user-project-tree-box {
  width: 100%;
  max-height: 200px;
  overflow-y: auto;
  border: 1px solid var(--es-border);
  border-radius: 8px;
  padding: 8px 10px;
  background: var(--es-surface-sub);
}
.pwd-strength-row {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  margin-top: 6px;
}
.pwd-strength-label {
  font-size: 12px;
  font-weight: 600;
  color: #64748b;
}
.form-help {
  font-size: 12px;
  color: #64748b;
  line-height: 1.4;
  margin-top: 4px;
}
.inline-unit {
  margin-left: 8px;
  font-size: 12.5px;
  color: #64748b;
}
.preset-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 8px;
  width: 100%;
}
.ip-policy-row {
  margin-top: 8px;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  font-size: 12.5px;
  color: #475569;
  width: 100%;
}
.complexity-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 4px 12px;
  width: 100%;
}
.policy-meta-footer {
  text-align: right;
  font-size: 12px;
  color: #94a3b8;
  margin-top: -6px;
}
.drawer-header-card {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 14px;
  border-radius: 10px;
  background: var(--es-surface-sub);
  border: 1px solid var(--es-border);
}
.row-actions-inline {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 4px;
  flex-wrap: nowrap;
}
.drawer-quick-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 12px;
}
@media (max-width: 768px) {
  .pagination-wrap {
    justify-content: center;
  }
}
</style>

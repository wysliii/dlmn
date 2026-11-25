package com.ruoyi.security;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.mapper.LoadProjectMapper;
import com.ruoyi.system.domain.SysRole;
import com.ruoyi.system.domain.SysRoleProject;
import com.ruoyi.system.domain.SysUser;
import com.ruoyi.system.domain.SysUserProject;
import com.ruoyi.system.domain.SysUserRole;
import com.ruoyi.system.mapper.SysRoleMapper;
import com.ruoyi.system.mapper.SysRoleProjectMapper;
import com.ruoyi.system.mapper.SysUserMapper;
import com.ruoyi.system.mapper.SysUserProjectMapper;
import com.ruoyi.system.mapper.SysUserRoleMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import java.util.*;

/**
 * 细粒度（精确到单个子项目级）项目数据权限校验与树裁剪服务：
 * - dataScope = 1: 全部项目与分组
 * - dataScope = 2: 精确授权到指定的单个或多个子项目（PROJECT）或分组（GROUP，含下属子孙）
 * - dataScope = 3: 仅本人创建的项目（含自身显式关联的项目）
 * - 用户 dataScope = 0 时继承所属角色的 dataScope；用户配置为非 0 时优先生效
 */
@Service
public class ProjectAccessService {

    private static final String REQ_SCOPE_ATTR = "__PROJECT_ACCESS_SCOPE_CACHE__";

    private final LoadProjectMapper projectMapper;
    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final SysRoleProjectMapper roleProjectMapper;
    private final SysUserProjectMapper userProjectMapper;

    public ProjectAccessService(
            LoadProjectMapper projectMapper,
            SysUserMapper userMapper,
            SysRoleMapper roleMapper,
            SysUserRoleMapper userRoleMapper,
            SysRoleProjectMapper roleProjectMapper,
            SysUserProjectMapper userProjectMapper) {
        this.projectMapper = projectMapper;
        this.userMapper = userMapper;
        this.roleMapper = roleMapper;
        this.userRoleMapper = userRoleMapper;
        this.roleProjectMapper = roleProjectMapper;
        this.userProjectMapper = userProjectMapper;
    }

    public static class AccessScope {
        private final boolean unrestricted;
        private final Set<Long> accessibleNodeIds;
        private final Set<Long> navOnlyGroupIds;
        private final Set<Long> visibleTreeNodeIds;

        public AccessScope(
                boolean unrestricted,
                Set<Long> accessibleNodeIds,
                Set<Long> navOnlyGroupIds,
                Set<Long> visibleTreeNodeIds) {
            this.unrestricted = unrestricted;
            this.accessibleNodeIds = accessibleNodeIds;
            this.navOnlyGroupIds = navOnlyGroupIds;
            this.visibleTreeNodeIds = visibleTreeNodeIds;
        }

        public boolean isUnrestricted() { return unrestricted; }
        public Set<Long> getAccessibleNodeIds() { return accessibleNodeIds; }
        public Set<Long> getNavOnlyGroupIds() { return navOnlyGroupIds; }
        public Set<Long> getVisibleTreeNodeIds() { return visibleTreeNodeIds; }
    }

    public AccessScope resolveCurrentScope() {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (attrs != null) {
            Object cached = attrs.getAttribute(REQ_SCOPE_ATTR, RequestAttributes.SCOPE_REQUEST);
            if (cached instanceof AccessScope) {
                return (AccessScope) cached;
            }
        }
        AccessScope scope = computeCurrentScope();
        if (attrs != null) {
            attrs.setAttribute(REQ_SCOPE_ATTR, scope, RequestAttributes.SCOPE_REQUEST);
        }
        return scope;
    }

    public void clearRequestCache() {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (attrs != null) {
            attrs.removeAttribute(REQ_SCOPE_ATTR, RequestAttributes.SCOPE_REQUEST);
        }
    }

    public boolean isUnrestricted() {
        return resolveCurrentScope().isUnrestricted();
    }

    public boolean canAccessProject(Long projectId) {
        if (projectId == null) {
            return false;
        }
        AccessScope scope = resolveCurrentScope();
        return scope.isUnrestricted() || scope.getAccessibleNodeIds().contains(projectId);
    }

    public boolean canViewTreeOrSummaryNode(Long projectId) {
        if (projectId == null) {
            return true;
        }
        AccessScope scope = resolveCurrentScope();
        return scope.isUnrestricted() || scope.getVisibleTreeNodeIds().contains(projectId);
    }

    public void checkCanViewTreeOrSummaryNode(Long projectId) {
        if (projectId == null || projectId <= 0L) {
            return;
        }
        AccessScope scope = resolveCurrentScope();
        if (scope.isUnrestricted()) {
            return;
        }
        if (!scope.getVisibleTreeNodeIds().contains(projectId)) {
            throw new AccessDeniedException("当前账号未被授权查看该项目或分组目录 (ID=" + projectId + ")！");
        }
    }

    public void checkProjectReadable(Long projectId) {
        if (projectId == null || projectId <= 0L) {
            throw new IllegalArgumentException("项目ID不能为空且必须大于 0！");
        }
        AccessScope scope = resolveCurrentScope();
        if (!scope.isUnrestricted() && !scope.getAccessibleNodeIds().contains(projectId)) {
            throw new AccessDeniedException("当前账号未被授权访问或操作该项目 (ID=" + projectId + ")！");
        }
    }

    /**
     * 校验目标 ID 必须为可访问的具体项目（PROJECT 叶子节点），严禁对 GROUP 分组目录写入测算/负荷数据
     */
    public LoadProject checkLeafProjectExecutable(Long projectId) {
        if (projectId == null || projectId <= 0L) {
            throw new IllegalArgumentException("项目ID不能为空且必须大于 0！");
        }
        LoadProject project = projectMapper.selectById(projectId);
        if (project == null) {
            AccessScope scope = resolveCurrentScope();
            if (!scope.isUnrestricted()) {
                throw new AccessDeniedException("当前账号未被授权访问或项目不存在 (ID=" + projectId + ")！");
            }
            throw new IllegalArgumentException("未找到指定的有效项目 (ID=" + projectId + ")，可能已被删除！");
        }
        AccessScope scope = resolveCurrentScope();
        if (!scope.isUnrestricted() && !scope.getAccessibleNodeIds().contains(projectId)) {
            throw new AccessDeniedException("当前账号未被授权操作项目 [" + project.getProjectName() + "] (ID=" + projectId + ")！");
        }
        if (project.isGroupNode()) {
            throw new IllegalArgumentException("节点 [" + project.getProjectName() + "] 为分组目录，不能直接导入负荷或执行单项目测算，请选择具体子项目！");
        }
        return project;
    }

    /**
     * 解析有效的叶子项目 ID：未显式传参时优先取当前用户有权访问的第一个具体 PROJECT 节点
     */
    public Long resolveTargetLeafProjectId(Long projectId) {
        if (projectId != null && projectId > 0L) {
            checkLeafProjectExecutable(projectId);
            return projectId;
        }
        AccessScope scope = resolveCurrentScope();
        List<LoadProject> all = projectMapper.selectList(
                new LambdaQueryWrapper<LoadProject>().orderByAsc(LoadProject::getProjectId));
        for (LoadProject p : all) {
            if (!p.isGroupNode() && (scope.isUnrestricted() || scope.getAccessibleNodeIds().contains(p.getProjectId()))) {
                return p.getProjectId();
            }
        }
        throw new IllegalArgumentException("当前无可用的具体测算项目，请先创建或申请授权具体子项目！");
    }

    /**
     * 当受限用户新建项目/分组成功时，自动将其纳入自身用户级项目授权（保证新建后立即可见、可操作）
     */
    public void autoGrantCreatedProjectIfRestricted(Long projectId) {
        if (projectId == null || projectId <= 0L) {
            return;
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof LoginUser)) {
            return;
        }
        LoginUser lu = (LoginUser) auth.getPrincipal();
        if ("admin".equalsIgnoreCase(lu.getRoleKey()) || lu.getPermissions().contains("*:*:*")) {
            return;
        }
        AccessScope scope = resolveCurrentScope();
        if (scope.isUnrestricted()) {
            return;
        }
        Long userId = lu.getUserId();
        if (userId == null) {
            return;
        }
        SysUser dbUser = userMapper.selectById(userId);
        if (dbUser == null) {
            return;
        }
        long exists = userProjectMapper.selectCount(
                new LambdaQueryWrapper<SysUserProject>()
                        .eq(SysUserProject::getUserId, userId)
                        .eq(SysUserProject::getProjectId, projectId));
        if (exists == 0) {
            userProjectMapper.insert(new SysUserProject(userId, projectId));
        }
        clearRequestCache();
    }

    public boolean isCurrentOperatorSuperAdmin() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof LoginUser)) {
            // 非 HTTP 认证上下文（系统初始化或内部单元测试直接调用 Service）视为超级管理员
            return true;
        }
        LoginUser lu = (LoginUser) auth.getPrincipal();
        return "admin".equalsIgnoreCase(lu.getRoleKey()) || lu.getPermissions().contains("*:*:*");
    }

    public List<Long> getRoleProjectIds(Long roleId) {
        if (roleId == null) {
            return Collections.emptyList();
        }
        List<SysRoleProject> list = roleProjectMapper.selectList(
                new LambdaQueryWrapper<SysRoleProject>().eq(SysRoleProject::getRoleId, roleId));
        List<Long> ids = new ArrayList<>(list.size());
        for (SysRoleProject rp : list) {
            if (rp.getProjectId() != null) {
                ids.add(rp.getProjectId());
            }
        }
        return ids;
    }

    public List<Long> getUserProjectIds(Long userId) {
        if (userId == null) {
            return Collections.emptyList();
        }
        List<SysUserProject> list = userProjectMapper.selectList(
                new LambdaQueryWrapper<SysUserProject>().eq(SysUserProject::getUserId, userId));
        List<Long> ids = new ArrayList<>(list.size());
        for (SysUserProject up : list) {
            if (up.getProjectId() != null) {
                ids.add(up.getProjectId());
            }
        }
        return ids;
    }

    public void cleanupMappingsOnProjectDelete(Long projectId) {
        if (projectId == null || projectId <= 0L) {
            return;
        }
        roleProjectMapper.delete(
                new LambdaQueryWrapper<SysRoleProject>().eq(SysRoleProject::getProjectId, projectId));
        userProjectMapper.delete(
                new LambdaQueryWrapper<SysUserProject>().eq(SysUserProject::getProjectId, projectId));
        clearRequestCache();
    }

    private AccessScope computeCurrentScope() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof LoginUser)) {
            return new AccessScope(true, Collections.emptySet(), Collections.emptySet(), Collections.emptySet());
        }
        LoginUser lu = (LoginUser) auth.getPrincipal();
        if ("admin".equalsIgnoreCase(lu.getRoleKey()) || lu.getPermissions().contains("*:*:*")) {
            return new AccessScope(true, Collections.emptySet(), Collections.emptySet(), Collections.emptySet());
        }

        SysUser dbUser = resolveDbUser(lu);
        SysRole dbRole = resolveDbRole(lu, dbUser);

        String userScope = (dbUser != null && dbUser.getDataScope() != null && !dbUser.getDataScope().trim().isEmpty())
                ? dbUser.getDataScope().trim()
                : "0";

        String effectiveScope;
        boolean useUserProjects = false;
        if (!"0".equals(userScope)) {
            effectiveScope = userScope;
            useUserProjects = "2".equals(userScope);
        } else if (dbRole != null && dbRole.getDataScope() != null && !dbRole.getDataScope().trim().isEmpty()) {
            effectiveScope = dbRole.getDataScope().trim();
        } else {
            effectiveScope = "1";
        }

        if ("1".equals(effectiveScope)) {
            return new AccessScope(true, Collections.emptySet(), Collections.emptySet(), Collections.emptySet());
        }

        List<LoadProject> allProjects = projectMapper.selectList(
                new LambdaQueryWrapper<LoadProject>().orderByAsc(LoadProject::getProjectId));
        Map<Long, LoadProject> byId = new LinkedHashMap<>();
        for (LoadProject p : allProjects) {
            byId.put(p.getProjectId(), p);
        }

        Set<Long> directGrantedIds = new LinkedHashSet<>();
        if ("2".equals(effectiveScope)) {
            if (useUserProjects && dbUser != null) {
                directGrantedIds.addAll(getUserProjectIds(dbUser.getUserId()));
            } else if (dbRole != null) {
                directGrantedIds.addAll(getRoleProjectIds(dbRole.getRoleId()));
            }
        } else if ("3".equals(effectiveScope)) {
            String uname = lu.getUsername();
            for (LoadProject p : allProjects) {
                if (uname != null && uname.equalsIgnoreCase(p.getCreateBy())) {
                    directGrantedIds.add(p.getProjectId());
                }
            }
            if (dbUser != null) {
                directGrantedIds.addAll(getUserProjectIds(dbUser.getUserId()));
            }
        }

        Set<Long> accessible = new LinkedHashSet<>();
        Set<Long> navOnlyGroups = new LinkedHashSet<>();

        for (Long grantedId : directGrantedIds) {
            LoadProject target = byId.get(grantedId);
            if (target == null) {
                continue;
            }
            accessible.add(grantedId);
            if (target.isGroupNode()) {
                // 授权了一个分组目录时，递归授予其下属全部子孙节点
                for (LoadProject candidate : allProjects) {
                    if (isDescendantOf(candidate, grantedId)) {
                        accessible.add(candidate.getProjectId());
                    }
                }
            }
            // 将该授权节点的所有祖先 GROUP 加入仅导航外壳集合（绝不把同级兄弟子项目加入可访问集）
            for (Long ancId : parseAncestorIds(target.getAncestors())) {
                LoadProject anc = byId.get(ancId);
                if (anc != null && anc.isGroupNode()) {
                    navOnlyGroups.add(ancId);
                }
            }
        }

        navOnlyGroups.removeAll(accessible);
        Set<Long> visible = new LinkedHashSet<>(accessible);
        visible.addAll(navOnlyGroups);

        return new AccessScope(false, accessible, navOnlyGroups, visible);
    }

    private SysUser resolveDbUser(LoginUser lu) {
        if (lu.getUserId() != null) {
            SysUser byId = userMapper.selectById(lu.getUserId());
            if (byId != null) {
                return byId;
            }
        }
        if (lu.getUsername() != null && !lu.getUsername().trim().isEmpty()) {
            return userMapper.selectOne(
                    new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, lu.getUsername().trim()));
        }
        return null;
    }

    private SysRole resolveDbRole(LoginUser lu, SysUser dbUser) {
        if (dbUser != null) {
            SysUserRole ur = userRoleMapper.selectOne(
                    new LambdaQueryWrapper<SysUserRole>().eq(SysUserRole::getUserId, dbUser.getUserId()));
            if (ur != null) {
                SysRole r = roleMapper.selectById(ur.getRoleId());
                if (r != null) {
                    return r;
                }
            }
        }
        if (lu.getRoleKey() != null && !lu.getRoleKey().trim().isEmpty()) {
            return roleMapper.selectOne(
                    new LambdaQueryWrapper<SysRole>().eq(SysRole::getRoleKey, lu.getRoleKey().trim()));
        }
        return null;
    }

    private boolean isDescendantOf(LoadProject candidate, Long ancestorId) {
        if (candidate == null || ancestorId == null) {
            return false;
        }
        if (Objects.equals(candidate.getParentId(), ancestorId)) {
            return true;
        }
        String anc = candidate.getAncestors();
        if (anc == null || anc.trim().isEmpty()) {
            return false;
        }
        String[] parts = anc.split(",");
        String target = String.valueOf(ancestorId);
        for (String p : parts) {
            if (target.equals(p.trim())) {
                return true;
            }
        }
        return false;
    }

    private List<Long> parseAncestorIds(String ancestors) {
        if (ancestors == null || ancestors.trim().isEmpty()) {
            return Collections.emptyList();
        }
        List<Long> ids = new ArrayList<>();
        for (String part : ancestors.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                try {
                    long id = Long.parseLong(trimmed);
                    if (id > 0L) {
                        ids.add(id);
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return ids;
    }
}

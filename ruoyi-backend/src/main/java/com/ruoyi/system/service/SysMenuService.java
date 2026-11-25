package com.ruoyi.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ruoyi.security.AuthSessionManager;
import com.ruoyi.security.LoginUser;
import com.ruoyi.security.ProjectAccessService;
import com.ruoyi.system.domain.SysMenu;
import com.ruoyi.system.domain.SysRole;
import com.ruoyi.system.domain.SysRoleMenu;
import com.ruoyi.system.domain.SysRoleProject;
import com.ruoyi.system.domain.SysUser;
import com.ruoyi.system.domain.SysUserRole;
import com.ruoyi.system.mapper.SysMenuMapper;
import com.ruoyi.system.mapper.SysRoleMapper;
import com.ruoyi.system.mapper.SysRoleMenuMapper;
import com.ruoyi.system.mapper.SysRoleProjectMapper;
import com.ruoyi.system.mapper.SysUserMapper;
import com.ruoyi.system.mapper.SysUserRoleMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 若依系统菜单与角色菜单/项目数据权限树服务
 */
@Service
public class SysMenuService {

    private final SysMenuMapper menuMapper;
    private final SysRoleMapper roleMapper;
    private final SysRoleMenuMapper roleMenuMapper;
    private final SysRoleProjectMapper roleProjectMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final SysUserMapper userMapper;
    private final AuthSessionManager sessionManager;
    private final ProjectAccessService projectAccessService;

    public SysMenuService(
            SysMenuMapper menuMapper,
            SysRoleMapper roleMapper,
            SysRoleMenuMapper roleMenuMapper,
            SysRoleProjectMapper roleProjectMapper,
            SysUserRoleMapper userRoleMapper,
            SysUserMapper userMapper,
            AuthSessionManager sessionManager,
            ProjectAccessService projectAccessService) {
        this.menuMapper = menuMapper;
        this.roleMapper = roleMapper;
        this.roleMenuMapper = roleMenuMapper;
        this.roleProjectMapper = roleProjectMapper;
        this.userRoleMapper = userRoleMapper;
        this.userMapper = userMapper;
        this.sessionManager = sessionManager;
        this.projectAccessService = projectAccessService;
    }

    public List<SysMenu> listAllMenus() {
        return menuMapper.selectList(
                new LambdaQueryWrapper<SysMenu>()
                        .orderByAsc(SysMenu::getParentId, SysMenu::getOrderNum, SysMenu::getMenuId));
    }

    public List<SysMenu> buildMenuTree(boolean includeButtons) {
        List<SysMenu> all = listAllMenus().stream()
                .filter(m -> includeButtons || !"F".equals(m.getMenuType()))
                .collect(Collectors.toList());
        return assembleTree(all, 0L, new HashSet<>());
    }

    /**
     * 获取指定角色已分配的菜单树（用于前端左侧动态菜单渲染，不含按钮 F）
     */
    public List<SysMenu> getDynamicRoutersForRole(SysRole role) {
        if (role == null || !"0".equals(role.getStatus())) {
            return Collections.emptyList();
        }
        List<SysMenu> allMenus = listAllMenus();
        Set<Long> enabledIds = buildEnabledMenuIdSet(allMenus);
        List<SysMenu> allNavMenus = allMenus.stream()
                .filter(m -> enabledIds.contains(m.getMenuId())
                        && "0".equals(m.getVisible())
                        && !"F".equals(m.getMenuType()))
                .collect(Collectors.toList());

        if ("admin".equalsIgnoreCase(role.getRoleKey())) {
            return assembleTree(allNavMenus, 0L, new HashSet<>());
        }

        Set<Long> allowedMenuIds = getMenuIdsByRoleId(role.getRoleId());
        Set<Long> effectiveNavIds = new HashSet<>(allowedMenuIds);
        Map<Long, SysMenu> navById = new HashMap<>();
        for (SysMenu m : allNavMenus) {
            navById.put(m.getMenuId(), m);
        }
        for (SysMenu m : allNavMenus) {
            if (allowedMenuIds.contains(m.getMenuId())) {
                Long pid = m.getParentId();
                Set<Long> guard = new HashSet<>();
                while (pid != null && pid > 0L && guard.add(pid)) {
                    effectiveNavIds.add(pid);
                    SysMenu parent = navById.get(pid);
                    pid = parent != null ? parent.getParentId() : null;
                }
            }
        }
        List<SysMenu> filtered = allNavMenus.stream()
                .filter(m -> effectiveNavIds.contains(m.getMenuId()))
                .collect(Collectors.toList());
        return assembleTree(filtered, 0L, new HashSet<>());
    }

    public Set<Long> getMenuIdsByRoleId(Long roleId) {
        if (roleId == null) {
            return Collections.emptySet();
        }
        Set<Long> rawIds = roleMenuMapper.selectList(
                        new LambdaQueryWrapper<SysRoleMenu>().eq(SysRoleMenu::getRoleId, roleId))
                .stream()
                .map(SysRoleMenu::getMenuId)
                .collect(Collectors.toSet());
        if (rawIds.isEmpty()) {
            return Collections.emptySet();
        }
        return menuMapper.selectBatchIds(rawIds)
                .stream()
                .map(SysMenu::getMenuId)
                .collect(Collectors.toSet());
    }

    public Set<String> getPermissionsByRole(SysRole role) {
        if (role == null || !"0".equals(role.getStatus())) {
            return Collections.emptySet();
        }
        if ("admin".equalsIgnoreCase(role.getRoleKey())) {
            return Collections.singleton("*:*:*");
        }
        Set<Long> menuIds = getMenuIdsByRoleId(role.getRoleId());
        if (menuIds.isEmpty()) {
            return Collections.emptySet();
        }
        Set<Long> enabledIds = buildEnabledMenuIdSet(listAllMenus());
        List<SysMenu> menus = menuMapper.selectBatchIds(menuIds);
        return menus.stream()
                .filter(m -> enabledIds.contains(m.getMenuId()))
                .map(SysMenu::getPerms)
                .filter(p -> p != null && !p.trim().isEmpty())
                .map(String::trim)
                .collect(Collectors.toSet());
    }

    private Set<Long> buildEnabledMenuIdSet(List<SysMenu> allMenus) {
        Map<Long, SysMenu> byId = new HashMap<>();
        for (SysMenu m : allMenus) {
            if (m.getMenuId() != null) {
                byId.put(m.getMenuId(), m);
            }
        }
        Set<Long> enabled = new HashSet<>();
        for (SysMenu m : allMenus) {
            if (isMenuChainEnabled(m, byId)) {
                enabled.add(m.getMenuId());
            }
        }
        return enabled;
    }

    private boolean isMenuChainEnabled(SysMenu menu, Map<Long, SysMenu> byId) {
        Set<Long> visited = new HashSet<>();
        SysMenu current = menu;
        while (current != null) {
            if (!"0".equals(current.getStatus())) {
                return false;
            }
            Long mid = current.getMenuId();
            if (mid == null || !visited.add(mid)) {
                return false;
            }
            Long pid = current.getParentId();
            if (pid == null || pid <= 0L) {
                return true;
            }
            current = byId.get(pid);
            if (current == null) {
                return false;
            }
        }
        return false;
    }

    @Transactional(rollbackFor = Exception.class)
    public SysRole saveRoleWithMenus(SysRole role, List<Long> menuIds) {
        return saveRoleWithMenus(role, menuIds, null);
    }

    @Transactional(rollbackFor = Exception.class)
    public SysRole saveRoleWithMenus(SysRole role, List<Long> menuIds, List<Long> projectIds) {
        if (role.getRoleKey() == null || role.getRoleKey().trim().isEmpty()) {
            throw new IllegalArgumentException("角色权限字符不能为空！");
        }
        if (role.getRoleName() == null || role.getRoleName().trim().isEmpty()) {
            throw new IllegalArgumentException("角色名称不能为空！");
        }
        role.setRoleKey(role.getRoleKey().trim());
        role.setRoleName(role.getRoleName().trim());
        if (role.getStatus() == null || role.getStatus().trim().isEmpty()) {
            role.setStatus("0");
        }
        String normScope = normalizeRoleDataScope(role.getDataScope());
        role.setDataScope(normScope);

        boolean isSuperAdmin = projectAccessService.isCurrentOperatorSuperAdmin();
        if ("admin".equalsIgnoreCase(role.getRoleKey()) && !isSuperAdmin) {
            throw new AccessDeniedException("仅超级管理员允许创建或修改 admin 角色！");
        }

        // 防越权授权：非超级管理员只能分配自身已拥有的权限菜单，且只能分配自身可见的项目范围
        if (!isSuperAdmin) {
            validateNonSuperAdminRoleGrant(menuIds, normScope, projectIds);
        }

        // 计算权限字符串摘要
        String permsSummary = "";
        if ("admin".equalsIgnoreCase(role.getRoleKey())) {
            permsSummary = "*:*:*";
        } else if (menuIds != null && !menuIds.isEmpty()) {
            List<SysMenu> menus = menuMapper.selectBatchIds(menuIds);
            permsSummary = menus.stream()
                    .filter(m -> "0".equals(m.getStatus()))
                    .map(SysMenu::getPerms)
                    .filter(p -> p != null && !p.trim().isEmpty())
                    .distinct()
                    .collect(Collectors.joining(","));
        }
        role.setPermissions(permsSummary);

        if (role.getRoleId() == null) {
            long exists = roleMapper.selectCount(
                    new LambdaQueryWrapper<SysRole>().eq(SysRole::getRoleKey, role.getRoleKey()));
            if (exists > 0) {
                throw new IllegalArgumentException("角色权限字符 [" + role.getRoleKey() + "] 已存在！");
            }
            role.setDelFlag("0");
            role.setDelToken(0L);
            roleMapper.insert(role);
        } else {
            SysRole existing = roleMapper.selectById(role.getRoleId());
            if (existing == null) {
                throw new IllegalArgumentException("角色不存在或已被删除！");
            }
            if ("admin".equalsIgnoreCase(existing.getRoleKey())) {
                if (!"admin".equalsIgnoreCase(role.getRoleKey())) {
                    throw new IllegalArgumentException("超级管理员角色权限字符不允许修改！");
                }
                if ("1".equals(role.getStatus())) {
                    throw new IllegalArgumentException("超级管理员角色不允许停用！");
                }
            }
            long dupExists = roleMapper.selectCount(
                    new LambdaQueryWrapper<SysRole>()
                            .eq(SysRole::getRoleKey, role.getRoleKey())
                            .ne(SysRole::getRoleId, role.getRoleId()));
            if (dupExists > 0) {
                throw new IllegalArgumentException("角色权限字符 [" + role.getRoleKey() + "] 已存在！");
            }
            roleMapper.updateById(role);
        }

        // 更新角色-菜单关联表
        if (!"admin".equalsIgnoreCase(role.getRoleKey()) && menuIds != null) {
            roleMenuMapper.delete(new LambdaQueryWrapper<SysRoleMenu>().eq(SysRoleMenu::getRoleId, role.getRoleId()));
            Set<Long> uniqueMenus = new LinkedHashSet<>(menuIds);
            for (Long mid : uniqueMenus) {
                if (mid != null && mid > 0L) {
                    roleMenuMapper.insert(new SysRoleMenu(role.getRoleId(), mid));
                }
            }
        }

        // 更新角色-项目数据权限关联表
        if (!"admin".equalsIgnoreCase(role.getRoleKey())) {
            if ("2".equals(normScope)) {
                if (projectIds != null) {
                    roleProjectMapper.delete(new LambdaQueryWrapper<SysRoleProject>().eq(SysRoleProject::getRoleId, role.getRoleId()));
                    Set<Long> uniqueProjs = new LinkedHashSet<>(projectIds);
                    for (Long pid : uniqueProjs) {
                        if (pid != null && pid > 0L) {
                            roleProjectMapper.insert(new SysRoleProject(role.getRoleId(), pid));
                        }
                    }
                }
            } else {
                roleProjectMapper.delete(new LambdaQueryWrapper<SysRoleProject>().eq(SysRoleProject::getRoleId, role.getRoleId()));
            }
        }

        sessionManager.evictAllUsers();
        return role;
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteRole(Long roleId) {
        if (roleId == null) {
            return;
        }
        SysRole role = roleMapper.selectById(roleId);
        if (role == null) {
            return;
        }
        if ("admin".equalsIgnoreCase(role.getRoleKey())) {
            throw new IllegalArgumentException("超级管理员角色不允许删除！");
        }
        List<SysUserRole> userLinks = userRoleMapper.selectList(
                new LambdaQueryWrapper<SysUserRole>().eq(SysUserRole::getRoleId, roleId));
        if (!userLinks.isEmpty()) {
            List<Long> uids = userLinks.stream().map(SysUserRole::getUserId).collect(Collectors.toList());
            List<SysUser> activeUsers = userMapper.selectBatchIds(uids);
            if (!activeUsers.isEmpty()) {
                throw new IllegalArgumentException("该角色下仍有 " + activeUsers.size() + " 个在用账号，请先变更账号角色或删除账号后再删除角色！");
            }
        }
        roleProjectMapper.delete(new LambdaQueryWrapper<SysRoleProject>().eq(SysRoleProject::getRoleId, roleId));
        roleMapper.deleteById(roleId);
        sessionManager.evictAllUsers();
    }

    @Transactional(rollbackFor = Exception.class)
    public SysMenu saveMenu(SysMenu menu) {
        if (menu.getMenuName() == null || menu.getMenuName().trim().isEmpty()) {
            throw new IllegalArgumentException("菜单名称不能为空！");
        }
        if (menu.getParentId() == null) {
            menu.setParentId(0L);
        }
        if (menu.getOrderNum() == null) {
            menu.setOrderNum(1);
        }
        if (menu.getVisible() == null) {
            menu.setVisible("0");
        }
        if (menu.getStatus() == null) {
            menu.setStatus("0");
        }
        if (menu.getMenuId() != null) {
            if (Objects.equals(menu.getMenuId(), menu.getParentId())) {
                throw new IllegalArgumentException("上级菜单不能选择自身！");
            }
            if (menu.getParentId() > 0L && wouldCreateMenuCycle(menu.getMenuId(), menu.getParentId())) {
                throw new IllegalArgumentException("不能将菜单移动至其下属子菜单下，请避免循环层级！");
            }
            if (menuMapper.selectById(menu.getMenuId()) == null) {
                throw new IllegalArgumentException("菜单不存在或已被删除！");
            }
            menuMapper.updateById(menu);
        } else {
            menu.setDelFlag("0");
            menuMapper.insert(menu);
        }
        sessionManager.evictAllUsers();
        return menu;
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteMenu(Long menuId) {
        if (menuId == null) {
            return;
        }
        long childCount = menuMapper.selectCount(
                new LambdaQueryWrapper<SysMenu>().eq(SysMenu::getParentId, menuId));
        if (childCount > 0) {
            throw new IllegalArgumentException("存在子菜单或下属权限按钮，不允许直接删除，请先删除子节点！");
        }
        menuMapper.deleteById(menuId);
        sessionManager.evictAllUsers();
    }

    private void validateNonSuperAdminRoleGrant(List<Long> menuIds, String normScope, List<Long> projectIds) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof LoginUser)) {
            return;
        }
        LoginUser lu = (LoginUser) auth.getPrincipal();
        Set<String> callerPerms = lu.getPermissions() != null ? lu.getPermissions() : Collections.emptySet();
        if (menuIds != null && !menuIds.isEmpty()) {
            List<SysMenu> menus = menuMapper.selectBatchIds(menuIds);
            for (SysMenu m : menus) {
                if (m.getPerms() != null && !m.getPerms().trim().isEmpty()) {
                    if (!callerPerms.contains(m.getPerms().trim())) {
                        throw new AccessDeniedException("越权授权拒绝：当前账号不具备 [" + m.getPerms().trim() + "] 权限，无法授予给其他角色！");
                    }
                }
            }
        }
        if (!projectAccessService.isUnrestricted()) {
            if ("1".equals(normScope)) {
                throw new AccessDeniedException("当前账号不具备全量项目数据权限，禁止创建/修改全部项目范围的角色！");
            }
            if ("2".equals(normScope) && projectIds != null) {
                for (Long pid : projectIds) {
                    if (pid != null && pid > 0L && !projectAccessService.canAccessProject(pid)) {
                        throw new AccessDeniedException("越权授权拒绝：无权分配未授权的项目 (ID=" + pid + ")！");
                    }
                }
            }
        }
    }

    private boolean wouldCreateMenuCycle(Long menuId, Long newParentId) {
        List<SysMenu> all = listAllMenus();
        Map<Long, SysMenu> byId = new HashMap<>();
        for (SysMenu m : all) {
            byId.put(m.getMenuId(), m);
        }
        Long curr = newParentId;
        Set<Long> visited = new HashSet<>();
        while (curr != null && curr > 0L && visited.add(curr)) {
            if (Objects.equals(curr, menuId)) {
                return true;
            }
            SysMenu parent = byId.get(curr);
            curr = parent != null ? parent.getParentId() : null;
        }
        return false;
    }

    private String normalizeRoleDataScope(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return "1";
        }
        String s = raw.trim();
        if ("1".equals(s) || "2".equals(s) || "3".equals(s)) {
            return s;
        }
        return "1";
    }

    private List<SysMenu> assembleTree(List<SysMenu> list, Long parentId, Set<Long> visited) {
        List<SysMenu> tree = new ArrayList<>();
        for (SysMenu m : list) {
            Long pid = m.getParentId() != null ? m.getParentId() : 0L;
            if (Objects.equals(pid, parentId) && m.getMenuId() != null && visited.add(m.getMenuId())) {
                m.setChildren(assembleTree(list, m.getMenuId(), visited));
                tree.add(m);
            }
        }
        return tree;
    }
}

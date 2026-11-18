package com.ruoyi.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ruoyi.system.domain.SysMenu;
import com.ruoyi.system.domain.SysRole;
import com.ruoyi.system.domain.SysRoleMenu;
import com.ruoyi.system.mapper.SysMenuMapper;
import com.ruoyi.system.mapper.SysRoleMapper;
import com.ruoyi.system.mapper.SysRoleMenuMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 若依系统菜单与角色菜单权限树服务
 */
@Service
public class SysMenuService {

    private final SysMenuMapper menuMapper;
    private final SysRoleMapper roleMapper;
    private final SysRoleMenuMapper roleMenuMapper;

    public SysMenuService(
            SysMenuMapper menuMapper,
            SysRoleMapper roleMapper,
            SysRoleMenuMapper roleMenuMapper) {
        this.menuMapper = menuMapper;
        this.roleMapper = roleMapper;
        this.roleMenuMapper = roleMenuMapper;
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
        return assembleTree(all, 0L);
    }

    /**
     * 获取指定角色已分配的菜单树（用于前端左侧动态菜单渲染，不含按钮 F）
     */
    public List<SysMenu> getDynamicRoutersForRole(SysRole role) {
        if (role == null) {
            return Collections.emptyList();
        }
        List<SysMenu> allNavMenus = listAllMenus().stream()
                .filter(m -> "0".equals(m.getStatus()) && "0".equals(m.getVisible()) && !"F".equals(m.getMenuType()))
                .collect(Collectors.toList());

        if ("admin".equalsIgnoreCase(role.getRoleKey())) {
            return assembleTree(allNavMenus, 0L);
        }

        Set<Long> allowedMenuIds = getMenuIdsByRoleId(role.getRoleId());
        List<SysMenu> filtered = allNavMenus.stream()
                .filter(m -> allowedMenuIds.contains(m.getMenuId()))
                .collect(Collectors.toList());
        return assembleTree(filtered, 0L);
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
        if (role == null) {
            return Collections.emptySet();
        }
        if ("admin".equalsIgnoreCase(role.getRoleKey())) {
            return Collections.singleton("*:*:*");
        }
        Set<Long> menuIds = getMenuIdsByRoleId(role.getRoleId());
        if (!menuIds.isEmpty()) {
            List<SysMenu> menus = menuMapper.selectBatchIds(menuIds);
            return menus.stream()
                    .map(SysMenu::getPerms)
                    .filter(p -> p != null && !p.trim().isEmpty())
                    .map(String::trim)
                    .collect(Collectors.toSet());
        }
        Set<String> fallback = new LinkedHashSet<>();
        if (role.getPermissions() != null) {
            for (String p : role.getPermissions().split(",")) {
                if (!p.trim().isEmpty()) {
                    fallback.add(p.trim());
                }
            }
        }
        return fallback;
    }

    @Transactional(rollbackFor = Exception.class)
    public SysRole saveRoleWithMenus(SysRole role, List<Long> menuIds) {
        if (role.getRoleKey() == null || role.getRoleKey().trim().isEmpty()) {
            throw new IllegalArgumentException("角色权限字符不能为空！");
        }
        if (role.getRoleName() == null || role.getRoleName().trim().isEmpty()) {
            throw new IllegalArgumentException("角色名称不能为空！");
        }
        role.setRoleKey(role.getRoleKey().trim());
        role.setRoleName(role.getRoleName().trim());
        if (role.getStatus() == null) {
            role.setStatus("0");
        }

        // 计算权限字符串摘要
        String permsSummary = "";
        if ("admin".equalsIgnoreCase(role.getRoleKey())) {
            permsSummary = "*:*:*";
        } else if (menuIds != null && !menuIds.isEmpty()) {
            List<SysMenu> menus = menuMapper.selectBatchIds(menuIds);
            permsSummary = menus.stream()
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
            if (roleMapper.selectById(role.getRoleId()) == null) {
                throw new IllegalArgumentException("角色不存在或已被删除！");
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
            for (Long mid : menuIds) {
                roleMenuMapper.insert(new SysRoleMenu(role.getRoleId(), mid));
            }
        }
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
        roleMapper.deleteById(roleId);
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
        if (menu.getMenuId() == null) {
            menu.setDelFlag("0");
            menuMapper.insert(menu);
        } else {
            if (menuMapper.selectById(menu.getMenuId()) == null) {
                throw new IllegalArgumentException("菜单不存在或已被删除！");
            }
            menuMapper.updateById(menu);
        }
        return menu;
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteMenu(Long menuId) {
        if (menuId == null) {
            return;
        }
        menuMapper.deleteById(menuId);
    }

    private List<SysMenu> assembleTree(List<SysMenu> list, Long parentId) {
        List<SysMenu> tree = new ArrayList<>();
        for (SysMenu m : list) {
            Long pid = m.getParentId() != null ? m.getParentId() : 0L;
            if (Objects.equals(pid, parentId)) {
                m.setChildren(assembleTree(list, m.getMenuId()));
                tree.add(m);
            }
        }
        return tree;
    }
}

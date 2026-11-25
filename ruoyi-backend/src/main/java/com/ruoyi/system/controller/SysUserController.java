package com.ruoyi.system.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.security.ProjectAccessService;
import com.ruoyi.system.domain.SysMenu;
import com.ruoyi.system.domain.SysRole;
import com.ruoyi.system.service.SysMenuService;
import com.ruoyi.system.service.SysUserService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * 若依系统管理控制器：用户管理 + 角色菜单与细粒度项目权限分配 + 菜单权限管理
 */
@RestController
@RequestMapping("/api/system")
public class SysUserController {

    private final SysUserService userService;
    private final SysMenuService menuService;
    private final ProjectAccessService projectAccessService;

    public SysUserController(
            SysUserService userService,
            SysMenuService menuService,
            ProjectAccessService projectAccessService) {
        this.userService = userService;
        this.menuService = menuService;
        this.projectAccessService = projectAccessService;
    }

    // ==================== 用户管理 ====================

    @GetMapping("/user/list")
    @PreAuthorize("@ss.hasPermi('system:user:list')")
    public AjaxResult listUsers() {
        return AjaxResult.success(userService.listUsers());
    }

    @PostMapping("/user/create")
    @PreAuthorize("@ss.hasPermi('system:user:add')")
    @Log(title = "用户管理", businessType = BusinessType.INSERT)
    public AjaxResult createUser(@RequestBody Map<String, Object> body) {
        String username = asString(body.get("username"));
        String nickName = asString(body.get("nickName"));
        String password = asString(body.get("password"));
        String roleKey = asString(body.get("roleKey"));
        String dataScope = asString(body.get("dataScope"));
        List<Long> projectIds = parseLongList(body.get("projectIds"));
        String remark = asString(body.get("remark"));
        return AjaxResult.success("新增用户成功！", userService.createUser(
                username, nickName, password, roleKey, dataScope, projectIds, remark));
    }

    @PutMapping("/user/update")
    @PreAuthorize("@ss.hasPermi('system:user:edit')")
    @Log(title = "用户管理", businessType = BusinessType.UPDATE)
    public AjaxResult updateUser(@RequestBody Map<String, Object> body) {
        Long userId = Long.valueOf(body.get("userId").toString());
        String nickName = asString(body.get("nickName"));
        String status = asString(body.get("status"));
        String roleKey = asString(body.get("roleKey"));
        String dataScope = body.containsKey("dataScope") ? asString(body.get("dataScope")) : null;
        List<Long> projectIds = body.containsKey("projectIds") ? parseLongList(body.get("projectIds")) : null;
        String remark = asString(body.get("remark"));
        userService.updateUser(userId, nickName, status, roleKey, dataScope, projectIds, remark);
        return AjaxResult.success("用户信息修改成功！");
    }

    @PutMapping("/user/resetPwd")
    @PreAuthorize("@ss.hasPermi('system:user:edit')")
    @Log(title = "用户管理", businessType = BusinessType.UPDATE)
    public AjaxResult resetPwd(@RequestBody Map<String, Object> body) {
        Long userId = Long.valueOf(body.get("userId").toString());
        String newPassword = asString(body.get("password"));
        userService.resetPassword(userId, newPassword);
        return AjaxResult.success("密码重置成功！");
    }

    @DeleteMapping("/user/{userId}")
    @PreAuthorize("@ss.hasPermi('system:user:remove')")
    @Log(title = "用户管理", businessType = BusinessType.DELETE)
    public AjaxResult deleteUser(@PathVariable Long userId) {
        userService.deleteUser(userId);
        return AjaxResult.success("已删除该用户！");
    }

    // ==================== 角色与菜单/项目权限分配 ====================

    @GetMapping("/role/list")
    @PreAuthorize("@ss.hasPermi('system:role:list') or @ss.hasPermi('system:user:list')")
    public AjaxResult listRoles() {
        List<SysRole> roles = userService.listRoles();
        List<Map<String, Object>> result = new ArrayList<>();
        for (SysRole r : roles) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("roleId", r.getRoleId());
            item.put("roleKey", r.getRoleKey());
            item.put("roleName", r.getRoleName());
            item.put("permissions", r.getPermissions());
            item.put("status", r.getStatus());
            item.put("dataScope", r.getDataScope() != null ? r.getDataScope() : "1");
            item.put("remark", r.getRemark());
            item.put("menuIds", new ArrayList<>(menuService.getMenuIdsByRoleId(r.getRoleId())));
            item.put("projectIds", new ArrayList<>(projectAccessService.getRoleProjectIds(r.getRoleId())));
            result.add(item);
        }
        return AjaxResult.success(result);
    }

    @PostMapping("/role/save")
    @PreAuthorize("@ss.hasPermi('system:role:edit')")
    @Log(title = "角色管理", businessType = BusinessType.GRANT)
    public AjaxResult saveRole(@RequestBody Map<String, Object> body) {
        SysRole role = new SysRole();
        if (body.get("roleId") != null) {
            role.setRoleId(Long.valueOf(body.get("roleId").toString()));
        }
        role.setRoleKey(asString(body.get("roleKey")));
        role.setRoleName(asString(body.get("roleName")));
        role.setStatus(body.get("status") != null ? body.get("status").toString() : "0");
        role.setDataScope(body.get("dataScope") != null ? body.get("dataScope").toString() : "1");
        role.setRemark(asString(body.get("remark")));

        List<Long> menuIds = parseLongList(body.get("menuIds"));
        List<Long> projectIds = body.containsKey("projectIds") ? parseLongList(body.get("projectIds")) : null;
        return AjaxResult.success("角色权限保存成功！", menuService.saveRoleWithMenus(role, menuIds, projectIds));
    }

    @DeleteMapping("/role/{roleId}")
    @PreAuthorize("@ss.hasPermi('system:role:remove')")
    @Log(title = "角色管理", businessType = BusinessType.DELETE)
    public AjaxResult deleteRole(@PathVariable Long roleId) {
        menuService.deleteRole(roleId);
        return AjaxResult.success("已删除该角色！");
    }

    // ==================== 菜单权限管理 ====================

    @GetMapping("/menu/tree")
    @PreAuthorize("@ss.hasPermi('system:menu:list') or @ss.hasPermi('system:role:list')")
    public AjaxResult getMenuTree() {
        return AjaxResult.success(menuService.buildMenuTree(true));
    }

    @GetMapping("/menu/list")
    @PreAuthorize("@ss.hasPermi('system:menu:list')")
    public AjaxResult listAllMenus() {
        return AjaxResult.success(menuService.listAllMenus());
    }

    @PostMapping("/menu/save")
    @PreAuthorize("@ss.hasPermi('system:menu:edit')")
    @Log(title = "菜单管理", businessType = BusinessType.UPDATE)
    public AjaxResult saveMenu(@RequestBody SysMenu menu) {
        return AjaxResult.success("菜单保存成功！", menuService.saveMenu(menu));
    }

    @DeleteMapping("/menu/{menuId}")
    @PreAuthorize("@ss.hasPermi('system:menu:remove')")
    @Log(title = "菜单管理", businessType = BusinessType.DELETE)
    public AjaxResult deleteMenu(@PathVariable Long menuId) {
        menuService.deleteMenu(menuId);
        return AjaxResult.success("已删除菜单！");
    }

    private String asString(Object obj) {
        return obj != null ? obj.toString() : null;
    }

    private List<Long> parseLongList(Object rawIds) {
        List<Long> ids = new ArrayList<>();
        if (rawIds instanceof List<?>) {
            for (Object idObj : (List<?>) rawIds) {
                if (idObj != null) {
                    String s = idObj.toString().trim();
                    if (!s.isEmpty() && !"null".equalsIgnoreCase(s)) {
                        ids.add(Long.valueOf(s));
                    }
                }
            }
        }
        return ids;
    }
}

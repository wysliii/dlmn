package com.ruoyi.system.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.security.LoginUser;
import com.ruoyi.security.PermissionService;
import com.ruoyi.security.ProjectAccessService;
import com.ruoyi.system.domain.SysMenu;
import com.ruoyi.system.domain.SysRole;
import com.ruoyi.system.service.SysMenuService;
import com.ruoyi.system.service.SysSecurityPolicyService;
import com.ruoyi.system.service.SysUserService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * 若依系统管理控制器：用户管理 + 登录安全策略 + 角色菜单与细粒度项目权限分配 + 菜单权限管理
 */
@RestController
@RequestMapping("/api/system")
public class SysUserController {

    private final SysUserService userService;
    private final SysMenuService menuService;
    private final ProjectAccessService projectAccessService;
    private final SysSecurityPolicyService securityPolicyService;
    private final PermissionService permissionService;

    public SysUserController(
            SysUserService userService,
            SysMenuService menuService,
            ProjectAccessService projectAccessService,
            SysSecurityPolicyService securityPolicyService,
            PermissionService permissionService) {
        this.userService = userService;
        this.menuService = menuService;
        this.projectAccessService = projectAccessService;
        this.securityPolicyService = securityPolicyService;
        this.permissionService = permissionService;
    }

    // ==================== 用户管理 ====================

    @GetMapping("/user/list")
    @PreAuthorize("@ss.hasPermi('system:user:list')")
    public AjaxResult listUsers() {
        return AjaxResult.success(userService.listUsers());
    }

    @GetMapping("/user/page")
    @PreAuthorize("@ss.hasPermi('system:user:list')")
    public AjaxResult queryUsersPage(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String roleKey,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String lockStatus,
            @RequestParam(required = false) String department,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "15") int pageSize) {
        return AjaxResult.success(userService.queryUsersPage(
                keyword, roleKey, status, lockStatus, department, pageNum, pageSize));
    }

    @GetMapping("/user/{userId:\\d+}")
    @PreAuthorize("@ss.hasPermi('system:user:list')")
    public AjaxResult getUserDetail(@PathVariable Long userId) {
        return AjaxResult.success(userService.getUserDetail(userId));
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
        String department = asString(body.get("department"));
        String postName = asString(body.get("postName"));
        String phone = asString(body.get("phone"));
        String email = asString(body.get("email"));
        Date expireTime = parseDate(body.get("accountExpireTime"));
        Boolean mustChangePwd = parseNullableBoolean(body.get("mustChangePwd"));
        String remark = asString(body.get("remark"));
        return AjaxResult.success("新增用户成功！", userService.createUser(
                username, nickName, password, roleKey, dataScope, projectIds,
                department, postName, phone, email, expireTime, mustChangePwd, remark));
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
        String department = body.containsKey("department") ? asString(body.get("department")) : null;
        String postName = body.containsKey("postName") ? asString(body.get("postName")) : null;
        String phone = body.containsKey("phone") ? asString(body.get("phone")) : null;
        String email = body.containsKey("email") ? asString(body.get("email")) : null;
        boolean hasExpireKey = body.containsKey("accountExpireTime");
        Date expireTime = hasExpireKey ? parseDate(body.get("accountExpireTime")) : null;
        boolean clearExpire = hasExpireKey && expireTime == null;
        Boolean mustChangePwd = body.containsKey("mustChangePwd") ? parseNullableBoolean(body.get("mustChangePwd")) : null;
        String remark = asString(body.get("remark"));
        userService.updateUser(
                userId, nickName, status, roleKey, dataScope, projectIds,
                department, postName, phone, email, expireTime, clearExpire, mustChangePwd, remark);
        return AjaxResult.success("用户信息修改成功！");
    }

    @PutMapping("/user/{userId:\\d+}/status")
    @PreAuthorize("@ss.hasPermi('system:user:edit')")
    @Log(title = "用户管理", businessType = BusinessType.UPDATE)
    public AjaxResult updateUserStatus(@PathVariable Long userId, @RequestBody Map<String, Object> body) {
        String status = body != null ? asString(body.get("status")) : null;
        userService.updateUserStatus(userId, status);
        return AjaxResult.success("0".equals(status) ? "已启用该用户账号！" : "已停用该用户账号并强制下线！");
    }

    @PutMapping("/user/resetPwd")
    @PreAuthorize("@ss.hasPermi('system:user:edit')")
    @Log(title = "用户管理", businessType = BusinessType.UPDATE)
    public AjaxResult resetPwd(@RequestBody Map<String, Object> body) {
        Long userId = Long.valueOf(body.get("userId").toString());
        String newPassword = asString(body.get("password"));
        Boolean mustChangePwd = body.containsKey("mustChangePwd") ? parseNullableBoolean(body.get("mustChangePwd")) : null;
        Boolean autoUnlock = body.containsKey("autoUnlock") ? parseNullableBoolean(body.get("autoUnlock")) : Boolean.TRUE;
        userService.resetPassword(userId, newPassword, mustChangePwd, autoUnlock);
        return AjaxResult.success("密码重置成功！");
    }

    @PostMapping("/user/{userId:\\d+}/lock")
    @PreAuthorize("@ss.hasPermi('system:user:edit')")
    @Log(title = "用户管理", businessType = BusinessType.UPDATE)
    public AjaxResult lockUser(@PathVariable Long userId, @RequestBody(required = false) Map<String, Object> body) {
        String lockMode = body != null ? asString(body.get("lockMode")) : "PERMANENT";
        Integer durationMinutes = body != null && body.get("durationMinutes") != null
                ? Integer.valueOf(body.get("durationMinutes").toString())
                : null;
        String reason = body != null ? asString(body.get("reason")) : null;
        userService.lockUserManually(userId, lockMode, durationMinutes, reason);
        return AjaxResult.success("账号已锁定并踢出活跃会话！");
    }

    @PostMapping("/user/{userId:\\d+}/unlock")
    @PreAuthorize("@ss.hasPermi('system:user:edit') or @ss.hasPermi('system:loginlog:unlock')")
    @Log(title = "用户管理", businessType = BusinessType.EXECUTE)
    public AjaxResult unlockUserById(@PathVariable Long userId) {
        boolean hadLock = userService.unlockUserById(userId);
        return AjaxResult.success(hadLock ? "账号锁定已解除！" : "已重置该账号失败次数！");
    }

    @PostMapping("/user/{userId:\\d+}/force-logout")
    @PreAuthorize("@ss.hasPermi('system:user:edit')")
    @Log(title = "用户管理", businessType = BusinessType.EXECUTE)
    public AjaxResult forceLogoutUser(@PathVariable Long userId) {
        userService.forceLogoutUser(userId);
        return AjaxResult.success("已强制吊销该用户的全部在线会话！");
    }

    @PostMapping("/user/batch")
    @PreAuthorize("@ss.hasPermi('system:user:edit') or @ss.hasPermi('system:user:remove') or @ss.hasPermi('system:loginlog:unlock')")
    @Log(title = "用户管理", businessType = BusinessType.UPDATE)
    public AjaxResult batchAction(@RequestBody Map<String, Object> body) {
        String action = body != null ? asString(body.get("action")) : null;
        List<Long> userIds = parseLongList(body != null ? body.get("userIds") : null);
        String normAction = action != null ? action.trim().toUpperCase() : "";
        if ("DELETE".equals(normAction) && !permissionService.hasPermi("system:user:remove")) {
            throw new AccessDeniedException("缺少删除用户权限 (system:user:remove)！");
        }
        if ("UNLOCK".equals(normAction)) {
            if (!permissionService.hasPermi("system:user:edit") && !permissionService.hasPermi("system:loginlog:unlock")) {
                throw new AccessDeniedException("缺少解锁账号权限！");
            }
        } else if (!"DELETE".equals(normAction) && !permissionService.hasPermi("system:user:edit")) {
            throw new AccessDeniedException("缺少用户编辑权限 (system:user:edit)！");
        }
        Map<String, Object> res = userService.batchAction(userIds, normAction);
        int ok = ((Number) res.get("successCount")).intValue();
        int skip = ((Number) res.get("skippedCount")).intValue();
        String msg = skip > 0
                ? ("批量操作完成：成功 " + ok + " 个，跳过 " + skip + " 个")
                : ("批量操作成功，共处理 " + ok + " 个账号！");
        return AjaxResult.success(msg, res);
    }

    @DeleteMapping("/user/{userId}")
    @PreAuthorize("@ss.hasPermi('system:user:remove')")
    @Log(title = "用户管理", businessType = BusinessType.DELETE)
    public AjaxResult deleteUser(@PathVariable Long userId) {
        userService.deleteUser(userId);
        return AjaxResult.success("已删除该用户！");
    }

    // ==================== 登录安全与密码策略 ====================

    @GetMapping("/security-policy")
    @PreAuthorize("@ss.hasPermi('system:user:list') or @ss.hasPermi('system:loginlog:list')")
    public AjaxResult getSecurityPolicy() {
        return AjaxResult.success(securityPolicyService.getPolicyMap());
    }

    @PutMapping("/security-policy")
    @PreAuthorize("@ss.hasPermi('system:user:policy')")
    @Log(title = "安全策略", businessType = BusinessType.UPDATE)
    public AjaxResult saveSecurityPolicy(@RequestBody Map<String, Object> body) {
        Map<String, Object> saved = securityPolicyService.savePolicy(body, currentUsername());
        return AjaxResult.success("登录安全与密码策略保存成功！", saved);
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

    private String currentUsername() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof LoginUser) {
            return ((LoginUser) auth.getPrincipal()).getUsername();
        }
        return auth != null && auth.getName() != null ? auth.getName() : "admin";
    }

    private String asString(Object obj) {
        return obj != null ? obj.toString() : null;
    }

    private Boolean parseNullableBoolean(Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof Boolean) {
            return (Boolean) raw;
        }
        if (raw instanceof Number) {
            return ((Number) raw).intValue() != 0;
        }
        String s = raw.toString().trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) {
            return null;
        }
        return "true".equalsIgnoreCase(s) || "1".equals(s);
    }

    private Date parseDate(Object raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.toString().trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) {
            return null;
        }
        String[] patterns = new String[]{"yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd"};
        for (String p : patterns) {
            try {
                SimpleDateFormat sdf = new SimpleDateFormat(p);
                sdf.setLenient(false);
                Date parsed = sdf.parse(s);
                if ("yyyy-MM-dd".equals(p)) {
                    Calendar cal = Calendar.getInstance();
                    cal.setTime(parsed);
                    cal.set(Calendar.HOUR_OF_DAY, 23);
                    cal.set(Calendar.MINUTE, 59);
                    cal.set(Calendar.SECOND, 59);
                    return cal.getTime();
                }
                return parsed;
            } catch (ParseException ignored) {
            }
        }
        throw new IllegalArgumentException("日期格式不正确，请使用 yyyy-MM-dd HH:mm:ss 或 yyyy-MM-dd！");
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

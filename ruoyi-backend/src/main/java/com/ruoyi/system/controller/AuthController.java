package com.ruoyi.system.controller;

import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.security.JwtTokenService;
import com.ruoyi.security.LoginUser;
import com.ruoyi.system.domain.SysRole;
import com.ruoyi.system.service.SysMenuService;
import com.ruoyi.system.service.SysUserService;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 认证登录、动态菜单路由与个人中心控制器
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final SysUserService userService;
    private final SysMenuService menuService;
    private final JwtTokenService tokenService;

    public AuthController(
            SysUserService userService,
            SysMenuService menuService,
            JwtTokenService tokenService) {
        this.userService = userService;
        this.menuService = menuService;
        this.tokenService = tokenService;
    }

    @PostMapping("/login")
    public AjaxResult login(@RequestBody Map<String, String> body) {
        String username = body.get("username");
        String password = body.get("password");
        LoginUser loginUser = userService.authenticate(username, password);
        String token = tokenService.createToken(loginUser);
        SysRole role = userService.getRoleByUserId(loginUser.getUserId());

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("token", token);
        res.put("user", loginUser.getUser());
        res.put("roleKey", loginUser.getRoleKey());
        res.put("permissions", loginUser.getPermissions());
        res.put("menus", menuService.getDynamicRoutersForRole(role));
        return AjaxResult.success("登录成功！", res);
    }

    @GetMapping("/getInfo")
    public AjaxResult getInfo() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        LoginUser loginUser = (LoginUser) auth.getPrincipal();
        SysRole role = userService.getRoleByUserId(loginUser.getUserId());

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("user", loginUser.getUser());
        res.put("roleKey", loginUser.getRoleKey());
        res.put("permissions", loginUser.getPermissions());
        res.put("menus", menuService.getDynamicRoutersForRole(role));
        return AjaxResult.success(res);
    }

    @PutMapping("/updatePwd")
    public AjaxResult updatePwd(@RequestBody Map<String, String> body) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        LoginUser loginUser = (LoginUser) auth.getPrincipal();
        userService.updateOwnPassword(loginUser.getUserId(), body.get("oldPassword"), body.get("newPassword"));
        return AjaxResult.success("密码修改成功，请妥善保管新密码！");
    }

    @PostMapping("/logout")
    public AjaxResult logout() {
        return AjaxResult.success("已安全退出登录");
    }
}

package com.ruoyi.license;

import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.core.api.CoreRuntime;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 授权状态查询接口（受 SecurityConfig /api/** JWT 认证保护）。
 */
@RestController
@RequestMapping("/api/license")
public class LicenseController {

    private final CoreRuntime coreRuntime;

    public LicenseController(CoreRuntime coreRuntime) {
        this.coreRuntime = coreRuntime;
    }

    @GetMapping("/status")
    public AjaxResult status() {
        return AjaxResult.success(coreRuntime.status());
    }
}

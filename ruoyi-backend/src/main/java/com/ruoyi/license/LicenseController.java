package com.ruoyi.license;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.core.api.CoreRuntime;
import com.ruoyi.core.api.LicenseStatus;
import com.ruoyi.core.api.LoadSimCore;
import com.ruoyi.security.PermissionService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 授权状态查询与管理员在线零重启续期接口（受 SecurityConfig /api/** JWT 认证保护）。
 */
@RestController
@RequestMapping("/api/license")
public class LicenseController {

    private static final int MAX_LICENSE_BYTES = 64 * 1024;

    private static final String[][] MODULE_CATALOG = {
            {"loadsim", "电力负荷模拟", "电力负荷中心 8760 小时时序模拟与精度验证"},
            {"pvstorage", "光储荷联合测算", "光储荷 8760 联合测算、热泵策略与电费测算、项目树级统计汇总"},
            {"rooftop", "屋面光伏容量评估", "混凝土屋面光伏容量 6 步评估"},
            {"pvestimate", "光伏发电量仿真", "光伏发电量 8760h 物理仿真与气象网格"},
            {"retrofit", "改造业务模块", "供暖设计热负荷计算、市政路灯普查台账与微信扫码分享采集"},
            {"ai", "AI 智能能力", "AI 智能能力中心（网关/模型/场景/流式调测）与项目收资 AI 辅助"}
    };

    private final CoreRuntime coreRuntime;
    private final PermissionService permissionService;

    public LicenseController(CoreRuntime coreRuntime, PermissionService permissionService) {
        this.coreRuntime = coreRuntime;
        this.permissionService = permissionService;
    }

    @GetMapping("/status")
    public AjaxResult status() {
        return AjaxResult.success(buildStatusPayload(coreRuntime.status()));
    }

    @PostMapping("/upload")
    @PreAuthorize("@ss.hasRole('admin')")
    @Log(title = "系统授权在线续期", businessType = BusinessType.UPDATE, isSaveRequestData = false)
    public AjaxResult upload(@RequestParam("file") MultipartFile file) {
        if (file == null || file.isEmpty()) {
            return AjaxResult.error(400, "请选择非空的授权文件（.lic 或 .txt）");
        }
        String originalFilename = file.getOriginalFilename();
        if (originalFilename == null || !hasAllowedExtension(originalFilename)) {
            return AjaxResult.error(400, "授权文件仅支持 .lic 或 .txt 格式");
        }
        long size = file.getSize();
        if (size <= 0 || size > MAX_LICENSE_BYTES) {
            return AjaxResult.error(400, "授权文件大小超过限制（最大 64KB）");
        }
        byte[] rawBytes;
        try {
            rawBytes = file.getBytes();
        } catch (IOException ex) {
            return AjaxResult.error(400, "读取授权文件失败，请重新选择上传");
        }
        if (rawBytes.length == 0) {
            return AjaxResult.error(400, "授权文件内容为空");
        }
        if (rawBytes.length > MAX_LICENSE_BYTES) {
            return AjaxResult.error(400, "授权文件大小超过限制（最大 64KB）");
        }
        LicenseStatus newStatus = coreRuntime.reloadFromBytes(rawBytes);
        return AjaxResult.success("授权文件已验证并热更新生效！", buildStatusPayload(newStatus));
    }

    @PostMapping("/renew-text")
    @PreAuthorize("@ss.hasRole('admin')")
    @Log(title = "系统授权文本续期", businessType = BusinessType.UPDATE, isSaveRequestData = false)
    public AjaxResult renewText(@RequestBody(required = false) Map<String, Object> body) {
        Object rawContent = body != null ? body.get("content") : null;
        String content = rawContent != null ? String.valueOf(rawContent).trim() : "";
        if (content.isEmpty()) {
            return AjaxResult.error(400, "请粘贴非空的授权证书文本内容");
        }
        byte[] rawBytes = content.getBytes(StandardCharsets.UTF_8);
        if (rawBytes.length > MAX_LICENSE_BYTES) {
            return AjaxResult.error(400, "授权证书文本大小超过限制（最大 64KB）");
        }
        LicenseStatus newStatus = coreRuntime.reloadFromBytes(rawBytes);
        return AjaxResult.success("授权证书已验证并热更新生效！", buildStatusPayload(newStatus));
    }

    private Map<String, Object> buildStatusPayload(LicenseStatus status) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("licenseId", status.getLicenseId());
        payload.put("deliveryId", status.getDeliveryId());
        payload.put("customer", status.getCustomer());
        payload.put("customerCode", status.getCustomerCode());
        payload.put("kid", status.getKid());
        payload.put("features", status.getFeatures());
        payload.put("issuedAt", status.getIssuedAt());
        payload.put("notBefore", status.getNotBefore());
        payload.put("expireAt", status.getExpireAt());
        payload.put("graceDays", status.getGraceDays());
        payload.put("remainingDays", status.getRemainingDays());
        payload.put("inGrace", status.isInGrace());
        payload.put("graceRemainingDays", status.getGraceRemainingDays());
        payload.put("bindMode", status.getBindMode());
        payload.put("coreMajor", status.getCoreMajor());
        payload.put("modules", buildModuleMatrix(status.getFeatures()));

        boolean canManage = permissionService.hasRole("admin");
        payload.put("canManage", canManage);
        if (canManage) {
            payload.put("fingerprints", LoadSimCore.collectFingerprints());
            payload.put("onlineRenewSupported", coreRuntime.isLicenseFileWritable());
        }
        return payload;
    }

    private List<Map<String, Object>> buildModuleMatrix(Set<String> features) {
        Set<String> normalized = features == null ? Collections.emptySet() : new LinkedHashSet<>();
        if (features != null) {
            for (String feature : features) {
                if (feature != null) {
                    normalized.add(feature.trim().toLowerCase(Locale.ROOT));
                }
            }
        }
        List<Map<String, Object>> modules = new ArrayList<>(MODULE_CATALOG.length);
        for (String[] def : MODULE_CATALOG) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("code", def[0]);
            item.put("name", def[1]);
            item.put("description", def[2]);
            item.put("authorized", normalized.contains(def[0]));
            modules.add(item);
        }
        return modules;
    }

    private static boolean hasAllowedExtension(String filename) {
        String lower = filename.trim().toLowerCase(Locale.ROOT);
        return lower.endsWith(".lic") || lower.endsWith(".txt");
    }
}

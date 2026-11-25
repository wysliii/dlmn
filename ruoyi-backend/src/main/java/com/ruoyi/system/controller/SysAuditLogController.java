package com.ruoyi.system.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.system.domain.SysOperLog;
import com.ruoyi.system.service.SysAuditLogService;
import com.ruoyi.system.service.SysSecurityPolicyService;
import com.ruoyi.system.service.SysUserService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * 系统登录日志与操作日志审计管理控制器
 */
@RestController
@RequestMapping("/api/system")
public class SysAuditLogController {

    private final SysAuditLogService auditLogService;
    private final SysUserService userService;
    private final SysSecurityPolicyService securityPolicyService;

    public SysAuditLogController(
            SysAuditLogService auditLogService,
            SysUserService userService,
            SysSecurityPolicyService securityPolicyService) {
        this.auditLogService = auditLogService;
        this.userService = userService;
        this.securityPolicyService = securityPolicyService;
    }

    // ==================== 登录日志管理 ====================

    @GetMapping("/loginlog/list")
    @PreAuthorize("@ss.hasPermi('system:loginlog:list')")
    public AjaxResult listLoginLogs(
            @RequestParam(required = false) String userName,
            @RequestParam(required = false) String ipaddr,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String loginType,
            @RequestParam(required = false) String beginTime,
            @RequestParam(required = false) String endTime,
            @RequestParam(defaultValue = "false") Boolean includeArchived,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        Map<String, Object> data = auditLogService.queryLoginLogs(
                userName, ipaddr, status, loginType, beginTime, endTime, includeArchived, pageNum, pageSize);
        @SuppressWarnings("unchecked")
        Map<String, Object> stats = (Map<String, Object>) data.get("stats");
        if (stats != null) {
            stats.put("lockedUsers", userService.getLockedUsersRemainingSeconds());
            stats.put("securityPolicy", securityPolicyService.getPolicyMap());
        }
        return AjaxResult.success(data);
    }

    @GetMapping("/loginlog/export")
    @PreAuthorize("@ss.hasPermi('system:loginlog:export')")
    @Log(title = "登录日志", businessType = BusinessType.EXPORT, isSaveResponseData = false)
    public ResponseEntity<byte[]> exportLoginLogs(
            @RequestParam(required = false) String userName,
            @RequestParam(required = false) String ipaddr,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String loginType,
            @RequestParam(required = false) String beginTime,
            @RequestParam(required = false) String endTime) throws Exception {
        byte[] bytes = auditLogService.exportLoginLogsExcel(userName, ipaddr, status, loginType, beginTime, endTime);
        return buildExcelResponse(bytes, "系统登录审计日志.xlsx");
    }

    @DeleteMapping("/loginlog/{infoIds:[0-9,]+}")
    @PreAuthorize("@ss.hasPermi('system:loginlog:remove')")
    @Log(title = "登录日志", businessType = BusinessType.DELETE)
    public AjaxResult deleteLoginLogs(@PathVariable String infoIds) {
        List<Long> ids = parseIds(infoIds);
        int count = auditLogService.deleteLoginLogs(ids);
        return AjaxResult.success("已逻辑删除 " + count + " 条登录日志！", count);
    }

    @DeleteMapping("/loginlog/clean")
    @PreAuthorize("@ss.hasPermi('system:loginlog:remove')")
    @Log(title = "登录日志", businessType = BusinessType.CLEAN)
    public AjaxResult cleanLoginLogs() {
        int count = auditLogService.cleanLoginLogs();
        return AjaxResult.success("已清空登录日志视图（共归档 " + count + " 条记录）！", count);
    }

    @PostMapping("/loginlog/unlock")
    @PreAuthorize("@ss.hasPermi('system:loginlog:unlock')")
    @Log(title = "登录日志", businessType = BusinessType.EXECUTE)
    public AjaxResult unlockUser(@RequestBody Map<String, String> body) {
        String userName = body != null ? body.get("userName") : null;
        boolean hadLock = userService.unlockUser(userName);
        String msg = hadLock
                ? ("已成功解除账号 [" + userName.trim() + "] 的登录锁定！")
                : ("已重置账号 [" + userName.trim() + "] 的失败重试计数！");
        return AjaxResult.success(msg);
    }

    // ==================== 操作日志管理 ====================

    @GetMapping("/operlog/list")
    @PreAuthorize("@ss.hasPermi('system:operlog:list')")
    public AjaxResult listOperLogs(
            @RequestParam(required = false) String title,
            @RequestParam(required = false) String operName,
            @RequestParam(required = false) Integer businessType,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) Long projectId,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String beginTime,
            @RequestParam(required = false) String endTime,
            @RequestParam(defaultValue = "false") Boolean includeArchived,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        return AjaxResult.success(auditLogService.queryOperLogs(
                title, operName, businessType, status, projectId, keyword, beginTime, endTime, includeArchived, pageNum, pageSize));
    }

    @GetMapping("/operlog/{operId:\\d+}")
    @PreAuthorize("@ss.hasPermi('system:operlog:list')")
    public AjaxResult getOperLogDetail(
            @PathVariable Long operId,
            @RequestParam(defaultValue = "false") Boolean includeArchived) {
        SysOperLog detail = auditLogService.getOperLogById(operId, includeArchived);
        return detail != null ? AjaxResult.success(detail) : AjaxResult.error("未找到对应的操作日志记录！");
    }

    @GetMapping("/operlog/export")
    @PreAuthorize("@ss.hasPermi('system:operlog:export')")
    @Log(title = "操作日志", businessType = BusinessType.EXPORT, isSaveResponseData = false)
    public ResponseEntity<byte[]> exportOperLogs(
            @RequestParam(required = false) String title,
            @RequestParam(required = false) String operName,
            @RequestParam(required = false) Integer businessType,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) Long projectId,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String beginTime,
            @RequestParam(required = false) String endTime) throws Exception {
        byte[] bytes = auditLogService.exportOperLogsExcel(
                title, operName, businessType, status, projectId, keyword, beginTime, endTime);
        return buildExcelResponse(bytes, "系统操作审计日志.xlsx");
    }

    @DeleteMapping("/operlog/{operIds:[0-9,]+}")
    @PreAuthorize("@ss.hasPermi('system:operlog:remove')")
    @Log(title = "操作日志", businessType = BusinessType.DELETE)
    public AjaxResult deleteOperLogs(@PathVariable String operIds) {
        List<Long> ids = parseIds(operIds);
        int count = auditLogService.deleteOperLogs(ids);
        return AjaxResult.success("已逻辑删除 " + count + " 条操作日志！", count);
    }

    @DeleteMapping("/operlog/clean")
    @PreAuthorize("@ss.hasPermi('system:operlog:remove')")
    @Log(title = "操作日志", businessType = BusinessType.CLEAN)
    public AjaxResult cleanOperLogs() {
        int count = auditLogService.cleanOperLogs();
        return AjaxResult.success("已清空操作日志视图（共归档 " + count + " 条记录）！", count);
    }

    private List<Long> parseIds(String rawIds) {
        List<Long> ids = new ArrayList<>();
        if (rawIds == null || rawIds.trim().isEmpty()) {
            return ids;
        }
        for (String part : rawIds.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                ids.add(Long.valueOf(trimmed));
            }
        }
        return ids;
    }

    private ResponseEntity<byte[]> buildExcelResponse(byte[] bytes, String rawFileName) throws Exception {
        String encoded = URLEncoder.encode(rawFileName, StandardCharsets.UTF_8.name()).replaceAll("\\+", "%20");
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
        headers.set(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encoded);
        return ResponseEntity.ok().headers(headers).body(bytes);
    }
}

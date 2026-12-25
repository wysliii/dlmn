package com.ruoyi.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.common.enums.OperatorType;
import com.ruoyi.common.utils.ClientInfoUtils;
import com.ruoyi.license.ExcelWatermarkHelper;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.mapper.LoadProjectMapper;
import com.ruoyi.security.AuditRequestCachingFilter;
import com.ruoyi.security.LoginUser;
import com.ruoyi.security.PermissionService;
import com.ruoyi.security.ProjectAccessService;
import com.ruoyi.system.domain.SysLogininfor;
import com.ruoyi.system.domain.SysOperLog;
import com.ruoyi.system.mapper.SysLogininforMapper;
import com.ruoyi.system.mapper.SysOperLogMapper;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.ContentCachingRequestWrapper;

import jakarta.servlet.http.HttpServletRequest;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 系统登录日志与操作日志审计管理服务
 */
@Service
public class SysAuditLogService {

    private static final Logger log = LoggerFactory.getLogger(SysAuditLogService.class);
    private static final int MAX_EXPORT_ROWS = 10000;
    private static final long STATS_CACHE_TTL_MS = 15_000L;
    private static final DateTimeFormatter DATETIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final Set<String> SENSITIVE_KEYS = new HashSet<>(Arrays.asList(
            "password", "oldpassword", "newpassword", "confirmpassword",
            "pwd", "secret", "token", "authorization",
            "amapkey", "amapsecuritycode", "securityjscode"
    ));

    private final SysLogininforMapper logininforMapper;
    private final SysOperLogMapper operLogMapper;
    private final LoadProjectMapper projectMapper;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate requiresNewTxTemplate;

    @Autowired(required = false)
    private ProjectAccessService projectAccessService;

    @Autowired(required = false)
    private PermissionService permissionService;

    private volatile CachedStats loginStatsCache;
    private volatile CachedStats operStatsCache;

    private static final class CachedStats {
        final Map<String, Object> data;
        final long expiresAt;

        CachedStats(Map<String, Object> data, long expiresAt) {
            this.data = data;
            this.expiresAt = expiresAt;
        }
    }

    public SysAuditLogService(
            SysLogininforMapper logininforMapper,
            SysOperLogMapper operLogMapper,
            LoadProjectMapper projectMapper,
            PlatformTransactionManager transactionManager,
            ObjectMapper objectMapper) {
        this.logininforMapper = logininforMapper;
        this.operLogMapper = operLogMapper;
        this.projectMapper = projectMapper;
        this.objectMapper = objectMapper;
        this.requiresNewTxTemplate = new TransactionTemplate(transactionManager);
        this.requiresNewTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    // ==================== 写入审计日志 ====================

    public void recordLoginEvent(
            String userName,
            String nickName,
            String roleKey,
            String loginType,
            String status,
            String msg,
            HttpServletRequest request) {
        try {
            String ip = ClientInfoUtils.getClientIp(request);
            String ua = ClientInfoUtils.getUserAgent(request);

            SysLogininfor info = new SysLogininfor();
            info.setUserName(ClientInfoUtils.truncate(userName != null ? userName.trim() : "", 64));
            info.setNickName(ClientInfoUtils.truncate(nickName != null ? nickName : "", 64));
            info.setRoleKey(ClientInfoUtils.truncate(roleKey != null ? roleKey : "", 64));
            info.setIpaddr(ip);
            info.setLoginLocation(ClientInfoUtils.resolveLocation(ip));
            info.setBrowser(ClientInfoUtils.parseBrowser(ua));
            info.setOs(ClientInfoUtils.parseOs(ua));
            info.setUserAgent(ua);
            info.setLoginType(loginType != null ? loginType : "LOGIN");
            info.setStatus(status != null ? status : "0");
            info.setMsg(ClientInfoUtils.truncate(msg != null ? msg : "", 500));
            info.setLoginTime(new Date((System.currentTimeMillis() / 1000L) * 1000L));
            info.setDelFlag("0");
            requiresNewTxTemplate.executeWithoutResult(txStatus -> logininforMapper.insert(info));
            loginStatsCache = null;
        } catch (Exception e) {
            log.warn("记录登录审计日志失败: {}", e.getMessage());
        }
    }

    public void recordOperLog(SysOperLog operLog) {
        try {
            if (operLog == null) {
                return;
            }
            operLog.setTitle(ClientInfoUtils.truncate(nonNull(operLog.getTitle()), 64));
            operLog.setMethod(ClientInfoUtils.truncate(nonNull(operLog.getMethod()), 200));
            operLog.setRequestMethod(ClientInfoUtils.truncate(nonNull(operLog.getRequestMethod()), 16));
            operLog.setOperName(ClientInfoUtils.truncate(nonNull(operLog.getOperName()), 64));
            operLog.setOperNickName(ClientInfoUtils.truncate(nonNull(operLog.getOperNickName()), 64));
            operLog.setRoleKey(ClientInfoUtils.truncate(nonNull(operLog.getRoleKey()), 64));
            operLog.setOperUrl(ClientInfoUtils.truncate(nonNull(operLog.getOperUrl()), 255));
            operLog.setOperIp(ClientInfoUtils.truncate(nonNull(operLog.getOperIp()), 128));
            operLog.setOperLocation(ClientInfoUtils.truncate(nonNull(operLog.getOperLocation()), 255));
            operLog.setBrowser(ClientInfoUtils.truncate(nonNull(operLog.getBrowser()), 128));
            operLog.setOs(ClientInfoUtils.truncate(nonNull(operLog.getOs()), 128));
            operLog.setErrorMsg(ClientInfoUtils.truncate(nonNull(operLog.getErrorMsg()), 2000));
            if (operLog.getOperParam() != null) {
                operLog.setOperParam(ClientInfoUtils.truncate(operLog.getOperParam(), 8000));
            }
            if (operLog.getJsonResult() != null) {
                operLog.setJsonResult(ClientInfoUtils.truncate(operLog.getJsonResult(), 8000));
            }
            Date ts = operLog.getOperTime() != null ? operLog.getOperTime() : new Date();
            operLog.setOperTime(new Date((ts.getTime() / 1000L) * 1000L));
            if (operLog.getCostTime() == null) {
                operLog.setCostTime(0L);
            }
            if (operLog.getOperatorType() == null) {
                operLog.setOperatorType(OperatorType.MANAGE.getCode());
            }
            if (operLog.getBusinessType() == null) {
                operLog.setBusinessType(BusinessType.OTHER.getCode());
            }
            if (operLog.getStatus() == null) {
                operLog.setStatus(0);
            }
            if (operLog.getProjectId() != null && operLog.getProjectId() > 0L
                    && (operLog.getProjectName() == null || operLog.getProjectName().trim().isEmpty())) {
                try {
                    String pn = operLogMapper.selectProjectNameRaw(operLog.getProjectId());
                    if (pn != null && !pn.trim().isEmpty()) {
                        operLog.setProjectName(ClientInfoUtils.truncate(pn.trim(), 128));
                    }
                } catch (Exception ignored) {
                }
            }
            operLog.setDelFlag("0");
            operLog.setRecordHash(computeRecordHash(operLog));
            requiresNewTxTemplate.executeWithoutResult(txStatus -> operLogMapper.insert(operLog));
            operStatsCache = null;
        } catch (Exception e) {
            log.warn("记录操作审计日志失败: {}", e.getMessage());
        }
    }

    public void recordAccessDenied(HttpServletRequest request, String errorMsg) {
        try {
            if (request == null) {
                return;
            }
            SysOperLog op = new SysOperLog();
            op.setTitle("权限拦截");
            op.setBusinessType(BusinessType.OTHER.getCode());
            op.setOperatorType(OperatorType.MANAGE.getCode());
            Object attrMethod = request.getAttribute("audit.method");
            op.setMethod(attrMethod != null ? String.valueOf(attrMethod) : "AccessControl");
            op.setRequestMethod(request.getMethod());
            op.setOperUrl(request.getRequestURI());

            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.getPrincipal() instanceof LoginUser) {
                LoginUser lu = (LoginUser) auth.getPrincipal();
                op.setOperName(lu.getUsername());
                op.setOperNickName(lu.getUser() != null ? lu.getUser().getNickName() : "");
                op.setRoleKey(lu.getRoleKey());
            } else if (auth != null) {
                op.setOperName(auth.getName());
            } else {
                op.setOperName("anonymous");
            }

            Map<String, Object> cachedBodyMap = extractCachedJsonBodyMap(request);
            Long pid = extractProjectIdFromDeniedRequest(request, cachedBodyMap);
            op.setProjectId(pid);

            Object attrParam = request.getAttribute("audit.operParam");
            if (attrParam instanceof String && !((String) attrParam).trim().isEmpty()) {
                op.setOperParam((String) attrParam);
            } else {
                String fallbackParam = buildDeniedOperParam(request, cachedBodyMap);
                if (fallbackParam != null && !fallbackParam.isEmpty()) {
                    op.setOperParam(fallbackParam);
                }
            }

            long cost = 0L;
            Object attrStart = request.getAttribute("audit.costStartTime");
            if (attrStart instanceof Number) {
                cost = Math.max(0L, System.currentTimeMillis() - ((Number) attrStart).longValue());
            }

            String ip = ClientInfoUtils.getClientIp(request);
            String ua = ClientInfoUtils.getUserAgent(request);
            op.setOperIp(ip);
            op.setOperLocation(ClientInfoUtils.resolveLocation(ip));
            op.setBrowser(ClientInfoUtils.parseBrowser(ua));
            op.setOs(ClientInfoUtils.parseOs(ua));
            op.setStatus(1);
            op.setErrorMsg(errorMsg != null ? errorMsg : "权限不足，访问被拒绝");
            op.setOperTime(new Date((System.currentTimeMillis() / 1000L) * 1000L));
            op.setCostTime(cost);
            recordOperLog(op);
        } catch (Exception e) {
            log.warn("记录越权拦截日志失败: {}", e.getMessage());
        }
    }

    // ==================== 登录日志查询、统计、导出与删除 ====================

    public Map<String, Object> queryLoginLogs(
            String userName,
            String ipaddr,
            String status,
            String loginType,
            String beginTime,
            String endTime,
            int pageNum,
            int pageSize) {
        return queryLoginLogs(userName, ipaddr, status, loginType, beginTime, endTime, false, pageNum, pageSize);
    }

    public Map<String, Object> queryLoginLogs(
            String userName,
            String ipaddr,
            String status,
            String loginType,
            String beginTime,
            String endTime,
            Boolean includeArchived,
            int pageNum,
            int pageSize) {

        boolean archived = Boolean.TRUE.equals(includeArchived);
        if (archived) {
            checkCanViewArchived("system:loginlog:remove", "仅系统管理员或安全审计员可查看已归档登录日志！");
        }
        int safePage = Math.max(1, pageNum);
        int safeSize = Math.min(200, Math.max(1, pageSize));
        int offset = (safePage - 1) * safeSize;

        Date start = parseDateTimeBound(beginTime, false);
        Date end = parseDateTimeBound(endTime, true);
        String cleanUser = trimOrNull(userName);
        String cleanIp = trimOrNull(ipaddr);
        String cleanStatus = trimOrNull(status);
        String cleanLoginType = hasText(loginType) ? loginType.trim().toUpperCase(Locale.ROOT) : null;

        long total = logininforMapper.countLoginLogsCustom(
                cleanUser, cleanIp, cleanStatus, cleanLoginType, start, end, archived);
        List<SysLogininfor> rows = total > 0
                ? logininforMapper.selectLoginLogsCustom(
                        cleanUser, cleanIp, cleanStatus, cleanLoginType, start, end, archived, safeSize, offset)
                : Collections.emptyList();

        Map<String, Object> stats = buildLoginStats();

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("total", total);
        res.put("pageNum", safePage);
        res.put("pageSize", safeSize);
        res.put("rows", rows);
        res.put("stats", stats);
        return res;
    }

    private Map<String, Object> buildLoginStats() {
        CachedStats cached = loginStatsCache;
        long now = System.currentTimeMillis();
        if (cached != null && now < cached.expiresAt) {
            return new LinkedHashMap<>(cached.data);
        }
        Date todayStart = Date.from(LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant());
        Map<String, Object> row = logininforMapper.selectLoginStatsSummary(todayStart);

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalCount", getMapLong(row, "totalCount"));
        stats.put("successCount", getMapLong(row, "successCount"));
        stats.put("failCount", getMapLong(row, "failCount"));
        stats.put("todayCount", getMapLong(row, "todayCount"));
        loginStatsCache = new CachedStats(Collections.unmodifiableMap(new LinkedHashMap<>(stats)), now + STATS_CACHE_TTL_MS);
        return stats;
    }

    @Transactional(rollbackFor = Exception.class)
    public int deleteLoginLogs(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        int rows = logininforMapper.deleteByIds(ids);
        loginStatsCache = null;
        return rows;
    }

    @Transactional(rollbackFor = Exception.class)
    public int cleanLoginLogs() {
        int rows = logininforMapper.delete(new LambdaQueryWrapper<>());
        loginStatsCache = null;
        return rows;
    }

    public byte[] exportLoginLogsExcel(
            String userName,
            String ipaddr,
            String status,
            String loginType,
            String beginTime,
            String endTime) throws Exception {

        LambdaQueryWrapper<SysLogininfor> wrapper = buildLoginFilterWrapper(
                userName, ipaddr, status, loginType, beginTime, endTime);
        wrapper.orderByDesc(SysLogininfor::getInfoId).last("LIMIT " + MAX_EXPORT_ROWS);
        List<SysLogininfor> list = logininforMapper.selectList(wrapper);

        String[] headers = {"日志ID", "用户账号", "用户昵称", "角色标识", "事件类型", "登录状态", "IP地址", "登录地点", "浏览器", "操作系统", "提示消息", "访问时间"};
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");

        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("系统登录审计日志");
            CellStyle headerStyle = createHeaderStyle(wb);
            Row headerRow = sheet.createRow(0);
            for (int i = 0; i < headers.length; i++) {
                Cell cell = headerRow.createCell(i);
                cell.setCellValue(headers[i]);
                cell.setCellStyle(headerStyle);
                sheet.setColumnWidth(i, (i >= 10 ? 28 : 18) * 256);
            }

            int r = 1;
            for (SysLogininfor item : list) {
                Row row = sheet.createRow(r++);
                row.createCell(0).setCellValue(item.getInfoId() != null ? item.getInfoId() : 0L);
                row.createCell(1).setCellValue(sanitizeExcelCell(nonNull(item.getUserName())));
                row.createCell(2).setCellValue(sanitizeExcelCell(nonNull(item.getNickName())));
                row.createCell(3).setCellValue(sanitizeExcelCell(nonNull(item.getRoleKey())));
                row.createCell(4).setCellValue("LOGOUT".equalsIgnoreCase(item.getLoginType()) ? "安全退出" : "账号登录");
                row.createCell(5).setCellValue("0".equals(item.getStatus()) ? "成功" : "失败");
                row.createCell(6).setCellValue(sanitizeExcelCell(nonNull(item.getIpaddr())));
                row.createCell(7).setCellValue(sanitizeExcelCell(nonNull(item.getLoginLocation())));
                row.createCell(8).setCellValue(sanitizeExcelCell(nonNull(item.getBrowser())));
                row.createCell(9).setCellValue(sanitizeExcelCell(nonNull(item.getOs())));
                row.createCell(10).setCellValue(sanitizeExcelCell(nonNull(item.getMsg())));
                row.createCell(11).setCellValue(item.getLoginTime() != null ? sdf.format(item.getLoginTime()) : "");
            }

            ExcelWatermarkHelper.apply(wb, null);
            wb.write(out);
            return out.toByteArray();
        }
    }

    // ==================== 操作日志查询、统计、导出与删除 ====================

    public Map<String, Object> queryOperLogs(
            String title,
            String operName,
            Integer businessType,
            Integer status,
            Long projectId,
            String keyword,
            String beginTime,
            String endTime,
            int pageNum,
            int pageSize) {
        return queryOperLogs(title, operName, businessType, status, projectId, keyword, beginTime, endTime, false, pageNum, pageSize);
    }

    public Map<String, Object> queryOperLogs(
            String title,
            String operName,
            Integer businessType,
            Integer status,
            Long projectId,
            String keyword,
            String beginTime,
            String endTime,
            Boolean includeArchived,
            int pageNum,
            int pageSize) {

        boolean archived = Boolean.TRUE.equals(includeArchived);
        if (archived) {
            checkCanViewArchived("system:operlog:remove", "仅系统管理员或安全审计员可查看已归档操作日志！");
        }
        int safePage = Math.max(1, pageNum);
        int safeSize = Math.min(200, Math.max(1, pageSize));
        int offset = (safePage - 1) * safeSize;

        Date start = parseDateTimeBound(beginTime, false);
        Date end = parseDateTimeBound(endTime, true);
        ProjectScopeFilter scopeFilter = resolveOperLogProjectFilter(projectId);

        long total = operLogMapper.countOperLogsCustom(
                trimOrNull(title), trimOrNull(operName), businessType, status,
                scopeFilter.projectIds, scopeFilter.emptyProjectScope, trimOrNull(keyword),
                start, end, archived);
        List<SysOperLog> rows = total > 0
                ? operLogMapper.selectOperLogsCustom(
                        trimOrNull(title), trimOrNull(operName), businessType, status,
                        scopeFilter.projectIds, scopeFilter.emptyProjectScope, trimOrNull(keyword),
                        start, end, archived, safeSize, offset)
                : Collections.emptyList();
        enrichOperLogRows(rows);

        Map<String, Object> stats = buildOperStats();

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("total", total);
        res.put("pageNum", safePage);
        res.put("pageSize", safeSize);
        res.put("rows", rows);
        res.put("stats", stats);
        return res;
    }

    public SysOperLog getOperLogById(Long operId) {
        return getOperLogById(operId, false);
    }

    public SysOperLog getOperLogById(Long operId, Boolean includeArchived) {
        if (operId == null) {
            return null;
        }
        boolean archived = Boolean.TRUE.equals(includeArchived);
        if (archived) {
            checkCanViewArchived("system:operlog:remove", "仅系统管理员或安全审计员可查看已归档操作日志详情！");
        }
        SysOperLog entity = archived
                ? operLogMapper.selectByIdIncludeArchived(operId)
                : operLogMapper.selectById(operId);
        if (entity != null) {
            if (projectAccessService != null && !projectAccessService.isUnrestricted()) {
                if (entity.getProjectId() == null || !projectAccessService.canAccessProject(entity.getProjectId())) {
                    throw new AccessDeniedException("当前账号无权查看非授权项目的操作日志详情！");
                }
            }
            enrichOperLogRows(Collections.singletonList(entity));
        }
        return entity;
    }

    private Map<String, Object> buildOperStats() {
        CachedStats cached = operStatsCache;
        long now = System.currentTimeMillis();
        if (cached != null && now < cached.expiresAt) {
            return new LinkedHashMap<>(cached.data);
        }
        Date todayStart = Date.from(LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant());
        Map<String, Object> row = operLogMapper.selectOperStatsSummary(todayStart);

        double avgCost = Math.round(getMapDouble(row, "avgCost") * 10.0) / 10.0;

        Set<String> moduleSet = new LinkedHashSet<>(Arrays.asList(
                "负荷项目管理", "项目树级统计", "原始负荷导入", "手动单日负荷", "同一时刻负荷累加",
                "数据质量检查", "8760时序模拟", "工作日历配置", "屋面光伏评估",
                "光储荷测算", "组态画布中心", "项目收资", "地图管理",
                "路灯普查", "路灯配电箱", "路灯路段", "路灯灯杆",
                "路灯普查审核转正", "路灯扫码外链配置", "路灯Excel台账导出",
                "用户管理", "角色管理", "菜单管理",
                "个人中心", "登录日志", "操作日志", "权限拦截"
        ));
        try {
            List<Map<String, Object>> modMaps = operLogMapper.selectMaps(
                    new QueryWrapper<SysOperLog>()
                            .select("DISTINCT title AS title")
                            .eq("del_flag", "0"));
            for (Map<String, Object> m : modMaps) {
                Object titleVal = getMapValIgnoreCase(m, "title");
                if (titleVal != null) {
                    String t = titleVal.toString().trim();
                    if (!t.isEmpty()) {
                        moduleSet.add(t);
                    }
                }
            }
        } catch (Exception ignored) {
        }

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalCount", getMapLong(row, "totalCount"));
        stats.put("successCount", getMapLong(row, "successCount"));
        stats.put("failCount", getMapLong(row, "failCount"));
        stats.put("todayCount", getMapLong(row, "todayCount"));
        stats.put("avgCostTimeMs", avgCost);
        stats.put("moduleOptions", new ArrayList<>(moduleSet));
        operStatsCache = new CachedStats(Collections.unmodifiableMap(new LinkedHashMap<>(stats)), now + STATS_CACHE_TTL_MS);
        return stats;
    }

    @Transactional(rollbackFor = Exception.class)
    public int deleteOperLogs(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        int rows = operLogMapper.deleteByIds(ids);
        operStatsCache = null;
        return rows;
    }

    @Transactional(rollbackFor = Exception.class)
    public int cleanOperLogs() {
        int rows = operLogMapper.delete(new LambdaQueryWrapper<>());
        operStatsCache = null;
        return rows;
    }

    public byte[] exportOperLogsExcel(
            String title,
            String operName,
            Integer businessType,
            Integer status,
            Long projectId,
            String keyword,
            String beginTime,
            String endTime) throws Exception {

        Date start = parseDateTimeBound(beginTime, false);
        Date end = parseDateTimeBound(endTime, true);
        ProjectScopeFilter scopeFilter = resolveOperLogProjectFilter(projectId);
        List<SysOperLog> list = operLogMapper.selectOperLogsCustom(
                trimOrNull(title), trimOrNull(operName), businessType, status,
                scopeFilter.projectIds, scopeFilter.emptyProjectScope, trimOrNull(keyword),
                start, end, false, MAX_EXPORT_ROWS, 0);
        enrichOperLogRows(list);

        String[] headers = {
                "日志ID", "系统模块", "业务类型", "请求方式", "请求地址",
                "操作账号", "操作昵称", "角色", "关联项目", "主机IP", "操作地点",
                "操作状态", "耗时(ms)", "操作时间", "完整性校验", "请求参数", "返回/异常信息"
        };
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");

        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("系统操作审计日志");
            CellStyle headerStyle = createHeaderStyle(wb);
            Row headerRow = sheet.createRow(0);
            for (int i = 0; i < headers.length; i++) {
                Cell cell = headerRow.createCell(i);
                cell.setCellValue(headers[i]);
                cell.setCellStyle(headerStyle);
                sheet.setColumnWidth(i, (i >= 15 ? 36 : (i == 4 || i == 8 ? 24 : 16)) * 256);
            }

            int r = 1;
            for (SysOperLog item : list) {
                Row row = sheet.createRow(r++);
                row.createCell(0).setCellValue(item.getOperId() != null ? item.getOperId() : 0L);
                row.createCell(1).setCellValue(sanitizeExcelCell(nonNull(item.getTitle())));
                row.createCell(2).setCellValue(sanitizeExcelCell(nonNull(item.getBusinessTypeLabel())));
                row.createCell(3).setCellValue(sanitizeExcelCell(nonNull(item.getRequestMethod())));
                row.createCell(4).setCellValue(sanitizeExcelCell(nonNull(item.getOperUrl())));
                row.createCell(5).setCellValue(sanitizeExcelCell(nonNull(item.getOperName())));
                row.createCell(6).setCellValue(sanitizeExcelCell(nonNull(item.getOperNickName())));
                row.createCell(7).setCellValue(sanitizeExcelCell(nonNull(item.getRoleKey())));
                row.createCell(8).setCellValue(sanitizeExcelCell(nonNull(item.getProjectName())));
                row.createCell(9).setCellValue(sanitizeExcelCell(nonNull(item.getOperIp())));
                row.createCell(10).setCellValue(sanitizeExcelCell(nonNull(item.getOperLocation())));
                row.createCell(11).setCellValue(Objects.equals(item.getStatus(), 0) ? "正常" : "异常");
                row.createCell(12).setCellValue(item.getCostTime() != null ? item.getCostTime() : 0L);
                row.createCell(13).setCellValue(item.getOperTime() != null ? sdf.format(item.getOperTime()) : "");
                String hashStatus = item.getHashVerified() == null ? "历史记录" : (item.getHashVerified() ? "已通过SHA256" : "校验异常");
                row.createCell(14).setCellValue(hashStatus);
                row.createCell(15).setCellValue(sanitizeExcelCell(ClientInfoUtils.truncate(nonNull(item.getOperParam()), 1000)));
                String resultOrErr = Objects.equals(item.getStatus(), 1) && item.getErrorMsg() != null && !item.getErrorMsg().isEmpty()
                        ? item.getErrorMsg()
                        : nonNull(item.getJsonResult());
                row.createCell(16).setCellValue(sanitizeExcelCell(ClientInfoUtils.truncate(resultOrErr, 1000)));
            }

            ExcelWatermarkHelper.apply(wb, null);
            wb.write(out);
            return out.toByteArray();
        }
    }

    // ==================== 辅助方法 ====================

    private LambdaQueryWrapper<SysLogininfor> buildLoginFilterWrapper(
            String userName, String ipaddr, String status, String loginType, String beginTime, String endTime) {
        LambdaQueryWrapper<SysLogininfor> w = new LambdaQueryWrapper<>();
        if (hasText(userName)) {
            String kw = userName.trim();
            w.and(q -> q.like(SysLogininfor::getUserName, kw).or().like(SysLogininfor::getNickName, kw));
        }
        if (hasText(ipaddr)) {
            w.like(SysLogininfor::getIpaddr, ipaddr.trim());
        }
        if (hasText(status)) {
            w.eq(SysLogininfor::getStatus, status.trim());
        }
        if (hasText(loginType)) {
            w.eq(SysLogininfor::getLoginType, loginType.trim().toUpperCase());
        }
        Date start = parseDateTimeBound(beginTime, false);
        Date end = parseDateTimeBound(endTime, true);
        if (start != null) {
            w.ge(SysLogininfor::getLoginTime, start);
        }
        if (end != null) {
            w.le(SysLogininfor::getLoginTime, end);
        }
        return w;
    }

    private LambdaQueryWrapper<SysOperLog> buildOperFilterWrapper(
            String title, String operName, Integer businessType, Integer status,
            Long projectId, String keyword, String beginTime, String endTime) {
        LambdaQueryWrapper<SysOperLog> w = new LambdaQueryWrapper<>();
        if (hasText(title)) {
            w.like(SysOperLog::getTitle, title.trim());
        }
        if (hasText(operName)) {
            String kw = operName.trim();
            w.and(q -> q.like(SysOperLog::getOperName, kw).or().like(SysOperLog::getOperNickName, kw));
        }
        if (businessType != null) {
            w.eq(SysOperLog::getBusinessType, businessType);
        }
        if (status != null) {
            w.eq(SysOperLog::getStatus, status);
        }
        if (projectId != null) {
            w.eq(SysOperLog::getProjectId, projectId);
        }
        if (hasText(keyword)) {
            String kw = keyword.trim();
            w.and(q -> q.like(SysOperLog::getOperUrl, kw)
                    .or().like(SysOperLog::getMethod, kw)
                    .or().like(SysOperLog::getOperParam, kw)
                    .or().like(SysOperLog::getErrorMsg, kw));
        }
        Date start = parseDateTimeBound(beginTime, false);
        Date end = parseDateTimeBound(endTime, true);
        if (start != null) {
            w.ge(SysOperLog::getOperTime, start);
        }
        if (end != null) {
            w.le(SysOperLog::getOperTime, end);
        }
        return w;
    }

    private void enrichOperLogRows(List<SysOperLog> rows) {
        if (rows == null || rows.isEmpty()) {
            return;
        }
        Set<Long> projIds = new LinkedHashSet<>();
        for (SysOperLog r : rows) {
            r.setBusinessTypeLabel(BusinessType.labelOf(r.getBusinessType()));
            if (r.getProjectId() != null && (r.getProjectName() == null || r.getProjectName().trim().isEmpty())) {
                projIds.add(r.getProjectId());
            }
        }
        Map<Long, String> projNameMap = new HashMap<>();
        if (!projIds.isEmpty()) {
            try {
                List<LoadProject> projects = projectMapper.selectBatchIds(projIds);
                for (LoadProject p : projects) {
                    projNameMap.put(p.getProjectId(), p.getProjectName());
                }
            } catch (Exception ignored) {
            }
        }
        for (SysOperLog r : rows) {
            if (r.getProjectName() != null && !r.getProjectName().trim().isEmpty()) {
                // 保留写入时刻持久化的项目名称快照，避免重命名或删除后历史含义变化
            } else if (r.getProjectId() != null) {
                r.setProjectName(projNameMap.getOrDefault(r.getProjectId(), "项目 #" + r.getProjectId() + " (已删除)"));
            } else {
                r.setProjectName("-");
            }
            if (r.getRecordHash() != null && !r.getRecordHash().trim().isEmpty()) {
                String expected = computeRecordHash(r);
                r.setHashVerified(expected.equalsIgnoreCase(r.getRecordHash().trim()));
            } else {
                r.setHashVerified(null);
            }
        }
    }

    private Date parseDateTimeBound(String raw, boolean endOfDay) {
        if (!hasText(raw)) {
            return null;
        }
        String s = raw.trim();
        try {
            if (s.length() == 10) {
                LocalDate d = LocalDate.parse(s);
                LocalDateTime ldt = endOfDay ? d.atTime(LocalTime.of(23, 59, 59, 999_000_000)) : d.atStartOfDay();
                return Date.from(ldt.atZone(ZoneId.systemDefault()).toInstant());
            }
            LocalDateTime ldt = LocalDateTime.parse(s, DATETIME_FMT);
            return Date.from(ldt.atZone(ZoneId.systemDefault()).toInstant());
        } catch (Exception e) {
            return null;
        }
    }

    private CellStyle createHeaderStyle(Workbook wb) {
        CellStyle style = wb.createCellStyle();
        Font font = wb.createFont();
        font.setBold(true);
        style.setFont(font);
        style.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        style.setAlignment(HorizontalAlignment.CENTER);
        return style;
    }

    private boolean hasText(String s) {
        return s != null && !s.trim().isEmpty();
    }

    private String trimOrNull(String s) {
        return (s != null && !s.trim().isEmpty()) ? s.trim() : null;
    }

    private void checkCanViewArchived(String permCode, String denyMsg) {
        if (permissionService != null) {
            if (permissionService.hasPermi(permCode)
                    || permissionService.hasRole("admin")
                    || permissionService.hasRole("auditor")) {
                return;
            }
            throw new AccessDeniedException(denyMsg);
        }
    }

    private static final class ProjectScopeFilter {
        final List<Long> projectIds;
        final boolean emptyProjectScope;

        ProjectScopeFilter(List<Long> projectIds, boolean emptyProjectScope) {
            this.projectIds = projectIds;
            this.emptyProjectScope = emptyProjectScope;
        }
    }

    private ProjectScopeFilter resolveOperLogProjectFilter(Long requestedProjectId) {
        Set<Long> expandedFilter = null;
        if (requestedProjectId != null && requestedProjectId > 0L) {
            expandedFilter = collectSubtreeProjectIdsRaw(requestedProjectId);
            if (expandedFilter.isEmpty()) {
                return new ProjectScopeFilter(Collections.singletonList(requestedProjectId), false);
            }
        }
        if (projectAccessService != null && !projectAccessService.isUnrestricted()) {
            Set<Long> allowed = projectAccessService.resolveCurrentScope().getAccessibleNodeIds();
            if (allowed.isEmpty()) {
                return new ProjectScopeFilter(Collections.emptyList(), true);
            }
            if (expandedFilter != null) {
                List<Long> intersection = new ArrayList<>();
                for (Long id : expandedFilter) {
                    if (allowed.contains(id)) {
                        intersection.add(id);
                    }
                }
                if (intersection.isEmpty()) {
                    return new ProjectScopeFilter(Collections.emptyList(), true);
                }
                return new ProjectScopeFilter(intersection, false);
            }
            return new ProjectScopeFilter(new ArrayList<>(allowed), false);
        }
        if (expandedFilter != null) {
            return new ProjectScopeFilter(new ArrayList<>(expandedFilter), false);
        }
        return new ProjectScopeFilter(null, false);
    }

    private Set<Long> collectSubtreeProjectIdsRaw(Long rootId) {
        Set<Long> ids = new LinkedHashSet<>();
        ids.add(rootId);
        try {
            List<LoadProject> all = projectMapper.selectList(new LambdaQueryWrapper<>());
            String needle = "," + rootId + ",";
            String suffix = "," + rootId;
            for (LoadProject p : all) {
                if (Objects.equals(p.getParentId(), rootId)) {
                    ids.add(p.getProjectId());
                    continue;
                }
                String anc = p.getAncestors();
                if (anc != null && (anc.contains(needle) || anc.endsWith(suffix) || anc.equals(String.valueOf(rootId)))) {
                    ids.add(p.getProjectId());
                }
            }
        } catch (Exception ignored) {
        }
        return ids;
    }

    private Long extractProjectIdFromDeniedRequest(HttpServletRequest request, Map<String, Object> cachedBodyMap) {
        if (request == null) {
            return null;
        }
        Object attrPid = request.getAttribute("audit.projectId");
        if (attrPid instanceof Number) {
            long pid = ((Number) attrPid).longValue();
            if (pid > 0L) {
                return pid;
            }
        }
        String raw = request.getParameter("projectId");
        if (raw != null && !raw.trim().isEmpty()) {
            try {
                long pid = Long.parseLong(raw.trim());
                if (pid > 0L) {
                    return pid;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        if (cachedBodyMap != null && !cachedBodyMap.isEmpty()) {
            Object bodyPid = cachedBodyMap.get("projectId");
            if (bodyPid == null) {
                bodyPid = cachedBodyMap.get("targetParentId");
            }
            if (bodyPid != null) {
                try {
                    long pid = Long.parseLong(String.valueOf(bodyPid).trim());
                    if (pid > 0L) {
                        return pid;
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }
        String uri = request.getRequestURI();
        if (uri != null && uri.startsWith("/api/loadsim/project/")) {
            String rest = uri.substring("/api/loadsim/project/".length());
            int slash = rest.indexOf('/');
            String seg = slash >= 0 ? rest.substring(0, slash) : rest;
            if (!seg.isEmpty() && seg.chars().allMatch(Character::isDigit)) {
                try {
                    long pid = Long.parseLong(seg);
                    if (pid > 0L) {
                        return pid;
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> extractCachedJsonBodyMap(HttpServletRequest request) {
        if (request == null) {
            return Collections.emptyMap();
        }
        String contentType = request.getContentType();
        if (contentType == null || !contentType.toLowerCase(Locale.ROOT).contains("application/json")) {
            return Collections.emptyMap();
        }
        try {
            byte[] bytes = null;
            if (request instanceof ContentCachingRequestWrapper) {
                bytes = ((ContentCachingRequestWrapper) request).getContentAsByteArray();
            }
            if ((bytes == null || bytes.length == 0) && request.getContentLengthLong() <= AuditRequestCachingFilter.MAX_CACHE_BYTES) {
                InputStream is = request.getInputStream();
                if (is != null) {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] tmp = new byte[1024];
                    int total = 0;
                    int n;
                    while ((n = is.read(tmp)) != -1) {
                        total += n;
                        if (total > AuditRequestCachingFilter.MAX_CACHE_BYTES) {
                            break;
                        }
                        bos.write(tmp, 0, n);
                    }
                    if (bos.size() > 0 && total <= AuditRequestCachingFilter.MAX_CACHE_BYTES) {
                        bytes = bos.toByteArray();
                    }
                }
            }
            if (bytes != null && bytes.length > 0) {
                Object parsed = objectMapper.readValue(bytes, Object.class);
                if (parsed instanceof Map) {
                    return (Map<String, Object>) parsed;
                }
            }
        } catch (Exception ignored) {
        }
        return Collections.emptyMap();
    }

    private String buildDeniedOperParam(HttpServletRequest request, Map<String, Object> cachedBodyMap) {
        try {
            Map<String, Object> root = new LinkedHashMap<>();
            if (request.getParameterMap() != null && !request.getParameterMap().isEmpty()) {
                Map<String, Object> qMap = new LinkedHashMap<>();
                for (Map.Entry<String, String[]> entry : request.getParameterMap().entrySet()) {
                    String k = entry.getKey();
                    if (isSensitiveKey(k)) {
                        qMap.put(k, "******");
                    } else {
                        String[] vals = entry.getValue();
                        qMap.put(k, (vals != null && vals.length == 1) ? vals[0] : vals);
                    }
                }
                root.put("queryParams", qMap);
            }
            if (cachedBodyMap != null && !cachedBodyMap.isEmpty()) {
                root.put("body", sanitizeJsonMap(cachedBodyMap, 0));
            }
            if (root.isEmpty()) {
                return "";
            }
            String json = objectMapper.writeValueAsString(root);
            return ClientInfoUtils.truncate(json, 6000);
        } catch (Exception ignored) {
            return "";
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> sanitizeJsonMap(Map<?, ?> src, int depth) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (src == null || depth > 4) {
            return out;
        }
        int cnt = 0;
        for (Map.Entry<?, ?> entry : src.entrySet()) {
            String k = String.valueOf(entry.getKey());
            if (isSensitiveKey(k)) {
                out.put(k, "******");
            } else if (entry.getValue() instanceof Map) {
                out.put(k, sanitizeJsonMap((Map<?, ?>) entry.getValue(), depth + 1));
            } else {
                out.put(k, entry.getValue());
            }
            if (++cnt >= 60) {
                break;
            }
        }
        return out;
    }

    private boolean isSensitiveKey(String key) {
        return key != null && SENSITIVE_KEYS.contains(key.trim().toLowerCase(Locale.ROOT));
    }

    private String computeRecordHash(SysOperLog op) {
        try {
            StringBuilder sb = new StringBuilder(256);
            char sep = '\u001F';
            sb.append(nonNull(op.getTitle())).append(sep)
              .append(nonNull(op.getMethod())).append(sep)
              .append(nonNull(op.getRequestMethod())).append(sep)
              .append(nonNull(op.getOperName())).append(sep)
              .append(nonNull(op.getOperUrl())).append(sep)
              .append(nonNull(op.getOperIp())).append(sep)
              .append(op.getProjectId() != null ? op.getProjectId().toString() : "").append(sep)
              .append(op.getStatus() != null ? op.getStatus().toString() : "0").append(sep)
              .append(nonNull(op.getOperParam())).append(sep)
              .append(nonNull(op.getJsonResult())).append(sep)
              .append(nonNull(op.getErrorMsg())).append(sep)
              .append(op.getOperTime() != null ? String.valueOf(op.getOperTime().getTime() / 1000L) : "0");
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(String.format("%02x", b & 0xff));
            }
            return hex.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private String sanitizeExcelCell(String val) {
        if (val == null || val.isEmpty()) {
            return "";
        }
        String trimmed = val.trim();
        if (!trimmed.isEmpty()) {
            char first = trimmed.charAt(0);
            char rawFirst = val.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@'
                    || rawFirst == '=' || rawFirst == '+' || rawFirst == '-' || rawFirst == '@'
                    || rawFirst == '\t' || rawFirst == '\r') {
                return "'" + val;
            }
        }
        return val;
    }

    private long getMapLong(Map<String, Object> row, String key) {
        Object val = getMapValIgnoreCase(row, key);
        return (val instanceof Number) ? ((Number) val).longValue() : 0L;
    }

    private double getMapDouble(Map<String, Object> row, String key) {
        Object val = getMapValIgnoreCase(row, key);
        return (val instanceof Number) ? ((Number) val).doubleValue() : 0.0;
    }

    private Object getMapValIgnoreCase(Map<String, Object> row, String key) {
        if (row == null || key == null) {
            return null;
        }
        if (row.containsKey(key)) {
            return row.get(key);
        }
        for (Map.Entry<String, Object> entry : row.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(key)) {
                return entry.getValue();
            }
        }
        return null;
    }

    private String nonNull(String s) {
        return s != null ? s : "";
    }
}

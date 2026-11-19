package com.ruoyi.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.common.enums.OperatorType;
import com.ruoyi.common.utils.ClientInfoUtils;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.mapper.LoadProjectMapper;
import com.ruoyi.security.LoginUser;
import com.ruoyi.system.domain.SysLogininfor;
import com.ruoyi.system.domain.SysOperLog;
import com.ruoyi.system.mapper.SysLogininforMapper;
import com.ruoyi.system.mapper.SysOperLogMapper;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.servlet.http.HttpServletRequest;
import java.io.ByteArrayOutputStream;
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
    private static final DateTimeFormatter DATETIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final SysLogininforMapper logininforMapper;
    private final SysOperLogMapper operLogMapper;
    private final LoadProjectMapper projectMapper;

    public SysAuditLogService(
            SysLogininforMapper logininforMapper,
            SysOperLogMapper operLogMapper,
            LoadProjectMapper projectMapper) {
        this.logininforMapper = logininforMapper;
        this.operLogMapper = operLogMapper;
        this.projectMapper = projectMapper;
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
            info.setLoginTime(new Date());
            info.setDelFlag("0");
            logininforMapper.insert(info);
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
            if (operLog.getOperTime() == null) {
                operLog.setOperTime(new Date());
            }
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
            operLog.setDelFlag("0");
            operLogMapper.insert(operLog);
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
            op.setMethod("AccessControl");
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

            String ip = ClientInfoUtils.getClientIp(request);
            String ua = ClientInfoUtils.getUserAgent(request);
            op.setProjectId(extractProjectIdFromDeniedRequest(request));
            op.setOperIp(ip);
            op.setOperLocation(ClientInfoUtils.resolveLocation(ip));
            op.setBrowser(ClientInfoUtils.parseBrowser(ua));
            op.setOs(ClientInfoUtils.parseOs(ua));
            op.setStatus(1);
            op.setErrorMsg(errorMsg != null ? errorMsg : "权限不足，访问被拒绝");
            op.setOperTime(new Date());
            op.setCostTime(0L);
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

        int safePage = Math.max(1, pageNum);
        int safeSize = Math.min(200, Math.max(1, pageSize));
        int offset = (safePage - 1) * safeSize;

        LambdaQueryWrapper<SysLogininfor> filterWrapper = buildLoginFilterWrapper(
                userName, ipaddr, status, loginType, beginTime, endTime);
        long total = logininforMapper.selectCount(filterWrapper);

        LambdaQueryWrapper<SysLogininfor> pageWrapper = buildLoginFilterWrapper(
                userName, ipaddr, status, loginType, beginTime, endTime);
        pageWrapper.orderByDesc(SysLogininfor::getInfoId)
                .last("LIMIT " + safeSize + " OFFSET " + offset);
        List<SysLogininfor> rows = logininforMapper.selectList(pageWrapper);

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
        long totalCount = logininforMapper.selectCount(new LambdaQueryWrapper<>());
        long successCount = logininforMapper.selectCount(
                new LambdaQueryWrapper<SysLogininfor>().eq(SysLogininfor::getStatus, "0"));
        long failCount = logininforMapper.selectCount(
                new LambdaQueryWrapper<SysLogininfor>().eq(SysLogininfor::getStatus, "1"));
        Date todayStart = Date.from(LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant());
        long todayCount = logininforMapper.selectCount(
                new LambdaQueryWrapper<SysLogininfor>().ge(SysLogininfor::getLoginTime, todayStart));

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalCount", totalCount);
        stats.put("successCount", successCount);
        stats.put("failCount", failCount);
        stats.put("todayCount", todayCount);
        return stats;
    }

    @Transactional(rollbackFor = Exception.class)
    public int deleteLoginLogs(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        return logininforMapper.deleteBatchIds(ids);
    }

    @Transactional(rollbackFor = Exception.class)
    public int cleanLoginLogs() {
        return logininforMapper.delete(new LambdaQueryWrapper<>());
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
                row.createCell(1).setCellValue(nonNull(item.getUserName()));
                row.createCell(2).setCellValue(nonNull(item.getNickName()));
                row.createCell(3).setCellValue(nonNull(item.getRoleKey()));
                row.createCell(4).setCellValue("LOGOUT".equalsIgnoreCase(item.getLoginType()) ? "安全退出" : "账号登录");
                row.createCell(5).setCellValue("0".equals(item.getStatus()) ? "成功" : "失败");
                row.createCell(6).setCellValue(nonNull(item.getIpaddr()));
                row.createCell(7).setCellValue(nonNull(item.getLoginLocation()));
                row.createCell(8).setCellValue(nonNull(item.getBrowser()));
                row.createCell(9).setCellValue(nonNull(item.getOs()));
                row.createCell(10).setCellValue(nonNull(item.getMsg()));
                row.createCell(11).setCellValue(item.getLoginTime() != null ? sdf.format(item.getLoginTime()) : "");
            }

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

        int safePage = Math.max(1, pageNum);
        int safeSize = Math.min(200, Math.max(1, pageSize));
        int offset = (safePage - 1) * safeSize;

        LambdaQueryWrapper<SysOperLog> filterWrapper = buildOperFilterWrapper(
                title, operName, businessType, status, projectId, keyword, beginTime, endTime);
        long total = operLogMapper.selectCount(filterWrapper);

        LambdaQueryWrapper<SysOperLog> pageWrapper = buildOperFilterWrapper(
                title, operName, businessType, status, projectId, keyword, beginTime, endTime);
        pageWrapper.orderByDesc(SysOperLog::getOperId)
                .last("LIMIT " + safeSize + " OFFSET " + offset);
        List<SysOperLog> rows = operLogMapper.selectList(pageWrapper);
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
        if (operId == null) {
            return null;
        }
        SysOperLog entity = operLogMapper.selectById(operId);
        if (entity != null) {
            enrichOperLogRows(Collections.singletonList(entity));
        }
        return entity;
    }

    private Map<String, Object> buildOperStats() {
        long totalCount = operLogMapper.selectCount(new LambdaQueryWrapper<>());
        long successCount = operLogMapper.selectCount(
                new LambdaQueryWrapper<SysOperLog>().eq(SysOperLog::getStatus, 0));
        long failCount = operLogMapper.selectCount(
                new LambdaQueryWrapper<SysOperLog>().eq(SysOperLog::getStatus, 1));
        Date todayStart = Date.from(LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant());
        long todayCount = operLogMapper.selectCount(
                new LambdaQueryWrapper<SysOperLog>().ge(SysOperLog::getOperTime, todayStart));

        double avgCost = 0.0;
        try {
            List<Map<String, Object>> avgMaps = operLogMapper.selectMaps(
                    new QueryWrapper<SysOperLog>()
                            .select("COALESCE(AVG(cost_time), 0) AS avgCost")
                            .eq("del_flag", "0"));
            if (avgMaps != null && !avgMaps.isEmpty() && avgMaps.get(0) != null) {
                Object val = avgMaps.get(0).get("avgCost");
                if (val == null) {
                    val = avgMaps.get(0).get("avgcost");
                }
                if (val instanceof Number) {
                    avgCost = Math.round(((Number) val).doubleValue() * 10.0) / 10.0;
                }
            }
        } catch (Exception ignored) {
        }

        Set<String> moduleSet = new LinkedHashSet<>(Arrays.asList(
                "负荷项目管理", "项目树级统计", "原始负荷导入", "手动单日负荷", "同一时刻负荷累加",
                "数据质量检查", "8760时序模拟", "工作日历配置", "屋面光伏评估",
                "光储荷测算", "组态画布中心", "用户管理", "角色管理", "菜单管理",
                "个人中心", "登录日志", "操作日志", "权限拦截"
        ));
        try {
            List<Map<String, Object>> modMaps = operLogMapper.selectMaps(
                    new QueryWrapper<SysOperLog>()
                            .select("DISTINCT title AS title")
                            .eq("del_flag", "0"));
            for (Map<String, Object> m : modMaps) {
                if (m != null && m.get("title") != null) {
                    String t = m.get("title").toString().trim();
                    if (!t.isEmpty()) {
                        moduleSet.add(t);
                    }
                }
            }
        } catch (Exception ignored) {
        }

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalCount", totalCount);
        stats.put("successCount", successCount);
        stats.put("failCount", failCount);
        stats.put("todayCount", todayCount);
        stats.put("avgCostTimeMs", avgCost);
        stats.put("moduleOptions", new ArrayList<>(moduleSet));
        return stats;
    }

    @Transactional(rollbackFor = Exception.class)
    public int deleteOperLogs(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        return operLogMapper.deleteBatchIds(ids);
    }

    @Transactional(rollbackFor = Exception.class)
    public int cleanOperLogs() {
        return operLogMapper.delete(new LambdaQueryWrapper<>());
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

        LambdaQueryWrapper<SysOperLog> wrapper = buildOperFilterWrapper(
                title, operName, businessType, status, projectId, keyword, beginTime, endTime);
        wrapper.orderByDesc(SysOperLog::getOperId).last("LIMIT " + MAX_EXPORT_ROWS);
        List<SysOperLog> list = operLogMapper.selectList(wrapper);
        enrichOperLogRows(list);

        String[] headers = {
                "日志ID", "系统模块", "业务类型", "请求方式", "请求地址",
                "操作账号", "操作昵称", "角色", "关联项目", "主机IP", "操作地点",
                "操作状态", "耗时(ms)", "操作时间", "请求参数", "返回/异常信息"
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
                sheet.setColumnWidth(i, (i >= 14 ? 36 : (i == 4 || i == 8 ? 24 : 16)) * 256);
            }

            int r = 1;
            for (SysOperLog item : list) {
                Row row = sheet.createRow(r++);
                row.createCell(0).setCellValue(item.getOperId() != null ? item.getOperId() : 0L);
                row.createCell(1).setCellValue(nonNull(item.getTitle()));
                row.createCell(2).setCellValue(nonNull(item.getBusinessTypeLabel()));
                row.createCell(3).setCellValue(nonNull(item.getRequestMethod()));
                row.createCell(4).setCellValue(nonNull(item.getOperUrl()));
                row.createCell(5).setCellValue(nonNull(item.getOperName()));
                row.createCell(6).setCellValue(nonNull(item.getOperNickName()));
                row.createCell(7).setCellValue(nonNull(item.getRoleKey()));
                row.createCell(8).setCellValue(nonNull(item.getProjectName()));
                row.createCell(9).setCellValue(nonNull(item.getOperIp()));
                row.createCell(10).setCellValue(nonNull(item.getOperLocation()));
                row.createCell(11).setCellValue(Objects.equals(item.getStatus(), 0) ? "正常" : "异常");
                row.createCell(12).setCellValue(item.getCostTime() != null ? item.getCostTime() : 0L);
                row.createCell(13).setCellValue(item.getOperTime() != null ? sdf.format(item.getOperTime()) : "");
                row.createCell(14).setCellValue(ClientInfoUtils.truncate(nonNull(item.getOperParam()), 1000));
                String resultOrErr = Objects.equals(item.getStatus(), 1) && item.getErrorMsg() != null && !item.getErrorMsg().isEmpty()
                        ? item.getErrorMsg()
                        : nonNull(item.getJsonResult());
                row.createCell(15).setCellValue(ClientInfoUtils.truncate(resultOrErr, 1000));
            }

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
            if (r.getProjectId() != null) {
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
            if (r.getProjectId() != null) {
                r.setProjectName(projNameMap.getOrDefault(r.getProjectId(), "项目 #" + r.getProjectId() + " (已删除)"));
            } else {
                r.setProjectName("-");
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

    private Long extractProjectIdFromDeniedRequest(HttpServletRequest request) {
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

    private String nonNull(String s) {
        return s != null ? s : "";
    }
}

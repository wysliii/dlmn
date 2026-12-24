package com.ruoyi.common.aspect;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.utils.ClientInfoUtils;
import com.ruoyi.loadsim.pvestimate.dto.PvEstimateResponse;
import com.ruoyi.loadsim.pvstorage.domain.PvStorageSimulationResult;
import com.ruoyi.security.LoginUser;
import com.ruoyi.system.domain.SysOperLog;
import com.ruoyi.system.service.SysAuditLogService;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.validation.BindingResult;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MultipartFile;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.beans.BeanInfo;
import java.beans.Introspector;
import java.beans.PropertyDescriptor;
import java.lang.reflect.Method;
import java.util.*;

/**
 * 操作审计日志 AOP 切面：自动拦截 @Log 标注的控制器方法并写入 sys_oper_log
 * 优先级高于 MethodSecurityInterceptor，以便在 403 发生时也提前捕获安全的请求摘要供统一拦截处理器记录。
 */
@Aspect
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class SysOperLogAspect {

    private static final Logger log = LoggerFactory.getLogger(SysOperLogAspect.class);

    private static final Set<String> SENSITIVE_KEYS = new HashSet<>(Arrays.asList(
            "password", "oldpassword", "newpassword", "confirmpassword",
            "pwd", "secret", "token", "authorization",
            "amapkey", "amapsecuritycode", "securityjscode"
    ));
    private static final int MAX_JSON_LEN = 6000;

    private final SysAuditLogService auditLogService;
    private final ObjectMapper objectMapper;

    public SysOperLogAspect(SysAuditLogService auditLogService, ObjectMapper objectMapper) {
        this.auditLogService = auditLogService;
        this.objectMapper = objectMapper;
    }

    @Around("@annotation(controllerLog)")
    public Object around(ProceedingJoinPoint joinPoint, Log controllerLog) throws Throwable {
        long startTime = System.currentTimeMillis();
        SysOperLog operLog = buildInitialLog(joinPoint, controllerLog, startTime);

        try {
            Object result = joinPoint.proceed();
            long costTime = System.currentTimeMillis() - startTime;
            operLog.setCostTime(costTime);
            populateResult(operLog, controllerLog, result);
            auditLogService.recordOperLog(operLog);
            return result;
        } catch (Throwable ex) {
            // 若在 HTTP 请求上下文中被权限拦截，统一交由全局 AccessDeniedException 处理器单条入库，避免重复两条日志
            if (isAccessDeniedException(ex) && currentRequest() != null) {
                throw ex;
            }
            long costTime = System.currentTimeMillis() - startTime;
            operLog.setCostTime(costTime);
            operLog.setStatus(1);
            String msg = ex.getMessage();
            if (msg == null || msg.trim().isEmpty()) {
                msg = ex.getClass().getSimpleName();
            }
            operLog.setErrorMsg(ClientInfoUtils.truncate(msg, 2000));
            auditLogService.recordOperLog(operLog);
            throw ex;
        }
    }

    private SysOperLog buildInitialLog(ProceedingJoinPoint joinPoint, Log controllerLog, long startTime) {
        SysOperLog operLog = new SysOperLog();
        try {
            operLog.setTitle(controllerLog.title());
            operLog.setBusinessType(controllerLog.businessType().getCode());
            operLog.setOperatorType(controllerLog.operatorType().getCode());
            operLog.setOperTime(new Date());
            operLog.setStatus(0);

            String className = joinPoint.getTarget().getClass().getName();
            String methodName = joinPoint.getSignature().getName();
            operLog.setMethod(ClientInfoUtils.truncate(className + "." + methodName + "()", 200));

            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.getPrincipal() instanceof LoginUser) {
                LoginUser lu = (LoginUser) auth.getPrincipal();
                operLog.setOperName(lu.getUsername());
                operLog.setOperNickName(lu.getUser() != null ? lu.getUser().getNickName() : "");
                operLog.setRoleKey(lu.getRoleKey());
            } else if (auth != null && auth.getName() != null) {
                operLog.setOperName(auth.getName());
            } else {
                operLog.setOperName("system");
            }

            HttpServletRequest request = currentRequest();
            if (request != null) {
                operLog.setRequestMethod(request.getMethod());
                operLog.setOperUrl(ClientInfoUtils.truncate(request.getRequestURI(), 255));
                String ip = ClientInfoUtils.getClientIp(request);
                String ua = ClientInfoUtils.getUserAgent(request);
                operLog.setOperIp(ip);
                operLog.setOperLocation(ClientInfoUtils.resolveLocation(ip));
                operLog.setBrowser(ClientInfoUtils.parseBrowser(ua));
                operLog.setOs(ClientInfoUtils.parseOs(ua));
                request.setAttribute("audit.method", operLog.getMethod());
                request.setAttribute("audit.costStartTime", startTime);
            } else {
                operLog.setRequestMethod("JAVA");
                operLog.setOperUrl("");
                operLog.setOperIp("local");
                operLog.setOperLocation("本地/未知");
                operLog.setBrowser("内部调用");
                operLog.setOs(System.getProperty("os.name", "JVM"));
            }

            Set<String> excludedKeys = new HashSet<>(SENSITIVE_KEYS);
            for (String ex : controllerLog.excludeParamNames()) {
                if (ex != null && !ex.trim().isEmpty()) {
                    excludedKeys.add(ex.trim().toLowerCase());
                }
            }

            Object[] args = joinPoint.getArgs();
            String[] paramNames = null;
            if (joinPoint.getSignature() instanceof MethodSignature) {
                paramNames = ((MethodSignature) joinPoint.getSignature()).getParameterNames();
            }

            operLog.setProjectId(extractProjectIdFromArgs(args, paramNames, request));
            if (request != null && operLog.getProjectId() != null) {
                request.setAttribute("audit.projectId", operLog.getProjectId());
            }

            if (controllerLog.isSaveRequestData()) {
                String paramJson = serializeRequestParams(args, paramNames, request, excludedKeys);
                operLog.setOperParam(paramJson);
                if (request != null && paramJson != null && !paramJson.isEmpty()) {
                    request.setAttribute("audit.operParam", paramJson);
                }
            }
        } catch (Exception e) {
            log.warn("构建操作审计日志基础信息异常: {}", e.getMessage());
        }
        return operLog;
    }

    private void populateResult(SysOperLog operLog, Log controllerLog, Object result) {
        try {
            if (result == null) {
                return;
            }
            if (operLog.getProjectId() == null) {
                operLog.setProjectId(extractProjectIdFromObject(result));
            }
            if (result instanceof AjaxResult) {
                AjaxResult ajax = (AjaxResult) result;
                Object codeObj = ajax.get(AjaxResult.CODE_TAG);
                if (codeObj instanceof Number && ((Number) codeObj).intValue() != 200) {
                    operLog.setStatus(1);
                    Object msgObj = ajax.get(AjaxResult.MSG_TAG);
                    operLog.setErrorMsg(msgObj != null ? ClientInfoUtils.truncate(String.valueOf(msgObj), 2000) : "业务返回非200状态");
                }
                if (operLog.getProjectId() == null) {
                    operLog.setProjectId(extractProjectIdFromObject(ajax.get(AjaxResult.DATA_TAG)));
                }
            }

            if (result instanceof ResponseEntity<?>) {
                ResponseEntity<?> re = (ResponseEntity<?>) result;
                Map<String, Object> summary = new LinkedHashMap<>();
                summary.put("httpStatus", re.getStatusCodeValue());
                Object body = re.getBody();
                if (body instanceof byte[]) {
                    summary.put("type", "FILE_DOWNLOAD");
                    summary.put("bytes", ((byte[]) body).length);
                } else if (controllerLog.isSaveResponseData()) {
                    summary.put("body", sanitizeValue(body, SENSITIVE_KEYS, 0));
                }
                operLog.setJsonResult(safeSerializeJson(summary, MAX_JSON_LEN));
                return;
            }

            if (controllerLog.isSaveResponseData()) {
                Object sanitized = sanitizeValue(result, SENSITIVE_KEYS, 0);
                operLog.setJsonResult(safeSerializeJson(sanitized, MAX_JSON_LEN));
            }
        } catch (Exception e) {
            log.warn("序列化操作审计日志返回值异常: {}", e.getMessage());
        }
    }

    private String serializeRequestParams(
            Object[] args,
            String[] paramNames,
            HttpServletRequest request,
            Set<String> excludedKeys) {
        try {
            Map<String, Object> root = new LinkedHashMap<>();
            if (request != null && request.getParameterMap() != null && !request.getParameterMap().isEmpty()) {
                Map<String, Object> queryMap = new LinkedHashMap<>();
                for (Map.Entry<String, String[]> entry : request.getParameterMap().entrySet()) {
                    String key = entry.getKey();
                    if (isSensitiveKey(key, excludedKeys)) {
                        queryMap.put(key, "******");
                    } else {
                        String[] vals = entry.getValue();
                        if (vals != null && vals.length == 1) {
                            queryMap.put(key, summarizeString(vals[0]));
                        } else {
                            queryMap.put(key, vals);
                        }
                    }
                }
                root.put("queryParams", queryMap);
            }

            if (args != null && args.length > 0) {
                Map<String, Object> argMap = new LinkedHashMap<>();
                for (int i = 0; i < args.length; i++) {
                    Object arg = args[i];
                    if (isIgnoredArg(arg)) {
                        continue;
                    }
                    String name = (paramNames != null && i < paramNames.length && paramNames[i] != null)
                            ? paramNames[i]
                            : ("arg" + i);
                    if (isSensitiveKey(name, excludedKeys)) {
                        argMap.put(name, "******");
                    } else {
                        argMap.put(name, sanitizeValue(arg, excludedKeys, 0));
                    }
                }
                if (!argMap.isEmpty()) {
                    root.put("args", argMap);
                }
            }

            if (root.isEmpty()) {
                return "";
            }
            return safeSerializeJson(root, MAX_JSON_LEN);
        } catch (Exception e) {
            return "{\"serializeError\":\"" + ClientInfoUtils.truncate(String.valueOf(e.getMessage()), 200) + "\"}";
        }
    }

    @SuppressWarnings("unchecked")
    private Object sanitizeValue(Object val, Set<String> excludedKeys, int depth) {
        if (val == null) {
            return null;
        }
        if (depth > 4) {
            return String.valueOf(val);
        }
        if (isIgnoredArg(val)) {
            return "<ignored>";
        }
        if (val instanceof MultipartFile) {
            MultipartFile f = (MultipartFile) val;
            Map<String, Object> fileMeta = new LinkedHashMap<>();
            fileMeta.put("fileName", f.getOriginalFilename());
            fileMeta.put("size", f.getSize());
            fileMeta.put("contentType", f.getContentType());
            return fileMeta;
        }
        if (val instanceof MultipartFile[]) {
            MultipartFile[] arr = (MultipartFile[]) val;
            List<Map<String, Object>> files = new ArrayList<>();
            for (MultipartFile f : arr) {
                if (f != null) {
                    files.add((Map<String, Object>) sanitizeValue(f, excludedKeys, depth + 1));
                }
            }
            return files;
        }
        if (val instanceof byte[]) {
            return "<byte[" + ((byte[]) val).length + "]>";
        }
        if (val instanceof String) {
            return summarizeString((String) val);
        }
        if (val instanceof Number || val instanceof Boolean || val instanceof Date || val instanceof Enum<?> || val instanceof java.time.temporal.Temporal) {
            return val;
        }
        if (val instanceof Map<?, ?>) {
            Map<String, Object> out = new LinkedHashMap<>();
            int count = 0;
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) val).entrySet()) {
                String k = String.valueOf(entry.getKey());
                if (isSensitiveKey(k, excludedKeys)) {
                    out.put(k, "******");
                } else {
                    out.put(k, sanitizeValue(entry.getValue(), excludedKeys, depth + 1));
                }
                if (++count >= 60) {
                    out.put("...", "共 " + ((Map<?, ?>) val).size() + " 项");
                    break;
                }
            }
            return out;
        }
        if (val instanceof Collection<?>) {
            Collection<?> col = (Collection<?>) val;
            List<Object> out = new ArrayList<>();
            int limit = 20;
            int idx = 0;
            for (Object item : col) {
                if (idx >= limit) {
                    out.add("...[共 " + col.size() + " 条]");
                    break;
                }
                out.add(sanitizeValue(item, excludedKeys, depth + 1));
                idx++;
            }
            return out;
        }
        if (val.getClass().isArray()) {
            Object[] arr = (val instanceof Object[]) ? (Object[]) val : null;
            if (arr != null) {
                List<Object> out = new ArrayList<>();
                for (int i = 0; i < Math.min(arr.length, 20); i++) {
                    out.add(sanitizeValue(arr[i], excludedKeys, depth + 1));
                }
                if (arr.length > 20) {
                    out.add("...[共 " + arr.length + " 项]");
                }
                return out;
            }
            return val.getClass().getSimpleName();
        }
        if (val instanceof PvStorageSimulationResult) {
            PvStorageSimulationResult sim = (PvStorageSimulationResult) val;
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("totalHours", sim.getTotalHours());
            summary.put("totalHourlyCount", sim.getTotalHourlyCount());
            summary.put("kpi", sanitizeValue(sim.getKpi(), excludedKeys, depth + 1));
            summary.put("hourlyRowsSampled", sim.getHourlyRows() != null ? sim.getHourlyRows().size() : 0);
            summary.put("monthlyStatsCount", sim.getMonthlyStats() != null ? sim.getMonthlyStats().size() : 0);
            return summary;
        }
        if (val instanceof PvEstimateResponse) {
            PvEstimateResponse pv = (PvEstimateResponse) val;
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("annualAcKwh", pv.getAnnualAcKwh());
            summary.put("specificYieldKwhPerKwp", pv.getSpecificYieldKwhPerKwp());
            summary.put("performanceRatio", pv.getPerformanceRatio());
            summary.put("cacheHit", pv.isCacheHit());
            summary.put("elapsedMs", pv.getElapsedMs());
            summary.put("hourlyCount", pv.getHourlyAcKw() != null ? pv.getHourlyAcKw().size() : 0);
            return summary;
        }
        // POJO / DTO: 使用 JavaBean Getter 浅层提取并脱敏，避免 8760 大数组被全量 convertValue 展开
        return summarizeBeanProperties(val, excludedKeys, depth);
    }

    private Object summarizeBeanProperties(Object val, Set<String> excludedKeys, int depth) {
        if (depth >= 4) {
            return summarizeString(String.valueOf(val));
        }
        try {
            BeanInfo info = Introspector.getBeanInfo(val.getClass(), Object.class);
            Map<String, Object> out = new LinkedHashMap<>();
            int count = 0;
            for (PropertyDescriptor pd : info.getPropertyDescriptors()) {
                Method getter = pd.getReadMethod();
                if (getter == null) {
                    continue;
                }
                String propName = pd.getName();
                if (isSensitiveKey(propName, excludedKeys)) {
                    out.put(propName, "******");
                    continue;
                }
                try {
                    Object propVal = getter.invoke(val);
                    if (propVal == null) {
                        continue;
                    }
                    if (propVal instanceof Collection<?>) {
                        Collection<?> c = (Collection<?>) propVal;
                        if (c.size() > 64) {
                            out.put(propName, "<Collection size=" + c.size() + ">");
                        } else {
                            out.put(propName, sanitizeValue(c, excludedKeys, depth + 1));
                        }
                    } else if (propVal.getClass().isArray() && java.lang.reflect.Array.getLength(propVal) > 64) {
                        out.put(propName, "<Array length=" + java.lang.reflect.Array.getLength(propVal) + ">");
                    } else {
                        out.put(propName, sanitizeValue(propVal, excludedKeys, depth + 1));
                    }
                } catch (Exception ignored) {
                }
                if (++count >= 60) {
                    out.put("...", "属性过多已摘要");
                    break;
                }
            }
            if (!out.isEmpty()) {
                return out;
            }
        } catch (Exception ignored) {
        }
        return summarizeString(String.valueOf(val));
    }

    private String safeSerializeJson(Object obj, int maxLen) throws Exception {
        String json = objectMapper.writeValueAsString(obj);
        if (json == null) {
            return "";
        }
        if (json.length() <= maxLen) {
            return json;
        }
        int previewLen = Math.min(Math.max(200, maxLen - 120), json.length());
        Map<String, Object> wrapper = new LinkedHashMap<>();
        wrapper.put("_truncated", true);
        wrapper.put("originalLength", json.length());
        wrapper.put("preview", json.substring(0, previewLen));
        String wrapped = objectMapper.writeValueAsString(wrapper);
        if (wrapped.length() <= maxLen) {
            return wrapped;
        }
        wrapper.put("preview", json.substring(0, Math.min(previewLen, maxLen / 2)));
        return objectMapper.writeValueAsString(wrapper);
    }

    private boolean isAccessDeniedException(Throwable ex) {
        Throwable cur = ex;
        int guard = 0;
        while (cur != null && guard++ < 8) {
            if (cur instanceof AccessDeniedException) {
                return true;
            }
            cur = cur.getCause();
        }
        return false;
    }

    private Long extractProjectIdFromArgs(Object[] args, String[] paramNames, HttpServletRequest request) {
        if (request != null) {
            String rawPid = request.getParameter("projectId");
            Long parsed = parseLong(rawPid);
            if (parsed != null) {
                return parsed;
            }
        }
        if (args != null) {
            for (int i = 0; i < args.length; i++) {
                Object arg = args[i];
                if (arg == null || isIgnoredArg(arg)) {
                    continue;
                }
                if (paramNames != null && i < paramNames.length && "projectId".equals(paramNames[i])) {
                    Long parsed = parseLong(arg);
                    if (parsed != null) {
                        return parsed;
                    }
                }
                Long fromObj = extractProjectIdFromObject(arg);
                if (fromObj != null) {
                    return fromObj;
                }
            }
        }
        return null;
    }

    private Long extractProjectIdFromObject(Object obj) {
        if (obj == null || obj instanceof String || obj instanceof Number || obj instanceof Collection<?>) {
            return null;
        }
        if (obj instanceof Map<?, ?>) {
            Object pidObj = ((Map<?, ?>) obj).get("projectId");
            Long parsed = parseLong(pidObj);
            if (parsed != null) {
                return parsed;
            }
            return parseLong(((Map<?, ?>) obj).get("targetParentId"));
        }
        try {
            Method m = obj.getClass().getMethod("getProjectId");
            Object pidObj = m.invoke(obj);
            return parseLong(pidObj);
        } catch (Exception ignored) {
            return null;
        }
    }

    private Long parseLong(Object val) {
        if (val == null) {
            return null;
        }
        if (val instanceof Number) {
            long l = ((Number) val).longValue();
            return l > 0 ? l : null;
        }
        String s = String.valueOf(val).trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) {
            return null;
        }
        try {
            long l = Long.parseLong(s);
            return l > 0 ? l : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private boolean isSensitiveKey(String key, Set<String> excludedKeys) {
        if (key == null) {
            return false;
        }
        String lower = key.trim().toLowerCase();
        return excludedKeys.contains(lower);
    }

    private String summarizeString(String s) {
        if (s == null) {
            return null;
        }
        if (s.length() <= 800) {
            return s;
        }
        return s.substring(0, 400) + "...[共 " + s.length() + " 字符]";
    }

    private boolean isIgnoredArg(Object arg) {
        return arg instanceof HttpServletRequest
                || arg instanceof HttpServletResponse
                || arg instanceof BindingResult;
    }

    private HttpServletRequest currentRequest() {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (attrs instanceof ServletRequestAttributes) {
            return ((ServletRequestAttributes) attrs).getRequest();
        }
        return null;
    }
}

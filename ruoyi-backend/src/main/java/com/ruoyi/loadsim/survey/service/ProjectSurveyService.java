package com.ruoyi.loadsim.survey.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.loadsim.domain.LoadImportBatch;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.domain.LoadSimTask;
import com.ruoyi.loadsim.mapper.LoadImportBatchMapper;
import com.ruoyi.loadsim.mapper.LoadProjectMapper;
import com.ruoyi.loadsim.mapper.LoadSimTaskMapper;
import com.ruoyi.loadsim.service.CalendarService;
import com.ruoyi.loadsim.service.LoadProjectModuleConfigService;
import com.ruoyi.loadsim.service.LoadProjectService;
import com.ruoyi.loadsim.survey.domain.LoadProjectSurvey;
import com.ruoyi.loadsim.survey.domain.LoadProjectSurveyFile;
import com.ruoyi.loadsim.survey.mapper.LoadProjectSurveyFileMapper;
import com.ruoyi.loadsim.survey.mapper.LoadProjectSurveyMapper;
import com.ruoyi.security.ProjectAccessService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 项目前期能源费用托管调研收资表服务
 */
@Service
public class ProjectSurveyService {

    private static final long MAX_FILE_BYTES = 20L * 1024L * 1024L;
    private static final int MAX_PROJECT_ATTACHMENTS = 100;
    private static final long MAX_PROJECT_ATTACHMENT_BYTES = 200L * 1024L * 1024L;
    private static final int MAX_PUBLIC_SURVEY_JSON_BYTES = 1024 * 1024;
    private static final int MAX_INTERNAL_SURVEY_JSON_BYTES = 2 * 1024 * 1024;
    private static final Set<String> ALLOWED_EXTS = new HashSet<>(Arrays.asList(
            "jpg", "jpeg", "png", "webp", "gif", "bmp",
            "pdf", "doc", "docx", "xls", "xlsx", "csv", "txt", "dwg", "dxf", "zip"
    ));
    private static final Set<String> IMAGE_EXTS = new HashSet<>(Arrays.asList(
            "jpg", "jpeg", "png", "webp", "gif", "bmp"
    ));
    private static final Map<String, String> SAFE_INLINE_MIME_BY_EXT;
    private static final Set<String> SAFE_INLINE_MIMES;
    static {
        Map<String, String> m = new HashMap<>();
        m.put("jpg", "image/jpeg");
        m.put("jpeg", "image/jpeg");
        m.put("png", "image/png");
        m.put("webp", "image/webp");
        m.put("gif", "image/gif");
        m.put("bmp", "image/bmp");
        m.put("pdf", "application/pdf");
        SAFE_INLINE_MIME_BY_EXT = Collections.unmodifiableMap(m);
        SAFE_INLINE_MIMES = Collections.unmodifiableSet(new HashSet<>(m.values()));
    }

    @Value("${loadsim.upload-dir:./data/uploads}")
    private String uploadDir;

    private final LoadProjectSurveyMapper surveyMapper;
    private final LoadProjectSurveyFileMapper fileMapper;
    private final LoadProjectService projectService;
    private final LoadProjectMapper projectMapper;
    private final CalendarService calendarService;
    private final ProjectAccessService projectAccessService;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private LoadProjectModuleConfigService moduleConfigService;

    @Autowired(required = false)
    private LoadImportBatchMapper batchMapper;

    @Autowired(required = false)
    private LoadSimTaskMapper simTaskMapper;

    @Autowired(required = false)
    private PlatformTransactionManager transactionManager;

    public void assertLeafProjectEditable(Long projectId) {
        projectAccessService.checkLeafProjectExecutable(projectId);
    }

    public ProjectSurveyService(
            LoadProjectSurveyMapper surveyMapper,
            LoadProjectSurveyFileMapper fileMapper,
            LoadProjectService projectService,
            LoadProjectMapper projectMapper,
            CalendarService calendarService,
            ProjectAccessService projectAccessService,
            ObjectMapper objectMapper) {
        this.surveyMapper = surveyMapper;
        this.fileMapper = fileMapper;
        this.projectService = projectService;
        this.projectMapper = projectMapper;
        this.calendarService = calendarService;
        this.projectAccessService = projectAccessService;
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> getTemplatesMeta() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("templates", SurveyTemplateRegistry.getTemplateCatalog());
        out.put("sections", SurveyTemplateRegistry.getSectionMetaList(SurveyTemplateRegistry.TPL_SCHOOL));
        return out;
    }

    public LoadProjectSurvey findEntityByProjectId(Long projectId) {
        if (projectId == null || projectId <= 0L) {
            return null;
        }
        return surveyMapper.selectOne(new LambdaQueryWrapper<LoadProjectSurvey>()
                .eq(LoadProjectSurvey::getProjectId, projectId)
                .last("LIMIT 1"));
    }

    public Map<String, Object> getSurveyDetail(Long projectId) {
        Long pid = resolveReadableProjectId(projectId);
        LoadProject project = projectService.getProject(pid);
        if (project == null) {
            throw new IllegalArgumentException("未找到指定项目: " + pid);
        }
        return buildSurveyDetailForProject(project);
    }

    public Map<String, Object> buildSurveyDetailForProject(LoadProject project) {
        Long pid = project.getProjectId();
        LoadProjectSurvey entity = findEntityByProjectId(pid);
        boolean exists = (entity != null);
        String templateType = exists
                ? SurveyTemplateRegistry.normalizeTemplateType(entity.getTemplateType())
                : SurveyTemplateRegistry.inferTemplateFromSceneType(project.getSceneType());
        String surveyStatus = exists && entity.getSurveyStatus() != null ? entity.getSurveyStatus() : "DRAFT";

        Map<String, Object> rawData = null;
        if (exists && entity.getSurveyJson() != null && !entity.getSurveyJson().trim().isEmpty()) {
            try {
                rawData = objectMapper.readValue(entity.getSurveyJson(), new TypeReference<Map<String, Object>>() {});
            } catch (Exception ignored) {
            }
        }
        Map<String, Object> surveyData = SurveyTemplateRegistry.mergeWithDefaults(
                templateType, rawData, project.getProjectName());

        List<LoadProjectSurveyFile> attachments = listAttachments(pid);
        Map<String, Object> calc = SurveyTemplateRegistry.computeCompletenessAndMetrics(
                templateType, surveyData, attachments.size());
        List<Map<String, Object>> standardRows = SurveyTemplateRegistry.buildStandardRows(
                templateType, surveyData, false);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("exists", exists);
        out.put("isGroupNode", project.isGroupNode());
        out.put("surveyId", exists ? entity.getSurveyId() : null);
        out.put("projectId", pid);
        out.put("project", project);
        out.put("templateType", templateType);
        out.put("templateTitle", SurveyTemplateRegistry.getTemplateTitle(templateType));
        out.put("templateShortLabel", SurveyTemplateRegistry.getTemplateShortLabel(templateType));
        out.put("surveyStatus", surveyStatus);
        out.put("surveyDate", exists && entity.getSurveyDate() != null ? entity.getSurveyDate() : "");
        out.put("surveyorName", exists && entity.getSurveyorName() != null ? entity.getSurveyorName() : "");
        out.put("remark", exists && entity.getRemark() != null ? entity.getRemark() : "");
        out.put("updateBy", exists ? entity.getUpdateBy() : null);
        out.put("updateTime", exists ? entity.getUpdateTime() : null);
        out.put("sections", SurveyTemplateRegistry.getSectionMetaList(templateType));
        out.put("surveyData", surveyData);
        out.put("completeness", calc.get("completeness"));
        out.put("metrics", calc.get("metrics"));
        out.put("standardRows", standardRows);
        out.put("attachments", attachments);
        out.put("projectLinkage", buildProjectLinkage(pid));
        return out;
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> saveSurvey(Long projectId, Map<String, Object> payload, String username) {
        LoadProject project = projectAccessService.checkLeafProjectExecutable(projectId);
        return saveSurveyForAuthorizedProject(project, payload, username, false, false, false);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> saveSurveyForAuthorizedProject(
            LoadProject project,
            Map<String, Object> payload,
            String username,
            boolean forceKeepTemplate,
            boolean disallowReviewedStatus,
            boolean preserveExistingSurveyor) {
        Long pid = project.getProjectId();
        Map<String, Object> safePayload = payload != null ? payload : Collections.emptyMap();

        LoadProjectSurvey existing = findEntityByProjectId(pid);
        if (disallowReviewedStatus && existing != null && "REVIEWED".equalsIgnoreCase(existing.getSurveyStatus())) {
            throw new SurveyShareInvalidException(403, "该收资表已完成内部审核归档，当前仅支持查看，不可修改！");
        }

        String templateType;
        if (forceKeepTemplate) {
            templateType = existing != null
                    ? SurveyTemplateRegistry.normalizeTemplateType(existing.getTemplateType())
                    : SurveyTemplateRegistry.inferTemplateFromSceneType(project.getSceneType());
        } else {
            templateType = safePayload.get("templateType") != null
                    ? SurveyTemplateRegistry.normalizeTemplateType(String.valueOf(safePayload.get("templateType")))
                    : (existing != null
                        ? SurveyTemplateRegistry.normalizeTemplateType(existing.getTemplateType())
                        : SurveyTemplateRegistry.inferTemplateFromSceneType(project.getSceneType()));
        }

        String status = safePayload.get("surveyStatus") != null
                ? normalizeStatus(String.valueOf(safePayload.get("surveyStatus")))
                : (existing != null ? normalizeStatus(existing.getSurveyStatus()) : "DRAFT");
        if (disallowReviewedStatus && "REVIEWED".equals(status)) {
            status = "COMPLETED";
        }

        Map<String, Object> rawSurveyData = SurveyTemplateRegistry.asMap(safePayload.get("surveyData"));
        if (rawSurveyData.isEmpty() && existing != null && existing.getSurveyJson() != null) {
            try {
                rawSurveyData = objectMapper.readValue(existing.getSurveyJson(), new TypeReference<Map<String, Object>>() {});
            } catch (Exception ignored) {
            }
        }
        Map<String, Object> merged = SurveyTemplateRegistry.mergeWithDefaults(
                templateType, rawSurveyData, project.getProjectName());

        int attachmentCount = listAttachments(pid).size();
        Map<String, Object> calc = SurveyTemplateRegistry.computeCompletenessAndMetrics(templateType, merged, attachmentCount);
        Map<String, Object> comp = SurveyTemplateRegistry.asMap(calc.get("completeness"));
        Map<String, Object> metrics = SurveyTemplateRegistry.asMap(calc.get("metrics"));
        Map<String, Object> general = SurveyTemplateRegistry.asMap(merged.get("general"));

        String jsonStr;
        try {
            jsonStr = objectMapper.writeValueAsString(merged);
        } catch (Exception e) {
            throw new IllegalArgumentException("序列化收资数据失败: " + e.getMessage(), e);
        }
        int maxJsonBytes = disallowReviewedStatus ? MAX_PUBLIC_SURVEY_JSON_BYTES : MAX_INTERNAL_SURVEY_JSON_BYTES;
        if (jsonStr.getBytes(StandardCharsets.UTF_8).length > maxJsonBytes) {
            throw new IllegalArgumentException("收资表数据体积过大，已超出允许上限 (" + (maxJsonBytes / 1024) + " KB)！");
        }

        String operator = (username != null && !username.trim().isEmpty()) ? truncate(username.trim(), 64) : "admin";
        Date now = new Date();
        LoadProjectSurvey entity = existing != null ? existing : new LoadProjectSurvey();
        entity.setProjectId(pid);
        entity.setTemplateType(templateType);
        entity.setSurveyStatus(status);
        entity.setUnitName(truncate(SurveyTemplateRegistry.str(general.get("unitName")), 200));
        entity.setContactName(truncate(SurveyTemplateRegistry.str(general.get("contactName")), 64));
        entity.setContactPhone(truncate(SurveyTemplateRegistry.str(general.get("contactPhone")), 64));
        entity.setBuildingAreaM2(toDec(metrics.get("buildingAreaM2"), 2));
        entity.setRoofAreaM2(toDec(metrics.get("roofAreaM2"), 2));
        entity.setHeatingAreaM2(toDec(metrics.get("heatingAreaM2"), 2));
        entity.setTransformerTotalKva(toDec(metrics.get("transformerTotalKva"), 2));
        entity.setAnnualElecFeeWan(toDec(metrics.get("latestElecFeeWan"), 4));
        entity.setAnnualWaterFeeWan(toDec(metrics.get("latestWaterFeeWan"), 4));
        entity.setAnnualGasFeeWan(toDec(metrics.get("latestGasFeeWan"), 4));
        entity.setAnnualHeatingFeeWan(toDec(metrics.get("latestHeatingFeeWan"), 4));
        entity.setTotalEnergyFeeWan(toDec(metrics.get("totalEnergyFeeWan"), 4));
        entity.setCompletenessPct(SurveyTemplateRegistry.toInt(comp.get("pct")) != null ? SurveyTemplateRegistry.toInt(comp.get("pct")) : 0);
        entity.setFilledItemCount(SurveyTemplateRegistry.toInt(comp.get("filledCount")) != null ? SurveyTemplateRegistry.toInt(comp.get("filledCount")) : 0);
        entity.setTotalItemCount(SurveyTemplateRegistry.toInt(comp.get("totalCount")) != null ? SurveyTemplateRegistry.toInt(comp.get("totalCount")) : 0);
        entity.setSurveyJson(jsonStr);
        entity.setRemark(safePayload.get("remark") != null
                ? truncate(String.valueOf(safePayload.get("remark")), 1000)
                : (existing != null ? existing.getRemark() : ""));
        entity.setSurveyDate(safePayload.get("surveyDate") != null
                ? truncate(String.valueOf(safePayload.get("surveyDate")), 32)
                : (existing != null ? existing.getSurveyDate() : ""));
        String nextSurveyorName;
        if (preserveExistingSurveyor && existing != null && existing.getSurveyorName() != null && !existing.getSurveyorName().trim().isEmpty()) {
            nextSurveyorName = existing.getSurveyorName();
        } else if (safePayload.get("surveyorName") != null) {
            nextSurveyorName = truncate(String.valueOf(safePayload.get("surveyorName")), 64);
        } else {
            nextSurveyorName = existing != null ? existing.getSurveyorName() : operator;
        }
        entity.setSurveyorName(nextSurveyorName);
        entity.setUpdateBy(operator);
        entity.setUpdateTime(now);

        if (existing != null) {
            surveyMapper.updateById(entity);
        } else {
            entity.setCreateTime(now);
            entity.setDelFlag("0");
            entity.setDelToken(0L);
            try {
                surveyMapper.insert(entity);
            } catch (DuplicateKeyException dup) {
                return retryUpdateSurveyInFreshTx(project, pid, entity, disallowReviewedStatus, dup);
            }
        }
        return buildSurveyDetailForProject(project);
    }

    private Map<String, Object> retryUpdateSurveyInFreshTx(
            LoadProject project,
            Long pid,
            LoadProjectSurvey entity,
            boolean disallowReviewedStatus,
            DuplicateKeyException dup) {
        if (transactionManager != null) {
            TransactionTemplate tt = new TransactionTemplate(transactionManager);
            tt.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            return tt.execute(txStatus -> applySurveyDuplicateRetry(project, pid, entity, disallowReviewedStatus, dup));
        }
        return applySurveyDuplicateRetry(project, pid, entity, disallowReviewedStatus, dup);
    }

    private Map<String, Object> applySurveyDuplicateRetry(
            LoadProject project,
            Long pid,
            LoadProjectSurvey entity,
            boolean disallowReviewedStatus,
            DuplicateKeyException dup) {
        LoadProjectSurvey retry = findEntityByProjectId(pid);
        if (retry == null) {
            throw dup;
        }
        if (disallowReviewedStatus && "REVIEWED".equalsIgnoreCase(retry.getSurveyStatus())) {
            throw new SurveyShareInvalidException(403, "该收资表已完成内部审核归档，当前仅支持查看，不可修改！");
        }
        entity.setSurveyId(retry.getSurveyId());
        surveyMapper.updateById(entity);
        return buildSurveyDetailForProject(project);
    }

    /**
     * 切换项目收资模板类型（保留已有填报数据，仅当分栋建筑仍为空白预设时替换为新模板默认建筑清单）
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> switchTemplate(Long projectId, String newTemplateType, String username) {
        LoadProject project = projectAccessService.checkLeafProjectExecutable(projectId);
        Long pid = project.getProjectId();
        String targetTpl = SurveyTemplateRegistry.normalizeTemplateType(newTemplateType);

        Map<String, Object> detail = getSurveyDetail(pid);
        Map<String, Object> surveyData = SurveyTemplateRegistry.asMap(detail.get("surveyData"));
        Map<String, Object> mutableData = new LinkedHashMap<>(surveyData);
        Map<String, Object> heating = new LinkedHashMap<>(SurveyTemplateRegistry.asMap(mutableData.get("heating")));
        List<Map<String, Object>> buildings = SurveyTemplateRegistry.asListOfMap(heating.get("buildings"));

        boolean allBlankBuildings = true;
        for (Map<String, Object> b : buildings) {
            if (b.get("areaM2") != null || b.get("floors") != null || b.get("buildYear") != null || b.get("pipeLengthM") != null) {
                allBlankBuildings = false;
                break;
            }
        }
        if (allBlankBuildings) {
            heating.put("buildings", SurveyTemplateRegistry.createDefaultBuildings(targetTpl));
            heating.put("recommendedHpUnit", "");
            mutableData.put("heating", heating);
        }
        if (SurveyTemplateRegistry.TPL_SCHOOL.equals(targetTpl) || SurveyTemplateRegistry.TPL_HOSPITAL.equals(targetTpl)) {
            Map<String, Object> hw = new LinkedHashMap<>(SurveyTemplateRegistry.asMap(mutableData.get("hotWater")));
            hw.put("enabled", true);
            mutableData.put("hotWater", hw);
        }

        Map<String, Object> saveReq = new LinkedHashMap<>();
        saveReq.put("templateType", targetTpl);
        saveReq.put("surveyStatus", detail.get("surveyStatus"));
        saveReq.put("surveyDate", detail.get("surveyDate"));
        saveReq.put("surveyorName", detail.get("surveyorName"));
        saveReq.put("remark", detail.get("remark"));
        saveReq.put("surveyData", mutableData);
        return saveSurvey(pid, saveReq, username);
    }

    /**
     * 一键同步收资表基础信息到项目及工作日历（场景画像、电压等级、学校寒暑假区间）
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> syncToProject(Long projectId, Map<String, Object> options, String username) {
        LoadProject project = projectAccessService.checkLeafProjectExecutable(projectId);
        Long pid = project.getProjectId();
        Map<String, Object> detail = getSurveyDetail(pid);
        String tpl = SurveyTemplateRegistry.normalizeTemplateType(String.valueOf(detail.get("templateType")));
        Map<String, Object> surveyData = SurveyTemplateRegistry.asMap(detail.get("surveyData"));
        Map<String, Object> general = SurveyTemplateRegistry.asMap(surveyData.get("general"));
        Map<String, Object> elec = SurveyTemplateRegistry.asMap(surveyData.get("electricity"));

        boolean syncScene = options == null || !Boolean.FALSE.equals(options.get("syncSceneType"));
        boolean syncVoltage = options == null || !Boolean.FALSE.equals(options.get("syncVoltageLevel"));
        boolean syncVacations = options == null || !Boolean.FALSE.equals(options.get("syncVacations"));
        Integer targetYear = options != null && SurveyTemplateRegistry.toInt(options.get("year")) != null
                ? SurveyTemplateRegistry.toInt(options.get("year"))
                : (project.getDefaultYear() != null ? project.getDefaultYear() : 2026);

        List<String> syncedItems = new ArrayList<>();
        LoadProject patch = new LoadProject();
        patch.setProjectId(pid);
        boolean projectChanged = false;

        if (syncScene) {
            String nextScene = SurveyTemplateRegistry.TPL_SCHOOL.equals(tpl) ? "SCHOOL"
                    : (SurveyTemplateRegistry.TPL_HOSPITAL.equals(tpl) ? "HOSPITAL_24H" : "OFFICE");
            patch.setSceneType(nextScene);
            projectChanged = true;
            syncedItems.add("场景画像 -> " + nextScene);
        }
        if (syncVoltage) {
            String rawV = SurveyTemplateRegistry.str(elec.get("voltageLevel"));
            if (!rawV.isEmpty()) {
                String normV = normalizeVoltageLevel(rawV);
                patch.setVoltageLevel(normV);
                projectChanged = true;
                syncedItems.add("电压等级 -> " + normV);
            }
        }
        if (projectChanged) {
            projectMapper.updateById(patch);
        }

        int vacationDays = 0;
        if (syncVacations && SurveyTemplateRegistry.TPL_SCHOOL.equals(tpl)) {
            String ws = SurveyTemplateRegistry.str(general.get("winterVacationStart"));
            String we = SurveyTemplateRegistry.str(general.get("winterVacationEnd"));
            if (!ws.isEmpty() && !we.isEmpty()) {
                int cnt = applyVacationRangeWithCrossYearSupport(pid, ws, we, targetYear, targetYear + "年寒假");
                vacationDays += cnt;
                if (cnt > 0) syncedItems.add("寒假区间(" + cnt + "天)");
            }
            String ss = SurveyTemplateRegistry.str(general.get("summerVacationStart"));
            String se = SurveyTemplateRegistry.str(general.get("summerVacationEnd"));
            if (!ss.isEmpty() && !se.isEmpty()) {
                int cnt = applyVacationRangeWithCrossYearSupport(pid, ss, se, targetYear, targetYear + "年暑假");
                vacationDays += cnt;
                if (cnt > 0) syncedItems.add("暑假区间(" + cnt + "天)");
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("projectId", pid);
        out.put("syncedItems", syncedItems);
        out.put("vacationDaysSynced", vacationDays);
        out.put("project", projectService.getProject(pid));
        return out;
    }

    private int applyVacationRangeWithCrossYearSupport(Long pid, String startStr, String endStr, int baseYear, String label) {
        LocalDate start = parseFlexibleDate(startStr, baseYear);
        LocalDate end = parseFlexibleDate(endStr, baseYear);
        if (start == null || end == null) {
            return 0;
        }
        // 处理未写年份导致跨年（如 12-25 ~ 02-20）或显式跨年日期
        if (end.isBefore(start)) {
            if (!hasExplicitYear(endStr)) {
                end = parseFlexibleDate(endStr, start.getYear() + 1);
            } else if (!hasExplicitYear(startStr)) {
                start = parseFlexibleDate(startStr, end.getYear() - 1);
            }
        }
        if (start == null || end == null || end.isBefore(start)) {
            throw new IllegalArgumentException("寒暑假起止日期格式无效或开始晚于结束: " + startStr + " ~ " + endStr);
        }
        return calendarService.markDateRange(pid, start, end, "VACATION", label);
    }

    private boolean hasExplicitYear(String s) {
        return s != null && Pattern.compile("\\d{4}").matcher(s).find();
    }

    public static LocalDate parseFlexibleDate(String raw, int fallbackYear) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        String s = raw.trim();
        Matcher full = Pattern.compile("(\\d{4})[-/.年](\\d{1,2})[-/.月](\\d{1,2})").matcher(s);
        if (full.find()) {
            int y = Integer.parseInt(full.group(1));
            int m = Integer.parseInt(full.group(2));
            int d = Integer.parseInt(full.group(3));
            return clampDay(y, m, d);
        }
        Matcher md = Pattern.compile("(\\d{1,2})[-/.月](\\d{1,2})").matcher(s);
        if (md.find()) {
            int m = Integer.parseInt(md.group(1));
            int d = Integer.parseInt(md.group(2));
            return clampDay(fallbackYear, m, d);
        }
        return null;
    }

    private static LocalDate clampDay(int y, int m, int d) {
        if (m < 1 || m > 12 || d < 1) return null;
        int maxDay = YearMonth.of(y, m).lengthOfMonth();
        return LocalDate.of(y, m, Math.min(d, maxDay));
    }

    private String normalizeVoltageLevel(String raw) {
        String s = raw.trim();
        if (s.matches("^\\d+(?:\\.\\d+)?$")) {
            return s + "kV";
        }
        return s;
    }

    /**
     * 分组/全局收资进度总览（支持树级下钻汇总）
     */
    public Map<String, Object> getTreeSurveyOverview(Long rootProjectId) {
        List<LoadProject> visibleProjects = projectService.listProjects();
        if (rootProjectId != null && rootProjectId > 0L) {
            projectAccessService.checkCanViewTreeOrSummaryNode(rootProjectId);
        }

        LoadProject rootNode = null;
        Set<Long> scopeIds = new LinkedHashSet<>();
        if (rootProjectId != null && rootProjectId > 0L) {
            for (LoadProject p : visibleProjects) {
                if (Objects.equals(p.getProjectId(), rootProjectId)) {
                    rootNode = p;
                    break;
                }
            }
            if (rootNode != null) {
                if (rootNode.isGroupNode()) {
                    String prefix = (rootNode.getAncestors() != null ? rootNode.getAncestors() : "0") + "," + rootNode.getProjectId();
                    for (LoadProject p : visibleProjects) {
                        if (!p.isGroupNode()) {
                            String anc = p.getAncestors() != null ? p.getAncestors() : "";
                            if (anc.equals(prefix) || anc.startsWith(prefix + ",") || Objects.equals(p.getParentId(), rootProjectId)) {
                                scopeIds.add(p.getProjectId());
                            }
                        }
                    }
                } else {
                    scopeIds.add(rootNode.getProjectId());
                }
            }
        } else {
            for (LoadProject p : visibleProjects) {
                if (!p.isGroupNode() && projectAccessService.canAccessProject(p.getProjectId())) {
                    scopeIds.add(p.getProjectId());
                }
            }
        }

        List<LoadProject> leafProjects = visibleProjects.stream()
                .filter(p -> !p.isGroupNode() && scopeIds.contains(p.getProjectId()))
                .collect(Collectors.toList());

        List<Long> pids = leafProjects.stream().map(LoadProject::getProjectId).collect(Collectors.toList());
        Map<Long, LoadProjectSurvey> surveyByPid = new HashMap<>();
        Map<Long, Long> fileCountByPid = new HashMap<>();
        if (!pids.isEmpty()) {
            for (LoadProjectSurvey s : surveyMapper.selectList(
                    new LambdaQueryWrapper<LoadProjectSurvey>().in(LoadProjectSurvey::getProjectId, pids))) {
                surveyByPid.put(s.getProjectId(), s);
            }
            for (LoadProjectSurveyFile f : fileMapper.selectList(
                    new LambdaQueryWrapper<LoadProjectSurveyFile>().in(LoadProjectSurveyFile::getProjectId, pids))) {
                fileCountByPid.merge(f.getProjectId(), 1L, Long::sum);
            }
        }

        int currentYear = LocalDate.now().getYear();
        List<Integer> pastThreeYears = SurveyTemplateRegistry.getPastThreeYears(currentYear);
        Map<Integer, YearFeeAccumulator> yearAccMap = new LinkedHashMap<>();
        for (Integer y : pastThreeYears) {
            yearAccMap.put(y, new YearFeeAccumulator(y));
        }

        List<Map<String, Object>> items = new ArrayList<>();
        int completedCount = 0;
        int startedCount = 0;
        long sumPct = 0;
        double sumBuildArea = 0;
        double sumRoofArea = 0;
        double sumHeatArea = 0;
        double sumTransformerKva = 0;
        double sumEnergyFeeWan = 0;

        for (LoadProject p : leafProjects) {
            LoadProjectSurvey sv = surveyByPid.get(p.getProjectId());
            String tpl = sv != null
                    ? SurveyTemplateRegistry.normalizeTemplateType(sv.getTemplateType())
                    : SurveyTemplateRegistry.inferTemplateFromSceneType(p.getSceneType());
            String status = sv != null ? sv.getSurveyStatus() : "NOT_STARTED";
            int pct = sv != null && sv.getCompletenessPct() != null ? sv.getCompletenessPct() : 0;
            if (sv != null) startedCount++;
            if ("COMPLETED".equals(status) || "REVIEWED".equals(status)) completedCount++;
            sumPct += pct;

            Map<String, Object> rawSurveyData = null;
            if (sv != null) {
                if (sv.getBuildingAreaM2() != null) sumBuildArea += sv.getBuildingAreaM2().doubleValue();
                if (sv.getRoofAreaM2() != null) sumRoofArea += sv.getRoofAreaM2().doubleValue();
                if (sv.getHeatingAreaM2() != null) sumHeatArea += sv.getHeatingAreaM2().doubleValue();
                if (sv.getTransformerTotalKva() != null) sumTransformerKva += sv.getTransformerTotalKva().doubleValue();
                if (sv.getTotalEnergyFeeWan() != null) sumEnergyFeeWan += sv.getTotalEnergyFeeWan().doubleValue();
                if (sv.getSurveyJson() != null && !sv.getSurveyJson().trim().isEmpty()) {
                    try {
                        rawSurveyData = objectMapper.readValue(sv.getSurveyJson(), new TypeReference<Map<String, Object>>() {});
                    } catch (Exception ignored) {
                    }
                }
            }

            List<Map<String, Object>> projectYearList = SurveyTemplateRegistry.computePastThreeYearEnergyFees(rawSurveyData, currentYear);
            Map<String, Object> projectYearMap = new LinkedHashMap<>();
            for (Map<String, Object> yf : projectYearList) {
                Integer yr = SurveyTemplateRegistry.toInt(yf.get("year"));
                if (yr != null) {
                    projectYearMap.put(String.valueOf(yr), yf);
                    YearFeeAccumulator acc = yearAccMap.get(yr);
                    if (acc != null) {
                        acc.add(yf);
                    }
                }
            }

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("projectId", p.getProjectId());
            row.put("projectCode", p.getProjectCode());
            row.put("projectName", p.getProjectName());
            row.put("parentName", p.getParentName());
            row.put("regionName", p.getRegionName());
            row.put("voltageLevel", p.getVoltageLevel());
            row.put("sceneType", p.getSceneType());
            row.put("templateType", tpl);
            row.put("templateShortLabel", SurveyTemplateRegistry.getTemplateShortLabel(tpl));
            row.put("surveyStatus", status);
            row.put("unitName", sv != null && sv.getUnitName() != null && !sv.getUnitName().isEmpty() ? sv.getUnitName() : p.getProjectName());
            row.put("contactName", sv != null ? sv.getContactName() : "");
            row.put("contactPhone", sv != null ? sv.getContactPhone() : "");
            row.put("buildingAreaM2", sv != null ? sv.getBuildingAreaM2() : null);
            row.put("roofAreaM2", sv != null ? sv.getRoofAreaM2() : null);
            row.put("heatingAreaM2", sv != null ? sv.getHeatingAreaM2() : null);
            row.put("transformerTotalKva", sv != null ? sv.getTransformerTotalKva() : null);
            row.put("annualElecFeeWan", sv != null ? sv.getAnnualElecFeeWan() : null);
            row.put("annualWaterFeeWan", sv != null ? sv.getAnnualWaterFeeWan() : null);
            row.put("annualGasFeeWan", sv != null ? sv.getAnnualGasFeeWan() : null);
            row.put("annualHeatingFeeWan", sv != null ? sv.getAnnualHeatingFeeWan() : null);
            row.put("totalEnergyFeeWan", sv != null ? sv.getTotalEnergyFeeWan() : null);
            row.put("pastThreeYearFees", projectYearMap);
            row.put("pastThreeYearFeeList", projectYearList);
            row.put("completenessPct", pct);
            row.put("filledItemCount", sv != null ? sv.getFilledItemCount() : 0);
            row.put("totalItemCount", sv != null ? sv.getTotalItemCount() : 0);
            row.put("attachmentCount", fileCountByPid.getOrDefault(p.getProjectId(), 0L));
            row.put("surveyDate", sv != null ? sv.getSurveyDate() : "");
            row.put("surveyorName", sv != null ? sv.getSurveyorName() : "");
            row.put("updateTime", sv != null ? sv.getUpdateTime() : null);
            items.add(row);
        }

        List<Integer> activePastYears = new ArrayList<>();
        List<Map<String, Object>> summaryPastThreeYearFees = new ArrayList<>();
        for (YearFeeAccumulator acc : yearAccMap.values()) {
            if (acc.projectCount > 0 && acc.totalSum > 0) {
                activePastYears.add(acc.year);
                summaryPastThreeYearFees.add(acc.toSummaryMap());
            }
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("projectCount", leafProjects.size());
        summary.put("startedCount", startedCount);
        summary.put("completedCount", completedCount);
        summary.put("avgCompletenessPct", leafProjects.isEmpty() ? 0 : (int) Math.round(sumPct * 1.0 / leafProjects.size()));
        summary.put("totalBuildingAreaM2", SurveyTemplateRegistry.round2(sumBuildArea));
        summary.put("totalRoofAreaM2", SurveyTemplateRegistry.round2(sumRoofArea));
        summary.put("totalHeatingAreaM2", SurveyTemplateRegistry.round2(sumHeatArea));
        summary.put("totalTransformerKva", SurveyTemplateRegistry.round2(sumTransformerKva));
        summary.put("totalEnergyFeeWan", SurveyTemplateRegistry.round4(sumEnergyFeeWan));
        summary.put("pastThreeYears", activePastYears);
        summary.put("pastThreeYearFees", summaryPastThreeYearFees);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("rootProjectId", rootProjectId);
        out.put("rootProjectName", rootNode != null ? rootNode.getProjectName() : "全部可见项目");
        out.put("summary", summary);
        out.put("items", items);
        return out;
    }

    private static final class YearFeeAccumulator {
        final int year;
        double elecSum = 0.0;
        double waterSum = 0.0;
        double gasSum = 0.0;
        double heatingSum = 0.0;
        double totalSum = 0.0;
        boolean hasElec = false;
        boolean hasWater = false;
        boolean hasGas = false;
        boolean hasHeating = false;
        int projectCount = 0;

        YearFeeAccumulator(int year) {
            this.year = year;
        }

        void add(Map<String, Object> item) {
            Double total = SurveyTemplateRegistry.toDouble(item.get("totalWan"));
            if (total == null || total <= 0) {
                return;
            }
            Double e = SurveyTemplateRegistry.toDouble(item.get("elecWan"));
            Double w = SurveyTemplateRegistry.toDouble(item.get("waterWan"));
            Double g = SurveyTemplateRegistry.toDouble(item.get("gasWan"));
            Double h = SurveyTemplateRegistry.toDouble(item.get("heatingWan"));
            if (e != null && e > 0) {
                elecSum += e;
                hasElec = true;
            }
            if (w != null && w > 0) {
                waterSum += w;
                hasWater = true;
            }
            if (g != null && g > 0) {
                gasSum += g;
                hasGas = true;
            }
            if (h != null && h > 0) {
                heatingSum += h;
                hasHeating = true;
            }
            totalSum += total;
            projectCount++;
        }

        Map<String, Object> toSummaryMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("year", year);
            m.put("elecWan", hasElec ? SurveyTemplateRegistry.round4(elecSum) : null);
            m.put("waterWan", hasWater ? SurveyTemplateRegistry.round4(waterSum) : null);
            m.put("gasWan", hasGas ? SurveyTemplateRegistry.round4(gasSum) : null);
            m.put("heatingWan", hasHeating ? SurveyTemplateRegistry.round4(heatingSum) : null);
            m.put("totalWan", SurveyTemplateRegistry.round4(totalSum));
            m.put("projectCount", projectCount);
            return m;
        }
    }

    // ==================== 附件上传、鉴权预览下载与逻辑删除 ====================

    public List<LoadProjectSurveyFile> listAttachments(Long projectId) {
        if (projectId == null || projectId <= 0L) {
            return Collections.emptyList();
        }
        return fileMapper.selectList(new LambdaQueryWrapper<LoadProjectSurveyFile>()
                .eq(LoadProjectSurveyFile::getProjectId, projectId)
                .orderByDesc(LoadProjectSurveyFile::getFileId));
    }

    @Transactional(rollbackFor = Exception.class)
    public LoadProjectSurveyFile uploadAttachment(
            Long projectId,
            String sectionCode,
            String itemLabel,
            MultipartFile file,
            String username) throws IOException {
        LoadProject project = projectAccessService.checkLeafProjectExecutable(projectId);
        return uploadAttachmentForAuthorizedProject(project, sectionCode, itemLabel, file, username);
    }

    @Transactional(rollbackFor = Exception.class)
    public LoadProjectSurveyFile uploadAttachmentForAuthorizedProject(
            LoadProject project,
            String sectionCode,
            String itemLabel,
            MultipartFile file,
            String username) throws IOException {
        Long pid = project.getProjectId();
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请选择要上传的附件或照片！");
        }
        if (file.getSize() > MAX_FILE_BYTES) {
            throw new IllegalArgumentException("单个附件大小不能超过 20 MB！");
        }
        String originalName = sanitizeFilename(file.getOriginalFilename());
        String ext = extractExtension(originalName);
        if (!ALLOWED_EXTS.contains(ext)) {
            throw new IllegalArgumentException("不支持的文件类型 [." + ext + "]，允许图片/PDF/Office/CAD/ZIP！");
        }

        // 单项目附件总数与总容量配额校验，防止公开分享或恶意上传打满磁盘
        List<LoadProjectSurveyFile> existingFiles = listAttachments(pid);
        if (existingFiles.size() >= MAX_PROJECT_ATTACHMENTS) {
            throw new IllegalArgumentException("单个项目最多允许上传 " + MAX_PROJECT_ATTACHMENTS + " 个附件！");
        }
        long existingTotalBytes = 0L;
        for (LoadProjectSurveyFile ef : existingFiles) {
            if (ef != null && ef.getFileSize() != null && ef.getFileSize() > 0L) {
                existingTotalBytes += ef.getFileSize();
            }
        }
        if (existingTotalBytes + file.getSize() > MAX_PROJECT_ATTACHMENT_BYTES) {
            throw new IllegalArgumentException("该项目附件总容量已超过 200 MB 上限，请清理后再上传！");
        }

        Path baseDir = resolveBaseUploadPath();
        Path projectDir = baseDir.resolve("survey").resolve("project-" + pid).normalize();
        if (!projectDir.startsWith(baseDir)) {
            throw new IllegalArgumentException("非法存储路径！");
        }
        Files.createDirectories(projectDir);

        String storedName = UUID.randomUUID().toString().replace("-", "") + "." + ext;
        Path destPath = projectDir.resolve(storedName).normalize();
        if (!destPath.startsWith(projectDir)) {
            throw new IllegalArgumentException("非法文件名路径！");
        }

        boolean fileWritten = false;
        try {
            try (InputStream rawIn = file.getInputStream();
                 BufferedInputStream bis = new BufferedInputStream(rawIn)) {
                bis.mark(64);
                byte[] header = new byte[32];
                int readLen = readFullyUpTo(bis, header);
                validateFileMagicBytes(ext, header, readLen);
                bis.reset();
                Files.copy(bis, destPath, StandardCopyOption.REPLACE_EXISTING);
                fileWritten = true;
            }

            LoadProjectSurvey survey = findEntityByProjectId(pid);
            LoadProjectSurveyFile rec = new LoadProjectSurveyFile();
            rec.setProjectId(pid);
            rec.setSurveyId(survey != null ? survey.getSurveyId() : null);
            String cleanSection = (sectionCode != null && !sectionCode.trim().isEmpty())
                    ? truncate(sectionCode.trim().toUpperCase(Locale.ROOT), 64)
                    : "OTHER";
            rec.setSectionCode(cleanSection);
            rec.setItemLabel(itemLabel != null ? truncate(itemLabel.trim(), 128) : "");
            rec.setOriginalName(truncate(originalName, 255));
            rec.setStoragePath("survey/project-" + pid + "/" + storedName);
            rec.setContentType(resolveSafeContentTypeByExt(ext));
            rec.setFileSize(file.getSize());
            rec.setIsImage(IMAGE_EXTS.contains(ext) ? 1 : 0);
            rec.setUploadBy((username != null && !username.trim().isEmpty()) ? truncate(username.trim(), 64) : "admin");
            rec.setCreateTime(new Date());
            rec.setDelFlag("0");
            fileMapper.insert(rec);
            return rec;
        } catch (IOException | RuntimeException ex) {
            if (fileWritten) {
                try {
                    Files.deleteIfExists(destPath);
                } catch (IOException ignored) {
                }
            }
            throw ex;
        }
    }

    public static String resolveSafeContentTypeByExt(String ext) {
        if (ext == null) {
            return "application/octet-stream";
        }
        String mime = SAFE_INLINE_MIME_BY_EXT.get(ext.trim().toLowerCase(Locale.ROOT));
        return mime != null ? mime : "application/octet-stream";
    }

    public static String resolveSafeDownloadContentType(LoadProjectSurveyFile meta) {
        if (meta == null) {
            return "application/octet-stream";
        }
        String name = meta.getOriginalName() != null ? meta.getOriginalName() : meta.getStoragePath();
        int idx = name != null ? name.lastIndexOf('.') : -1;
        String ext = (idx >= 0 && idx < name.length() - 1) ? name.substring(idx + 1).toLowerCase(Locale.ROOT) : "";
        return resolveSafeContentTypeByExt(ext);
    }

    public static boolean isSafeInlineContentType(String contentType) {
        return contentType != null && SAFE_INLINE_MIMES.contains(contentType.trim().toLowerCase(Locale.ROOT));
    }

    private static int readFullyUpTo(InputStream is, byte[] buf) throws IOException {
        int total = 0;
        while (total < buf.length) {
            int n = is.read(buf, total, buf.length - total);
            if (n < 0) break;
            total += n;
        }
        return total;
    }

    private static void validateFileMagicBytes(String ext, byte[] h, int len) {
        if ("png".equals(ext)) {
            if (len < 8 || (h[0] & 0xFF) != 0x89 || h[1] != 0x50 || h[2] != 0x4E || h[3] != 0x47
                    || h[4] != 0x0D || h[5] != 0x0A || h[6] != 0x1A || h[7] != 0x0A) {
                throw new IllegalArgumentException("文件内容与 PNG 图片格式不匹配，已拒绝上传！");
            }
        } else if ("jpg".equals(ext) || "jpeg".equals(ext)) {
            if (len < 3 || (h[0] & 0xFF) != 0xFF || (h[1] & 0xFF) != 0xD8 || (h[2] & 0xFF) != 0xFF) {
                throw new IllegalArgumentException("文件内容与 JPG 图片格式不匹配，已拒绝上传！");
            }
        } else if ("gif".equals(ext)) {
            if (len < 6 || h[0] != 'G' || h[1] != 'I' || h[2] != 'F' || h[3] != '8'
                    || (h[4] != '7' && h[4] != '9') || h[5] != 'a') {
                throw new IllegalArgumentException("文件内容与 GIF 图片格式不匹配，已拒绝上传！");
            }
        } else if ("bmp".equals(ext)) {
            if (len < 2 || h[0] != 'B' || h[1] != 'M') {
                throw new IllegalArgumentException("文件内容与 BMP 图片格式不匹配，已拒绝上传！");
            }
        } else if ("webp".equals(ext)) {
            if (len < 12 || h[0] != 'R' || h[1] != 'I' || h[2] != 'F' || h[3] != 'F'
                    || h[8] != 'W' || h[9] != 'E' || h[10] != 'B' || h[11] != 'P') {
                throw new IllegalArgumentException("文件内容与 WEBP 图片格式不匹配，已拒绝上传！");
            }
        } else if ("pdf".equals(ext)) {
            if (len < 5 || h[0] != '%' || h[1] != 'P' || h[2] != 'D' || h[3] != 'F' || h[4] != '-') {
                throw new IllegalArgumentException("文件内容与 PDF 格式不匹配，已拒绝上传！");
            }
        }
    }

    public AttachmentResource loadAttachmentResource(Long fileId) {
        LoadProjectSurveyFile rec = fileMapper.selectById(fileId);
        if (rec == null) {
            throw new IllegalArgumentException("附件不存在或已被删除！");
        }
        projectAccessService.checkProjectReadable(rec.getProjectId());
        return resolveAttachmentResource(rec);
    }

    public AttachmentResource loadAttachmentResourceForProject(Long fileId, Long expectedProjectId) {
        LoadProjectSurveyFile rec = fileMapper.selectById(fileId);
        if (rec == null || !Objects.equals(rec.getProjectId(), expectedProjectId)) {
            throw new SurveyShareInvalidException(404, "附件不存在或无权访问！");
        }
        return resolveAttachmentResource(rec);
    }

    private AttachmentResource resolveAttachmentResource(LoadProjectSurveyFile rec) {
        Path baseDir = resolveBaseUploadPath();
        Path resolved = baseDir.resolve(rec.getStoragePath()).normalize();
        if (!resolved.startsWith(baseDir) || !Files.exists(resolved)) {
            throw new IllegalArgumentException("附件物理文件不存在或路径越权！");
        }
        return new AttachmentResource(rec, new FileSystemResource(resolved.toFile()));
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteAttachment(Long fileId) {
        LoadProjectSurveyFile rec = fileMapper.selectById(fileId);
        if (rec == null) {
            return;
        }
        projectAccessService.checkLeafProjectExecutable(rec.getProjectId());
        fileMapper.deleteById(fileId);
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteOwnerAttachmentForProject(Long fileId, Long expectedProjectId) {
        LoadProjectSurveyFile rec = fileMapper.selectById(fileId);
        if (rec == null || !Objects.equals(rec.getProjectId(), expectedProjectId)) {
            throw new SurveyShareInvalidException(404, "附件不存在或已被删除！");
        }
        if (!isOwnerUploaded(rec)) {
            throw new SurveyShareInvalidException(403, "仅允许删除业主自行上传的附件，内部归档资料不可删除！");
        }
        fileMapper.deleteById(fileId);
    }

    public static boolean isOwnerUploaded(LoadProjectSurveyFile rec) {
        return rec != null && rec.getUploadBy() != null && rec.getUploadBy().startsWith("业主");
    }

    public Map<String, Object> recomputeCompleteness(LoadProject project) {
        Long pid = project.getProjectId();
        LoadProjectSurvey entity = findEntityByProjectId(pid);
        String templateType = entity != null
                ? SurveyTemplateRegistry.normalizeTemplateType(entity.getTemplateType())
                : SurveyTemplateRegistry.inferTemplateFromSceneType(project.getSceneType());
        Map<String, Object> rawData = null;
        if (entity != null && entity.getSurveyJson() != null && !entity.getSurveyJson().trim().isEmpty()) {
            try {
                rawData = objectMapper.readValue(entity.getSurveyJson(), new TypeReference<Map<String, Object>>() {});
            } catch (Exception ignored) {
            }
        }
        Map<String, Object> surveyData = SurveyTemplateRegistry.mergeWithDefaults(
                templateType, rawData, project.getProjectName());
        int attachmentCount = listAttachments(pid).size();
        Map<String, Object> calc = SurveyTemplateRegistry.computeCompletenessAndMetrics(
                templateType, surveyData, attachmentCount);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("completeness", calc.get("completeness"));
        out.put("attachmentCount", attachmentCount);
        return out;
    }

    public static class AttachmentResource {
        private final LoadProjectSurveyFile meta;
        private final Resource resource;

        public AttachmentResource(LoadProjectSurveyFile meta, Resource resource) {
            this.meta = meta;
            this.resource = resource;
        }

        public LoadProjectSurveyFile getMeta() { return meta; }
        public Resource getResource() { return resource; }
    }

    // ==================== 内部辅助 ====================

    private Long resolveReadableProjectId(Long projectId) {
        if (projectId != null && projectId > 0L) {
            projectAccessService.checkProjectReadable(projectId);
            return projectId;
        }
        return projectAccessService.resolveTargetLeafProjectId(null);
    }

    private Map<String, Object> buildProjectLinkage(Long pid) {
        Map<String, Object> link = new LinkedHashMap<>();
        long batchCount = batchMapper != null
                ? batchMapper.selectCount(new LambdaQueryWrapper<LoadImportBatch>().eq(LoadImportBatch::getProjectId, pid))
                : 0L;
        long simTaskCount = simTaskMapper != null
                ? simTaskMapper.selectCount(new LambdaQueryWrapper<LoadSimTask>().eq(LoadSimTask::getProjectId, pid))
                : 0L;
        link.put("batchCount", batchCount);
        link.put("simTaskCount", simTaskCount);
        if (moduleConfigService != null) {
            link.put("hasRooftopPv", Boolean.TRUE.equals(moduleConfigService.getSavedPayload(pid, "ROOFTOP_PV").get("exists")));
            link.put("hasPvEstimate", Boolean.TRUE.equals(moduleConfigService.getSavedPayload(pid, "PV_ESTIMATE").get("exists")));
            link.put("hasPvStorage", Boolean.TRUE.equals(moduleConfigService.getSavedPayload(pid, "PV_STORAGE").get("exists")));
            link.put("hasHeatPumpConfig", Boolean.TRUE.equals(moduleConfigService.getSavedPayload(pid, "HEAT_PUMP_CONFIG").get("exists")));
        }
        return link;
    }

    private Path resolveBaseUploadPath() {
        String dir = (uploadDir != null && !uploadDir.trim().isEmpty()) ? uploadDir.trim() : "./data/uploads";
        return Paths.get(dir).toAbsolutePath().normalize();
    }

    private String sanitizeFilename(String raw) {
        String name = (raw == null || raw.trim().isEmpty()) ? "attachment.bin" : raw.trim();
        name = name.replace("\\", "/");
        int idx = name.lastIndexOf('/');
        if (idx >= 0) {
            name = name.substring(idx + 1);
        }
        return name.replaceAll("[\\r\\n\\t]", "_");
    }

    private String extractExtension(String filename) {
        int idx = filename.lastIndexOf('.');
        if (idx < 0 || idx == filename.length() - 1) {
            return "";
        }
        return filename.substring(idx + 1).trim().toLowerCase(Locale.ROOT);
    }

    private String normalizeStatus(String raw) {
        if (raw == null) return "DRAFT";
        String s = raw.trim().toUpperCase(Locale.ROOT);
        if ("COMPLETED".equals(s) || "REVIEWED".equals(s)) {
            return s;
        }
        return "DRAFT";
    }

    private String truncate(String s, int maxLen) {
        if (s == null) return "";
        return s.length() > maxLen ? s.substring(0, maxLen) : s;
    }

    private BigDecimal toDec(Object val, int scale) {
        Double d = SurveyTemplateRegistry.toDouble(val);
        if (d == null) return null;
        return BigDecimal.valueOf(d).setScale(scale, BigDecimal.ROUND_HALF_UP);
    }
}

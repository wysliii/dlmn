package com.ruoyi.loadsim.survey.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.mapper.LoadProjectMapper;
import com.ruoyi.loadsim.survey.domain.LoadProjectSurvey;
import com.ruoyi.loadsim.survey.domain.LoadProjectSurveyFile;
import com.ruoyi.loadsim.survey.domain.LoadProjectSurveyShare;
import com.ruoyi.loadsim.survey.mapper.LoadProjectSurveyShareMapper;
import com.ruoyi.security.ProjectAccessService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.security.SecureRandom;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.regex.Pattern;

/**
 * 项目收资情况表免登录分享服务：
 * - 内部管理：生成/配置/停用/重置免登录分享链接与查看业主填报动态
 * - 公开填报：基于高熵 shareToken 免登录获取收资表、自动保存草稿与上传现场附件
 */
@Service
public class ProjectSurveyShareService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Pattern TOKEN_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{16,64}$");
    private static final int DEFAULT_EXPIRE_DAYS = 30;

    private final LoadProjectSurveyShareMapper shareMapper;
    private final LoadProjectMapper projectMapper;
    private final ProjectAccessService projectAccessService;
    private final ProjectSurveyService surveyService;

    @Autowired(required = false)
    private PlatformTransactionManager transactionManager;

    public ProjectSurveyShareService(
            LoadProjectSurveyShareMapper shareMapper,
            LoadProjectMapper projectMapper,
            ProjectAccessService projectAccessService,
            ProjectSurveyService surveyService) {
        this.shareMapper = shareMapper;
        this.projectMapper = projectMapper;
        this.projectAccessService = projectAccessService;
        this.surveyService = surveyService;
    }

    // ==================== 内部管理接口 ====================

    public Map<String, Object> getShareConfig(Long projectId) {
        LoadProject project = projectAccessService.checkLeafProjectExecutable(projectId);
        LoadProjectSurveyShare share = findByProjectId(project.getProjectId());
        return buildAdminShareDto(project, share);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> saveOrCreateShare(Long projectId, Map<String, Object> body, String username) {
        LoadProject project = projectAccessService.checkLeafProjectExecutable(projectId);
        Long pid = project.getProjectId();
        Map<String, Object> payload = body != null ? body : Collections.emptyMap();
        String operator = normalizeOperator(username);
        Date now = new Date();

        LoadProjectSurveyShare existing = findByProjectId(pid);
        if (existing == null) {
            LoadProjectSurveyShare entity = new LoadProjectSurveyShare();
            entity.setProjectId(pid);
            entity.setShareToken(generateToken());
            entity.setEnabled(parseFlag(payload.get("enabled"), 1));
            entity.setAllowUpload(parseFlag(payload.get("allowUpload"), 1));
            entity.setRemark(truncate(str(payload.get("remark")), 500));
            if (hasExpireInstruction(payload)) {
                entity.setExpireTime(resolveExpireTime(payload, now));
            } else {
                entity.setExpireTime(addDays(now, DEFAULT_EXPIRE_DAYS));
            }
            entity.setCreateBy(operator);
            entity.setCreateTime(now);
            entity.setUpdateBy(operator);
            entity.setUpdateTime(now);
            entity.setLastFillerName("");
            entity.setSaveCount(0);
            entity.setDelFlag("0");
            entity.setDelToken(0L);
            try {
                shareMapper.insert(entity);
            } catch (DuplicateKeyException dup) {
                return retrySaveShareInFreshTx(project, pid, payload, operator, now, dup);
            }
            return buildAdminShareDto(project, entity);
        }

        applyAdminPatch(existing, payload, operator, now);
        shareMapper.updateById(existing);
        return buildAdminShareDto(project, existing);
    }

    private Map<String, Object> retrySaveShareInFreshTx(
            LoadProject project,
            Long pid,
            Map<String, Object> payload,
            String operator,
            Date now,
            DuplicateKeyException dup) {
        if (transactionManager != null) {
            TransactionTemplate tt = new TransactionTemplate(transactionManager);
            tt.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            return tt.execute(txStatus -> applyShareDuplicateRetry(project, pid, payload, operator, now, dup));
        }
        return applyShareDuplicateRetry(project, pid, payload, operator, now, dup);
    }

    private Map<String, Object> applyShareDuplicateRetry(
            LoadProject project,
            Long pid,
            Map<String, Object> payload,
            String operator,
            Date now,
            DuplicateKeyException dup) {
        LoadProjectSurveyShare retry = findByProjectId(pid);
        if (retry == null) {
            throw dup;
        }
        applyAdminPatch(retry, payload, operator, now);
        shareMapper.updateById(retry);
        return buildAdminShareDto(project, retry);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> resetShareToken(Long projectId, String username) {
        LoadProject project = projectAccessService.checkLeafProjectExecutable(projectId);
        Long pid = project.getProjectId();
        LoadProjectSurveyShare existing = findByProjectId(pid);
        if (existing == null) {
            return saveOrCreateShare(pid, Collections.emptyMap(), username);
        }
        existing.setShareToken(generateToken());
        existing.setUpdateBy(normalizeOperator(username));
        existing.setUpdateTime(new Date());
        shareMapper.updateById(existing);
        return buildAdminShareDto(project, existing);
    }

    // ==================== 公开免登录接口 ====================

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> getPublicSurveyDetail(String shareToken) {
        ValidatedShare ctx = validateActiveShare(shareToken);
        LoadProjectSurveyShare share = ctx.share;
        LoadProject project = ctx.project;

        Date accessNow = new Date();
        shareMapper.update(null, new LambdaUpdateWrapper<LoadProjectSurveyShare>()
                .eq(LoadProjectSurveyShare::getShareId, share.getShareId())
                .eq(LoadProjectSurveyShare::getShareToken, share.getShareToken())
                .eq(LoadProjectSurveyShare::getEnabled, 1)
                .set(LoadProjectSurveyShare::getLastAccessTime, accessNow));

        Map<String, Object> detail = surveyService.buildSurveyDetailForProject(project);
        String surveyStatus = str(detail.get("surveyStatus"));
        boolean readOnly = "REVIEWED".equalsIgnoreCase(surveyStatus);
        boolean allowUpload = share.getAllowUpload() != null && share.getAllowUpload() == 1;

        @SuppressWarnings("unchecked")
        List<LoadProjectSurveyFile> rawFiles = detail.get("attachments") instanceof List
                ? (List<LoadProjectSurveyFile>) detail.get("attachments")
                : Collections.<LoadProjectSurveyFile>emptyList();
        List<Map<String, Object>> safeFiles = new ArrayList<>(rawFiles.size());
        for (LoadProjectSurveyFile f : rawFiles) {
            boolean canDelete = !readOnly && allowUpload && ProjectSurveyService.isOwnerUploaded(f);
            safeFiles.add(toSafeAttachmentDto(f, canDelete));
        }

        Map<String, Object> shareMeta = new LinkedHashMap<>();
        shareMeta.put("allowUpload", allowUpload);
        shareMeta.put("expireTime", share.getExpireTime());
        shareMeta.put("shareRemark", share.getRemark() != null ? share.getRemark() : "");
        shareMeta.put("lastSaveTime", share.getLastSaveTime());
        shareMeta.put("lastFillerName", share.getLastFillerName() != null ? share.getLastFillerName() : "");
        shareMeta.put("saveCount", share.getSaveCount() != null ? share.getSaveCount() : 0);
        shareMeta.put("readOnly", readOnly);
        shareMeta.put("readOnlyReason", readOnly ? "该收资表已完成内部审核归档，当前仅支持查看，如需修改请联系项目负责人" : "");

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("projectName", project.getProjectName());
        out.put("regionName", project.getRegionName() != null ? project.getRegionName() : "");
        out.put("templateType", detail.get("templateType"));
        out.put("templateTitle", detail.get("templateTitle"));
        out.put("templateShortLabel", detail.get("templateShortLabel"));
        out.put("surveyStatus", surveyStatus);
        out.put("surveyDate", detail.get("surveyDate"));
        out.put("remark", detail.get("remark"));
        out.put("updateTime", detail.get("updateTime"));
        out.put("sections", detail.get("sections"));
        out.put("surveyData", detail.get("surveyData"));
        out.put("completeness", detail.get("completeness"));
        out.put("metrics", detail.get("metrics"));
        out.put("standardRows", detail.get("standardRows"));
        out.put("attachments", safeFiles);
        out.put("shareMeta", shareMeta);
        return out;
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> savePublicSurvey(String shareToken, Map<String, Object> payload) {
        ValidatedShare ctx = validateActiveShare(shareToken);
        LoadProjectSurveyShare share = ctx.share;
        LoadProject project = ctx.project;

        Map<String, Object> safePayload = payload != null ? payload : Collections.emptyMap();
        String fillerName = extractFillerName(safePayload);
        String operator = fillerName.isEmpty() ? "业主在线填报" : truncate("业主:" + fillerName, 64);

        Map<String, Object> savedDetail = surveyService.saveSurveyForAuthorizedProject(
                project, safePayload, operator, true, true, true);

        Date now = new Date();
        LambdaUpdateWrapper<LoadProjectSurveyShare> uw = new LambdaUpdateWrapper<LoadProjectSurveyShare>()
                .eq(LoadProjectSurveyShare::getShareId, share.getShareId())
                .eq(LoadProjectSurveyShare::getShareToken, share.getShareToken())
                .eq(LoadProjectSurveyShare::getEnabled, 1)
                .set(LoadProjectSurveyShare::getLastAccessTime, now)
                .set(LoadProjectSurveyShare::getLastSaveTime, now)
                .setSql("save_count = save_count + 1");
        if (!fillerName.isEmpty()) {
            uw.set(LoadProjectSurveyShare::getLastFillerName, fillerName);
        }
        int updatedRows = shareMapper.update(null, uw);
        if (updatedRows == 0) {
            throw new SurveyShareInvalidException(403, "该分享链接已停用或已重置，本次保存未生效！");
        }
        LoadProjectSurveyShare latestShare = shareMapper.selectById(share.getShareId());
        int latestCount = (latestShare != null && latestShare.getSaveCount() != null)
                ? latestShare.getSaveCount()
                : ((share.getSaveCount() != null ? share.getSaveCount() : 0) + 1);
        String latestFiller = !fillerName.isEmpty()
                ? fillerName
                : (latestShare != null && latestShare.getLastFillerName() != null ? latestShare.getLastFillerName() : "");

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("surveyStatus", savedDetail.get("surveyStatus"));
        out.put("updateTime", savedDetail.get("updateTime"));
        out.put("lastSaveTime", now);
        out.put("lastFillerName", latestFiller);
        out.put("saveCount", latestCount);
        out.put("completeness", savedDetail.get("completeness"));
        out.put("metrics", savedDetail.get("metrics"));
        out.put("standardRows", savedDetail.get("standardRows"));
        out.put("readOnly", false);
        return out;
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> uploadPublicAttachment(
            String shareToken,
            String sectionCode,
            String itemLabel,
            String fillerName,
            MultipartFile file) throws IOException {
        ValidatedShare ctx = validateActiveShare(shareToken);
        LoadProjectSurveyShare share = ctx.share;
        LoadProject project = ctx.project;

        if (share.getAllowUpload() == null || share.getAllowUpload() != 1) {
            throw new SurveyShareInvalidException(403, "当前分享链接未开启附件上传权限");
        }
        LoadProjectSurvey existingSurvey = surveyService.findEntityByProjectId(project.getProjectId());
        if (existingSurvey != null && "REVIEWED".equalsIgnoreCase(existingSurvey.getSurveyStatus())) {
            throw new SurveyShareInvalidException(403, "该收资表已完成内部审核归档，当前仅支持查看，不可上传附件");
        }

        String cleanFiller = truncate(str(fillerName), 32);
        String operator = cleanFiller.isEmpty() ? "业主在线填报" : truncate("业主:" + cleanFiller, 64);
        LoadProjectSurveyFile saved = surveyService.uploadAttachmentForAuthorizedProject(
                project, sectionCode, itemLabel, file, operator);

        Date now = new Date();
        LambdaUpdateWrapper<LoadProjectSurveyShare> uw = new LambdaUpdateWrapper<LoadProjectSurveyShare>()
                .eq(LoadProjectSurveyShare::getShareId, share.getShareId())
                .eq(LoadProjectSurveyShare::getShareToken, share.getShareToken())
                .eq(LoadProjectSurveyShare::getEnabled, 1)
                .eq(LoadProjectSurveyShare::getAllowUpload, 1)
                .set(LoadProjectSurveyShare::getLastAccessTime, now)
                .set(LoadProjectSurveyShare::getLastSaveTime, now);
        if (!cleanFiller.isEmpty()) {
            uw.set(LoadProjectSurveyShare::getLastFillerName, cleanFiller);
        }
        int updatedRows = shareMapper.update(null, uw);
        if (updatedRows == 0) {
            throw new SurveyShareInvalidException(403, "分享链接已停用、重置或关闭了附件上传权限！");
        }

        Map<String, Object> compInfo = surveyService.recomputeCompleteness(project);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("file", toSafeAttachmentDto(saved, true));
        out.put("completeness", compInfo.get("completeness"));
        out.put("attachmentCount", compInfo.get("attachmentCount"));
        return out;
    }

    public ProjectSurveyService.AttachmentResource loadPublicAttachmentResource(String shareToken, Long fileId) {
        ValidatedShare ctx = validateActiveShare(shareToken);
        return surveyService.loadAttachmentResourceForProject(fileId, ctx.project.getProjectId());
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> deletePublicAttachment(String shareToken, Long fileId) {
        ValidatedShare ctx = validateActiveShare(shareToken);
        LoadProjectSurveyShare share = ctx.share;
        LoadProject project = ctx.project;

        if (share.getAllowUpload() == null || share.getAllowUpload() != 1) {
            throw new SurveyShareInvalidException(403, "当前分享链接未开启附件操作权限");
        }
        LoadProjectSurvey existingSurvey = surveyService.findEntityByProjectId(project.getProjectId());
        if (existingSurvey != null && "REVIEWED".equalsIgnoreCase(existingSurvey.getSurveyStatus())) {
            throw new SurveyShareInvalidException(403, "该收资表已完成内部审核归档，当前仅支持查看，不可删除附件");
        }

        surveyService.deleteOwnerAttachmentForProject(fileId, project.getProjectId());

        Map<String, Object> compInfo = surveyService.recomputeCompleteness(project);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("fileId", fileId);
        out.put("completeness", compInfo.get("completeness"));
        out.put("attachmentCount", compInfo.get("attachmentCount"));
        return out;
    }

    // ==================== 校验与辅助方法 ====================

    private ValidatedShare validateActiveShare(String shareToken) {
        String token = shareToken != null ? shareToken.trim() : "";
        if (token.isEmpty() || !TOKEN_PATTERN.matcher(token).matches()) {
            throw new SurveyShareInvalidException(404, "分享链接不存在或格式无效");
        }
        LoadProjectSurveyShare share = shareMapper.selectOne(
                new LambdaQueryWrapper<LoadProjectSurveyShare>()
                        .eq(LoadProjectSurveyShare::getShareToken, token)
                        .last("LIMIT 1"));
        if (share == null) {
            throw new SurveyShareInvalidException(404, "分享链接不存在或已被重置失效，请联系项目负责人获取最新链接");
        }
        LoadProject project = projectMapper.selectById(share.getProjectId());
        if (project == null || project.isGroupNode()) {
            throw new SurveyShareInvalidException(404, "关联项目不存在或已被删除");
        }
        if (share.getEnabled() == null || share.getEnabled() != 1) {
            throw new SurveyShareInvalidException(410, "该收资表分享链接已暂停关闭，请联系项目负责人重新开启");
        }
        if (share.getExpireTime() != null && share.getExpireTime().before(new Date())) {
            throw new SurveyShareInvalidException(410, "该收资表分享链接已过期，请联系项目负责人延期或重新生成链接");
        }
        return new ValidatedShare(share, project);
    }

    private LoadProjectSurveyShare findByProjectId(Long projectId) {
        if (projectId == null || projectId <= 0L) {
            return null;
        }
        return shareMapper.selectOne(
                new LambdaQueryWrapper<LoadProjectSurveyShare>()
                        .eq(LoadProjectSurveyShare::getProjectId, projectId)
                        .last("LIMIT 1"));
    }

    private void applyAdminPatch(
            LoadProjectSurveyShare entity,
            Map<String, Object> payload,
            String operator,
            Date now) {
        if (payload.containsKey("enabled")) {
            entity.setEnabled(parseFlag(payload.get("enabled"), entity.getEnabled() != null ? entity.getEnabled() : 1));
        }
        if (payload.containsKey("allowUpload")) {
            entity.setAllowUpload(parseFlag(payload.get("allowUpload"), entity.getAllowUpload() != null ? entity.getAllowUpload() : 1));
        }
        if (payload.containsKey("remark")) {
            entity.setRemark(truncate(str(payload.get("remark")), 500));
        }
        if (hasExpireInstruction(payload)) {
            entity.setExpireTime(resolveExpireTime(payload, now));
        }
        entity.setUpdateBy(operator);
        entity.setUpdateTime(now);
    }

    private boolean hasExpireInstruction(Map<String, Object> payload) {
        return payload.containsKey("expireDays")
                || payload.containsKey("expireTime")
                || payload.containsKey("clearExpire");
    }

    private Date resolveExpireTime(Map<String, Object> payload, Date now) {
        if (Boolean.TRUE.equals(payload.get("clearExpire"))) {
            return null;
        }
        if (payload.containsKey("expireDays") && payload.get("expireDays") != null) {
            Integer days = SurveyTemplateRegistry.toInt(payload.get("expireDays"));
            if (days != null) {
                return days <= 0 ? null : addDays(now, days);
            }
        }
        if (payload.containsKey("expireTime")) {
            Object raw = payload.get("expireTime");
            if (raw == null) {
                return null;
            }
            String s = String.valueOf(raw).trim();
            if (s.isEmpty() || "null".equalsIgnoreCase(s)) {
                return null;
            }
            Date parsed = parseDateTime(s);
            if (parsed == null) {
                throw new IllegalArgumentException("有效期时间格式无效: " + s);
            }
            return parsed;
        }
        return null;
    }

    private Date parseDateTime(String s) {
        String[] patterns = new String[]{"yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd"};
        for (String p : patterns) {
            try {
                SimpleDateFormat sdf = new SimpleDateFormat(p);
                sdf.setLenient(false);
                Date d = sdf.parse(s);
                if ("yyyy-MM-dd".equals(p)) {
                    Calendar cal = Calendar.getInstance();
                    cal.setTime(d);
                    cal.set(Calendar.HOUR_OF_DAY, 23);
                    cal.set(Calendar.MINUTE, 59);
                    cal.set(Calendar.SECOND, 59);
                    cal.set(Calendar.MILLISECOND, 0);
                    return cal.getTime();
                }
                return d;
            } catch (ParseException ignored) {
            }
        }
        return null;
    }

    private Date addDays(Date base, int days) {
        Calendar cal = Calendar.getInstance();
        cal.setTime(base);
        cal.add(Calendar.DAY_OF_MONTH, days);
        return cal.getTime();
    }

    private Map<String, Object> buildAdminShareDto(LoadProject project, LoadProjectSurveyShare share) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("exists", share != null);
        out.put("projectId", project.getProjectId());
        out.put("projectName", project.getProjectName());
        if (share == null) {
            out.put("enabled", 1);
            out.put("allowUpload", 1);
            out.put("remark", "");
            out.put("expired", false);
            return out;
        }
        boolean expired = share.getExpireTime() != null && share.getExpireTime().before(new Date());
        out.put("shareId", share.getShareId());
        out.put("shareToken", share.getShareToken());
        out.put("sharePath", "/survey-share/" + share.getShareToken());
        out.put("enabled", share.getEnabled() != null ? share.getEnabled() : 1);
        out.put("expireTime", share.getExpireTime());
        out.put("expired", expired);
        out.put("allowUpload", share.getAllowUpload() != null ? share.getAllowUpload() : 1);
        out.put("remark", share.getRemark() != null ? share.getRemark() : "");
        out.put("lastAccessTime", share.getLastAccessTime());
        out.put("lastSaveTime", share.getLastSaveTime());
        out.put("lastFillerName", share.getLastFillerName() != null ? share.getLastFillerName() : "");
        out.put("saveCount", share.getSaveCount() != null ? share.getSaveCount() : 0);
        out.put("createBy", share.getCreateBy());
        out.put("createTime", share.getCreateTime());
        out.put("updateBy", share.getUpdateBy());
        out.put("updateTime", share.getUpdateTime());
        return out;
    }

    private Map<String, Object> toSafeAttachmentDto(LoadProjectSurveyFile f, boolean canDelete) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("fileId", f.getFileId());
        dto.put("sectionCode", f.getSectionCode());
        dto.put("itemLabel", f.getItemLabel());
        dto.put("originalName", f.getOriginalName());
        dto.put("contentType", f.getContentType());
        dto.put("fileSize", f.getFileSize());
        dto.put("isImage", f.getIsImage());
        dto.put("createTime", f.getCreateTime());
        dto.put("uploaderLabel", ProjectSurveyService.isOwnerUploaded(f) ? "业主上传" : "项目团队");
        dto.put("canDelete", canDelete);
        return dto;
    }

    private String extractFillerName(Map<String, Object> payload) {
        String name = str(payload.get("fillerName"));
        if (!name.isEmpty()) {
            return truncate(name, 32);
        }
        Map<String, Object> surveyData = SurveyTemplateRegistry.asMap(payload.get("surveyData"));
        Map<String, Object> general = SurveyTemplateRegistry.asMap(surveyData.get("general"));
        String contact = str(general.get("contactName"));
        return truncate(contact, 32);
    }

    private String generateToken() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private int parseFlag(Object val, int defaultVal) {
        if (val == null) {
            return defaultVal;
        }
        if (val instanceof Boolean) {
            return ((Boolean) val) ? 1 : 0;
        }
        if (val instanceof Number) {
            return ((Number) val).intValue() != 0 ? 1 : 0;
        }
        String s = String.valueOf(val).trim().toLowerCase(Locale.ROOT);
        if ("true".equals(s) || "1".equals(s) || "yes".equals(s)) {
            return 1;
        }
        if ("false".equals(s) || "0".equals(s) || "no".equals(s)) {
            return 0;
        }
        return defaultVal;
    }

    private String normalizeOperator(String username) {
        return (username != null && !username.trim().isEmpty()) ? truncate(username.trim(), 64) : "admin";
    }

    private String str(Object obj) {
        return obj == null ? "" : String.valueOf(obj).trim();
    }

    private String truncate(String s, int maxLen) {
        if (s == null) {
            return "";
        }
        return s.length() > maxLen ? s.substring(0, maxLen) : s;
    }

    private static class ValidatedShare {
        private final LoadProjectSurveyShare share;
        private final LoadProject project;

        private ValidatedShare(LoadProjectSurveyShare share, LoadProject project) {
            this.share = share;
            this.project = project;
        }
    }
}

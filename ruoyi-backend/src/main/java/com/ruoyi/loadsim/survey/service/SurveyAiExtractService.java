package com.ruoyi.loadsim.survey.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.ai.api.AiChatRequest;
import com.ruoyi.ai.api.AiChatResponse;
import com.ruoyi.ai.api.AiExecutionContext;
import com.ruoyi.ai.api.AiMessage;
import com.ruoyi.ai.api.AiPromptGuard;
import com.ruoyi.ai.api.AiStructuredResult;
import com.ruoyi.ai.media.AiDocumentInput;
import com.ruoyi.ai.media.AiDocumentPreprocessor;
import com.ruoyi.ai.media.AiPreprocessedMedia;
import com.ruoyi.ai.service.AiGatewayService;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.survey.domain.LoadProjectSurveyFile;
import com.ruoyi.loadsim.survey.dto.SurveyAiDtos.ApplyRequest;
import com.ruoyi.loadsim.survey.dto.SurveyAiDtos.ConflictItemDto;
import com.ruoyi.loadsim.survey.dto.SurveyAiDtos.FieldProposalDto;
import com.ruoyi.loadsim.survey.dto.SurveyAiDtos.MissingItemDto;
import com.ruoyi.loadsim.survey.dto.SurveyAiDtos.RawConflictItem;
import com.ruoyi.loadsim.survey.dto.SurveyAiDtos.RawExtractOutput;
import com.ruoyi.loadsim.survey.dto.SurveyAiDtos.SelectedProposal;
import com.ruoyi.loadsim.survey.dto.SurveyAiDtos.ValidateRequest;
import com.ruoyi.security.ProjectAccessService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 项目收资资料 AI 智能抽取预填 + 双层逻辑矛盾校验 + 补数清单编排服务。
 */
@Service
public class SurveyAiExtractService {

    private static final Logger log = LoggerFactory.getLogger(SurveyAiExtractService.class);
    public static final String SCENE_CODE = "SURVEY_EXTRACT";

    private final ProjectSurveyService surveyService;
    private final ProjectAccessService projectAccessService;
    private final AiGatewayService aiGatewayService;
    private final AiDocumentPreprocessor documentPreprocessor;
    private final SurveyAiFieldCatalog fieldCatalog;
    private final SurveyConflictValidator conflictValidator;
    private final ObjectMapper objectMapper;

    public SurveyAiExtractService(
            ProjectSurveyService surveyService,
            ProjectAccessService projectAccessService,
            AiGatewayService aiGatewayService,
            AiDocumentPreprocessor documentPreprocessor,
            SurveyAiFieldCatalog fieldCatalog,
            SurveyConflictValidator conflictValidator,
            ObjectMapper objectMapper) {
        this.surveyService = surveyService;
        this.projectAccessService = projectAccessService;
        this.aiGatewayService = aiGatewayService;
        this.documentPreprocessor = documentPreprocessor;
        this.fieldCatalog = fieldCatalog;
        this.conflictValidator = conflictValidator;
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> extract(
            Long projectId,
            List<MultipartFile> uploadedFiles,
            List<Long> attachmentIds,
            String rawText,
            List<String> focusSections,
            boolean saveUploadedFiles,
            String username) throws IOException {
        LoadProject project = projectAccessService.checkLeafProjectExecutable(projectId);
        Map<String, Object> detail = surveyService.getSurveyDetail(projectId);
        String templateType = SurveyTemplateRegistry.normalizeTemplateType(String.valueOf(detail.get("templateType")));
        Map<String, Object> currentSurveyData = SurveyTemplateRegistry.asMap(detail.get("surveyData"));
        int currentAttachCount = detail.get("attachments") instanceof List ? ((List<?>) detail.get("attachments")).size() : 0;

        List<AiDocumentInput> allInputs = new ArrayList<>();
        List<LoadProjectSurveyFile> savedAttachments = new ArrayList<>();

        // 1. 读取新上传文件字节（若需归档，先读取字节再写入附件库，防止 MultipartFile 输入流被消耗）
        if (uploadedFiles != null) {
            for (MultipartFile mf : uploadedFiles) {
                if (mf == null || mf.isEmpty()) {
                    continue;
                }
                byte[] fileBytes = mf.getBytes();
                String originalName = mf.getOriginalFilename() != null ? mf.getOriginalFilename() : "upload";
                allInputs.add(new AiDocumentInput(originalName, "upload:" + originalName, fileBytes));

                if (saveUploadedFiles) {
                    try {
                        LoadProjectSurveyFile saved = surveyService.uploadAttachment(
                                projectId, "OTHER", "AI抽取资料",
                                new ByteArrayMultipartFile(mf.getName(), originalName, mf.getContentType(), fileBytes),
                                username);
                        savedAttachments.add(saved);
                    } catch (Exception ex) {
                        log.warn("归档 AI 上传资料 [{}] 失败（不中断抽取）: {}", originalName, ex.getMessage());
                    }
                }
            }
        }

        // 2. 读取已归档附件（严格校验属于同一 projectId，杜绝跨项目 IDOR）
        if (attachmentIds != null && !attachmentIds.isEmpty()) {
            Set<Long> seen = new HashSet<>();
            for (Long fid : attachmentIds) {
                if (fid == null || fid <= 0L || !seen.add(fid)) {
                    continue;
                }
                ProjectSurveyService.AttachmentResource ar = surveyService.loadAttachmentResourceForProject(fid, projectId);
                Path filePath = ar.getResource().getFile().toPath();
                allInputs.add(AiDocumentInput.fromPath(filePath, ar.getMeta().getOriginalName(), "attachment:" + ar.getMeta().getOriginalName()));
            }
        }

        // 3. 多模态文档预处理
        AiPreprocessedMedia media = documentPreprocessor.preprocess(allInputs, rawText);
        if (!media.hasUsableContent()) {
            throw new IllegalArgumentException("未检测到可解析的文本或图片内容，请检查上传文件格式或粘贴文字资料！");
        }

        // 4. 构造结构化抽取 Prompt
        String userPrompt = buildExtractPrompt(project, templateType, currentSurveyData, focusSections, media);
        AiChatRequest aiReq = new AiChatRequest();
        aiReq.setSceneCode(SCENE_CODE);
        aiReq.setMessages(Collections.singletonList(AiMessage.userWithParts(userPrompt, media.getImageParts())));
        AiExecutionContext ctx = new AiExecutionContext();
        ctx.setProjectId(projectId);
        ctx.setProjectName(project.getProjectName());
        ctx.setCallType("STRUCTURED");
        aiReq.setContext(ctx);

        // 5. 调用统一 AI 门面（自动 JSON 清洗 + Schema 校验 + 失败 1 次自修复）
        AiStructuredResult<RawExtractOutput> result = aiGatewayService.invokeJson(aiReq, RawExtractOutput.class);
        RawExtractOutput rawOut = result.getData() != null ? result.getData() : new RawExtractOutput();

        // 6. 字段白名单校验 + 单位换算 + 生成 Diff 提案
        SurveyAiFieldCatalog.BuildProposalsResult propRes = fieldCatalog.buildProposals(
                templateType, currentSurveyData, rawOut.getFields());

        // 7. 基于“当前值 + 默认勾选提案”生成预合并快照，计算完备率预览与规则矛盾
        List<SelectedProposal> defaultSelections = new ArrayList<>();
        for (FieldProposalDto p : propRes.getProposals()) {
            if (p.isDefaultChecked()) {
                SelectedProposal sp = new SelectedProposal();
                sp.setFieldKey(p.getFieldKey());
                sp.setValue(p.getProposedValue());
                sp.setListMergeMode(p.getListMergeMode());
                defaultSelections.add(sp);
            }
        }
        int totalAttachAfter = currentAttachCount + savedAttachments.size();
        Map<String, Object> beforeCalc = SurveyTemplateRegistry.computeCompletenessAndMetrics(templateType, currentSurveyData, currentAttachCount);
        Map<String, Object> beforeComp = SurveyTemplateRegistry.asMap(beforeCalc.get("completeness"));

        Map<String, Object> projectedData = defaultSelections.isEmpty()
                ? fieldCatalog.deepCopyMap(currentSurveyData)
                : fieldCatalog.applyProposals(templateType, currentSurveyData, defaultSelections, project.getProjectName(), null);
        Map<String, Object> afterCalc = SurveyTemplateRegistry.computeCompletenessAndMetrics(templateType, projectedData, totalAttachAfter);
        Map<String, Object> afterComp = SurveyTemplateRegistry.asMap(afterCalc.get("completeness"));

        List<ConflictItemDto> ruleConflicts = conflictValidator.validate(templateType, projectedData);
        List<ConflictItemDto> mergedConflicts = mergeAndSortConflicts(ruleConflicts, rawOut.getConflicts());
        List<MissingItemDto> mergedMissing = mergeMissingItems(afterComp, rawOut.getMissingItems());

        Map<String, Object> completenessPreview = new LinkedHashMap<>();
        completenessPreview.put("beforePct", beforeComp.get("pct"));
        completenessPreview.put("beforeFilled", beforeComp.get("filledCount"));
        completenessPreview.put("totalCount", afterComp.get("totalCount"));
        completenessPreview.put("projectedPct", afterComp.get("pct"));
        completenessPreview.put("projectedFilled", afterComp.get("filledCount"));

        AiChatResponse resp = result.getResponse();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("logId", resp != null ? resp.getLogId() : null);
        out.put("requestId", resp != null ? resp.getRequestId() : null);
        out.put("traceId", resp != null ? resp.getTraceId() : null);
        out.put("modelId", resp != null ? resp.getModelId() : "");
        out.put("fallbackUsed", resp != null && resp.isFallbackUsed());
        out.put("repaired", result.isRepaired());
        out.put("latencyMs", resp != null ? resp.getLatencyMs() : 0);
        out.put("usage", resp != null ? resp.getUsage() : null);
        out.put("sourceSummaries", media.getSourceSummaries());
        out.put("preprocessWarnings", media.getWarnings());
        out.put("savedAttachments", savedAttachments);
        out.put("proposals", propRes.getProposals());
        out.put("ignoredFields", propRes.getIgnoredFields());
        out.put("conflicts", mergedConflicts);
        out.put("missingItems", mergedMissing);
        out.put("completenessPreview", completenessPreview);
        return out;
    }

    public Map<String, Object> apply(ApplyRequest req, String username) {
        if (req == null || req.getProjectId() == null) {
            throw new IllegalArgumentException("项目ID不能为空");
        }
        Long projectId = req.getProjectId();
        LoadProject project = projectAccessService.checkLeafProjectExecutable(projectId);
        Map<String, Object> existingDetail = surveyService.getSurveyDetail(projectId);
        String tpl = (req.getTemplateType() != null && !req.getTemplateType().trim().isEmpty())
                ? SurveyTemplateRegistry.normalizeTemplateType(req.getTemplateType())
                : SurveyTemplateRegistry.normalizeTemplateType(String.valueOf(existingDetail.get("templateType")));

        Map<String, Object> baseData = (req.getCurrentSurveyData() != null && !req.getCurrentSurveyData().isEmpty())
                ? req.getCurrentSurveyData()
                : SurveyTemplateRegistry.asMap(existingDetail.get("surveyData"));

        int[] appliedCounter = new int[]{0};
        Map<String, Object> mergedData = fieldCatalog.applyProposals(
                tpl, baseData, req.getSelectedProposals(), project.getProjectName(), appliedCounter);

        Map<String, Object> savePayload = new LinkedHashMap<>();
        savePayload.put("templateType", tpl);
        savePayload.put("surveyStatus", req.getSurveyStatus() != null ? req.getSurveyStatus() : existingDetail.get("surveyStatus"));
        savePayload.put("surveyDate", req.getSurveyDate() != null ? req.getSurveyDate() : existingDetail.get("surveyDate"));
        savePayload.put("surveyorName", req.getSurveyorName() != null ? req.getSurveyorName() : existingDetail.get("surveyorName"));
        savePayload.put("remark", req.getRemark() != null ? req.getRemark() : existingDetail.get("remark"));
        savePayload.put("surveyData", mergedData);

        Map<String, Object> savedDetail = surveyService.saveSurvey(projectId, savePayload, username);

        // 保存后同步运行确定性体检，返回最新矛盾与补数清单
        Map<String, Object> validation = buildRuleValidationPayload(
                tpl, SurveyTemplateRegistry.asMap(savedDetail.get("surveyData")),
                savedDetail.get("attachments") instanceof List ? ((List<?>) savedDetail.get("attachments")).size() : 0);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("appliedCount", appliedCounter[0]);
        out.put("survey", savedDetail);
        out.put("validation", validation);
        return out;
    }

    public Map<String, Object> validate(ValidateRequest req, String username) {
        if (req == null || req.getProjectId() == null) {
            throw new IllegalArgumentException("项目ID不能为空");
        }
        Long projectId = req.getProjectId();
        projectAccessService.checkProjectReadable(projectId);
        Map<String, Object> detail = surveyService.getSurveyDetail(projectId);
        String tpl = (req.getTemplateType() != null && !req.getTemplateType().trim().isEmpty())
                ? SurveyTemplateRegistry.normalizeTemplateType(req.getTemplateType())
                : SurveyTemplateRegistry.normalizeTemplateType(String.valueOf(detail.get("templateType")));
        Map<String, Object> surveyData = (req.getSurveyData() != null && !req.getSurveyData().isEmpty())
                ? SurveyTemplateRegistry.mergeWithDefaults(tpl, req.getSurveyData(), "")
                : SurveyTemplateRegistry.asMap(detail.get("surveyData"));
        int attachCount = detail.get("attachments") instanceof List ? ((List<?>) detail.get("attachments")).size() : 0;

        Map<String, Object> out = buildRuleValidationPayload(tpl, surveyData, attachCount);
        Map<String, Object> aiMeta = null;

        if (req.isIncludeAiReview()) {
            projectAccessService.checkLeafProjectExecutable(projectId);
            String summaryJson = buildCompactExistingSummaryJson(surveyData);
            String prompt = "当前项目模板：" + SurveyTemplateRegistry.getTemplateShortLabel(tpl) + "\n"
                    + "请仅对下面已填报收资表数据执行语义逻辑矛盾复核与缺失补数建议，fields 数组请留空 []：\n"
                    + AiPromptGuard.wrapUntrustedData("current_survey_json", summaryJson);
            AiChatRequest aiReq = new AiChatRequest();
            aiReq.setSceneCode(SCENE_CODE);
            aiReq.setMessages(Collections.singletonList(AiMessage.user(prompt)));
            AiExecutionContext ctx = new AiExecutionContext();
            ctx.setProjectId(projectId);
            ctx.setCallType("STRUCTURED");
            aiReq.setContext(ctx);

            AiStructuredResult<RawExtractOutput> aiRes = aiGatewayService.invokeJson(aiReq, RawExtractOutput.class);
            RawExtractOutput rawOut = aiRes.getData() != null ? aiRes.getData() : new RawExtractOutput();

            @SuppressWarnings("unchecked")
            List<ConflictItemDto> ruleConflicts = (List<ConflictItemDto>) out.get("conflicts");
            out.put("conflicts", mergeAndSortConflicts(ruleConflicts, rawOut.getConflicts()));
            Map<String, Object> comp = SurveyTemplateRegistry.asMap(out.get("completeness"));
            out.put("missingItems", mergeMissingItems(comp, rawOut.getMissingItems()));

            aiMeta = new LinkedHashMap<>();
            if (aiRes.getResponse() != null) {
                aiMeta.put("logId", aiRes.getResponse().getLogId());
                aiMeta.put("modelId", aiRes.getResponse().getModelId());
                aiMeta.put("latencyMs", aiRes.getResponse().getLatencyMs());
                aiMeta.put("fallbackUsed", aiRes.getResponse().isFallbackUsed());
            }
            aiMeta.put("repaired", aiRes.isRepaired());
        }
        out.put("aiMeta", aiMeta);
        return out;
    }

    private Map<String, Object> buildRuleValidationPayload(String tpl, Map<String, Object> surveyData, int attachCount) {
        Map<String, Object> calc = SurveyTemplateRegistry.computeCompletenessAndMetrics(tpl, surveyData, attachCount);
        Map<String, Object> comp = SurveyTemplateRegistry.asMap(calc.get("completeness"));
        List<ConflictItemDto> conflicts = sortConflicts(conflictValidator.validate(tpl, surveyData));
        List<MissingItemDto> missing = mergeMissingItems(comp, Collections.emptyList());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("conflicts", conflicts);
        out.put("missingItems", missing);
        out.put("completeness", comp);
        out.put("metrics", calc.get("metrics"));
        return out;
    }

    private String buildExtractPrompt(
            LoadProject project,
            String templateType,
            Map<String, Object> currentSurveyData,
            List<String> focusSections,
            AiPreprocessedMedia media) {
        StringBuilder sb = new StringBuilder();
        sb.append("项目名称：").append(project.getProjectName() != null ? project.getProjectName() : "").append('\n');
        sb.append("收资模板：").append(SurveyTemplateRegistry.getTemplateTitle(templateType)).append(" (").append(templateType).append(")\n\n");
        sb.append(fieldCatalog.buildPromptFieldDictionary(templateType, focusSections)).append('\n');

        String existingSummary = buildCompactExistingSummaryJson(currentSurveyData);
        if (!"{}".equals(existingSummary)) {
            sb.append("【当前收资表已填关键值（用于核查跨文档冲突，避免遗漏重复冲突）】\n");
            sb.append(existingSummary).append("\n\n");
        }

        sb.append("【待抽取的外部资料】\n");
        if (media.getWrappedTextBlocks() != null) {
            for (String block : media.getWrappedTextBlocks()) {
                sb.append(block).append("\n\n");
            }
        }
        if (media.isHasImages()) {
            sb.append("（另附 ").append(media.getImageParts().size()).append(" 张资料/铭牌/账单扫描图像，请一并识别提取。）\n");
        }
        sb.append("\n【输出精简与效率要求】请直接提取，不要进行冗长思考或复述原文；每个字段的 evidence 严格控制在 25 字以内；资料未提及或值为 null 的字段不要输出；conflicts 仅列最明显的矛盾（最多 8 条）；missingItems 仅列最关键缺项（最多 10 条）。\n");
        sb.append("请严格按系统指定的 JSON 结构输出 fields、conflicts 与 missingItems。");
        return sb.toString();
    }

    private String buildCompactExistingSummaryJson(Map<String, Object> data) {
        try {
            Map<String, Object> compact = new LinkedHashMap<>();
            if (data != null) {
                for (Map.Entry<String, Object> e : data.entrySet()) {
                    Object pruned = pruneEmpty(e.getValue());
                    if (pruned != null) {
                        compact.put(e.getKey(), pruned);
                    }
                }
            }
            String json = objectMapper.writeValueAsString(compact);
            return json.length() > 4000 ? json.substring(0, 4000) + "...}" : json;
        } catch (Exception ex) {
            return "{}";
        }
    }

    @SuppressWarnings("unchecked")
    private Object pruneEmpty(Object val) {
        if (val == null) return null;
        if (val instanceof String) {
            String s = ((String) val).trim();
            return s.isEmpty() ? null : s;
        }
        if (val instanceof Map) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<String, Object> e : ((Map<String, Object>) val).entrySet()) {
                if ("billYears".equals(e.getKey())) continue;
                Object p = pruneEmpty(e.getValue());
                if (p != null) out.put(e.getKey(), p);
            }
            return out.isEmpty() ? null : out;
        }
        if (val instanceof List) {
            List<Object> out = new ArrayList<>();
            for (Object item : (List<?>) val) {
                Object p = pruneEmpty(item);
                if (p != null) out.add(p);
            }
            return out.isEmpty() ? null : out;
        }
        return val;
    }

    private List<ConflictItemDto> mergeAndSortConflicts(List<ConflictItemDto> ruleConflicts, List<RawConflictItem> aiConflicts) {
        List<ConflictItemDto> merged = new ArrayList<>();
        Set<String> seenMsg = new HashSet<>();
        if (ruleConflicts != null) {
            for (ConflictItemDto c : ruleConflicts) {
                merged.add(c);
                seenMsg.add(normalizeDedup(c.getTitle()) + "|" + normalizeDedup(c.getMessage()));
            }
        }
        if (aiConflicts != null) {
            int seq = 1;
            for (RawConflictItem rc : aiConflicts) {
                if (rc == null) continue;
                String msg = rc.getMessage() != null ? rc.getMessage().trim() : "";
                if (msg.isEmpty()) continue;
                String title = (rc.getTitle() != null && !rc.getTitle().trim().isEmpty()) ? rc.getTitle().trim() : "AI 发现数据疑点";
                String sig = normalizeDedup(title) + "|" + normalizeDedup(msg);
                if (!seenMsg.add(sig)) continue;

                ConflictItemDto dto = new ConflictItemDto();
                dto.setId("ai-" + (seq++));
                dto.setSeverity(normalizeSeverity(rc.getSeverity()));
                dto.setSource("AI");
                dto.setTitle(title);
                dto.setMessage(msg);
                dto.setSuggestion(rc.getSuggestion() != null ? rc.getSuggestion().trim() : "");
                dto.setRelatedFieldKeys(rc.getRelatedFieldKeys() != null ? rc.getRelatedFieldKeys() : new ArrayList<>());
                String sec = "general";
                if (!dto.getRelatedFieldKeys().isEmpty()) {
                    sec = fieldCatalog.resolveSectionFromFieldKey(dto.getRelatedFieldKeys().get(0));
                }
                dto.setSectionKey(sec);
                merged.add(dto);
            }
        }
        return sortConflicts(merged);
    }

    private List<ConflictItemDto> sortConflicts(List<ConflictItemDto> list) {
        list.sort(Comparator.comparingInt(c -> severityRank(c.getSeverity())));
        return list;
    }

    private int severityRank(String sev) {
        if ("HIGH".equalsIgnoreCase(sev)) return 0;
        if ("MEDIUM".equalsIgnoreCase(sev)) return 1;
        return 2;
    }

    private String normalizeSeverity(String raw) {
        if (raw == null) return "MEDIUM";
        String s = raw.trim().toUpperCase(Locale.ROOT);
        if ("HIGH".equals(s) || s.contains("高")) return "HIGH";
        if ("LOW".equals(s) || s.contains("低")) return "LOW";
        return "MEDIUM";
    }

    private List<MissingItemDto> mergeMissingItems(Map<String, Object> completeness, List<String> aiMissing) {
        List<MissingItemDto> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        List<Map<String, Object>> sysItems = SurveyTemplateRegistry.asListOfMap(completeness.get("missingItems"));
        for (Map<String, Object> m : sysItems) {
            MissingItemDto dto = new MissingItemDto();
            dto.setSectionKey(SurveyTemplateRegistry.str(m.get("sectionKey")));
            dto.setSection(SurveyTemplateRegistry.str(m.get("section")));
            dto.setItemLabel(SurveyTemplateRegistry.str(m.get("itemLabel")));
            dto.setGuideText(SurveyTemplateRegistry.str(m.get("guideText")));
            dto.setSource("SYSTEM");
            if (!dto.getItemLabel().isEmpty()) {
                out.add(dto);
                seen.add(normalizeDedup(dto.getItemLabel()));
            }
        }
        if (aiMissing != null) {
            for (String item : aiMissing) {
                String txt = item != null ? item.trim() : "";
                if (txt.isEmpty()) continue;
                String sig = normalizeDedup(txt);
                boolean dup = false;
                for (String existing : seen) {
                    if (!existing.isEmpty() && (existing.contains(sig) || sig.contains(existing))) {
                        dup = true;
                        break;
                    }
                }
                if (dup) continue;
                seen.add(sig);
                MissingItemDto dto = new MissingItemDto();
                dto.setSectionKey("attachments");
                dto.setSection("AI建议补充");
                dto.setItemLabel(txt);
                dto.setGuideText("建议向业主确认或补充对应原始资料");
                dto.setSource("AI");
                out.add(dto);
            }
        }
        return out;
    }

    private String normalizeDedup(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT).replaceAll("[\\s，。,.；;：:（）()]+", "");
    }

    /**
     * 内存字节数组 MultipartFile 适配器（避免同一文件上传流二次读取）。
     */
    private static class ByteArrayMultipartFile implements MultipartFile {
        private final String name;
        private final String originalFilename;
        private final String contentType;
        private final byte[] bytes;

        ByteArrayMultipartFile(String name, String originalFilename, String contentType, byte[] bytes) {
            this.name = name != null ? name : "file";
            this.originalFilename = originalFilename != null ? originalFilename : "file";
            this.contentType = contentType;
            this.bytes = bytes != null ? bytes : new byte[0];
        }

        @Override public String getName() { return name; }
        @Override public String getOriginalFilename() { return originalFilename; }
        @Override public String getContentType() { return contentType; }
        @Override public boolean isEmpty() { return bytes.length == 0; }
        @Override public long getSize() { return bytes.length; }
        @Override public byte[] getBytes() { return bytes; }
        @Override public java.io.InputStream getInputStream() { return new ByteArrayInputStream(bytes); }
        @Override public void transferTo(java.io.File dest) throws IOException {
            java.nio.file.Files.write(dest.toPath(), bytes);
        }
    }
}

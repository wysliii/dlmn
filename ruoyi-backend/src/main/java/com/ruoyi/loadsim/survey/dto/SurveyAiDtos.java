package com.ruoyi.loadsim.survey.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 项目收资表 AI 智能抽取、逻辑矛盾校验与预填应用 DTO 集合。
 */
public final class SurveyAiDtos {

    private SurveyAiDtos() {
    }

    // ==================== LLM 原始结构化输出 ====================

    public static class RawExtractOutput implements Serializable {
        private static final long serialVersionUID = 1L;
        private List<RawFieldItem> fields = new ArrayList<>();
        private List<RawConflictItem> conflicts = new ArrayList<>();
        private List<String> missingItems = new ArrayList<>();

        public List<RawFieldItem> getFields() { return fields; }
        public void setFields(List<RawFieldItem> fields) { this.fields = fields != null ? fields : new ArrayList<>(); }
        public List<RawConflictItem> getConflicts() { return conflicts; }
        public void setConflicts(List<RawConflictItem> conflicts) { this.conflicts = conflicts != null ? conflicts : new ArrayList<>(); }
        public List<String> getMissingItems() { return missingItems; }
        public void setMissingItems(List<String> missingItems) { this.missingItems = missingItems != null ? missingItems : new ArrayList<>(); }
    }

    public static class RawFieldItem implements Serializable {
        private static final long serialVersionUID = 1L;
        private String fieldKey;
        private Object value;
        private String unit;
        private Double confidence;
        private String evidence;

        public String getFieldKey() { return fieldKey; }
        public void setFieldKey(String fieldKey) { this.fieldKey = fieldKey; }
        public Object getValue() { return value; }
        public void setValue(Object value) { this.value = value; }
        public String getUnit() { return unit; }
        public void setUnit(String unit) { this.unit = unit; }
        public Double getConfidence() { return confidence; }
        public void setConfidence(Double confidence) { this.confidence = confidence; }
        public String getEvidence() { return evidence; }
        public void setEvidence(String evidence) { this.evidence = evidence; }
    }

    public static class RawConflictItem implements Serializable {
        private static final long serialVersionUID = 1L;
        private String severity;
        private String title;
        private String message;
        private String suggestion;
        private List<String> relatedFieldKeys = new ArrayList<>();

        public String getSeverity() { return severity; }
        public void setSeverity(String severity) { this.severity = severity; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getMessage() { return message; }
        public void setMessage(String message) { this.message = message; }
        public String getSuggestion() { return suggestion; }
        public void setSuggestion(String suggestion) { this.suggestion = suggestion; }
        public List<String> getRelatedFieldKeys() { return relatedFieldKeys; }
        public void setRelatedFieldKeys(List<String> relatedFieldKeys) {
            this.relatedFieldKeys = relatedFieldKeys != null ? relatedFieldKeys : new ArrayList<>();
        }
    }

    // ==================== 面向前端展示的 Diff / 冲突 / 缺失 DTO ====================

    public static class FieldProposalDto implements Serializable {
        private static final long serialVersionUID = 1L;
        private String id;
        private String sectionKey;
        private String sectionLabel;
        private String fieldKey;
        private String fieldLabel;
        /** SCALAR / STRING_LIST / YEAR_MAP_VALUE / MONTHLY_ARRAY / TABLE_LIST */
        private String valueType;
        private String unit;
        private Object currentValue;
        private String currentDisplay;
        private Object proposedValue;
        private String proposedDisplay;
        /** FILL / OVERWRITE / MERGE_LIST / SAME */
        private String action;
        private boolean defaultChecked;
        /** MERGE / REPLACE（仅列表型有效） */
        private String listMergeMode;
        private double confidence;
        private String evidence;
        private String unitConversionNote;

        public String getId() { return id; }
        public void setId(String id) { this.id = id; }
        public String getSectionKey() { return sectionKey; }
        public void setSectionKey(String sectionKey) { this.sectionKey = sectionKey; }
        public String getSectionLabel() { return sectionLabel; }
        public void setSectionLabel(String sectionLabel) { this.sectionLabel = sectionLabel; }
        public String getFieldKey() { return fieldKey; }
        public void setFieldKey(String fieldKey) { this.fieldKey = fieldKey; }
        public String getFieldLabel() { return fieldLabel; }
        public void setFieldLabel(String fieldLabel) { this.fieldLabel = fieldLabel; }
        public String getValueType() { return valueType; }
        public void setValueType(String valueType) { this.valueType = valueType; }
        public String getUnit() { return unit; }
        public void setUnit(String unit) { this.unit = unit; }
        public Object getCurrentValue() { return currentValue; }
        public void setCurrentValue(Object currentValue) { this.currentValue = currentValue; }
        public String getCurrentDisplay() { return currentDisplay; }
        public void setCurrentDisplay(String currentDisplay) { this.currentDisplay = currentDisplay; }
        public Object getProposedValue() { return proposedValue; }
        public void setProposedValue(Object proposedValue) { this.proposedValue = proposedValue; }
        public String getProposedDisplay() { return proposedDisplay; }
        public void setProposedDisplay(String proposedDisplay) { this.proposedDisplay = proposedDisplay; }
        public String getAction() { return action; }
        public void setAction(String action) { this.action = action; }
        public boolean isDefaultChecked() { return defaultChecked; }
        public void setDefaultChecked(boolean defaultChecked) { this.defaultChecked = defaultChecked; }
        public String getListMergeMode() { return listMergeMode; }
        public void setListMergeMode(String listMergeMode) { this.listMergeMode = listMergeMode; }
        public double getConfidence() { return confidence; }
        public void setConfidence(double confidence) { this.confidence = confidence; }
        public String getEvidence() { return evidence; }
        public void setEvidence(String evidence) { this.evidence = evidence; }
        public String getUnitConversionNote() { return unitConversionNote; }
        public void setUnitConversionNote(String unitConversionNote) { this.unitConversionNote = unitConversionNote; }
    }

    public static class ConflictItemDto implements Serializable {
        private static final long serialVersionUID = 1L;
        private String id;
        /** HIGH / MEDIUM / LOW */
        private String severity;
        /** RULE / AI */
        private String source;
        private String sectionKey;
        private String title;
        private String message;
        private String suggestion;
        private List<String> relatedFieldKeys = new ArrayList<>();

        public String getId() { return id; }
        public void setId(String id) { this.id = id; }
        public String getSeverity() { return severity; }
        public void setSeverity(String severity) { this.severity = severity; }
        public String getSource() { return source; }
        public void setSource(String source) { this.source = source; }
        public String getSectionKey() { return sectionKey; }
        public void setSectionKey(String sectionKey) { this.sectionKey = sectionKey; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getMessage() { return message; }
        public void setMessage(String message) { this.message = message; }
        public String getSuggestion() { return suggestion; }
        public void setSuggestion(String suggestion) { this.suggestion = suggestion; }
        public List<String> getRelatedFieldKeys() { return relatedFieldKeys; }
        public void setRelatedFieldKeys(List<String> relatedFieldKeys) {
            this.relatedFieldKeys = relatedFieldKeys != null ? relatedFieldKeys : new ArrayList<>();
        }
    }

    public static class MissingItemDto implements Serializable {
        private static final long serialVersionUID = 1L;
        private String sectionKey;
        private String section;
        private String itemLabel;
        private String guideText;
        /** SYSTEM / AI */
        private String source;

        public String getSectionKey() { return sectionKey; }
        public void setSectionKey(String sectionKey) { this.sectionKey = sectionKey; }
        public String getSection() { return section; }
        public void setSection(String section) { this.section = section; }
        public String getItemLabel() { return itemLabel; }
        public void setItemLabel(String itemLabel) { this.itemLabel = itemLabel; }
        public String getGuideText() { return guideText; }
        public void setGuideText(String guideText) { this.guideText = guideText; }
        public String getSource() { return source; }
        public void setSource(String source) { this.source = source; }
    }

    // ==================== 请求契约 ====================

    public static class SelectedProposal implements Serializable {
        private static final long serialVersionUID = 1L;
        private String fieldKey;
        private Object value;
        private String listMergeMode;

        public String getFieldKey() { return fieldKey; }
        public void setFieldKey(String fieldKey) { this.fieldKey = fieldKey; }
        public Object getValue() { return value; }
        public void setValue(Object value) { this.value = value; }
        public String getListMergeMode() { return listMergeMode; }
        public void setListMergeMode(String listMergeMode) { this.listMergeMode = listMergeMode; }
    }

    public static class ApplyRequest implements Serializable {
        private static final long serialVersionUID = 1L;
        private Long projectId;
        private String templateType;
        private Long logId;
        private String requestId;
        private String surveyStatus;
        private String surveyDate;
        private String surveyorName;
        private String remark;
        private Map<String, Object> currentSurveyData;
        private List<SelectedProposal> selectedProposals = new ArrayList<>();

        public Long getProjectId() { return projectId; }
        public void setProjectId(Long projectId) { this.projectId = projectId; }
        public String getTemplateType() { return templateType; }
        public void setTemplateType(String templateType) { this.templateType = templateType; }
        public Long getLogId() { return logId; }
        public void setLogId(Long logId) { this.logId = logId; }
        public String getRequestId() { return requestId; }
        public void setRequestId(String requestId) { this.requestId = requestId; }
        public String getSurveyStatus() { return surveyStatus; }
        public void setSurveyStatus(String surveyStatus) { this.surveyStatus = surveyStatus; }
        public String getSurveyDate() { return surveyDate; }
        public void setSurveyDate(String surveyDate) { this.surveyDate = surveyDate; }
        public String getSurveyorName() { return surveyorName; }
        public void setSurveyorName(String surveyorName) { this.surveyorName = surveyorName; }
        public String getRemark() { return remark; }
        public void setRemark(String remark) { this.remark = remark; }
        public Map<String, Object> getCurrentSurveyData() { return currentSurveyData; }
        public void setCurrentSurveyData(Map<String, Object> currentSurveyData) { this.currentSurveyData = currentSurveyData; }
        public List<SelectedProposal> getSelectedProposals() { return selectedProposals; }
        public void setSelectedProposals(List<SelectedProposal> selectedProposals) {
            this.selectedProposals = selectedProposals != null ? selectedProposals : new ArrayList<>();
        }
    }

    public static class ValidateRequest implements Serializable {
        private static final long serialVersionUID = 1L;
        private Long projectId;
        private String templateType;
        private Map<String, Object> surveyData;
        private boolean includeAiReview;

        public Long getProjectId() { return projectId; }
        public void setProjectId(Long projectId) { this.projectId = projectId; }
        public String getTemplateType() { return templateType; }
        public void setTemplateType(String templateType) { this.templateType = templateType; }
        public Map<String, Object> getSurveyData() { return surveyData; }
        public void setSurveyData(Map<String, Object> surveyData) { this.surveyData = surveyData; }
        public boolean isIncludeAiReview() { return includeAiReview; }
        public void setIncludeAiReview(boolean includeAiReview) { this.includeAiReview = includeAiReview; }
    }
}

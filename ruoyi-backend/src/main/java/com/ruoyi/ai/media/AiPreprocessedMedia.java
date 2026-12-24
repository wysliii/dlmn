package com.ruoyi.ai.media;

import com.ruoyi.ai.api.AiContentPart;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 预处理后的多模态输入结果：已安全包裹 <untrusted_data> 的文本块 + 缩放压缩后的视觉图像分片 + 源摘要与告警。
 */
public class AiPreprocessedMedia {

    private List<String> wrappedTextBlocks = new ArrayList<>();
    private List<AiContentPart> imageParts = new ArrayList<>();
    private List<Map<String, Object>> sourceSummaries = new ArrayList<>();
    private List<String> warnings = new ArrayList<>();
    private int totalTextChars;
    private boolean hasImages;

    public boolean hasUsableContent() {
        return !wrappedTextBlocks.isEmpty() || !imageParts.isEmpty();
    }

    public List<String> getWrappedTextBlocks() {
        return wrappedTextBlocks;
    }

    public void setWrappedTextBlocks(List<String> wrappedTextBlocks) {
        this.wrappedTextBlocks = wrappedTextBlocks;
    }

    public List<AiContentPart> getImageParts() {
        return imageParts;
    }

    public void setImageParts(List<AiContentPart> imageParts) {
        this.imageParts = imageParts;
        this.hasImages = imageParts != null && !imageParts.isEmpty();
    }

    public List<Map<String, Object>> getSourceSummaries() {
        return sourceSummaries;
    }

    public void setSourceSummaries(List<Map<String, Object>> sourceSummaries) {
        this.sourceSummaries = sourceSummaries;
    }

    public List<String> getWarnings() {
        return warnings;
    }

    public void setWarnings(List<String> warnings) {
        this.warnings = warnings;
    }

    public int getTotalTextChars() {
        return totalTextChars;
    }

    public void setTotalTextChars(int totalTextChars) {
        this.totalTextChars = totalTextChars;
    }

    public boolean isHasImages() {
        return hasImages || (imageParts != null && !imageParts.isEmpty());
    }

    public void setHasImages(boolean hasImages) {
        this.hasImages = hasImages;
    }
}

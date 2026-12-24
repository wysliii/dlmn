package com.ruoyi.ai.api;

import java.io.Serializable;

/**
 * 多模态消息分片：支持文本、Base64 图片、图片 URL，便于后续扩展文档页图与附件。
 */
public class AiContentPart implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final String TYPE_TEXT = "TEXT";
    public static final String TYPE_IMAGE_BASE64 = "IMAGE_BASE64";
    public static final String TYPE_IMAGE_URL = "IMAGE_URL";

    private String type = TYPE_TEXT;
    private String text;
    private String mimeType;
    private String data;
    private String detail;

    public static AiContentPart text(String text) {
        AiContentPart p = new AiContentPart();
        p.setType(TYPE_TEXT);
        p.setText(text);
        return p;
    }

    public static AiContentPart imageBase64(String mimeType, String base64OrDataUrl) {
        AiContentPart p = new AiContentPart();
        p.setType(TYPE_IMAGE_BASE64);
        p.setMimeType(mimeType != null && !mimeType.trim().isEmpty() ? mimeType.trim() : "image/png");
        p.setData(base64OrDataUrl);
        return p;
    }

    public static AiContentPart imageUrl(String url) {
        AiContentPart p = new AiContentPart();
        p.setType(TYPE_IMAGE_URL);
        p.setData(url);
        return p;
    }

    public String toDataUrl() {
        if (data == null) {
            return "";
        }
        String trimmed = data.trim();
        if (trimmed.startsWith("data:") || trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return trimmed;
        }
        String mime = (mimeType != null && !mimeType.trim().isEmpty()) ? mimeType.trim() : "image/png";
        return "data:" + mime + ";base64," + trimmed;
    }

    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public String getText() { return text; }
    public void setText(String text) { this.text = text; }
    public String getMimeType() { return mimeType; }
    public void setMimeType(String mimeType) { this.mimeType = mimeType; }
    public String getData() { return data; }
    public void setData(String data) { this.data = data; }
    public String getDetail() { return detail; }
    public void setDetail(String detail) { this.detail = detail; }
}

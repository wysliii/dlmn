package com.ruoyi.ai.media;

import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 通用多模态文档输入封装（零业务模块依赖，供收资抽取、电费单识别、校历识别等复用）。
 */
public class AiDocumentInput {

    private final String fileName;
    private final String sourceLabel;
    private final byte[] bytes;

    public AiDocumentInput(String fileName, String sourceLabel, byte[] bytes) {
        this.fileName = (fileName == null || fileName.trim().isEmpty()) ? "document" : fileName.trim();
        this.sourceLabel = (sourceLabel == null || sourceLabel.trim().isEmpty()) ? this.fileName : sourceLabel.trim();
        this.bytes = bytes != null ? bytes : new byte[0];
    }

    public static AiDocumentInput fromMultipart(MultipartFile file) throws IOException {
        if (file == null) {
            return null;
        }
        String name = file.getOriginalFilename();
        return new AiDocumentInput(name, "upload:" + (name != null ? name : "file"), file.getBytes());
    }

    public static AiDocumentInput fromPath(Path path, String originalName, String sourceLabel) throws IOException {
        String name = (originalName != null && !originalName.trim().isEmpty())
                ? originalName
                : (path != null && path.getFileName() != null ? path.getFileName().toString() : "file");
        byte[] data = path != null ? Files.readAllBytes(path) : new byte[0];
        return new AiDocumentInput(name, sourceLabel != null ? sourceLabel : name, data);
    }

    public static AiDocumentInput fromBytes(String fileName, byte[] bytes) {
        return new AiDocumentInput(fileName, fileName, bytes);
    }

    public String getFileName() {
        return fileName;
    }

    public String getSourceLabel() {
        return sourceLabel;
    }

    public byte[] getBytes() {
        return bytes;
    }
}

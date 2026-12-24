package com.ruoyi.ai.client;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 思考内容统一解析器：
 * 1. 从 OpenAI 兼容响应中识别 reasoning_content / reasoning / thinking 三种常见字段；
 * 2. 将内嵌在 content 中的 <think>...</think> 标签拆分为思考流与正文流（支持流式跨 chunk 拆分）。
 */
public final class AiThinkingContentParser {

    private static final String OPEN_TAG = "<think>";
    private static final String CLOSE_TAG = "</think>";

    private AiThinkingContentParser() {
    }

    public static class SplitResult {
        private final String thinking;
        private final String content;

        public SplitResult(String thinking, String content) {
            this.thinking = thinking != null ? thinking : "";
            this.content = content != null ? content : "";
        }

        public String getThinking() { return thinking; }
        public String getContent() { return content; }
    }

    public static String extractReasoningField(JsonNode msgOrDelta) {
        if (msgOrDelta == null || msgOrDelta.isNull()) {
            return "";
        }
        String[] keys = {"reasoning_content", "reasoning", "thinking"};
        for (String key : keys) {
            JsonNode n = msgOrDelta.get(key);
            if (n != null && n.isTextual()) {
                return n.asText();
            }
        }
        return "";
    }

    /** 非流式全文拆解 <think>...</think> */
    public static SplitResult splitThinkTags(String rawContent) {
        if (rawContent == null || rawContent.isEmpty()) {
            return new SplitResult("", "");
        }
        StreamThinkSplitter splitter = new StreamThinkSplitter();
        StringBuilder think = new StringBuilder();
        StringBuilder body = new StringBuilder();
        SplitResult first = splitter.feed(rawContent);
        think.append(first.getThinking());
        body.append(first.getContent());
        SplitResult tail = splitter.flush();
        think.append(tail.getThinking());
        body.append(tail.getContent());
        return new SplitResult(think.toString().trim(), body.toString().trim());
    }

    /**
     * 有状态流式拆分器：正确处理 <think> 或 </think> 被截断在相邻 SSE chunk 边界的情况。
     */
    public static class StreamThinkSplitter {
        private boolean inThink = false;
        private final StringBuilder pending = new StringBuilder();

        public SplitResult feed(String chunk) {
            if (chunk == null || chunk.isEmpty()) {
                return new SplitResult("", "");
            }
            pending.append(chunk);
            StringBuilder thinkOut = new StringBuilder();
            StringBuilder bodyOut = new StringBuilder();

            while (pending.length() > 0) {
                String tag = inThink ? CLOSE_TAG : OPEN_TAG;
                int idx = pending.indexOf(tag);
                if (idx >= 0) {
                    String before = pending.substring(0, idx);
                    if (inThink) {
                        thinkOut.append(before);
                    } else {
                        bodyOut.append(before);
                    }
                    pending.delete(0, idx + tag.length());
                    inThink = !inThink;
                    continue;
                }
                int partialKeep = trailingPartialTagLength(pending, tag);
                int emitLen = pending.length() - partialKeep;
                if (emitLen > 0) {
                    String emit = pending.substring(0, emitLen);
                    if (inThink) {
                        thinkOut.append(emit);
                    } else {
                        bodyOut.append(emit);
                    }
                    pending.delete(0, emitLen);
                }
                break;
            }
            return new SplitResult(thinkOut.toString(), bodyOut.toString());
        }

        public SplitResult flush() {
            if (pending.length() == 0) {
                return new SplitResult("", "");
            }
            String left = pending.toString();
            pending.setLength(0);
            if (inThink) {
                return new SplitResult(left, "");
            }
            return new SplitResult("", left);
        }

        private int trailingPartialTagLength(StringBuilder buf, String tag) {
            int maxCheck = Math.min(buf.length(), tag.length() - 1);
            for (int len = maxCheck; len >= 1; len--) {
                boolean match = true;
                int start = buf.length() - len;
                for (int i = 0; i < len; i++) {
                    if (buf.charAt(start + i) != tag.charAt(i)) {
                        match = false;
                        break;
                    }
                }
                if (match) {
                    return len;
                }
            }
            return 0;
        }
    }
}

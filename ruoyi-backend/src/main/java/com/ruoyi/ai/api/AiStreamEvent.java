package com.ruoyi.ai.api;

import java.io.Serializable;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 面向未来业务智能助手（Agent）的版本化 SSE 事件信封。
 * 阶段一落地 meta/thinking/content/warning/usage/done/error，
 * 并预留 tool_start/tool_end/citation/proposal 扩展位，前端流式组件零重写升级。
 */
public class AiStreamEvent implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final String VERSION = "1";

    public static final String TYPE_META = "meta";
    public static final String TYPE_THINKING = "thinking";
    public static final String TYPE_CONTENT = "content";
    public static final String TYPE_TOOL_START = "tool_start";
    public static final String TYPE_TOOL_END = "tool_end";
    public static final String TYPE_CITATION = "citation";
    public static final String TYPE_PROPOSAL = "proposal";
    public static final String TYPE_WARNING = "warning";
    public static final String TYPE_USAGE = "usage";
    public static final String TYPE_DONE = "done";
    public static final String TYPE_ERROR = "error";

    private String version = VERSION;
    private String type;
    private long seq;
    private long ts;
    private Object payload;

    public static AiStreamEvent of(String type, long seq, Object payload) {
        AiStreamEvent e = new AiStreamEvent();
        e.setType(type);
        e.setSeq(seq);
        e.setTs(System.currentTimeMillis());
        e.setPayload(payload);
        return e;
    }

    public static AiStreamEvent delta(String type, long seq, String deltaText) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("delta", deltaText != null ? deltaText : "");
        return of(type, seq, p);
    }

    public static AiStreamEvent warning(long seq, String code, String message) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("code", code != null ? code : "WARNING");
        p.put("message", message != null ? message : "");
        return of(TYPE_WARNING, seq, p);
    }

    public static AiStreamEvent error(long seq, String code, String message) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("code", code != null ? code : "AI_ERROR");
        p.put("message", message != null ? message : "AI 调用失败");
        return of(TYPE_ERROR, seq, p);
    }

    public String getVersion() { return version; }
    public void setVersion(String version) { this.version = version; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public long getSeq() { return seq; }
    public void setSeq(long seq) { this.seq = seq; }
    public long getTs() { return ts; }
    public void setTs(long ts) { this.ts = ts; }
    public Object getPayload() { return payload; }
    public void setPayload(Object payload) { this.payload = payload; }
}

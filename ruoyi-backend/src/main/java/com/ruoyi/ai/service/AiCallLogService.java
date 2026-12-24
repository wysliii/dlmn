package com.ruoyi.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ruoyi.ai.api.AiException;
import com.ruoyi.ai.domain.AiCallLog;
import com.ruoyi.ai.domain.AiGatewayConfig;
import com.ruoyi.ai.mapper.AiCallLogMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 调用审计日志、用量与采纳率统计及定时清理服务。
 */
@Service
public class AiCallLogService {

    private static final Logger log = LoggerFactory.getLogger(AiCallLogService.class);

    private final AiCallLogMapper callLogMapper;
    private final AiConfigService configService;

    public AiCallLogService(AiCallLogMapper callLogMapper, AiConfigService configService) {
        this.callLogMapper = callLogMapper;
        this.configService = configService;
    }

    public Long saveQuietly(AiCallLog entry) {
        if (entry == null) {
            return null;
        }
        try {
            if (entry.getCreateTime() == null) {
                entry.setCreateTime(new Date());
            }
            callLogMapper.insert(entry);
            return entry.getLogId();
        } catch (Exception ex) {
            log.warn("写入 AI 调用日志失败（已静默降级）: {}", ex.getMessage());
            return null;
        }
    }

    public Map<String, Object> queryPage(
            int pageNum,
            int pageSize,
            String sceneCode,
            String modelId,
            String status,
            String userName,
            String traceId,
            Integer days) {

        int safePage = Math.max(1, pageNum);
        int safeSize = Math.max(1, Math.min(pageSize, 100));

        LambdaQueryWrapper<AiCallLog> qw = new LambdaQueryWrapper<AiCallLog>()
                .orderByDesc(AiCallLog::getLogId);
        if (sceneCode != null && !sceneCode.trim().isEmpty()) {
            qw.eq(AiCallLog::getSceneCode, sceneCode.trim());
        }
        if (modelId != null && !modelId.trim().isEmpty()) {
            qw.like(AiCallLog::getModelId, modelId.trim());
        }
        if (status != null && !status.trim().isEmpty()) {
            qw.eq(AiCallLog::getStatus, status.trim());
        }
        if (userName != null && !userName.trim().isEmpty()) {
            qw.like(AiCallLog::getUserName, userName.trim());
        }
        if (traceId != null && !traceId.trim().isEmpty()) {
            qw.eq(AiCallLog::getTraceId, traceId.trim());
        }
        if (days != null && days > 0) {
            qw.ge(AiCallLog::getCreateTime, daysAgo(days));
        }

        Page<AiCallLog> page = callLogMapper.selectPage(new Page<AiCallLog>(safePage, safeSize), qw);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("rows", page.getRecords());
        out.put("total", page.getTotal());
        out.put("pageNum", safePage);
        out.put("pageSize", safeSize);
        return out;
    }

    public Map<String, Object> getStats(int days) {
        int safeDays = Math.max(1, Math.min(days, 365));
        Date since = daysAgo(safeDays);
        List<AiCallLog> logs = callLogMapper.selectList(new LambdaQueryWrapper<AiCallLog>()
                .ge(AiCallLog::getCreateTime, since)
                .orderByAsc(AiCallLog::getCreateTime));

        long totalCalls = logs.size();
        long successCalls = 0;
        long totalPrompt = 0;
        long totalCompletion = 0;
        long totalReasoning = 0;
        long totalTokens = 0;
        long latencySum = 0;
        long latencyCnt = 0;
        long ttftSum = 0;
        long ttftCnt = 0;
        long adoptedCnt = 0;
        long positiveCnt = 0;
        long negativeCnt = 0;

        Map<String, long[]> dailyAgg = new LinkedHashMap<>();
        Map<String, long[]> modelAgg = new LinkedHashMap<>();
        Map<String, long[]> sceneAgg = new LinkedHashMap<>();
        SimpleDateFormat dayFmt = new SimpleDateFormat("yyyy-MM-dd");

        for (AiCallLog row : logs) {
            boolean ok = "SUCCESS".equalsIgnoreCase(row.getStatus());
            if (ok) successCalls++;
            int pt = row.getPromptTokens() != null ? row.getPromptTokens() : 0;
            int ct = row.getCompletionTokens() != null ? row.getCompletionTokens() : 0;
            int rt = row.getReasoningTokens() != null ? row.getReasoningTokens() : 0;
            int tt = row.getTotalTokens() != null ? row.getTotalTokens() : (pt + ct);
            totalPrompt += pt;
            totalCompletion += ct;
            totalReasoning += rt;
            totalTokens += tt;

            if (row.getLatencyMs() != null && row.getLatencyMs() >= 0) {
                latencySum += row.getLatencyMs();
                latencyCnt++;
            }
            if (row.getTtftMs() != null && row.getTtftMs() >= 0) {
                ttftSum += row.getTtftMs();
                ttftCnt++;
            }
            int fb = row.getFeedbackScore() != null ? row.getFeedbackScore() : 0;
            if (fb == 2) adoptedCnt++;
            else if (fb == 1) positiveCnt++;
            else if (fb < 0) negativeCnt++;

            String dayKey = row.getCreateTime() != null ? dayFmt.format(row.getCreateTime()) : "unknown";
            long[] d = dailyAgg.computeIfAbsent(dayKey, k -> new long[3]);
            d[0]++;
            if (ok) d[1]++;
            d[2] += tt;

            String mk = (row.getModelId() != null && !row.getModelId().isEmpty()) ? row.getModelId() : "(未知模型)";
            long[] m = modelAgg.computeIfAbsent(mk, k -> new long[3]);
            m[0]++;
            if (ok) m[1]++;
            m[2] += tt;

            String sk = (row.getSceneCode() != null && !row.getSceneCode().isEmpty()) ? row.getSceneCode() : "PLAYGROUND";
            long[] s = sceneAgg.computeIfAbsent(sk, k -> new long[3]);
            s[0]++;
            if (ok) s[1]++;
            s[2] += tt;
        }

        Map<String, Object> kpi = new LinkedHashMap<>();
        kpi.put("days", safeDays);
        kpi.put("totalCalls", totalCalls);
        kpi.put("successCalls", successCalls);
        kpi.put("successRatePct", totalCalls > 0 ? Math.round(successCalls * 1000.0 / totalCalls) / 10.0 : 0.0);
        kpi.put("promptTokens", totalPrompt);
        kpi.put("completionTokens", totalCompletion);
        kpi.put("reasoningTokens", totalReasoning);
        kpi.put("totalTokens", totalTokens);
        kpi.put("avgTtftMs", ttftCnt > 0 ? Math.round((double) ttftSum / ttftCnt) : null);
        kpi.put("avgLatencyMs", latencyCnt > 0 ? Math.round((double) latencySum / latencyCnt) : null);
        kpi.put("adoptedCount", adoptedCnt);
        kpi.put("positiveCount", positiveCnt);
        kpi.put("negativeCount", negativeCnt);

        List<Map<String, Object>> dailyTrend = new ArrayList<>();
        for (Map.Entry<String, long[]> e : dailyAgg.entrySet()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("date", e.getKey());
            item.put("calls", e.getValue()[0]);
            item.put("successCalls", e.getValue()[1]);
            item.put("totalTokens", e.getValue()[2]);
            dailyTrend.add(item);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("kpi", kpi);
        out.put("dailyTrend", dailyTrend);
        out.put("byModel", toRankedBreakdown(modelAgg, "modelId"));
        out.put("byScene", toRankedBreakdown(sceneAgg, "sceneCode"));
        return out;
    }

    public Map<String, Object> submitFeedback(Long logId, String requestId, int score, String note, String username) {
        if (score < -1 || score > 2) {
            throw AiException.badRequest("反馈分值仅支持 -1(差评) / 0(取消) / 1(好评) / 2(已采纳写入)");
        }
        AiCallLog target = null;
        if (logId != null) {
            target = callLogMapper.selectById(logId);
        } else if (requestId != null && !requestId.trim().isEmpty()) {
            target = callLogMapper.selectOne(new LambdaQueryWrapper<AiCallLog>()
                    .eq(AiCallLog::getRequestId, requestId.trim())
                    .last("LIMIT 1"));
        }
        if (target == null) {
            throw AiException.badRequest("未找到对应的 AI 调用记录");
        }
        target.setFeedbackScore(score);
        String cleanNote = note != null ? note.trim() : "";
        if (cleanNote.length() > 300) {
            cleanNote = cleanNote.substring(0, 300);
        }
        target.setFeedbackNote(cleanNote);
        callLogMapper.updateById(target);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("logId", target.getLogId());
        res.put("feedbackScore", target.getFeedbackScore());
        res.put("feedbackNote", target.getFeedbackNote());
        return res;
    }

    public int cleanLogsOlderThanDays(int retentionDays) {
        int safeDays = Math.max(0, retentionDays);
        if (safeDays == 0) {
            return callLogMapper.delete(new LambdaQueryWrapper<AiCallLog>());
        }
        Date cutoff = daysAgo(safeDays);
        return callLogMapper.delete(new LambdaQueryWrapper<AiCallLog>()
                .lt(AiCallLog::getCreateTime, cutoff));
    }

    @Scheduled(cron = "0 15 3 * * ?")
    public void scheduledCleanup() {
        try {
            AiGatewayConfig cfg = configService.getActiveEntity();
            int retention = (cfg != null && cfg.getLogRetentionDays() != null && cfg.getLogRetentionDays() > 0)
                    ? cfg.getLogRetentionDays()
                    : 30;
            int deleted = cleanLogsOlderThanDays(retention);
            if (deleted > 0) {
                log.info("AI 调用日志定时清理完成：清理超过 {} 天的历史记录 {} 条", retention, deleted);
            }
        } catch (Exception ex) {
            log.warn("AI 调用日志定时清理异常: {}", ex.getMessage());
        }
    }

    private List<Map<String, Object>> toRankedBreakdown(Map<String, long[]> agg, String keyName) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (Map.Entry<String, long[]> e : agg.entrySet()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put(keyName, e.getKey());
            item.put("calls", e.getValue()[0]);
            item.put("successCalls", e.getValue()[1]);
            item.put("totalTokens", e.getValue()[2]);
            list.add(item);
        }
        Collections.sort(list, new Comparator<Map<String, Object>>() {
            @Override
            public int compare(Map<String, Object> a, Map<String, Object> b) {
                return Long.compare((Long) b.get("calls"), (Long) a.get("calls"));
            }
        });
        return list;
    }

    private Date daysAgo(int days) {
        Calendar cal = Calendar.getInstance();
        cal.add(Calendar.DAY_OF_MONTH, -days);
        return cal.getTime();
    }
}

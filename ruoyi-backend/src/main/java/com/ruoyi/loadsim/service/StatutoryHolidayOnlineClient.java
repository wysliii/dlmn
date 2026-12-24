package com.ruoyi.loadsim.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 中国法定节假日与调休补班在线拉取客户端（多源自动降级 + 内存缓存 + 离线兜底安全）。
 *
 * 支持数据源（按优先级自动尝试）：
 * 1. holiday-cn (jsDelivr CDN) - 基于中国政府网国务院办公厅节假日安排公告
 * 2. holiday-cn (Fastly CDN 镜像)
 * 3. timor.tech 免费法定节假日 API
 * 4. holiday-cn (GitHub Raw 备用)
 */
@Component
public class StatutoryHolidayOnlineClient {

    private static final Logger log = LoggerFactory.getLogger(StatutoryHolidayOnlineClient.class);

    private static final String USER_AGENT =
            "Mozilla/5.0 (compatible; RuoYiLoadSim/3.8; +https://localhost)";
    private static final int MAX_BODY_BYTES = 2 * 1024 * 1024;
    private static final long NEGATIVE_CACHE_MS = 5 * 60 * 1000L;
    private static final DateTimeFormatter TS_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final ZoneId CN_ZONE = ZoneId.of("Asia/Shanghai");

    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<Integer, CacheEntry> cache = new ConcurrentHashMap<>();

    private volatile boolean onlineSyncEnabled;
    private volatile int connectTimeoutMs;
    private volatile int readTimeoutMs;
    private volatile long cacheTtlMs;
    private volatile HolidayHttpFetcher httpFetcher;
    private volatile List<SourceSpec> sourceSpecs;

    @Autowired
    public StatutoryHolidayOnlineClient(
            @Autowired(required = false) ObjectMapper objectMapper,
            @Value("${loadsim.calendar.online-sync-enabled:true}") boolean onlineSyncEnabled,
            @Value("${loadsim.calendar.connect-timeout-ms:4000}") int connectTimeoutMs,
            @Value("${loadsim.calendar.read-timeout-ms:6000}") int readTimeoutMs,
            @Value("${loadsim.calendar.cache-ttl-minutes:360}") long cacheTtlMinutes,
            @Value("${loadsim.calendar.custom-source-urls:}") String customSourceUrls) {
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper();
        this.onlineSyncEnabled = onlineSyncEnabled;
        this.connectTimeoutMs = Math.max(500, connectTimeoutMs);
        this.readTimeoutMs = Math.max(1000, readTimeoutMs);
        this.cacheTtlMs = Math.max(1L, cacheTtlMinutes) * 60_000L;
        this.httpFetcher = new DefaultHolidayHttpFetcher();
        this.sourceSpecs = buildSourceSpecs(customSourceUrls);
    }

    public boolean isOnlineSyncEnabled() {
        return onlineSyncEnabled;
    }

    public void setOnlineSyncEnabled(boolean onlineSyncEnabled) {
        this.onlineSyncEnabled = onlineSyncEnabled;
    }

    public void setHttpFetcher(HolidayHttpFetcher httpFetcher) {
        this.httpFetcher = httpFetcher != null ? httpFetcher : new DefaultHolidayHttpFetcher();
    }

    public void clearCache() {
        cache.clear();
    }

    public void clearCache(int year) {
        cache.remove(year);
    }

    /**
     * 在线获取指定年份的法定节假日与调休补班数据。
     *
     * @param year        目标年份（如 2026、2027）
     * @param bypassCache 是否跳过缓存强制联网刷新
     * @return 获取结果；若所有在线源均失败，返回 online=false 且包含 fallbackReason
     */
    public StatutoryHolidayFetchResult fetchYearHolidays(int year, boolean bypassCache) {
        if (year < 2007 || year > 2099) {
            return StatutoryHolidayFetchResult.failed(
                    year, "年份 " + year + " 超出在线节假日数据源支持范围 (2007~2099)");
        }
        long now = System.currentTimeMillis();
        if (!bypassCache) {
            CacheEntry cached = cache.get(year);
            if (cached != null && now < cached.expireAtMs) {
                return cached.result;
            }
        }

        List<String> errors = new ArrayList<>();
        for (SourceSpec spec : sourceSpecs) {
            String url = spec.urlTemplate.replace("{year}", String.valueOf(year));
            try {
                HttpFetchResponse resp = httpFetcher.get(url, connectTimeoutMs, readTimeoutMs);
                if (resp == null) {
                    errors.add(spec.code + ": 空响应");
                    continue;
                }
                if (resp.statusCode == 404) {
                    errors.add(spec.code + ": HTTP 404（该年份安排可能尚未发布）");
                    continue;
                }
                if (resp.statusCode < 200 || resp.statusCode >= 300) {
                    errors.add(spec.code + ": HTTP " + resp.statusCode);
                    continue;
                }
                StatutoryHolidayFetchResult parsed = parsePayload(year, spec, url, resp.body);
                if (parsed != null && parsed.isOnline()) {
                    cache.put(year, new CacheEntry(parsed, now + cacheTtlMs));
                    log.info("成功联网获取 {} 年法定节假日：来源={}，放假{}天，调休补班{}天",
                            year, parsed.getSourceLabel(),
                            parsed.getStatutoryHolidays().size(),
                            parsed.getMakeupWorkdays().size());
                    return parsed;
                }
                errors.add(spec.code + ": 返回内容不包含有效的 " + year + " 年节假日记录");
            } catch (Exception ex) {
                String msg = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
                errors.add(spec.code + ": " + msg);
                log.debug("拉取 {} 年节假日源 {} 失败: {}", year, url, msg);
            }
        }

        String summaryErr = errors.isEmpty()
                ? "未配置可用的在线节假日数据源"
                : String.join("；", errors);
        log.warn("联网获取 {} 年法定节假日失败，将保留或回退本地规则：{}", year, summaryErr);
        StatutoryHolidayFetchResult failed = StatutoryHolidayFetchResult.failed(year, summaryErr);
        if (!bypassCache) {
            cache.put(year, new CacheEntry(failed, now + NEGATIVE_CACHE_MS));
        }
        return failed;
    }

    private StatutoryHolidayFetchResult parsePayload(int year, SourceSpec spec, String url, String body)
            throws IOException {
        if (body == null || body.trim().isEmpty()) {
            return null;
        }
        JsonNode root = objectMapper.readTree(body);
        if (root == null || !root.isObject()) {
            return null;
        }

        if (spec.format == SourceFormat.HOLIDAY_CN || (spec.format == SourceFormat.AUTO && root.has("days"))) {
            return parseHolidayCn(year, spec, url, root);
        }
        if (spec.format == SourceFormat.TIMOR_TECH || (spec.format == SourceFormat.AUTO && root.has("holiday"))) {
            return parseTimorTech(year, spec, url, root);
        }
        return null;
    }

    private StatutoryHolidayFetchResult parseHolidayCn(int year, SourceSpec spec, String url, JsonNode root) {
        JsonNode daysNode = root.get("days");
        if (daysNode == null || !daysNode.isArray() || daysNode.size() == 0) {
            return null;
        }
        Map<LocalDate, String> holidays = new TreeMap<>();
        Map<LocalDate, String> makeups = new TreeMap<>();

        for (JsonNode item : daysNode) {
            String dateStr = textOrEmpty(item.get("date"));
            String name = textOrEmpty(item.get("name"));
            JsonNode offNode = item.get("isOffDay");
            if (dateStr.isEmpty() || offNode == null || !offNode.isBoolean()) {
                continue;
            }
            LocalDate d = tryParseDate(dateStr);
            if (d == null || d.getYear() != year) {
                continue;
            }
            boolean isOffDay = offNode.asBoolean();
            if (isOffDay) {
                holidays.put(d, name.isEmpty() ? "法定节假日" : name);
            } else {
                String label = normalizeMakeupLabel(name);
                makeups.put(d, label);
            }
        }

        if (holidays.isEmpty()) {
            return null;
        }

        List<String> papers = new ArrayList<>();
        JsonNode papersNode = root.get("papers");
        if (papersNode != null && papersNode.isArray()) {
            for (JsonNode p : papersNode) {
                String pUrl = textOrEmpty(p);
                if (pUrl.startsWith("http://") || pUrl.startsWith("https://")) {
                    papers.add(pUrl);
                }
            }
        }

        return StatutoryHolidayFetchResult.success(
                year, spec.code, spec.label, url, papers, holidays, makeups, nowTimestamp());
    }

    private StatutoryHolidayFetchResult parseTimorTech(int year, SourceSpec spec, String url, JsonNode root) {
        JsonNode codeNode = root.get("code");
        if (codeNode != null && codeNode.isInt() && codeNode.asInt() != 0) {
            return null;
        }
        JsonNode holidayNode = root.get("holiday");
        if (holidayNode == null || !holidayNode.isObject() || holidayNode.size() == 0) {
            return null;
        }

        Map<LocalDate, String> holidays = new TreeMap<>();
        Map<LocalDate, String> makeups = new TreeMap<>();

        Iterator<Map.Entry<String, JsonNode>> fields = holidayNode.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> entry = fields.next();
            JsonNode item = entry.getValue();
            if (item == null || !item.isObject()) {
                continue;
            }
            JsonNode isHolidayNode = item.get("holiday");
            if (isHolidayNode == null || !isHolidayNode.isBoolean()) {
                continue;
            }
            String dateStr = textOrEmpty(item.get("date"));
            if (dateStr.isEmpty() && entry.getKey() != null && entry.getKey().matches("\\d{2}-\\d{2}")) {
                dateStr = year + "-" + entry.getKey();
            }
            LocalDate d = tryParseDate(dateStr);
            if (d == null || d.getYear() != year) {
                continue;
            }
            String name = textOrEmpty(item.get("name"));
            String target = textOrEmpty(item.get("target"));
            if (isHolidayNode.asBoolean()) {
                holidays.put(d, name.isEmpty() ? (target.isEmpty() ? "法定节假日" : target) : name);
            } else {
                String base = !name.isEmpty() ? name : target;
                makeups.put(d, normalizeMakeupLabel(base));
            }
        }

        if (holidays.isEmpty()) {
            return null;
        }

        return StatutoryHolidayFetchResult.success(
                year, spec.code, spec.label, url, Collections.emptyList(), holidays, makeups, nowTimestamp());
    }

    private static String normalizeMakeupLabel(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) {
            return "法定节假日调休补班";
        }
        if (s.contains("补班") || s.contains("调休")) {
            return s;
        }
        return s + "调休补班";
    }

    private static String textOrEmpty(JsonNode node) {
        return (node != null && !node.isNull()) ? node.asText("").trim() : "";
    }

    private static LocalDate tryParseDate(String s) {
        if (s == null || s.trim().isEmpty()) {
            return null;
        }
        try {
            return LocalDate.parse(s.trim());
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    private static String nowTimestamp() {
        return ZonedDateTime.now(CN_ZONE).format(TS_FMT);
    }

    private static List<SourceSpec> buildSourceSpecs(String customSourceUrls) {
        List<SourceSpec> list = new ArrayList<>();
        if (customSourceUrls != null && !customSourceUrls.trim().isEmpty()) {
            int idx = 1;
            for (String raw : customSourceUrls.split(",")) {
                String u = raw.trim();
                if (!u.isEmpty()) {
                    list.add(new SourceSpec(
                            "CUSTOM_" + idx,
                            "自定义节假日源 #" + idx,
                            u,
                            SourceFormat.AUTO));
                    idx++;
                }
            }
        }
        list.add(new SourceSpec(
                "HOLIDAY_CN_JSDELIVR",
                "holiday-cn (国务院公告 · jsDelivr)",
                "https://cdn.jsdelivr.net/gh/NateScarlet/holiday-cn@master/{year}.json",
                SourceFormat.HOLIDAY_CN));
        list.add(new SourceSpec(
                "HOLIDAY_CN_FASTLY",
                "holiday-cn (国务院公告 · Fastly)",
                "https://fastly.jsdelivr.net/gh/NateScarlet/holiday-cn@master/{year}.json",
                SourceFormat.HOLIDAY_CN));
        list.add(new SourceSpec(
                "TIMOR_TECH",
                "timor.tech 法定节假日接口",
                "https://timor.tech/api/holiday/year/{year}/",
                SourceFormat.TIMOR_TECH));
        list.add(new SourceSpec(
                "HOLIDAY_CN_GITHUB",
                "holiday-cn (国务院公告 · GitHub)",
                "https://raw.githubusercontent.com/NateScarlet/holiday-cn/master/{year}.json",
                SourceFormat.HOLIDAY_CN));
        return Collections.unmodifiableList(list);
    }

    public enum SourceFormat {
        HOLIDAY_CN,
        TIMOR_TECH,
        AUTO
    }

    public static class SourceSpec {
        final String code;
        final String label;
        final String urlTemplate;
        final SourceFormat format;

        SourceSpec(String code, String label, String urlTemplate, SourceFormat format) {
            this.code = code;
            this.label = label;
            this.urlTemplate = urlTemplate;
            this.format = format;
        }
    }

    private static class CacheEntry {
        final StatutoryHolidayFetchResult result;
        final long expireAtMs;

        CacheEntry(StatutoryHolidayFetchResult result, long expireAtMs) {
            this.result = result;
            this.expireAtMs = expireAtMs;
        }
    }

    public interface HolidayHttpFetcher {
        HttpFetchResponse get(String url, int connectTimeoutMs, int readTimeoutMs) throws IOException;
    }

    public static class HttpFetchResponse {
        private final int statusCode;
        private final String body;

        public HttpFetchResponse(int statusCode, String body) {
            this.statusCode = statusCode;
            this.body = body;
        }

        public int getStatusCode() {
            return statusCode;
        }

        public String getBody() {
            return body;
        }
    }

    private static class DefaultHolidayHttpFetcher implements HolidayHttpFetcher {
        @Override
        public HttpFetchResponse get(String rawUrl, int connectTimeoutMs, int readTimeoutMs) throws IOException {
            URL url = new URL(rawUrl);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(connectTimeoutMs);
            conn.setReadTimeout(readTimeoutMs);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setRequestProperty("Accept", "application/json, text/plain, */*");
            conn.setRequestProperty("Accept-Charset", "UTF-8");

            try {
                int status = conn.getResponseCode();
                InputStream is = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
                String body = readUtf8Bounded(is);
                return new HttpFetchResponse(status, body);
            } finally {
                conn.disconnect();
            }
        }

        private String readUtf8Bounded(InputStream is) throws IOException {
            if (is == null) {
                return "";
            }
            try (InputStream in = is; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buf = new byte[4096];
                int total = 0;
                int n;
                while ((n = in.read(buf)) != -1) {
                    total += n;
                    if (total > MAX_BODY_BYTES) {
                        throw new IOException("节假日响应体积超出安全上限");
                    }
                    out.write(buf, 0, n);
                }
                return new String(out.toByteArray(), StandardCharsets.UTF_8);
            }
        }
    }

    public static class StatutoryHolidayFetchResult {
        private final int year;
        private final boolean online;
        private final String sourceCode;
        private final String sourceLabel;
        private final String sourceUrl;
        private final List<String> officialPapers;
        private final Map<LocalDate, String> statutoryHolidays;
        private final Map<LocalDate, String> makeupWorkdays;
        private final String fetchedAt;
        private final String fallbackReason;

        private StatutoryHolidayFetchResult(
                int year,
                boolean online,
                String sourceCode,
                String sourceLabel,
                String sourceUrl,
                List<String> officialPapers,
                Map<LocalDate, String> statutoryHolidays,
                Map<LocalDate, String> makeupWorkdays,
                String fetchedAt,
                String fallbackReason) {
            this.year = year;
            this.online = online;
            this.sourceCode = sourceCode;
            this.sourceLabel = sourceLabel;
            this.sourceUrl = sourceUrl;
            this.officialPapers = officialPapers != null
                    ? Collections.unmodifiableList(new ArrayList<>(officialPapers))
                    : Collections.emptyList();
            this.statutoryHolidays = statutoryHolidays != null
                    ? Collections.unmodifiableMap(new TreeMap<>(statutoryHolidays))
                    : Collections.emptyMap();
            this.makeupWorkdays = makeupWorkdays != null
                    ? Collections.unmodifiableMap(new TreeMap<>(makeupWorkdays))
                    : Collections.emptyMap();
            this.fetchedAt = fetchedAt;
            this.fallbackReason = fallbackReason;
        }

        public static StatutoryHolidayFetchResult success(
                int year,
                String sourceCode,
                String sourceLabel,
                String sourceUrl,
                List<String> officialPapers,
                Map<LocalDate, String> holidays,
                Map<LocalDate, String> makeups,
                String fetchedAt) {
            return new StatutoryHolidayFetchResult(
                    year, true, sourceCode, sourceLabel, sourceUrl, officialPapers,
                    holidays, makeups, fetchedAt, null);
        }

        public static StatutoryHolidayFetchResult failed(int year, String reason) {
            return new StatutoryHolidayFetchResult(
                    year, false, "LOCAL_BUILTIN", "本地内置法定节假日规则", null,
                    Collections.emptyList(), Collections.emptyMap(), Collections.emptyMap(),
                    nowTimestamp(), reason);
        }

        public int getYear() { return year; }
        public boolean isOnline() { return online; }
        public String getSourceCode() { return sourceCode; }
        public String getSourceLabel() { return sourceLabel; }
        public String getSourceUrl() { return sourceUrl; }
        public List<String> getOfficialPapers() { return officialPapers; }
        public Map<LocalDate, String> getStatutoryHolidays() { return statutoryHolidays; }
        public Map<LocalDate, String> getMakeupWorkdays() { return makeupWorkdays; }
        public String getFetchedAt() { return fetchedAt; }
        public String getFallbackReason() { return fallbackReason; }
    }
}

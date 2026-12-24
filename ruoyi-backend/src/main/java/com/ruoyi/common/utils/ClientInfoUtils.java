package com.ruoyi.common.utils;

import jakarta.servlet.http.HttpServletRequest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 客户端请求审计信息解析工具（IP、归属类型、浏览器、操作系统）
 */
public final class ClientInfoUtils {

    private static final String UNKNOWN = "unknown";
    private static final Pattern VERSION_PATTERN = Pattern.compile("(Edg|Edge|Chrome|Firefox|OPR|Version|Safari)/([0-9]+(?:\\.[0-9]+)?)");
    private static final Pattern IPV4_PATTERN = Pattern.compile(
            "^((25[0-5]|2[0-4]\\d|[01]?\\d\\d?)\\.){3}(25[0-5]|2[0-4]\\d|[01]?\\d\\d?)$");
    private static final Pattern IPV6_PATTERN = Pattern.compile("^[0-9a-fA-F:]+$");

    private ClientInfoUtils() {
    }

    /**
     * 从反向代理头与请求体中提取真实客户端 IP（仅当直连来源为可信内网/本地代理且头内容为合法IP格式时才采信代理头）
     */
    public static String getClientIp(HttpServletRequest request) {
        if (request == null) {
            return "local";
        }
        String remoteAddr = normalizeIpLiteral(request.getRemoteAddr());
        String ip = null;
        if (isTrustedProxy(remoteAddr)) {
            String[] headerNames = {
                    "X-Forwarded-For",
                    "X-Real-IP",
                    "Proxy-Client-IP",
                    "WL-Proxy-Client-IP",
                    "HTTP_CLIENT_IP",
                    "HTTP_X_FORWARDED_FOR"
            };
            for (String header : headerNames) {
                String candidate = extractFirstValidIp(request.getHeader(header));
                if (candidate != null) {
                    ip = candidate;
                    break;
                }
            }
        }
        if (ip == null) {
            ip = remoteAddr;
        }
        if (ip == null || ip.trim().isEmpty()) {
            return "unknown";
        }
        return truncate(ip.trim(), 128);
    }

    /**
     * 离线轻量级判定 IP 归属（避免内网阻塞外部地理接口）
     */
    public static String resolveLocation(String ip) {
        if (ip == null || ip.trim().isEmpty() || UNKNOWN.equalsIgnoreCase(ip) || "local".equalsIgnoreCase(ip)) {
            return "本地/未知";
        }
        String trimmed = ip.trim();
        if ("127.0.0.1".equals(trimmed) || "localhost".equalsIgnoreCase(trimmed)) {
            return "本地环回";
        }
        if (isPrivateIpv4(trimmed)) {
            return "内网IP";
        }
        return "外网IP";
    }

    public static String getUserAgent(HttpServletRequest request) {
        if (request == null) {
            return "";
        }
        String ua = request.getHeader("User-Agent");
        return ua != null ? truncate(ua.trim(), 512) : "";
    }

    public static String parseBrowser(String userAgent) {
        if (userAgent == null || userAgent.trim().isEmpty()) {
            return "未知/接口调用";
        }
        String ua = userAgent.trim();
        if (ua.contains("PostmanRuntime")) {
            return "Postman";
        }
        if (ua.toLowerCase().contains("curl/")) {
            return "curl";
        }
        if (ua.contains("Edg/") || ua.contains("Edge/")) {
            return extractBrowserWithVersion("Edge", ua, "(?:Edg|Edge)/([0-9]+(?:\\.[0-9]+)?)");
        }
        if (ua.contains("OPR/") || ua.contains("Opera")) {
            return extractBrowserWithVersion("Opera", ua, "OPR/([0-9]+(?:\\.[0-9]+)?)");
        }
        if (ua.contains("Chrome/") && !ua.contains("Chromium")) {
            return extractBrowserWithVersion("Chrome", ua, "Chrome/([0-9]+(?:\\.[0-9]+)?)");
        }
        if (ua.contains("Firefox/")) {
            return extractBrowserWithVersion("Firefox", ua, "Firefox/([0-9]+(?:\\.[0-9]+)?)");
        }
        if (ua.contains("Safari/") && !ua.contains("Chrome")) {
            return extractBrowserWithVersion("Safari", ua, "Version/([0-9]+(?:\\.[0-9]+)?)");
        }
        if (ua.contains("MSIE") || ua.contains("Trident/")) {
            return "Internet Explorer";
        }
        if (ua.contains("Apache-HttpClient") || ua.contains("Java/")) {
            return "Java HTTP客户端";
        }
        Matcher m = VERSION_PATTERN.matcher(ua);
        if (m.find()) {
            return m.group(1) + " " + m.group(2);
        }
        return truncate(ua, 64);
    }

    public static String parseOs(String userAgent) {
        if (userAgent == null || userAgent.trim().isEmpty()) {
            return "未知系统";
        }
        String ua = userAgent.trim();
        if (ua.contains("Windows NT 10.0")) {
            return "Windows 10/11";
        }
        if (ua.contains("Windows NT 6.3")) {
            return "Windows 8.1";
        }
        if (ua.contains("Windows NT 6.2")) {
            return "Windows 8";
        }
        if (ua.contains("Windows NT 6.1")) {
            return "Windows 7";
        }
        if (ua.contains("Windows")) {
            return "Windows";
        }
        if (ua.contains("iPhone") || ua.contains("iPad")) {
            return "iOS";
        }
        if (ua.contains("Android")) {
            return "Android";
        }
        if (ua.contains("Mac OS X") || ua.contains("Macintosh")) {
            return "macOS";
        }
        if (ua.contains("Linux")) {
            return "Linux";
        }
        return "未知系统";
    }

    public static String truncate(String value, int maxLen) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLen ? value : value.substring(0, maxLen);
    }

    private static String extractBrowserWithVersion(String name, String ua, String regex) {
        Matcher m = Pattern.compile(regex).matcher(ua);
        if (m.find()) {
            return name + " " + m.group(1);
        }
        return name;
    }

    private static String extractFirstValidIp(String rawHeader) {
        if (rawHeader == null || rawHeader.trim().isEmpty()) {
            return null;
        }
        String[] parts = rawHeader.split(",");
        for (String part : parts) {
            String normalized = normalizeIpLiteral(part);
            if (isValidIpLiteral(normalized)) {
                return normalized;
            }
        }
        return null;
    }

    private static String normalizeIpLiteral(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty() || UNKNOWN.equalsIgnoreCase(trimmed)) {
            return null;
        }
        if ("0:0:0:0:0:0:0:1".equals(trimmed) || "::1".equals(trimmed)) {
            return "127.0.0.1";
        }
        return trimmed;
    }

    private static boolean isValidIpLiteral(String ip) {
        if (ip == null || ip.isEmpty() || UNKNOWN.equalsIgnoreCase(ip)) {
            return false;
        }
        if (IPV4_PATTERN.matcher(ip).matches()) {
            return true;
        }
        return ip.contains(":") && ip.length() <= 45 && IPV6_PATTERN.matcher(ip).matches();
    }

    private static boolean isTrustedProxy(String remoteAddr) {
        if (remoteAddr == null || remoteAddr.isEmpty()) {
            return true; // MockMvc / 单元测试无远端地址
        }
        return "127.0.0.1".equals(remoteAddr) || isPrivateIpv4(remoteAddr);
    }

    private static boolean isPrivateIpv4(String ip) {
        if (ip.startsWith("10.") || ip.startsWith("192.168.") || ip.startsWith("169.254.")) {
            return true;
        }
        if (ip.startsWith("172.")) {
            String[] parts = ip.split("\\.");
            if (parts.length == 4) {
                try {
                    int second = Integer.parseInt(parts[1]);
                    return second >= 16 && second <= 31;
                } catch (NumberFormatException ignored) {
                    return false;
                }
            }
        }
        return false;
    }
}

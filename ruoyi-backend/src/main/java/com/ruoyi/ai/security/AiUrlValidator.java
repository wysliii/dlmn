package com.ruoyi.ai.security;

import com.ruoyi.ai.api.AiException;
import com.ruoyi.ai.config.AiProperties;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 网关地址安全校验（SSRF 防护，同时兼容自建 Magpie 本机/局域网部署）：
 * 1. 仅允许 http / https 协议，禁止 userinfo（如 http://user:pass@host）；
 * 2. 始终拦截云厂商元数据与链路本地段（169.254.0.0/16、fe80::/10、0.0.0.0、::、metadata.google.internal）；
 * 3. 默认放行公网域名及本机/局域网地址（兼容本机 127.0.0.1:3425 或内网自建 Magpie / 本地模型）；
 * 4. 若配置了 LOADSIM_AI_ALLOWED_HOSTS（或 loadsim.ai.allowed-hosts），则仅允许匹配白名单的主机。
 */
@Component
public class AiUrlValidator {

    private final AiProperties properties;

    public AiUrlValidator(AiProperties properties) {
        this.properties = properties;
    }

    public String validateAndNormalizeBaseUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) {
            throw AiException.badRequest("网关 Base URL 不能为空！");
        }
        String trimmed = rawUrl.trim();
        if (trimmed.length() > 500) {
            throw AiException.badRequest("网关 Base URL 长度不能超过 500 个字符！");
        }
        if (trimmed.contains("\r") || trimmed.contains("\n") || trimmed.contains(" ")) {
            throw AiException.badRequest("网关 Base URL 不能包含空白或换行字符！");
        }
        URI uri;
        try {
            uri = URI.create(trimmed);
        } catch (Exception ex) {
            throw AiException.badRequest("网关 Base URL 格式不合法: " + ex.getMessage());
        }

        String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw AiException.badRequest("网关 Base URL 仅支持 http 或 https 协议！");
        }
        if (uri.getUserInfo() != null && !uri.getUserInfo().isEmpty()) {
            throw AiException.badRequest("网关 Base URL 不允许包含嵌入式凭据信息！");
        }
        String host = uri.getHost();
        if (host == null || host.trim().isEmpty()) {
            throw AiException.badRequest("网关 Base URL 缺少有效主机名！");
        }

        String lowerHost = host.toLowerCase(Locale.ROOT);
        if ("metadata.google.internal".equals(lowerHost)
                || "metadata".equals(lowerHost)
                || lowerHost.endsWith(".internal.cloudapp.net")
                || "0.0.0.0".equals(lowerHost)
                || "::".equals(lowerHost)
                || "[::]".equals(lowerHost)) {
            throw AiException.badRequest("目标地址被安全策略拦截（禁止访问云元数据或未指定通配地址）！");
        }

        checkBlockedIpRanges(host);
        checkHostAllowList(lowerHost);

        // 规范化去除末尾多余斜杠
        String normalized = trimmed;
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }

    public String validateCustomEndpointPath(String rawPath) {
        if (rawPath == null || rawPath.trim().isEmpty()) {
            return "";
        }
        String p = rawPath.trim();
        if (!p.startsWith("/")) {
            p = "/" + p;
        }
        if (p.contains("://") || p.contains("..") || p.contains("\r") || p.contains("\n") || p.contains(" ")) {
            throw AiException.badRequest("自定义端点路径不合法，仅允许相对路径（例如 /chat/completions）！");
        }
        if (p.length() > 200) {
            throw AiException.badRequest("自定义端点路径长度不能超过 200 个字符！");
        }
        return p;
    }

    private void checkBlockedIpRanges(String host) {
        // 先判断字面 IP，再尽力解析域名（解析失败不阻断离线或特殊 Docker DNS，交给实际请求报错）
        String stripped = host.startsWith("[") && host.endsWith("]") ? host.substring(1, host.length() - 1) : host;
        if (stripped.startsWith("169.254.") || stripped.toLowerCase(Locale.ROOT).startsWith("fe80:")) {
            throw AiException.badRequest("目标地址属于链路本地/云元数据段（169.254.* / fe80::），已被安全策略拦截！");
        }
        try {
            InetAddress[] addrs = InetAddress.getAllByName(stripped);
            for (InetAddress addr : addrs) {
                if (addr.isLinkLocalAddress() || addr.isAnyLocalAddress() || addr.isMulticastAddress()) {
                    throw AiException.badRequest("目标地址解析到链路本地/元数据/组播 IP（" + addr.getHostAddress() + "），已被安全策略拦截！");
                }
            }
        } catch (AiException ex) {
            throw ex;
        } catch (Exception ignored) {
            // 域名在测试环境或无外网时可能无法解析，忽略 DNS 解析失败
        }
    }

    private void checkHostAllowList(String lowerHost) {
        String rawAllow = System.getenv("LOADSIM_AI_ALLOWED_HOSTS");
        if (rawAllow == null || rawAllow.trim().isEmpty()) {
            rawAllow = properties != null ? properties.getAllowedHosts() : "";
        }
        if (rawAllow == null || rawAllow.trim().isEmpty()) {
            return;
        }
        List<String> patterns = new ArrayList<>();
        for (String item : rawAllow.split(",")) {
            String p = item.trim().toLowerCase(Locale.ROOT);
            if (!p.isEmpty()) {
                patterns.add(p);
            }
        }
        if (patterns.isEmpty()) {
            return;
        }
        for (String p : patterns) {
            if (p.equals(lowerHost)) {
                return;
            }
            if (p.startsWith("*.")) {
                String suffix = p.substring(1); // .example.com
                if (lowerHost.endsWith(suffix) && lowerHost.length() > suffix.length()) {
                    return;
                }
            }
        }
        throw AiException.badRequest("网关主机 [" + lowerHost + "] 不在 LOADSIM_AI_ALLOWED_HOSTS 白名单中！");
    }
}

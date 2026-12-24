package com.ruoyi.ai.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * AI 模块外部环境变量/配置属性绑定（全部具备零配置安全默认值，无需修改 application.yml）。
 */
@Component
@ConfigurationProperties(prefix = "loadsim.ai")
public class AiProperties {

    /** 可选环境变量 LOADSIM_AI_CRYPTO_KEY，优先作为 AES-256-GCM 主密钥来源 */
    private String cryptoKey = "";

    /** 未配置 cryptoKey 时自动生成并持久化独立随机密钥文件的路径 */
    private String secretKeyPath = "./data/ai-secret.key";

    /** 可选主机白名单（逗号分隔，支持 *.example.com）；留空则按默认安全策略放行公网与本机/局域网、拦截云元数据段 */
    private String allowedHosts = "";

    /** 流式调测最大允许请求体 JSON 预览字符数 */
    private int maxDebugSnapshotChars = 2000;

    public String getCryptoKey() { return cryptoKey; }
    public void setCryptoKey(String cryptoKey) { this.cryptoKey = cryptoKey != null ? cryptoKey : ""; }
    public String getSecretKeyPath() { return secretKeyPath; }
    public void setSecretKeyPath(String secretKeyPath) { this.secretKeyPath = secretKeyPath; }
    public String getAllowedHosts() { return allowedHosts; }
    public void setAllowedHosts(String allowedHosts) { this.allowedHosts = allowedHosts != null ? allowedHosts : ""; }
    public int getMaxDebugSnapshotChars() { return maxDebugSnapshotChars; }
    public void setMaxDebugSnapshotChars(int maxDebugSnapshotChars) { this.maxDebugSnapshotChars = Math.max(200, maxDebugSnapshotChars); }
}

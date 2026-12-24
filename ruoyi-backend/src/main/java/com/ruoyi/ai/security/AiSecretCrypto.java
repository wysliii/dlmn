package com.ruoyi.ai.security;

import com.ruoyi.ai.config.AiProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermission;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.EnumSet;
import java.util.Set;

/**
 * AI 敏感密钥加密器（AES-256-GCM）：
 * 1. 优先读取环境变量 LOADSIM_AI_CRYPTO_KEY 或配置项 loadsim.ai.crypto-key；
 * 2. 若未配置，则在数据目录（默认 ./data/ai-secret.key）自动生成并持久化 32 字节随机主密钥，
 *    绝不与 JWT token.secret 耦合；
 * 3. 解密失败时抛出可读异常 DecryptFailedException，供上层安全降级提示运维重新填写 Key。
 */
@Component
public class AiSecretCrypto {

    private static final Logger log = LoggerFactory.getLogger(AiSecretCrypto.class);
    private static final String PREFIX_256 = "ENC:v1:";
    private static final String PREFIX_128 = "ENC:v1a128:";
    private static final int IV_LEN = 12;
    private static final int TAG_BITS = 128;

    private final SecureRandom secureRandom = new SecureRandom();
    private final SecretKey key256;
    private final SecretKey key128;
    private final boolean supportsAes256;

    public static class DecryptFailedException extends RuntimeException {
        private static final long serialVersionUID = 1L;
        public DecryptFailedException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    @Autowired
    public AiSecretCrypto(AiProperties properties) {
        this(resolveMasterKeyBytes(properties));
    }

    public AiSecretCrypto(byte[] keyBytes32) {
        if (keyBytes32 == null || keyBytes32.length != 32) {
            throw new IllegalArgumentException("AES 主密钥材料长度必须为 32 字节");
        }
        byte[] first16 = new byte[16];
        System.arraycopy(keyBytes32, 0, first16, 0, 16);
        this.key256 = new SecretKeySpec(keyBytes32, "AES");
        this.key128 = new SecretKeySpec(first16, "AES");
        this.supportsAes256 = detectAes256Support();
        if (!this.supportsAes256) {
            log.info("当前 JVM JCE 策略限制 AES 密钥长度 < 256 位，AI 密钥加密自动适配为 AES-128-GCM");
        }
    }

    public String encrypt(String plaintext) {
        if (plaintext == null || plaintext.isEmpty()) {
            return "";
        }
        if (plaintext.startsWith(PREFIX_256) || plaintext.startsWith(PREFIX_128)) {
            return plaintext;
        }
        try {
            byte[] iv = new byte[IV_LEN];
            secureRandom.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            SecretKey activeKey = supportsAes256 ? key256 : key128;
            String activePrefix = supportsAes256 ? PREFIX_256 : PREFIX_128;
            cipher.init(Cipher.ENCRYPT_MODE, activeKey, new GCMParameterSpec(TAG_BITS, iv));
            byte[] cipherBytes = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + cipherBytes.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(cipherBytes, 0, combined, iv.length, cipherBytes.length);
            return activePrefix + Base64.getEncoder().encodeToString(combined);
        } catch (Exception ex) {
            throw new IllegalStateException("AI 密钥加密失败: " + ex.getMessage(), ex);
        }
    }

    public String decrypt(String stored) {
        if (stored == null || stored.trim().isEmpty()) {
            return "";
        }
        String s = stored.trim();
        SecretKey activeKey;
        String payload;
        if (s.startsWith(PREFIX_256)) {
            activeKey = key256;
            payload = s.substring(PREFIX_256.length());
        } else if (s.startsWith(PREFIX_128)) {
            activeKey = key128;
            payload = s.substring(PREFIX_128.length());
        } else {
            // 兼容旧明文或手工直接写入的数据
            return s;
        }
        try {
            byte[] combined = Base64.getDecoder().decode(payload);
            if (combined.length <= IV_LEN + 16) {
                throw new IllegalArgumentException("密文长度不合法");
            }
            byte[] iv = new byte[IV_LEN];
            byte[] cipherBytes = new byte[combined.length - IV_LEN];
            System.arraycopy(combined, 0, iv, 0, IV_LEN);
            System.arraycopy(combined, IV_LEN, cipherBytes, 0, cipherBytes.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, activeKey, new GCMParameterSpec(TAG_BITS, iv));
            byte[] plain = cipher.doFinal(cipherBytes);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new DecryptFailedException("AI 加密密钥与主密钥不匹配，请在「AI 智能中心 -> 网关与模型」重新填写并保存密钥", ex);
        }
    }

    private static boolean detectAes256Support() {
        try {
            return Cipher.getMaxAllowedKeyLength("AES") >= 256;
        } catch (Exception ex) {
            return false;
        }
    }

    public static String maskSecret(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        int len = raw.length();
        if (len <= 4) {
            return "****";
        }
        if (len <= 10) {
            return raw.substring(0, 2) + "****" + raw.substring(len - 2);
        }
        return raw.substring(0, 4) + "********" + raw.substring(len - 4);
    }

    private static byte[] resolveMasterKeyBytes(AiProperties properties) {
        String cryptoKey = properties != null ? properties.getCryptoKey() : "";
        if (cryptoKey == null || cryptoKey.trim().isEmpty()) {
            cryptoKey = System.getenv("LOADSIM_AI_CRYPTO_KEY");
        }
        if (cryptoKey != null && !cryptoKey.trim().isEmpty()) {
            return sha256(cryptoKey.trim());
        }

        String pathStr = properties != null ? properties.getSecretKeyPath() : "";
        if (pathStr == null || pathStr.trim().isEmpty() || "./data/ai-secret.key".equals(pathStr.trim())) {
            String envPath = System.getenv("LOADSIM_AI_SECRET_KEY_PATH");
            if (envPath != null && !envPath.trim().isEmpty()) {
                pathStr = envPath.trim();
            }
        }
        if (pathStr == null || pathStr.trim().isEmpty()) {
            pathStr = "./data/ai-secret.key";
        }
        Path keyFile = Paths.get(pathStr).toAbsolutePath().normalize();
        try {
            if (Files.exists(keyFile)) {
                String content = new String(Files.readAllBytes(keyFile), StandardCharsets.UTF_8).trim();
                if (!content.isEmpty()) {
                    try {
                        byte[] decoded = Base64.getDecoder().decode(content);
                        if (decoded.length == 32) {
                            return decoded;
                        }
                    } catch (IllegalArgumentException ignored) {
                        // 非标准 Base64 时按文本摘要派生
                    }
                    return sha256(content);
                }
            }
            Path parent = keyFile.getParent();
            if (parent != null && !Files.exists(parent)) {
                Files.createDirectories(parent);
            }
            byte[] generated = new byte[32];
            new SecureRandom().nextBytes(generated);
            String encoded = Base64.getEncoder().encodeToString(generated);
            Files.write(keyFile, encoded.getBytes(StandardCharsets.UTF_8));
            trySetOwnerOnlyPosixPerm(keyFile);
            log.info("已自动生成 AI 独立主密钥文件: {}（生产环境可通过环境变量 LOADSIM_AI_CRYPTO_KEY 统一托管）", keyFile);
            return generated;
        } catch (Exception ex) {
            log.warn("无法读写 AI 主密钥文件 [{}]，降级使用进程内临时随机密钥（重启后需重填 API Key）: {}", keyFile, ex.getMessage());
            byte[] ephemeral = new byte[32];
            new SecureRandom().nextBytes(ephemeral);
            return ephemeral;
        }
    }

    private static void trySetOwnerOnlyPosixPerm(Path file) {
        try {
            Set<PosixFilePermission> perms = EnumSet.of(
                    PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE
            );
            Files.setPosixFilePermissions(file, perms);
        } catch (Exception ignored) {
            // Windows 文件系统不支持 POSIX 权限，静默忽略
        }
    }

    private static byte[] sha256(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return md.digest(text.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 不可用", ex);
        }
    }
}

package com.ruoyi.core.internal.lic;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ruoyi.core.api.LicenseException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.logging.Logger;

/**
 * 授权状态文件（license.state）防篡改与原子持久化存储。
 */
final class LicenseStateStore {

    private static final Logger LOG = Logger.getLogger(LicenseStateStore.class.getName());
    private static final long THROTTLE_MILLIS = 3_600_000L;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final int[] K_PART_A = {0x91, 0x3A, 0xC4, 0x7E, 0x12, 0x8F, 0x55, 0xD3, 0x41, 0x6B, 0xE8, 0x09, 0x2C, 0x77, 0xB4, 0x1E};
    private static final int[] K_PART_B = {0x62, 0xAF, 0x18, 0x99, 0x4D, 0xE1, 0x33, 0x0C, 0x7A, 0xC5, 0x58, 0x2F, 0xD6, 0x83, 0x19, 0x47};

    private final Path statePath;
    private volatile long lastPersistRealMillis = 0L;
    private volatile long persistedMaxEpochMillis = -1L;

    LicenseStateStore(Path statePath) {
        this.statePath = statePath;
    }

    long loadMaxEpochMillis() {
        if (statePath == null) {
            return -1L;
        }
        if (!Files.exists(statePath)) {
            LOG.warning("授权状态文件不存在，将在本次校验后自动重建: " + statePath);
            return -1L;
        }
        try {
            byte[] raw = Files.readAllBytes(statePath);
            JsonNode root = MAPPER.readTree(raw);
            if (root == null || !root.isObject() || !root.hasNonNull("licenseId")
                    || !root.hasNonNull("maxEpochMillis") || !root.hasNonNull("hmac")) {
                throw new LicenseException("L006", "授权状态文件结构损坏，疑似被篡改");
            }
            String licenseId = root.get("licenseId").asText();
            long maxMillis = root.get("maxEpochMillis").asLong(-1L);
            String actualHmac = root.get("hmac").asText();
            if (maxMillis <= 0L) {
                throw new LicenseException("L006", "授权状态文件时间戳非法");
            }
            byte[] expected = computeHmac(licenseId + "|" + maxMillis);
            byte[] actual = Base64.getUrlDecoder().decode(actualHmac);
            if (!MessageDigest.isEqual(expected, actual)) {
                throw new LicenseException("L006", "授权状态文件签名校验失败，疑似被篡改");
            }
            this.persistedMaxEpochMillis = maxMillis;
            return maxMillis;
        } catch (LicenseException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new LicenseException("L006", "授权状态文件读取或验签异常，疑似被篡改", ex);
        }
    }

    synchronized void recordIfDue(String licenseId, long effectiveNowMillis, boolean force) {
        if (statePath == null) {
            return;
        }
        long nowReal = System.currentTimeMillis();
        long targetMax = Math.max(effectiveNowMillis, this.persistedMaxEpochMillis);
        boolean overdue = (nowReal - lastPersistRealMillis) >= THROTTLE_MILLIS;
        if (!force && !overdue) {
            return;
        }
        try {
            Path parent = statePath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            String sig = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(computeHmac(licenseId + "|" + targetMax));
            ObjectNode node = MAPPER.createObjectNode();
            node.put("licenseId", licenseId);
            node.put("maxEpochMillis", targetMax);
            node.put("hmac", sig);
            byte[] jsonBytes = MAPPER.writeValueAsBytes(node);

            Path tmpFile = (parent != null)
                    ? parent.resolve(statePath.getFileName().toString() + ".tmp")
                    : statePath.resolveSibling(statePath.getFileName().toString() + ".tmp");
            Files.write(tmpFile, jsonBytes);
            try {
                Files.move(tmpFile, statePath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(tmpFile, statePath, StandardCopyOption.REPLACE_EXISTING);
            }
            this.persistedMaxEpochMillis = targetMax;
            this.lastPersistRealMillis = nowReal;
        } catch (Exception ex) {
            LOG.warning("写入授权状态文件失败 (" + statePath + "): " + ex.getMessage());
        }
    }

    private byte[] computeHmac(String content) throws Exception {
        byte[] keyBytes = new byte[K_PART_A.length + K_PART_B.length];
        for (int i = 0; i < K_PART_A.length; i++) {
            keyBytes[i] = (byte) ((K_PART_A[i] ^ (0x5C + i)) & 0xFF);
        }
        for (int i = 0; i < K_PART_B.length; i++) {
            keyBytes[K_PART_A.length + i] = (byte) ((K_PART_B[i] ^ (0xA3 + i)) & 0xFF);
        }
        Mac mac = Mac.getInstance(ObfStr.hmacAlg());
        mac.init(new SecretKeySpec(keyBytes, ObfStr.hmacAlg()));
        return mac.doFinal(content.getBytes(StandardCharsets.UTF_8));
    }
}

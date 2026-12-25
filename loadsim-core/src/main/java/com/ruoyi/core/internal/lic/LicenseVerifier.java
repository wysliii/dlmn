package com.ruoyi.core.internal.lic;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.core.api.CoreRuntime;
import com.ruoyi.core.api.DeliveryManifest;
import com.ruoyi.core.api.LicenseException;
import com.ruoyi.core.api.LicenseStatus;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.PublicKey;
import java.security.Signature;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * 4 段式 License 验签器与 CoreRuntime 构造器。
 */
public final class LicenseVerifier {

    static final int MAX_LICENSE_BYTES = 64 * 1024;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private LicenseVerifier() {
    }

    /**
     * 验签通过后的不可变授权快照（供 CoreRuntimeImpl 初始化或热切换使用）。
     */
    static final class VerifiedLicense {
        final LicenseStatus baseStatus;
        final LicenseClock clock;
        final LicenseStateStore stateStore;
        final ZoneId zone;
        final long notBeforeStartMillis;
        final LocalDate expireDate;
        final long expireEndMillis;
        final long graceEndMillis;

        VerifiedLicense(
                LicenseStatus baseStatus,
                LicenseClock clock,
                LicenseStateStore stateStore,
                ZoneId zone,
                long notBeforeStartMillis,
                LocalDate expireDate,
                long expireEndMillis,
                long graceEndMillis) {
            this.baseStatus = baseStatus;
            this.clock = clock;
            this.stateStore = stateStore;
            this.zone = zone;
            this.notBeforeStartMillis = notBeforeStartMillis;
            this.expireDate = expireDate;
            this.expireEndMillis = expireEndMillis;
            this.graceEndMillis = graceEndMillis;
        }
    }

    public static CoreRuntime verifyAndBuildRuntime(Path licensePath, Path statePath, int expectedCoreMajor) {
        Map<String, String> localFps = HardwareFingerprintCollector.collect();
        if (licensePath == null || !Files.isRegularFile(licensePath) || !Files.isReadable(licensePath)) {
            throw new LicenseException("L001",
                    "未找到或无法读取授权文件: " + (licensePath != null ? licensePath.toAbsolutePath() : "null"),
                    localFps);
        }

        long fileSize;
        try {
            fileSize = Files.size(licensePath);
        } catch (Exception ex) {
            throw new LicenseException("L001", "读取授权文件大小失败: " + ex.getMessage(), localFps, ex);
        }
        if (fileSize > MAX_LICENSE_BYTES) {
            throw new LicenseException("L002", "授权文件大小超过上限（最大 64KB）", localFps);
        }

        String raw;
        try {
            raw = new String(Files.readAllBytes(licensePath), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new LicenseException("L001", "读取授权文件失败: " + ex.getMessage(), localFps, ex);
        }

        LicenseStateStore stateStore = new LicenseStateStore(statePath);
        VerifiedLicense verified = verifyRawContent(raw, stateStore, expectedCoreMajor, true);
        return new CoreRuntimeImpl(verified, licensePath, expectedCoreMajor);
    }

    static VerifiedLicense verifyRawContent(
            String raw,
            LicenseStateStore stateStore,
            int expectedCoreMajor,
            boolean persistState) {
        Map<String, String> localFps = HardwareFingerprintCollector.collect();
        if (raw == null) {
            throw new LicenseException("L002", "授权文件内容为空", localFps);
        }
        if (raw.getBytes(StandardCharsets.UTF_8).length > MAX_LICENSE_BYTES) {
            throw new LicenseException("L002", "授权文件大小超过上限（最大 64KB）", localFps);
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            throw new LicenseException("L002", "授权文件内容为空", localFps);
        }

        String[] parts = trimmed.split("\\.", -1);
        String expectedPrefix = ObfStr.prefix();
        if (parts.length != 4 || !expectedPrefix.equals(parts[0])) {
            throw new LicenseException("L002", "授权文件格式非法，必须为 4 段式签发格式", localFps);
        }

        String kid = parts[1];
        String payloadB64 = parts[2];
        String sigB64 = parts[3];
        String signingInput = parts[0] + "." + kid + "." + payloadB64;

        try {
            PublicKey pubKey = PublicKeyRing.resolve(kid);
            if (pubKey == null) {
                throw new LicenseException("L002", "不支持的授权密钥版本 kid=" + kid, localFps);
            }
            Signature sig = Signature.getInstance(ObfStr.sigAlg());
            sig.initVerify(pubKey);
            sig.update(signingInput.getBytes(StandardCharsets.UTF_8));
            byte[] sigBytes = Base64.getUrlDecoder().decode(sigB64);
            if (!sig.verify(sigBytes)) {
                throw new LicenseException("L002", "授权数字签名校验未通过，文件可能被篡改", localFps);
            }
        } catch (LicenseException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new LicenseException("L002", "授权签名验证发生异常: " + ex.getMessage(), localFps, ex);
        }

        JsonNode root;
        try {
            byte[] payloadBytes = Base64.getUrlDecoder().decode(payloadB64);
            root = MAPPER.readTree(payloadBytes);
        } catch (Exception ex) {
            throw new LicenseException("L002", "授权载荷解析失败", localFps, ex);
        }

        int version = root.path("v").asInt(-1);
        String innerKid = root.path("kid").asText("");
        int coreMajor = root.path("coreMajor").asInt(-1);
        if (version != 1 || !kid.equals(innerKid) || coreMajor != expectedCoreMajor) {
            throw new LicenseException("L002", "授权版本、密钥标识或内核主版本不匹配", localFps);
        }

        String licenseId = root.path("licenseId").asText("");
        String deliveryId = root.path("deliveryId").asText(DeliveryManifest.DELIVERY_ID);
        String customer = root.path("customer").asText("");
        String customerCode = root.path("customerCode").asText("");
        String issuedAt = root.path("issuedAt").asText("");
        String notBeforeStr = root.path("notBefore").asText("");
        String expireAtStr = root.path("expireAt").asText("");
        int graceDays = Math.max(0, root.path("graceDays").asInt(0));

        if (licenseId.isEmpty() || customer.isEmpty() || notBeforeStr.isEmpty() || expireAtStr.isEmpty()) {
            throw new LicenseException("L002", "授权载荷缺少必填字段", localFps);
        }

        Set<String> features = new LinkedHashSet<>();
        JsonNode featNode = root.path("features");
        if (featNode.isArray()) {
            for (JsonNode item : featNode) {
                String f = item.asText("").trim().toLowerCase(Locale.ROOT);
                if (!f.isEmpty()) {
                    features.add(f);
                }
            }
        }

        JsonNode bindNode = root.path("bind");
        String bindMode = bindNode.path("mode").asText("HOST").trim().toUpperCase(Locale.ROOT);
        if ("HOST".equals(bindMode)) {
            String licFp1 = bindNode.path("fp1").asText("").trim();
            String licFp2 = bindNode.path("fp2").asText("").trim();
            String curFp1 = localFps.getOrDefault("fp1", "");
            String curFp2 = localFps.getOrDefault("fp2", "");
            boolean fp1Match = !licFp1.isEmpty() && licFp1.equalsIgnoreCase(curFp1);
            boolean fp2Match = !licFp2.isEmpty() && licFp2.equalsIgnoreCase(curFp2);
            if (!fp1Match && !fp2Match) {
                throw new LicenseException("L004",
                        "当前服务器硬件指纹与授权文件不匹配，请向厂商申报本机指纹重新签发",
                        localFps);
            }
        } else if (!"NONE".equals(bindMode)) {
            throw new LicenseException("L002", "不支持的绑定模式: " + bindMode, localFps);
        }

        ZoneId zone = ZoneId.of(ObfStr.zoneId());
        LocalDate notBeforeDate;
        LocalDate expireDate;
        try {
            notBeforeDate = LocalDate.parse(notBeforeStr);
            expireDate = LocalDate.parse(expireAtStr);
        } catch (Exception ex) {
            throw new LicenseException("L002", "授权日期格式非法", localFps, ex);
        }

        long notBeforeStartMillis = notBeforeDate.atStartOfDay(zone).toInstant().toEpochMilli();
        long expireEndMillis = expireDate.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1L;
        long graceEndMillis = expireDate.plusDays(1L + graceDays).atStartOfDay(zone).toInstant().toEpochMilli() - 1L;

        long stateMaxMillis = stateStore != null ? stateStore.loadMaxEpochMillis() : -1L;
        LicenseClock clock = new LicenseClock(System.currentTimeMillis(), stateMaxMillis);
        long effectiveNowMillis = clock.effectiveNowMillis();

        if (effectiveNowMillis < notBeforeStartMillis) {
            throw new LicenseException("L003", "授权尚未生效，生效起始日期为 " + notBeforeStr, localFps);
        }
        if (effectiveNowMillis > graceEndMillis) {
            throw new LicenseException("L003", "软件授权已过期（到期日 " + expireAtStr + "，宽限 " + graceDays + " 天），请联系厂商续期", localFps);
        }

        if (persistState && stateStore != null) {
            stateStore.recordIfDue(licenseId, effectiveNowMillis, true);
        }

        LocalDate today = java.time.Instant.ofEpochMilli(effectiveNowMillis).atZone(zone).toLocalDate();
        long remainingDays = ChronoUnit.DAYS.between(today, expireDate);
        boolean inGrace = effectiveNowMillis > expireEndMillis;
        long graceRemainingDays = inGrace
                ? Math.max(0L, ChronoUnit.DAYS.between(today, expireDate.plusDays(graceDays)))
                : graceDays;

        LicenseStatus initialStatus = new LicenseStatus(
                licenseId,
                deliveryId,
                customer,
                customerCode,
                kid,
                features,
                issuedAt,
                notBeforeStr,
                expireAtStr,
                graceDays,
                remainingDays,
                inGrace,
                graceRemainingDays,
                bindMode,
                coreMajor
        );

        return new VerifiedLicense(
                initialStatus,
                clock,
                stateStore,
                zone,
                notBeforeStartMillis,
                expireDate,
                expireEndMillis,
                graceEndMillis
        );
    }
}

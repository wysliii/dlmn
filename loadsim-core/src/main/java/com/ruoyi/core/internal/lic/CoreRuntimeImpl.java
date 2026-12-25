package com.ruoyi.core.internal.lic;

import com.ruoyi.core.api.CoreRuntime;
import com.ruoyi.core.api.LicenseException;
import com.ruoyi.core.api.LicenseStatus;
import com.ruoyi.core.api.LoadSimCore;
import com.ruoyi.core.api.kernel.PvEssKernel;
import com.ruoyi.core.api.kernel.RooftopKernel;
import com.ruoyi.core.api.kernel.TimeSeriesKernel;
import com.ruoyi.core.internal.algo.PvEssKernelImpl;
import com.ruoyi.core.internal.algo.RooftopKernelImpl;
import com.ruoyi.core.internal.algo.TimeSeriesKernelImpl;

import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;

/**
 * 持牌运行期核心实现：负责动态授权门禁、单调时钟复检、节流状态更新与零重启热切换。
 */
final class CoreRuntimeImpl implements CoreRuntime {

    private static final Logger LOG = Logger.getLogger(CoreRuntimeImpl.class.getName());

    private static final class ActiveState {
        final LicenseStatus baseStatus;
        final LicenseClock clock;
        final LicenseStateStore stateStore;
        final ZoneId zone;
        final long notBeforeStartMillis;
        final LocalDate expireDate;
        final long expireEndMillis;
        final long graceEndMillis;

        ActiveState(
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

        static ActiveState from(LicenseVerifier.VerifiedLicense verified) {
            return new ActiveState(
                    verified.baseStatus,
                    verified.clock,
                    verified.stateStore,
                    verified.zone,
                    verified.notBeforeStartMillis,
                    verified.expireDate,
                    verified.expireEndMillis,
                    verified.graceEndMillis
            );
        }
    }

    private final AtomicReference<ActiveState> stateRef;
    private final Object reloadLock = new Object();
    private final Path licensePath;
    private final int expectedCoreMajor;

    private final TimeSeriesKernel timeSeriesKernel;
    private final PvEssKernel pvEssKernel;
    private final RooftopKernel rooftopKernel;

    /**
     * 兼容历史反射单测（如 SimulationValidationTest.testDeniedKernelThrowsLicenseException）的 8 参数构造器。
     */
    CoreRuntimeImpl(
            LicenseStatus baseStatus,
            LicenseClock clock,
            LicenseStateStore stateStore,
            ZoneId zone,
            long notBeforeStartMillis,
            LocalDate expireDate,
            long expireEndMillis,
            long graceEndMillis) {
        this(
                new ActiveState(
                        baseStatus,
                        clock,
                        stateStore,
                        zone,
                        notBeforeStartMillis,
                        expireDate,
                        expireEndMillis,
                        graceEndMillis),
                null,
                baseStatus != null ? baseStatus.getCoreMajor() : LoadSimCore.CORE_MAJOR
        );
    }

    CoreRuntimeImpl(LicenseVerifier.VerifiedLicense verified, Path licensePath, int expectedCoreMajor) {
        this(ActiveState.from(verified), licensePath, expectedCoreMajor);
    }

    private CoreRuntimeImpl(ActiveState initialState, Path licensePath, int expectedCoreMajor) {
        this.stateRef = new AtomicReference<>(initialState);
        this.licensePath = licensePath;
        this.expectedCoreMajor = expectedCoreMajor;

        if (!hasFeature(initialState, "loadsim")) {
            LOG.warning("[授权提示] 当前 License 未包含 loadsim 模块权限，调用时将受限拦截");
        }
        if (!hasFeature(initialState, "pvstorage")) {
            LOG.warning("[授权提示] 当前 License 未包含 pvstorage 模块权限，调用时将受限拦截");
        }
        if (!hasFeature(initialState, "rooftop")) {
            LOG.warning("[授权提示] 当前 License 未包含 rooftop 模块权限，调用时将受限拦截");
        }

        this.timeSeriesKernel = new TimeSeriesKernelImpl(() -> requireFeature("loadsim"));
        this.pvEssKernel = new PvEssKernelImpl(() -> requireFeature("pvstorage"));
        this.rooftopKernel = new RooftopKernelImpl(() -> requireFeature("rooftop"));
    }

    @Override
    public LicenseStatus status() {
        ActiveState st = stateRef.get();
        if (st.clock == null) {
            return st.baseStatus;
        }
        long effectiveNow = st.clock.effectiveNowMillis();
        LocalDate today = Instant.ofEpochMilli(effectiveNow).atZone(st.zone).toLocalDate();
        long remainingDays = ChronoUnit.DAYS.between(today, st.expireDate);
        boolean inGrace = effectiveNow > st.expireEndMillis;
        long graceRemaining = inGrace
                ? Math.max(0L, ChronoUnit.DAYS.between(today, st.expireDate.plusDays(st.baseStatus.getGraceDays())))
                : st.baseStatus.getGraceDays();
        return new LicenseStatus(
                st.baseStatus.getLicenseId(),
                st.baseStatus.getDeliveryId(),
                st.baseStatus.getCustomer(),
                st.baseStatus.getCustomerCode(),
                st.baseStatus.getKid(),
                st.baseStatus.getFeatures(),
                st.baseStatus.getIssuedAt(),
                st.baseStatus.getNotBefore(),
                st.baseStatus.getExpireAt(),
                st.baseStatus.getGraceDays(),
                remainingDays,
                inGrace,
                graceRemaining,
                st.baseStatus.getBindMode(),
                st.baseStatus.getCoreMajor()
        );
    }

    @Override
    public boolean hasFeature(String feature) {
        return hasFeature(stateRef.get(), feature);
    }

    private static boolean hasFeature(ActiveState st, String feature) {
        if (feature == null || st == null || st.baseStatus == null) {
            return false;
        }
        return st.baseStatus.getFeatures().contains(feature.trim().toLowerCase(Locale.ROOT));
    }

    @Override
    public void requireFeature(String feature) {
        ActiveState st = stateRef.get();
        if (st.clock != null) {
            checkRuntimeActive(st);
        }
        if (!hasFeature(st, feature)) {
            throw new LicenseException("L005", "当前授权未包含「" + feature + "」模块权限，请联系厂商增购");
        }
    }

    @Override
    public TimeSeriesKernel timeSeriesKernel() {
        return timeSeriesKernel;
    }

    @Override
    public PvEssKernel pvEssKernel() {
        return pvEssKernel;
    }

    @Override
    public RooftopKernel rooftopKernel() {
        return rooftopKernel;
    }

    @Override
    public boolean isLicenseFileWritable() {
        if (licensePath == null) {
            return false;
        }
        Path parent = licensePath.getParent();
        if (parent == null) {
            parent = licensePath.toAbsolutePath().getParent();
        }
        if (parent == null || !Files.exists(parent) || !Files.isWritable(parent)) {
            return false;
        }
        try {
            if (Files.getFileStore(parent).isReadOnly()) {
                return false;
            }
        } catch (Exception ignored) {
            // 某些虚拟文件系统或权限模型可能不支持 getFileStore，回退到 Files.isWritable 结果
        }
        if (Files.exists(licensePath) && !Files.isWritable(licensePath)) {
            return false;
        }
        return true;
    }

    @Override
    public LicenseStatus reloadFromBytes(byte[] rawLicenseBytes) {
        if (rawLicenseBytes == null || rawLicenseBytes.length == 0) {
            throw new LicenseException("L002", "授权文件内容为空");
        }
        if (rawLicenseBytes.length > LicenseVerifier.MAX_LICENSE_BYTES) {
            throw new LicenseException("L002", "授权文件大小超过上限（最大 64KB）");
        }
        if (licensePath == null) {
            throw new LicenseException("L001", "当前运行环境未绑定授权文件路径，无法在线写入续期");
        }

        String raw = new String(rawLicenseBytes, StandardCharsets.UTF_8).trim();
        synchronized (reloadLock) {
            ActiveState current = stateRef.get();
            // 1. 纯内存全量预检（失败直接抛出 LicenseException，绝不改写磁盘或当前运行态）
            LicenseVerifier.VerifiedLicense verified = LicenseVerifier.verifyRawContent(
                    raw, current.stateStore, expectedCoreMajor, false);

            // 2. 原子落盘
            Path parent = licensePath.getParent();
            if (parent == null) {
                parent = licensePath.toAbsolutePath().getParent();
            }
            String fileName = licensePath.getFileName().toString();
            Path tmpFile = parent != null
                    ? parent.resolve(fileName + ".tmp")
                    : licensePath.resolveSibling(fileName + ".tmp");
            Path bakFile = parent != null
                    ? parent.resolve(fileName + ".bak")
                    : licensePath.resolveSibling(fileName + ".bak");

            try {
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                Files.write(tmpFile, (raw + "\n").getBytes(StandardCharsets.UTF_8));
                if (Files.exists(licensePath)) {
                    try {
                        Files.copy(licensePath, bakFile, StandardCopyOption.REPLACE_EXISTING);
                    } catch (Exception backupEx) {
                        LOG.warning("备份旧授权文件失败 (" + bakFile + "): " + backupEx.getMessage());
                    }
                }
                try {
                    Files.move(tmpFile, licensePath,
                            StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException | UnsupportedOperationException moveEx) {
                    Files.move(tmpFile, licensePath, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (Exception ex) {
                try {
                    Files.deleteIfExists(tmpFile);
                } catch (Exception ignored) {
                }
                throw new LicenseException("L001",
                        "写入授权文件失败（请检查目录写权限或 Docker 挂载是否为只读 :ro）: " + ex.getMessage(), ex);
            }

            // 3. 落盘成功后强制刷新状态文件高水位
            if (verified.stateStore != null) {
                verified.stateStore.recordIfDue(
                        verified.baseStatus.getLicenseId(),
                        verified.clock.effectiveNowMillis(),
                        true);
            }

            // 4. 原子切换运行态快照
            stateRef.set(ActiveState.from(verified));
            LOG.info("授权文件已热更新生效: licenseId=" + verified.baseStatus.getLicenseId()
                    + ", customer=" + verified.baseStatus.getCustomer()
                    + ", expireAt=" + verified.baseStatus.getExpireAt()
                    + ", features=" + verified.baseStatus.getFeatures());
            return status();
        }
    }

    void checkRuntimeActive() {
        ActiveState st = stateRef.get();
        if (st.clock != null) {
            checkRuntimeActive(st);
        }
    }

    private void checkRuntimeActive(ActiveState st) {
        long effectiveNow = st.clock.effectiveNowMillis();
        if (effectiveNow < st.notBeforeStartMillis) {
            throw new LicenseException("L003", "授权尚未到达生效日期: " + st.baseStatus.getNotBefore());
        }
        if (effectiveNow > st.graceEndMillis) {
            throw new LicenseException("L003", "软件授权已过期（到期日 " + st.baseStatus.getExpireAt()
                    + "，宽限 " + st.baseStatus.getGraceDays() + " 天），请联系厂商续期");
        }
        if (st.stateStore != null) {
            st.stateStore.recordIfDue(st.baseStatus.getLicenseId(), effectiveNow, false);
        }
    }
}

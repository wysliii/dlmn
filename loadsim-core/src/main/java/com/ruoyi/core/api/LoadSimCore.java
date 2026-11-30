package com.ruoyi.core.api;

import com.ruoyi.core.internal.lic.HardwareFingerprintCollector;
import com.ruoyi.core.internal.lic.LicenseVerifier;

import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;

/**
 * RuoYi-LoadSim 核心引擎与授权引导门面。
 */
public final class LoadSimCore {

    public static final int CORE_MAJOR = 1;

    private static volatile CoreRuntime activeRuntime;

    private LoadSimCore() {
    }

    /**
     * 引导并验证 License，成功后注册为全局可用 CoreRuntime；失败抛出 LicenseException。
     */
    public static CoreRuntime bootstrap(Path licensePath, Path statePath) {
        Objects.requireNonNull(licensePath, "licensePath must not be null");
        CoreRuntime runtime = LicenseVerifier.verifyAndBuildRuntime(licensePath, statePath, CORE_MAJOR);
        activeRuntime = runtime;
        return runtime;
    }

    /**
     * 获取当前已引导的 CoreRuntime（仅供适配器无参构造兜底使用）。
     */
    public static CoreRuntime currentRuntime() {
        CoreRuntime rt = activeRuntime;
        if (rt == null) {
            throw new LicenseException("L001", "授权内核尚未初始化或启动校验未通过");
        }
        return rt;
    }

    /**
     * 采集本机硬件指纹（fp1 / fp2），用于现场首次向厂商申请绑定授权。
     */
    public static Map<String, String> collectFingerprints() {
        return HardwareFingerprintCollector.collect();
    }
}

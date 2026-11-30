package com.ruoyi.core.internal.lic;

import com.ruoyi.core.api.LicenseException;

/**
 * 基于单调时钟 + 墙钟 + 持久化状态文件的时间防回拨控制器（保留 24h NTP 容差）。
 */
final class LicenseClock {

    static final long TOLERANCE_24H_MILLIS = 24L * 3600L * 1000L;

    private final long bootWallMillis;
    private final long bootNano;
    private final long stateMaxMillis;

    LicenseClock(long initialWallMillis, long stateMaxMillis) {
        this.bootWallMillis = initialWallMillis;
        this.bootNano = System.nanoTime();
        this.stateMaxMillis = stateMaxMillis;
        checkRollback(initialWallMillis, initialWallMillis);
    }

    long effectiveNowMillis() {
        long wallNow = System.currentTimeMillis();
        long elapsedMillis = Math.max(0L, (System.nanoTime() - bootNano) / 1_000_000L);
        long monoNow = bootWallMillis + elapsedMillis;
        checkRollback(wallNow, monoNow);
        long floorByState = stateMaxMillis > 0L ? (stateMaxMillis - TOLERANCE_24H_MILLIS) : 0L;
        return Math.max(wallNow, Math.max(monoNow, floorByState));
    }

    private void checkRollback(long wallNow, long monoNow) {
        if (stateMaxMillis > 0L && (wallNow + TOLERANCE_24H_MILLIS) < stateMaxMillis) {
            throw new LicenseException("L006", "检测到系统时间被大幅回调（早于历史运行记录超过 24 小时）");
        }
        if ((wallNow + TOLERANCE_24H_MILLIS) < monoNow) {
            throw new LicenseException("L006", "检测到运行期间系统时钟被异常回调超过 24 小时");
        }
    }
}

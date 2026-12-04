package com.ruoyi.core.internal.lic;

import com.ruoyi.core.api.CoreRuntime;
import com.ruoyi.core.api.LicenseException;
import com.ruoyi.core.api.LicenseStatus;
import com.ruoyi.core.api.dto.RooftopLoadOutcome;
import com.ruoyi.core.api.dto.RooftopLoadResolver;
import com.ruoyi.core.api.dto.TimeSeriesInput;
import com.ruoyi.core.api.dto.TimeSeriesRow;
import com.ruoyi.core.api.dto.TimeSeriesValidationInput;
import com.ruoyi.core.api.dto.TimeSeriesValidationResult;
import com.ruoyi.core.api.kernel.PvEssKernel;
import com.ruoyi.core.api.kernel.RooftopKernel;
import com.ruoyi.core.api.kernel.TimeSeriesKernel;
import com.ruoyi.core.internal.algo.PvEssKernelImpl;
import com.ruoyi.core.internal.algo.RooftopKernelImpl;
import com.ruoyi.core.internal.algo.TimeSeriesKernelImpl;
import com.ruoyi.loadsim.pvstorage.domain.*;
import com.ruoyi.loadsim.rooftoppv.domain.BuildingConsumptionType;
import com.ruoyi.loadsim.rooftoppv.domain.RooftopPvEvalRequest;
import com.ruoyi.loadsim.rooftoppv.domain.RooftopPvEvalResponse;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;

/**
 * 持牌运行期核心实现：负责 G2 构造门禁、G3 入口单调时钟复检与 G4 节流状态更新。
 */
final class CoreRuntimeImpl implements CoreRuntime {

    private static final Logger LOG = Logger.getLogger(CoreRuntimeImpl.class.getName());

    private final LicenseStatus baseStatus;
    private final LicenseClock clock;
    private final LicenseStateStore stateStore;
    private final ZoneId zone;
    private final long notBeforeStartMillis;
    private final LocalDate expireDate;
    private final long expireEndMillis;
    private final long graceEndMillis;

    private final TimeSeriesKernel timeSeriesKernel;
    private final PvEssKernel pvEssKernel;
    private final RooftopKernel rooftopKernel;

    CoreRuntimeImpl(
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

        if (hasFeature("loadsim")) {
            this.timeSeriesKernel = new TimeSeriesKernelImpl(this::checkRuntimeActive);
        } else {
            LOG.warning("[授权提示] 当前 License 未包含 loadsim 模块权限，调用时将受限拦截");
            this.timeSeriesKernel = createDeniedTimeSeriesKernel();
        }

        if (hasFeature("pvstorage")) {
            this.pvEssKernel = new PvEssKernelImpl(this::checkRuntimeActive);
        } else {
            LOG.warning("[授权提示] 当前 License 未包含 pvstorage 模块权限，调用时将受限拦截");
            this.pvEssKernel = createDeniedPvEssKernel();
        }

        if (hasFeature("rooftop")) {
            this.rooftopKernel = new RooftopKernelImpl(this::checkRuntimeActive);
        } else {
            LOG.warning("[授权提示] 当前 License 未包含 rooftop 模块权限，调用时将受限拦截");
            this.rooftopKernel = createDeniedRooftopKernel();
        }
    }

    @Override
    public LicenseStatus status() {
        long effectiveNow = clock.effectiveNowMillis();
        LocalDate today = Instant.ofEpochMilli(effectiveNow).atZone(zone).toLocalDate();
        long remainingDays = ChronoUnit.DAYS.between(today, expireDate);
        boolean inGrace = effectiveNow > expireEndMillis;
        long graceRemaining = inGrace
                ? Math.max(0L, ChronoUnit.DAYS.between(today, expireDate.plusDays(baseStatus.getGraceDays())))
                : baseStatus.getGraceDays();
        return new LicenseStatus(
                baseStatus.getLicenseId(),
                baseStatus.getDeliveryId(),
                baseStatus.getCustomer(),
                baseStatus.getCustomerCode(),
                baseStatus.getKid(),
                baseStatus.getFeatures(),
                baseStatus.getIssuedAt(),
                baseStatus.getNotBefore(),
                baseStatus.getExpireAt(),
                baseStatus.getGraceDays(),
                remainingDays,
                inGrace,
                graceRemaining,
                baseStatus.getBindMode(),
                baseStatus.getCoreMajor()
        );
    }

    @Override
    public boolean hasFeature(String feature) {
        if (feature == null) {
            return false;
        }
        return baseStatus.getFeatures().contains(feature.trim().toLowerCase(Locale.ROOT));
    }

    @Override
    public void requireFeature(String feature) {
        checkRuntimeActive();
        if (!hasFeature(feature)) {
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

    void checkRuntimeActive() {
        long effectiveNow = clock.effectiveNowMillis();
        if (effectiveNow < notBeforeStartMillis) {
            throw new LicenseException("L003", "授权尚未到达生效日期: " + baseStatus.getNotBefore());
        }
        if (effectiveNow > graceEndMillis) {
            throw new LicenseException("L003", "软件授权已过期（到期日 " + baseStatus.getExpireAt()
                    + "，宽限 " + baseStatus.getGraceDays() + " 天），请联系厂商续期");
        }
        stateStore.recordIfDue(baseStatus.getLicenseId(), effectiveNow, false);
    }

    private TimeSeriesKernel createDeniedTimeSeriesKernel() {
        return new TimeSeriesKernel() {
            @Override
            public List<TimeSeriesRow> simulateYear8760(TimeSeriesInput input) {
                throw new LicenseException("L005", "当前授权未包含「loadsim」模块权限，无法执行 8760 负荷模拟");
            }

            @Override
            public double[] computeFourierHarmonicCurve(double[] series24, int maxOrder) {
                throw new LicenseException("L005", "当前授权未包含「loadsim」模块权限，无法执行傅里叶谐波计算");
            }

            @Override
            public TimeSeriesValidationResult validateSimulation(TimeSeriesValidationInput input) {
                throw new LicenseException("L005", "当前授权未包含「loadsim」模块权限，无法执行 8760 模拟精度验证");
            }
        };
    }

    private PvEssKernel createDeniedPvEssKernel() {
        return new PvEssKernel() {
            @Override
            public PvStorageSimulationResult buildFullSimulationResult(
                    PvStorageSimulationRequest req, List<LocalDateTime> timeSlots, TouTariffConfig tariffConfig,
                    HeatPumpStrategyConfig hpConfig, Map<LocalDate, String> calendarMap,
                    double[] baseLoad, double[] heatPumpLoad, double[] otherLoad, double[] pvRawBaseline, double pvBaseRef) {
                throw new LicenseException("L005", "当前授权未包含「pvstorage」模块权限，无法执行光储荷联合测算");
            }

            @Override
            public List<PvStorageHourlyRow> runHourlyBalanceEngine(
                    PvStorageSimulationRequest req, List<LocalDateTime> timeSlots, TouTariffConfig tariffConfig,
                    double[] baseLoad, double[] heatPumpLoad, double[] otherLoad, double[] pvRawBaseline, double pvBaseRef) {
                throw new LicenseException("L005", "当前授权未包含「pvstorage」模块权限，无法执行逐时能量平衡引擎");
            }

            @Override
            public PvStorageSimulationResult.Extrapolation365Result extrapolate365(
                    List<PvStorageHourlyRow> hourlyRows, int year, Map<LocalDate, String> calendarMap) {
                throw new LicenseException("L005", "当前授权未包含「pvstorage」模块权限，无法执行 365 天收益外推");
            }

            @Override
            public PvStorageSimulationResult.HeatPump365Result computeHeatPump365(
                    int year, Map<LocalDate, String> calendarMap, TouTariffConfig tariffConfig, HeatPumpStrategyConfig hpConfig) {
                throw new LicenseException("L005", "当前授权未包含「pvstorage」模块权限，无法执行热泵 365 天策略电费测算");
            }
        };
    }

    private RooftopKernel createDeniedRooftopKernel() {
        return new RooftopKernel() {
            @Override
            public RooftopPvEvalResponse evaluate(RooftopPvEvalRequest input, RooftopLoadResolver loadResolver) {
                throw new LicenseException("L005", "当前授权未包含「rooftop」模块权限，无法执行屋面光伏评估");
            }

            @Override
            public RooftopPvEvalResponse evaluateSingleBuilding(RooftopPvEvalRequest input, RooftopLoadResolver loadResolver) {
                throw new LicenseException("L005", "当前授权未包含「rooftop」模块权限，无法执行单栋屋面光伏评估");
            }

            @Override
            public RooftopLoadOutcome calculateFromHourlySeries(
                    BuildingConsumptionType type, double[] hourlyLoadKw, List<LocalDateTime> timeSlots,
                    Map<LocalDate, String> calendarMap, List<String> dayTypes, int startHour, int endHour, String dataSourceUsed) {
                throw new LicenseException("L005", "当前授权未包含「rooftop」模块权限，无法执行消纳负荷计算");
            }
        };
    }
}

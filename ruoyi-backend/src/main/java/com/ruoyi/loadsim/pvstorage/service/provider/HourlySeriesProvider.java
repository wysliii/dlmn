package com.ruoyi.loadsim.pvstorage.service.provider;

/**
 * 统一的 8760 小时时序数据提供者接口（支持日常负荷、热泵负荷、其他扩展负荷、光伏基准曲线）
 * 任何现有业务模块或未来新增开发的子系统只需实现此接口并注册为 Spring Bean 即可无缝接入
 */
public interface HourlySeriesProvider {
    /** 数据源类型标识：BASE_LOAD / HEAT_PUMP_LOAD / OTHER_LOAD / PV_BASELINE */
    String getCategory();

    /** 获取模式：EXISTING_SERVICE / BUILTIN_STRATEGY / FILE_UPLOAD / PENDING_ZERO */
    String getSourceMode();

    /**
     * 根据测算请求上下文返回逐时功率序列 (单位: kW)
     * 全年模式返回长度 8760 数组；样本日模式返回对应时间戳列表的功率数组
     */
    double[] resolveHourlySeries(SimulationRequestContext context);

    /**
     * 当前提供者是否已就绪（例如 EXISTING_SERVICE 需检查底层模块是否有数据或已注册）
     */
    default boolean isReady(Long projectId) {
        return true;
    }

    /**
     * 提供者中文说明
     */
    default String getDescription() {
        return getCategory() + ":" + getSourceMode();
    }
}

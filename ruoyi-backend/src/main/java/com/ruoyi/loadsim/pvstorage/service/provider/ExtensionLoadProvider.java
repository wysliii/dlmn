package com.ruoyi.loadsim.pvstorage.service.provider;

/**
 * 标准扩展负荷 SPI 接口（F 列：充电桩、空调冷站、二期设备等）
 * 后续新模块只需实现此接口并注册为 Spring Bean，即可零侵入自动挂载到系统可用数据源与 8760 计算引擎中
 */
public interface ExtensionLoadProvider extends HourlySeriesProvider {
    /** 扩展负荷唯一编码（如 EV_CHARGER / CHILLER_PLANT / PHASE2_EQUIP） */
    String getProviderCode();

    /** 扩展负荷显示名称 */
    String getDisplayName();

    @Override
    default String getCategory() {
        return "OTHER_LOAD";
    }
}

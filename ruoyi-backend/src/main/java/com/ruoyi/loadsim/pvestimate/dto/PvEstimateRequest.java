package com.ruoyi.loadsim.pvestimate.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import lombok.Data;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.io.Serializable;

/**
 * 前端发起光伏发电量测算的请求参数（统一 WGS-84 坐标与罗盘角标准）
 */
@Data
public class PvEstimateRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 所属项目 ID（可选，用于项目级联动与权限校验；不传时按无状态测算兼容）
     */
    @JsonAlias("project_id")
    private Long projectId;

    @NotNull(message = "纬度 lat 不能为空")
    @DecimalMin(value = "-90.0", message = "纬度 lat 不能小于 -90")
    @DecimalMax(value = "90.0", message = "纬度 lat 不能大于 90")
    private Double lat;

    @NotNull(message = "经度 lon 不能为空")
    @DecimalMin(value = "-180.0", message = "经度 lon 不能小于 -180")
    @DecimalMax(value = "180.0", message = "经度 lon 不能大于 180")
    private Double lon;

    @DecimalMin(value = "-500.0", message = "海拔 altitude 不能小于 -500m")
    @DecimalMax(value = "9000.0", message = "海拔 altitude 不能大于 9000m")
    private Double altitude;

    @NotNull(message = "装机容量 capacityKw 不能为空")
    @DecimalMin(value = "0.001", message = "装机容量 capacityKw 必须大于 0")
    @DecimalMax(value = "10000000.0", message = "装机容量 capacityKw 超出允许上限")
    @JsonAlias("capacity_kw")
    private Double capacityKw;

    @NotNull(message = "组件倾角 tilt 不能为空")
    @DecimalMin(value = "0.0", message = "组件倾角 tilt 不能小于 0°")
    @DecimalMax(value = "90.0", message = "组件倾角 tilt 不能大于 90°")
    private Double tilt;

    /**
     * 罗盘方位角：0°=正北，90°=正东，180°=正南，270°=正西
     */
    @DecimalMin(value = "0.0", message = "方位角 azimuth 不能小于 0°")
    @DecimalMax(value = "360.0", message = "方位角 azimuth 不能大于 360°")
    private Double azimuth = 180.0;

    @DecimalMin(value = "0.0", message = "系统综合损耗 lossesPct 不能小于 0%")
    @DecimalMax(value = "99.9", message = "系统综合损耗 lossesPct 必须小于 100%")
    @JsonAlias("losses_pct")
    private Double lossesPct = 14.0;

    @DecimalMin(value = "0.5", message = "容配比 dcAcRatio 不能小于 0.5")
    @DecimalMax(value = "3.0", message = "容配比 dcAcRatio 不能大于 3.0")
    @JsonAlias("dc_ac_ratio")
    private Double dcAcRatio = 1.15;

    /**
     * 组件安装方式（热力学模型参数映射）
     */
    @Pattern(
            regexp = "^(open_rack_glass_polymer|open_rack_glass_glass|semi_integrated_rooftop|close_mount_glass_glass|insulated_back_glass_polymer)$",
            message = "安装方式 mountingType 必须为 open_rack_glass_polymer、open_rack_glass_glass、semi_integrated_rooftop、close_mount_glass_glass 或 insulated_back_glass_polymer"
    )
    @JsonAlias("mounting_type")
    private String mountingType = "open_rack_glass_polymer";

    /**
     * 组件功率温度系数 (/°C，如 N型 TOPCon -0.0030、单晶 PERC -0.0035)
     */
    @DecimalMin(value = "-0.01", message = "温度系数 gammaPdc 不能小于 -0.01")
    @DecimalMax(value = "-0.0005", message = "温度系数 gammaPdc 不能大于 -0.0005")
    @JsonAlias("gamma_pdc")
    private Double gammaPdc;

    /**
     * 逆变器低功率启动截止阈值 (% 逆变器额定直流输入功率，默认 1.0%，设 0 关闭)
     */
    @DecimalMin(value = "0.0", message = "逆变器启动阈值 inverterStartupPct 不能小于 0%")
    @DecimalMax(value = "5.0", message = "逆变器启动阈值 inverterStartupPct 不能大于 5%")
    @JsonAlias("inverter_startup_pct")
    private Double inverterStartupPct;

    /**
     * 直流侧损耗比例（%，如灰尘/失配/组串线损，为空时按综合损耗自动拆分或兼容旧逻辑）
     */
    @DecimalMin(value = "0.0", message = "直流侧损耗 dcLossesPct 不能小于 0%")
    @DecimalMax(value = "50.0", message = "直流侧损耗 dcLossesPct 不能大于 50%")
    @JsonAlias("dc_losses_pct")
    private Double dcLossesPct;

    /**
     * 交流侧损耗比例（%，如箱变/交流汇流线损，为空时按综合损耗自动拆分或兼容旧逻辑）
     */
    @DecimalMin(value = "0.0", message = "交流侧损耗 acLossesPct 不能小于 0%")
    @DecimalMax(value = "30.0", message = "交流侧损耗 acLossesPct 不能大于 30%")
    @JsonAlias("ac_losses_pct")
    private Double acLossesPct;

    /**
     * 是否强制跳过 Redis 缓存重新计算
     */
    @JsonAlias("bypass_cache")
    private Boolean bypassCache = Boolean.FALSE;
}

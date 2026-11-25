package com.ruoyi.loadsim.pvestimate.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 调用 Python 微服务 POST /api/v1/pv/simulate 的下发参数契约
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PythonPvSimulateRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    private Double lat;

    private Double lon;

    private Double altitude;

    @JsonProperty("capacity_kw")
    private Double capacityKw;

    private Double tilt;

    private Double azimuth;

    @JsonProperty("losses_pct")
    private Double lossesPct;

    @JsonProperty("dc_ac_ratio")
    private Double dcAcRatio;

    @JsonProperty("weather_file_path")
    private String weatherFilePath;

    @JsonProperty("mounting_type")
    private String mountingType;

    @JsonProperty("dc_losses_pct")
    private Double dcLossesPct;

    @JsonProperty("ac_losses_pct")
    private Double acLossesPct;

    @JsonProperty("irradiance_time_offset_minutes")
    private Integer irradianceTimeOffsetMinutes;

    @JsonProperty("data_source")
    private String dataSource;

    @JsonProperty("gamma_pdc")
    private Double gammaPdc;

    @JsonProperty("inverter_startup_pct")
    private Double inverterStartupPct;
}

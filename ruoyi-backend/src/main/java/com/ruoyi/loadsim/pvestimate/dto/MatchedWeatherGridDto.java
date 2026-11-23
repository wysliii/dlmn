package com.ruoyi.loadsim.pvestimate.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 匹配到的最近本地气象网格元数据 DTO
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MatchedWeatherGridDto implements Serializable {

    private static final long serialVersionUID = 1L;

    private String regionCode;

    private String province;

    private String city;

    private Double lat;

    private Double lon;

    private Double altitude;

    private String dataSource;

    private Double distanceKm;

    private String filePath;
}

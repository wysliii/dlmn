package com.ruoyi.loadsim.pvestimate.service;

import com.ruoyi.loadsim.domain.WeatherGridIndex;
import com.ruoyi.loadsim.mapper.WeatherGridIndexMapper;
import com.ruoyi.loadsim.pvestimate.config.PvCalcProperties;
import com.ruoyi.loadsim.pvestimate.dto.MatchedWeatherGridDto;
import com.ruoyi.loadsim.pvestimate.exception.PvEstimateException;
import lombok.AllArgsConstructor;
import lombok.Getter;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 基于两阶段空间过滤 + Haversine 公式的最近本地气象网格匹配服务
 */
@Service
public class WeatherGridMatcherService {

    private final WeatherGridIndexMapper weatherGridIndexMapper;
    private final PvCalcProperties properties;

    public WeatherGridMatcherService(
            WeatherGridIndexMapper weatherGridIndexMapper,
            PvCalcProperties properties) {
        this.weatherGridIndexMapper = weatherGridIndexMapper;
        this.properties = properties;
    }

    @Getter
    @AllArgsConstructor
    public static class MatchedGridResult {
        private final WeatherGridIndex grid;
        private final double distanceKm;

        public MatchedWeatherGridDto toDto() {
            return MatchedWeatherGridDto.builder()
                    .regionCode(grid.getRegionCode())
                    .province(grid.getProvince())
                    .city(grid.getCity())
                    .lat(grid.getLat() != null ? grid.getLat().doubleValue() : null)
                    .lon(grid.getLon() != null ? grid.getLon().doubleValue() : null)
                    .altitude(grid.getAltitude() != null ? grid.getAltitude().doubleValue() : 0.0)
                    .dataSource(grid.getDataSource())
                    .distanceKm(distanceKm)
                    .filePath(grid.getFilePath())
                    .build();
        }
    }

    /**
     * 根据目标 WGS-84 经纬度匹配距离最近的就绪气象网格
     */
    public MatchedGridResult matchNearest(double targetLat, double targetLon) {
        double boxLat = Math.max(0.1, properties.getBoundingBoxDeg());
        double boxLon = HaversineUtils.lonDeltaForBox(targetLat, boxLat);

        double minLat = Math.max(-90.0, targetLat - boxLat);
        double maxLat = Math.min(90.0, targetLat + boxLat);
        double minLon = Math.max(-180.0, targetLon - boxLon);
        double maxLon = Math.min(180.0, targetLon + boxLon);

        List<WeatherGridIndex> candidates = weatherGridIndexMapper.selectReadyInBoundingBox(minLat, maxLat, minLon, maxLon);
        if (candidates == null || candidates.isEmpty()) {
            candidates = weatherGridIndexMapper.selectAllReady();
        }
        if (candidates == null || candidates.isEmpty()) {
            throw new PvEstimateException(404, "气象网格索引表暂无可用(READY)气象数据，请先执行气象下载与入库脚本");
        }

        WeatherGridIndex bestGrid = null;
        double minDistance = Double.MAX_VALUE;

        for (WeatherGridIndex candidate : candidates) {
            if (candidate.getLat() == null || candidate.getLon() == null) {
                continue;
            }
            double dist = HaversineUtils.distanceKm(
                    targetLat,
                    targetLon,
                    candidate.getLat().doubleValue(),
                    candidate.getLon().doubleValue());
            if (bestGrid == null
                    || dist < minDistance - 1e-9
                    || (Math.abs(dist - minDistance) <= 1e-9
                    && candidate.getId() != null
                    && bestGrid.getId() != null
                    && candidate.getId() < bestGrid.getId())) {
                bestGrid = candidate;
                minDistance = dist;
            }
        }

        if (bestGrid == null) {
            throw new PvEstimateException(404, "气象网格索引表缺少有效经纬度坐标，无法匹配最近气象站");
        }

        double maxAllowedKm = properties.getMaxMatchDistanceKm();
        if (maxAllowedKm > 0.0 && minDistance > maxAllowedKm) {
            throw new PvEstimateException(
                    404,
                    String.format(
                            "未在 %.0f km 内匹配到中国区本地气象网格（最近点：%s%s，距离 %.1f km），请确认输入坐标为 WGS-84",
                            maxAllowedKm,
                            bestGrid.getProvince(),
                            bestGrid.getCity(),
                            minDistance));
        }

        double roundedDistance = Math.round(minDistance * 100.0) / 100.0;
        return new MatchedGridResult(bestGrid, roundedDistance);
    }

    /**
     * 列出所有就绪的本地气象网格元数据
     */
    public List<MatchedWeatherGridDto> listReadyGrids() {
        List<WeatherGridIndex> all = weatherGridIndexMapper.selectAllReady();
        List<MatchedWeatherGridDto> result = new ArrayList<>();
        if (all != null) {
            for (WeatherGridIndex grid : all) {
                result.add(new MatchedGridResult(grid, 0.0).toDto());
            }
        }
        return result;
    }
}

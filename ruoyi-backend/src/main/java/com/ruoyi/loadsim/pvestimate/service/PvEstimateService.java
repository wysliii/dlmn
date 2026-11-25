package com.ruoyi.loadsim.pvestimate.service;

import com.ruoyi.loadsim.domain.WeatherGridIndex;
import com.ruoyi.loadsim.pvestimate.dto.PvEstimateRequest;
import com.ruoyi.loadsim.pvestimate.dto.PvEstimateResponse;
import com.ruoyi.loadsim.pvestimate.dto.PythonPvSimulateRequest;
import com.ruoyi.loadsim.pvestimate.dto.PythonPvSimulateResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * 光伏发电量测算核心业务编排 Service
 */
@Service
public class PvEstimateService {

    private static final Logger log = LoggerFactory.getLogger(PvEstimateService.class);

    private final WeatherGridMatcherService gridMatcherService;
    private final PvEstimateCacheService cacheService;
    private final PythonPvCalcClient pythonPvCalcClient;

    public PvEstimateService(
            WeatherGridMatcherService gridMatcherService,
            PvEstimateCacheService cacheService,
            PythonPvCalcClient pythonPvCalcClient) {
        this.gridMatcherService = gridMatcherService;
        this.cacheService = cacheService;
        this.pythonPvCalcClient = pythonPvCalcClient;
    }

    public PvEstimateResponse estimate(PvEstimateRequest request) {
        long startMs = System.currentTimeMillis();

        double lat = request.getLat();
        double lon = request.getLon();
        double capacityKw = request.getCapacityKw();
        double tilt = request.getTilt();
        double rawAzimuth = request.getAzimuth() != null ? request.getAzimuth() : 180.0;
        double azimuthNorm = ((rawAzimuth % 360.0) + 360.0) % 360.0;
        double lossesPct = request.getLossesPct() != null ? request.getLossesPct() : 14.0;
        double dcAcRatio = request.getDcAcRatio() != null ? request.getDcAcRatio() : 1.15;
        String mountingType = (request.getMountingType() != null && !request.getMountingType().trim().isEmpty())
                ? request.getMountingType().trim()
                : "open_rack_glass_polymer";
        Double dcLossesPct = request.getDcLossesPct();
        Double acLossesPct = request.getAcLossesPct();
        Double gammaPdc = request.getGammaPdc();
        Double inverterStartupPct = request.getInverterStartupPct();
        boolean bypassCache = Boolean.TRUE.equals(request.getBypassCache());

        WeatherGridMatcherService.MatchedGridResult matched = gridMatcherService.matchNearest(lat, lon);
        WeatherGridIndex grid = matched.getGrid();

        double effectiveAltitude = request.getAltitude() != null
                ? request.getAltitude()
                : (grid.getAltitude() != null ? grid.getAltitude().doubleValue() : 0.0);
        String dataSource = grid.getDataSource() != null ? grid.getDataSource().trim() : "PVGIS";
        int irradianceTimeOffsetMinutes = "NSRDB".equalsIgnoreCase(dataSource) ? 0 : 30;

        String cacheKey = cacheService.buildCacheKey(
                lat,
                lon,
                effectiveAltitude,
                capacityKw,
                tilt,
                azimuthNorm,
                lossesPct,
                dcAcRatio,
                mountingType,
                dcLossesPct,
                acLossesPct,
                irradianceTimeOffsetMinutes,
                gammaPdc,
                inverterStartupPct,
                grid);

        if (!bypassCache) {
            Optional<PvEstimateResponse> cachedOpt = cacheService.get(cacheKey);
            if (cachedOpt.isPresent()) {
                PvEstimateResponse cached = cachedOpt.get();
                cached.setCacheHit(true);
                cached.setElapsedMs(System.currentTimeMillis() - startMs);
                cached.setMatchedGrid(matched.toDto());
                cached.setCoordinateSystem("WGS-84");
                return cached;
            }
        }

        PythonPvSimulateRequest simReq = PythonPvSimulateRequest.builder()
                .lat(lat)
                .lon(lon)
                .altitude(effectiveAltitude)
                .capacityKw(capacityKw)
                .tilt(tilt)
                .azimuth(azimuthNorm)
                .lossesPct(lossesPct)
                .dcAcRatio(dcAcRatio)
                .weatherFilePath(grid.getFilePath())
                .mountingType(mountingType)
                .dcLossesPct(dcLossesPct)
                .acLossesPct(acLossesPct)
                .irradianceTimeOffsetMinutes(irradianceTimeOffsetMinutes)
                .dataSource(dataSource)
                .gammaPdc(gammaPdc)
                .inverterStartupPct(inverterStartupPct)
                .build();

        PythonPvSimulateResponse simResp = pythonPvCalcClient.simulate(simReq);

        PvEstimateResponse response = PvEstimateResponse.builder()
                .annualAcKwh(simResp.getAnnualAcKwh())
                .specificYieldKwhPerKwp(simResp.getSpecificYieldKwhPerKwp())
                .performanceRatio(simResp.getPerformanceRatio())
                .capacityFactor(simResp.getCapacityFactor())
                .monthlyAcKwh(simResp.getMonthlyAcKwh())
                .hourlyAcKw(simResp.getHourlyAcKw())
                .matchedGrid(matched.toDto())
                .cacheHit(false)
                .elapsedMs(System.currentTimeMillis() - startMs)
                .coordinateSystem("WGS-84")
                .build();

        cacheService.put(cacheKey, response);

        log.info(
                "光伏发电量测算完成: lat={}, lon={}, grid={}-{}({}km), annual={}kWh, PR={}, cacheHit=false, cost={}ms",
                lat,
                lon,
                grid.getRegionCode(),
                grid.getCity(),
                matched.getDistanceKm(),
                response.getAnnualAcKwh(),
                response.getPerformanceRatio(),
                response.getElapsedMs());
        return response;
    }
}

package com.ruoyi.loadsim.algorithm;

import com.ruoyi.core.api.LoadSimCore;
import com.ruoyi.core.api.dto.TimeSeriesInput;
import com.ruoyi.core.api.dto.TimeSeriesRow;
import com.ruoyi.core.api.dto.TimeSeriesValidationInput;
import com.ruoyi.core.api.dto.TimeSeriesValidationResult;
import com.ruoyi.core.api.kernel.TimeSeriesKernel;
import com.ruoyi.loadsim.domain.LoadAggregatedData;
import com.ruoyi.loadsim.domain.LoadSimulated8760;
import com.ruoyi.loadsim.domain.SimulationRequestDto;
import com.ruoyi.loadsim.domain.SimulationValidationRequestDto;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.*;

/**
 * 电力负荷 8760 小时高级时间序列混合模拟引擎（适配器，委托至 loadsim-core 内核执行）。
 */
@Component
public class TimeSeriesSimulationEngine {

    private final TimeSeriesKernel timeSeriesKernel;

    public TimeSeriesSimulationEngine() {
        this.timeSeriesKernel = null;
    }

    @Autowired
    public TimeSeriesSimulationEngine(TimeSeriesKernel timeSeriesKernel) {
        this.timeSeriesKernel = timeSeriesKernel;
    }

    private TimeSeriesKernel resolveKernel() {
        return timeSeriesKernel != null ? timeSeriesKernel : LoadSimCore.currentRuntime().timeSeriesKernel();
    }

    public List<LoadSimulated8760> simulateYear8760(
            Long simTaskId,
            SimulationRequestDto request,
            Map<LocalDate, Map<Integer, LoadAggregatedData>> knownDayMap,
            Map<LocalDate, String> calendarMap) {

        SimulationRequestDto req = request != null ? request : new SimulationRequestDto();
        TimeSeriesInput input = new TimeSeriesInput();
        input.setProjectId(req.getProjectId());
        input.setSimTaskId(simTaskId);
        input.setSimYear(req.getSimYear());
        input.setAlgorithmCode(req.getAlgorithmCode());
        input.setSceneType(req.getSceneType());
        input.setNeighborK(req.getNeighborK());
        input.setArRho(req.getArRho());
        input.setNoiseSigma(req.getNoiseSigma());
        input.setStrict8760(req.getStrict8760());
        input.setCalendarMap(calendarMap);

        input.setKnownDayMap(convertKnownMap(knownDayMap));

        List<TimeSeriesRow> coreRows = resolveKernel().simulateYear8760(input);
        List<LoadSimulated8760> result = new ArrayList<>(coreRows.size());
        for (TimeSeriesRow cr : coreRows) {
            LoadSimulated8760 row = new LoadSimulated8760();
            row.setProjectId(cr.getProjectId());
            row.setSimTaskId(cr.getSimTaskId());
            row.setSimYear(cr.getSimYear());
            row.setHourOfYear(cr.getHourOfYear());
            row.setDataDate(cr.getDataDate());
            row.setMonthNum(cr.getMonthNum());
            row.setDayType(cr.getDayType());
            row.setSampleMode(cr.getSampleMode());
            row.setTimePoint(cr.getTimePoint());
            row.setHourIndex(cr.getHourIndex());
            row.setActivePower(cr.getActivePower());
            row.setReactivePower(cr.getReactivePower());
            row.setDataSourceType(cr.getDataSourceType());
            row.setRefDates(cr.getRefDates());
            row.setAlgorithmUsed(cr.getAlgorithmUsed());
            result.add(row);
        }
        return result;
    }

    public TimeSeriesValidationResult validateSimulation(
            SimulationValidationRequestDto request,
            Map<LocalDate, Map<Integer, LoadAggregatedData>> knownDayMap,
            Map<String, Map<LocalDate, Map<Integer, LoadAggregatedData>>> perMeterKnownMaps,
            Map<LocalDate, String> calendarMap) {

        SimulationValidationRequestDto req = request != null ? request : new SimulationValidationRequestDto();
        TimeSeriesValidationInput input = new TimeSeriesValidationInput();
        input.setProjectId(req.getProjectId());
        input.setSimYear(req.getSimYear());
        input.setAlgorithmCode(req.getAlgorithmCode());
        input.setSceneType(req.getSceneType());
        input.setNeighborK(req.getNeighborK());
        input.setArRho(req.getArRho());
        input.setNoiseSigma(req.getNoiseSigma());
        input.setMultiMeterMode(req.getMultiMeterMode());
        input.setSplitStrategy(req.getSplitStrategy());
        input.setHoldoutRatio(req.getHoldoutRatio());
        input.setCompareAlgorithms(req.getCompareAlgorithms());
        input.setCalendarMap(calendarMap);
        input.setKnownDayMap(convertKnownMap(knownDayMap));

        if (perMeterKnownMaps != null && !perMeterKnownMaps.isEmpty()) {
            Map<String, Map<LocalDate, Map<Integer, TimeSeriesInput.KnownHourSample>>> convertedMeters = new LinkedHashMap<>();
            for (Map.Entry<String, Map<LocalDate, Map<Integer, LoadAggregatedData>>> mEntry : perMeterKnownMaps.entrySet()) {
                convertedMeters.put(mEntry.getKey(), convertKnownMap(mEntry.getValue()));
            }
            input.setPerMeterKnownDayMaps(convertedMeters);
        }

        return resolveKernel().validateSimulation(input);
    }

    private Map<LocalDate, Map<Integer, TimeSeriesInput.KnownHourSample>> convertKnownMap(
            Map<LocalDate, Map<Integer, LoadAggregatedData>> knownDayMap) {
        Map<LocalDate, Map<Integer, TimeSeriesInput.KnownHourSample>> convertedMap = new TreeMap<>();
        if (knownDayMap != null) {
            for (Map.Entry<LocalDate, Map<Integer, LoadAggregatedData>> dayEntry : knownDayMap.entrySet()) {
                Map<Integer, LoadAggregatedData> hourMap = dayEntry.getValue();
                if (hourMap == null) {
                    continue;
                }
                Map<Integer, TimeSeriesInput.KnownHourSample> convertedHours = new LinkedHashMap<>();
                for (Map.Entry<Integer, LoadAggregatedData> hEntry : hourMap.entrySet()) {
                    LoadAggregatedData cell = hEntry.getValue();
                    if (cell == null) {
                        continue;
                    }
                    Double active = cell.getTotalActivePower() != null ? cell.getTotalActivePower().doubleValue() : null;
                    Double reactive = cell.getTotalReactivePower() != null ? cell.getTotalReactivePower().doubleValue() : null;
                    convertedHours.put(hEntry.getKey(),
                            new TimeSeriesInput.KnownHourSample(active, reactive, cell.getSampleMode(), cell.getQualityStatus()));
                }
                convertedMap.put(dayEntry.getKey(), convertedHours);
            }
        }
        return convertedMap;
    }

    public double[] computeFourierHarmonicCurve(double[] series24, int maxOrder) {
        return resolveKernel().computeFourierHarmonicCurve(series24, maxOrder);
    }
}

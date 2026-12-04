package com.ruoyi.core.internal.algo;

import com.ruoyi.core.api.dto.TimeSeriesInput;
import com.ruoyi.core.api.dto.TimeSeriesRow;
import com.ruoyi.core.api.dto.TimeSeriesValidationInput;
import com.ruoyi.core.api.dto.TimeSeriesValidationResult;
import com.ruoyi.core.api.kernel.TimeSeriesKernel;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 电力负荷 8760 小时高级时间序列混合模拟内核实现。
 */
public final class TimeSeriesKernelImpl implements TimeSeriesKernel {

    private static final double[] MONTHLY_SEASONAL_FACTORS = {
            1.06, 0.95, 0.92, 0.90, 0.96, 1.10, 1.25, 1.24, 1.04, 0.91, 0.96, 1.08
    };
    private static final double[] NORTH_HEATING_SEASONAL_FACTORS = {
            1.32, 1.22, 1.08, 0.92, 0.88, 1.02, 1.18, 1.16, 0.94, 0.95, 1.15, 1.30
    };
    private static final double[] HOSPITAL_24H_SEASONAL_FACTORS = {
            1.05, 1.00, 0.96, 0.95, 0.98, 1.06, 1.12, 1.11, 1.00, 0.96, 1.01, 1.06
    };

    private final Runnable gateCheck;

    public TimeSeriesKernelImpl(Runnable gateCheck) {
        this.gateCheck = gateCheck;
    }

    private double[] getSeasonalBaseline(String sceneType) {
        if ("NORTH_HEATING".equals(sceneType)) {
            return NORTH_HEATING_SEASONAL_FACTORS;
        }
        if ("HOSPITAL_24H".equals(sceneType)) {
            return HOSPITAL_24H_SEASONAL_FACTORS;
        }
        return MONTHLY_SEASONAL_FACTORS;
    }

    @Override
    public List<TimeSeriesRow> simulateYear8760(TimeSeriesInput input) {
        gateCheck.run();
        if (input == null) {
            throw new IllegalArgumentException("模拟输入参数不能为空");
        }

        Long projectId = input.getProjectId() != null ? input.getProjectId() : 1L;
        Long simTaskId = input.getSimTaskId();
        int year = input.getSimYear() != null ? input.getSimYear() : 2026;
        String algorithm = input.getAlgorithmCode() != null ? input.getAlgorithmCode() : "STL_FOURIER_AR";
        String sceneType = (input.getSceneType() != null && !input.getSceneType().trim().isEmpty())
                ? input.getSceneType().trim().toUpperCase() : "GENERAL";
        int k = (input.getNeighborK() != null && input.getNeighborK() > 0) ? input.getNeighborK() : 3;
        double arRho = (input.getArRho() != null) ? Math.max(0.0, Math.min(0.85, input.getArRho())) : 0.55;
        double noiseSigma = (input.getNoiseSigma() != null) ? Math.max(0.0, Math.min(0.10, input.getNoiseSigma())) : 0.0;
        boolean strict8760 = input.getStrict8760() == null || input.getStrict8760();
        Map<LocalDate, Map<Integer, TimeSeriesInput.KnownHourSample>> knownDayMap =
                input.getKnownDayMap() != null ? input.getKnownDayMap() : Collections.<LocalDate, Map<Integer, TimeSeriesInput.KnownHourSample>>emptyMap();
        Map<LocalDate, String> calendarMap =
                input.getCalendarMap() != null ? input.getCalendarMap() : Collections.<LocalDate, String>emptyMap();

        Map<LocalDate, DailyCurve> completedKnownDays = buildCompletedKnownDays(knownDayMap, calendarMap);
        if (completedKnownDays.isEmpty()) {
            throw new IllegalArgumentException("当前没有任何可用的干净实测负荷数据（或所有日期均被标为异常剔除），请先导入数据或保留有效日期！");
        }

        return simulateYearWithCompletedDays(
                projectId, simTaskId, year, algorithm, sceneType, k, arRho, noiseSigma, strict8760,
                completedKnownDays, calendarMap);
    }

    private List<TimeSeriesRow> simulateYearWithCompletedDays(
            Long projectId,
            Long simTaskId,
            int year,
            String algorithm,
            String sceneType,
            int k,
            double arRho,
            double noiseSigma,
            boolean strict8760,
            Map<LocalDate, DailyCurve> completedKnownDays,
            Map<LocalDate, String> calendarMap) {

        double[] workdayToNonWorkdayActiveRatio = computeDayTypeHourlyRatio(completedKnownDays, sceneType);
        double[] projectSeasonalFactors = computeProjectSeasonalFactors(completedKnownDays, sceneType);

        double avgMidnightStepActive = computeAverageMidnightStep(completedKnownDays, true);
        double avgMidnightStepReactive = computeAverageMidnightStep(completedKnownDays, false);

        List<TimeSeriesRow> result8760 = new ArrayList<>(8784);
        LocalDate startDate = LocalDate.of(year, 1, 1);
        LocalDate endDate = LocalDate.of(year, 12, 31);

        int hourOfYear = 1;
        Double prevDayHour23Active = null;
        Double prevDayHour23Reactive = null;

        Random seededRandom = new Random(year * 31L + k * 17L);

        for (LocalDate curDate = startDate; !curDate.isAfter(endDate); curDate = curDate.plusDays(1)) {
            if (strict8760 && curDate.isLeapYear() && curDate.getMonthValue() == 2 && curDate.getDayOfMonth() == 29) {
                continue;
            }

            String dayType = calendarMap.getOrDefault(curDate, isWeekend(curDate) ? "NON_WORKDAY" : "WORKDAY");
            int month = curDate.getMonthValue();

            if (completedKnownDays.containsKey(curDate)) {
                DailyCurve exactCurve = completedKnownDays.get(curDate);
                boolean isManual = "手工录入".equals(exactCurve.sampleMode) || "手动录入".equals(exactCurve.sampleMode);
                for (int h = 0; h < 24; h++) {
                    TimeSeriesRow row = new TimeSeriesRow();
                    row.setProjectId(projectId);
                    row.setSimTaskId(simTaskId);
                    row.setSimYear(year);
                    row.setHourOfYear(hourOfYear++);
                    row.setDataDate(curDate);
                    row.setMonthNum(month);
                    row.setDayType(dayType);
                    row.setSampleMode(isManual ? "手工录入" : "表计采样");
                    row.setTimePoint(String.format("%02d:00", h));
                    row.setHourIndex(h);
                    row.setActivePower(round6(exactCurve.active[h]));
                    row.setReactivePower(round6(exactCurve.reactive[h]));
                    row.setDataSourceType(isManual ? "MANUAL" : "ORIGINAL");
                    row.setRefDates(isManual ? (curDate.toString() + " (手动录入 100%)") : (curDate.toString() + " (实测原值 100%)"));
                    row.setAlgorithmUsed(isManual ? "MANUAL_DIRECT" : "ORIGINAL_EXACT");
                    result8760.add(row);
                }
                prevDayHour23Active = exactCurve.active[23];
                prevDayHour23Reactive = exactCurve.reactive[23];
                continue;
            }

            CandidateSelection selection = selectCandidates(
                    curDate, dayType, sceneType, k, completedKnownDays, workdayToNonWorkdayActiveRatio, projectSeasonalFactors);

            double[] simActive = new double[24];
            double[] simReactive = new double[24];
            boolean isStl = !"NEAREST_COPY".equalsIgnoreCase(algorithm) && !"IDW_WEIGHTED".equalsIgnoreCase(algorithm);

            if ("NEAREST_COPY".equalsIgnoreCase(algorithm)) {
                WeightedCandidate nearest = selection.candidates.get(0);
                for (int h = 0; h < 24; h++) {
                    simActive[h] = nearest.curve.active[h] * nearest.scaleFactor;
                    simReactive[h] = nearest.curve.reactive[h] * nearest.scaleFactor;
                }
            } else if ("IDW_WEIGHTED".equalsIgnoreCase(algorithm)) {
                for (int h = 0; h < 24; h++) {
                    double sumP = 0.0;
                    double sumQ = 0.0;
                    for (WeightedCandidate wc : selection.candidates) {
                        sumP += wc.weight * wc.curve.active[h] * wc.scaleFactor;
                        sumQ += wc.weight * wc.curve.reactive[h] * wc.scaleFactor;
                    }
                    simActive[h] = sumP;
                    simReactive[h] = sumQ;
                }
            } else {
                synthesizeStlFourierCurve(selection.candidates, sceneType, simActive, simReactive);
            }

            if (selection.hourlyTransfer != null) {
                for (int h = 0; h < 24; h++) {
                    simActive[h] = Math.max(0.0, simActive[h] * selection.hourlyTransfer[h]);
                    simReactive[h] = simReactive[h] * selection.hourlyTransfer[h];
                }
            }

            if (isStl) {
                if (prevDayHour23Active != null && arRho > 0.001) {
                    double expectedHour0P = prevDayHour23Active + avgMidnightStepActive;
                    double deltaP = expectedHour0P - simActive[0];
                    double meanP = Arrays.stream(simActive).average().orElse(0.5);
                    double maxClampP = Math.abs(meanP) * 0.22;
                    deltaP = Math.max(-maxClampP, Math.min(maxClampP, deltaP));

                    double expectedHour0Q = (prevDayHour23Reactive != null ? prevDayHour23Reactive : simReactive[0]) + avgMidnightStepReactive;
                    double deltaQ = expectedHour0Q - simReactive[0];
                    double meanQ = Arrays.stream(simReactive).map(Math::abs).average().orElse(0.05);
                    double maxClampQ = Math.max(0.01, meanQ * 0.25);
                    deltaQ = Math.max(-maxClampQ, Math.min(maxClampQ, deltaQ));

                    for (int h = 0; h < 6; h++) {
                        double decay = Math.pow(arRho, h + 1);
                        simActive[h] = Math.max(0.0, simActive[h] + deltaP * decay);
                        simReactive[h] = simReactive[h] + deltaQ * decay;
                    }
                }

                if (noiseSigma > 0.0001) {
                    for (int h = 0; h < 24; h++) {
                        double eps = seededRandom.nextGaussian() * noiseSigma;
                        simActive[h] = Math.max(0.0, simActive[h] * (1.0 + eps));
                        simReactive[h] = simReactive[h] * (1.0 + eps * 0.8);
                    }
                }
            }

            for (int h = 0; h < 24; h++) {
                TimeSeriesRow row = new TimeSeriesRow();
                row.setProjectId(projectId);
                row.setSimTaskId(simTaskId);
                row.setSimYear(year);
                row.setHourOfYear(hourOfYear++);
                row.setDataDate(curDate);
                row.setMonthNum(month);
                row.setDayType(dayType);
                row.setSampleMode("表计采样");
                row.setTimePoint(String.format("%02d:00", h));
                row.setHourIndex(h);
                row.setActivePower(round6(simActive[h]));
                row.setReactivePower(round6(simReactive[h]));
                row.setDataSourceType(selection.sourceType);
                row.setRefDates(selection.refSummary);
                row.setAlgorithmUsed(algorithm);
                result8760.add(row);
            }

            prevDayHour23Active = simActive[23];
            prevDayHour23Reactive = simReactive[23];
        }

        return result8760;
    }

    @Override
    public double[] computeFourierHarmonicCurve(double[] series24, int maxOrder) {
        gateCheck.run();
        int n = 24;
        double a0 = 0.0;
        for (int h = 0; h < n; h++) {
            a0 += series24[h];
        }
        a0 /= n;

        double[] a = new double[maxOrder + 1];
        double[] b = new double[maxOrder + 1];

        for (int m = 1; m <= maxOrder; m++) {
            double sumCos = 0.0;
            double sumSin = 0.0;
            for (int h = 0; h < n; h++) {
                double angle = 2.0 * Math.PI * m * h / n;
                sumCos += series24[h] * Math.cos(angle);
                sumSin += series24[h] * Math.sin(angle);
            }
            a[m] = (2.0 / n) * sumCos;
            b[m] = (2.0 / n) * sumSin;
        }

        double[] reconstructed = new double[n];
        for (int h = 0; h < n; h++) {
            double val = a0;
            for (int m = 1; m <= maxOrder; m++) {
                double angle = 2.0 * Math.PI * m * h / n;
                val += a[m] * Math.cos(angle) + b[m] * Math.sin(angle);
            }
            reconstructed[h] = val;
        }
        return reconstructed;
    }

    private void synthesizeStlFourierCurve(
            List<WeightedCandidate> candidates,
            String sceneType,
            double[] outActive,
            double[] outReactive) {

        if (candidates.size() >= 3) {
            List<Double> means = candidates.stream()
                    .map(wc -> wc.curve.meanActive * wc.scaleFactor)
                    .sorted()
                    .collect(Collectors.toList());
            double med = means.get(means.size() / 2);
            if (med > 1e-6) {
                double wSum = 0.0;
                for (WeightedCandidate wc : candidates) {
                    double relDiff = Math.abs(wc.curve.meanActive * wc.scaleFactor - med) / med;
                    if (relDiff > 0.50) {
                        wc.weight *= 0.25;
                    }
                    wSum += wc.weight;
                }
                if (wSum > 0) {
                    for (WeightedCandidate wc : candidates) {
                        wc.weight /= wSum;
                    }
                }
            }
        }

        double targetMeanActive = 0.0;
        for (WeightedCandidate wc : candidates) {
            targetMeanActive += wc.weight * wc.curve.meanActive * wc.scaleFactor;
        }
        if (targetMeanActive <= 1e-9) {
            targetMeanActive = 1e-6;
        }

        double[] rawProfileP = new double[24];
        double[] rawProfileQ = new double[24];

        for (int h = 0; h < 24; h++) {
            double pNormSum = 0.0;
            double qSum = 0.0;
            for (WeightedCandidate wc : candidates) {
                double dayMean = wc.curve.meanActive > 1e-9 ? wc.curve.meanActive : 1.0;
                double normalizedHourP = wc.curve.active[h] / dayMean;
                pNormSum += wc.weight * normalizedHourP;
                qSum += wc.weight * wc.curve.reactive[h] * wc.scaleFactor;
            }
            rawProfileP[h] = pNormSum * targetMeanActive;
            rawProfileQ[h] = qSum;
        }

        boolean sharpStepScene = "OFFICE".equals(sceneType) || "SCHOOL".equals(sceneType);
        int fourierOrder = sharpStepScene ? 8 : 4;
        double[] fourierSmoothP = computeFourierHarmonicCurveInternal(rawProfileP, fourierOrder);

        double blendAlpha = candidates.size() > 1 ? (sharpStepScene ? 0.92 : 0.85) : 1.0;
        for (int h = 0; h < 24; h++) {
            outActive[h] = Math.max(0.0, blendAlpha * rawProfileP[h] + (1.0 - blendAlpha) * fourierSmoothP[h]);
            outReactive[h] = rawProfileQ[h];
        }
    }

    private double[] computeFourierHarmonicCurveInternal(double[] series24, int maxOrder) {
        int n = 24;
        double a0 = 0.0;
        for (int h = 0; h < n; h++) {
            a0 += series24[h];
        }
        a0 /= n;

        double[] a = new double[maxOrder + 1];
        double[] b = new double[maxOrder + 1];

        for (int m = 1; m <= maxOrder; m++) {
            double sumCos = 0.0;
            double sumSin = 0.0;
            for (int h = 0; h < n; h++) {
                double angle = 2.0 * Math.PI * m * h / n;
                sumCos += series24[h] * Math.cos(angle);
                sumSin += series24[h] * Math.sin(angle);
            }
            a[m] = (2.0 / n) * sumCos;
            b[m] = (2.0 / n) * sumSin;
        }

        double[] reconstructed = new double[n];
        for (int h = 0; h < n; h++) {
            double val = a0;
            for (int m = 1; m <= maxOrder; m++) {
                double angle = 2.0 * Math.PI * m * h / n;
                val += a[m] * Math.cos(angle) + b[m] * Math.sin(angle);
            }
            reconstructed[h] = val;
        }
        return reconstructed;
    }

    private CandidateSelection selectCandidates(
            LocalDate targetDate,
            String targetDayType,
            String sceneType,
            int k,
            Map<LocalDate, DailyCurve> completedKnownDays,
            double[] workdayToNonWorkdayRatio,
            double[] projectSeasonalFactors) {

        int targetMonth = targetDate.getMonthValue();
        String matchType = targetDayType;

        List<DailyCurve> sameMonthSameType = completedKnownDays.values().stream()
                .filter(c -> c.date.getMonthValue() == targetMonth && matchType.equals(c.dayType))
                .sorted(Comparator.comparingLong(c -> circularSeasonDistance(c.date, targetDate)))
                .limit(k)
                .collect(Collectors.toList());

        if (!sameMonthSameType.isEmpty()) {
            List<WeightedCandidate> weighted = buildGaussianWeightedCandidates(targetDate, sameMonthSameType, false, projectSeasonalFactors);
            String summary = formatCandidateSummary(weighted, "同月同类型");
            return new CandidateSelection("SAME_MONTH_SIM", weighted, summary, null);
        }

        List<DailyCurve> crossMonthExactType = completedKnownDays.values().stream()
                .filter(c -> matchType.equals(c.dayType))
                .sorted(Comparator.comparingLong(c -> circularSeasonDistance(c.date, targetDate)))
                .limit(k)
                .collect(Collectors.toList());

        if (!crossMonthExactType.isEmpty()) {
            List<WeightedCandidate> weighted = buildGaussianWeightedCandidates(targetDate, crossMonthExactType, true, projectSeasonalFactors);
            String summary = formatCandidateSummary(weighted, "跨月同类型季节修正");
            return new CandidateSelection("ADJACENT_MONTH_FALLBACK", weighted, summary, null);
        }

        if ("VACATION".equals(targetDayType)) {
            List<DailyCurve> crossMonthNonWork = completedKnownDays.values().stream()
                    .filter(c -> "NON_WORKDAY".equals(c.dayType))
                    .sorted(Comparator.comparingLong(c -> circularSeasonDistance(c.date, targetDate)))
                    .limit(k)
                    .collect(Collectors.toList());
            if (!crossMonthNonWork.isEmpty()) {
                List<WeightedCandidate> weighted = buildGaussianWeightedCandidates(targetDate, crossMonthNonWork, true, projectSeasonalFactors);
                double vacScale = "SCHOOL".equals(sceneType) ? 0.55 : 0.65;
                for (WeightedCandidate wc : weighted) {
                    wc.scaleFactor *= vacScale;
                }
                String summary = formatCandidateSummary(weighted, "寒暑假退化为非工作日基荷修正");
                return new CandidateSelection("ADJACENT_MONTH_FALLBACK", weighted, summary, null);
            }
        }

        List<DailyCurve> fallbackAll = completedKnownDays.values().stream()
                .sorted(Comparator.comparingLong(c -> {
                    long sameMonthBonus = (c.date.getMonthValue() == targetMonth) ? 0L : 100L;
                    return sameMonthBonus + circularSeasonDistance(c.date, targetDate);
                }))
                .limit(k)
                .collect(Collectors.toList());

        List<WeightedCandidate> weighted = buildGaussianWeightedCandidates(targetDate, fallbackAll, true, projectSeasonalFactors);
        double[] hourlyTransfer = new double[24];
        double vacScale = "VACATION".equals(targetDayType) ? ("SCHOOL".equals(sceneType) ? 0.55 : 0.65) : 1.0;
        for (int h = 0; h < 24; h++) {
            double r = workdayToNonWorkdayRatio[h];
            if ("WORKDAY".equals(targetDayType)) {
                hourlyTransfer[h] = r > 1e-6 ? 1.0 / r : 1.14;
            } else {
                hourlyTransfer[h] = r * vacScale;
            }
        }
        String summary = formatCandidateSummary(weighted, "同月/邻月24h日类型形态转换兜底");
        return new CandidateSelection("ADJACENT_MONTH_FALLBACK", weighted, summary, hourlyTransfer);
    }

    private long circularSeasonDistance(LocalDate d1, LocalDate d2) {
        int doy1 = Math.min(365, d1.getDayOfYear());
        int doy2 = Math.min(365, d2.getDayOfYear());
        int rawDiff = Math.abs(doy1 - doy2);
        int cyclicDiff = Math.min(rawDiff, 365 - rawDiff);
        long yearPenalty = (d1.getYear() == d2.getYear()) ? 0L : 2L;
        return Math.max(1L, cyclicDiff + yearPenalty);
    }

    private List<WeightedCandidate> buildGaussianWeightedCandidates(
            LocalDate targetDate,
            List<DailyCurve> selected,
            boolean applySeasonalFactor,
            double[] projectSeasonalFactors) {

        List<WeightedCandidate> list = new ArrayList<>(selected.size());
        double weightSum = 0.0;
        int targetMonth = targetDate.getMonthValue();

        long minDist = circularSeasonDistance(selected.get(0).date, targetDate);
        double sigma = Math.max(4.5, minDist * 1.25);

        for (DailyCurve curve : selected) {
            long dist = circularSeasonDistance(curve.date, targetDate);
            double gaussianW = Math.exp(-(dist * dist) / (2.0 * sigma * sigma));
            double idwW = 1.0 / Math.pow(dist, 1.35);
            double w = 0.6 * gaussianW + 0.4 * idwW;

            double scale = 1.0;
            if (applySeasonalFactor && curve.date.getMonthValue() != targetMonth) {
                double targetSeason = projectSeasonalFactors[targetMonth - 1];
                double sourceSeason = projectSeasonalFactors[curve.date.getMonthValue() - 1];
                if (sourceSeason > 1e-6) {
                    scale = Math.max(0.45, Math.min(2.20, targetSeason / sourceSeason));
                }
            }

            WeightedCandidate wc = new WeightedCandidate(curve, dist, w, scale);
            list.add(wc);
            weightSum += w;
        }

        for (WeightedCandidate wc : list) {
            wc.weight = weightSum > 0 ? wc.weight / weightSum : 1.0 / list.size();
        }
        return list;
    }

    private String formatCandidateSummary(List<WeightedCandidate> list, String prefix) {
        StringBuilder sb = new StringBuilder(prefix).append(": ");
        for (int i = 0; i < list.size(); i++) {
            WeightedCandidate wc = list.get(i);
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(wc.curve.date)
                    .append(String.format("(权重%.0f%%", wc.weight * 100.0));
            if (Math.abs(wc.scaleFactor - 1.0) > 0.005) {
                sb.append(String.format(",季节系数%.2f", wc.scaleFactor));
            }
            sb.append(")");
        }
        return sb.toString();
    }

    private Map<LocalDate, DailyCurve> buildCompletedKnownDays(
            Map<LocalDate, Map<Integer, TimeSeriesInput.KnownHourSample>> knownDayMap,
            Map<LocalDate, String> calendarMap) {

        Map<LocalDate, DailyCurve> result = new TreeMap<>();
        for (Map.Entry<LocalDate, Map<Integer, TimeSeriesInput.KnownHourSample>> entry : knownDayMap.entrySet()) {
            LocalDate date = entry.getKey();
            Map<Integer, TimeSeriesInput.KnownHourSample> hourMap = entry.getValue();
            if (hourMap == null || hourMap.isEmpty()) {
                continue;
            }

            boolean excluded = hourMap.values().stream()
                    .anyMatch(cell -> "ABNORMAL_EXCLUDED".equals(cell.getQualityStatus()));
            if (excluded) {
                continue;
            }

            double[] p = new double[24];
            double[] q = new double[24];
            boolean[] present = new boolean[24];
            String sampleMode = "表计采样";

            for (int h = 0; h < 24; h++) {
                TimeSeriesInput.KnownHourSample cell = hourMap.get(h);
                if (cell != null && cell.getActivePower() != null) {
                    p[h] = cell.getActivePower();
                    q[h] = cell.getReactivePower() != null ? cell.getReactivePower() : 0.0;
                    present[h] = true;
                    if (cell.getSampleMode() != null) {
                        sampleMode = cell.getSampleMode();
                    }
                }
            }

            interpolateMissingHours(p, present);
            interpolateMissingHours(q, present);

            String dayType = calendarMap.getOrDefault(date, isWeekend(date) ? "NON_WORKDAY" : "WORKDAY");
            result.put(date, new DailyCurve(date, dayType, sampleMode, p, q));
        }
        return result;
    }

    private void interpolateMissingHours(double[] arr, boolean[] present) {
        for (int h = 0; h < 24; h++) {
            if (!present[h]) {
                int prev = h;
                int prevSteps = 0;
                while (!present[prev] && prevSteps < 24) {
                    prev = (prev - 1 + 24) % 24;
                    prevSteps++;
                }
                int next = h;
                int nextSteps = 0;
                while (!present[next] && nextSteps < 24) {
                    next = (next + 1) % 24;
                    nextSteps++;
                }
                if (present[prev] && present[next]) {
                    double totalSteps = prevSteps + nextSteps;
                    arr[h] = totalSteps == 0 ? arr[prev]
                            : (arr[prev] * nextSteps + arr[next] * prevSteps) / totalSteps;
                }
            }
        }
    }

    private double[] computeProjectSeasonalFactors(Map<LocalDate, DailyCurve> knownDays, String sceneType) {
        double[] baseline = getSeasonalBaseline(sceneType);
        boolean hasWorkdays = knownDays.values().stream().anyMatch(c -> "WORKDAY".equals(c.dayType) && c.meanActive > 0);
        double[] monthMeans = new double[12];
        int[] monthCounts = new int[12];
        double totalSum = 0.0;
        int totalCount = 0;
        for (DailyCurve c : knownDays.values()) {
            if (c.meanActive > 0 && (!hasWorkdays || "WORKDAY".equals(c.dayType))) {
                int m = c.date.getMonthValue() - 1;
                monthMeans[m] += c.meanActive;
                monthCounts[m]++;
                totalSum += c.meanActive;
                totalCount++;
            }
        }
        if (totalCount == 0) {
            return Arrays.copyOf(baseline, 12);
        }
        double globalMean = totalSum / totalCount;
        double benchSum = 0.0;
        int benchMonths = 0;
        for (int m = 0; m < 12; m++) {
            if (monthCounts[m] > 0) {
                benchSum += baseline[m];
                benchMonths++;
            }
        }
        double benchMean = benchMonths > 0 ? benchSum / benchMonths : 1.0;

        double[] factors = new double[12];
        for (int m = 0; m < 12; m++) {
            if (monthCounts[m] > 0) {
                factors[m] = (monthMeans[m] / monthCounts[m]) / globalMean;
            } else {
                factors[m] = baseline[m] / benchMean;
            }
        }
        return factors;
    }

    private double[] computeDayTypeHourlyRatio(Map<LocalDate, DailyCurve> knownDays, String sceneType) {
        double[] ratio = new double[24];
        if ("OFFICE".equals(sceneType) || "SCHOOL".equals(sceneType)) {
            for (int h = 0; h < 24; h++) {
                ratio[h] = (h >= 8 && h <= 17) ? 0.55 : 0.88;
            }
        } else if ("HOSPITAL_24H".equals(sceneType)) {
            Arrays.fill(ratio, 0.95);
        } else {
            Arrays.fill(ratio, 0.88);
        }
        List<DailyCurve> workdays = knownDays.values().stream()
                .filter(c -> "WORKDAY".equals(c.dayType)).collect(Collectors.toList());
        List<DailyCurve> nonWorkdays = knownDays.values().stream()
                .filter(c -> "NON_WORKDAY".equals(c.dayType)).collect(Collectors.toList());
        if (!workdays.isEmpty() && !nonWorkdays.isEmpty()) {
            for (int h = 0; h < 24; h++) {
                final int hour = h;
                double wAvg = workdays.stream().mapToDouble(c -> c.active[hour]).average().orElse(1.0);
                double nwAvg = nonWorkdays.stream().mapToDouble(c -> c.active[hour]).average().orElse(ratio[h]);
                if (wAvg > 1e-6) {
                    ratio[h] = Math.max(0.35, Math.min(1.50, nwAvg / wAvg));
                }
            }
        }
        return ratio;
    }

    private double computeAverageMidnightStep(Map<LocalDate, DailyCurve> knownDays, boolean active) {
        double sumDiff = 0.0;
        int count = 0;
        for (Map.Entry<LocalDate, DailyCurve> entry : knownDays.entrySet()) {
            DailyCurve prev = knownDays.get(entry.getKey().minusDays(1));
            if (prev == null) {
                continue;
            }
            DailyCurve curr = entry.getValue();
            double prev23 = active ? prev.active[23] : prev.reactive[23];
            double curr00 = active ? curr.active[0] : curr.reactive[0];
            sumDiff += (curr00 - prev23);
            count++;
        }
        return count > 0 ? sumDiff / count : 0.0;
    }

    private boolean isWeekend(LocalDate date) {
        int dow = date.getDayOfWeek().getValue();
        return dow == 6 || dow == 7;
    }

    @Override
    public TimeSeriesValidationResult validateSimulation(TimeSeriesValidationInput input) {
        gateCheck.run();
        if (input == null) {
            throw new IllegalArgumentException("精度验证输入参数不能为空");
        }

        long projectId = input.getProjectId() != null ? input.getProjectId() : 1L;
        int simYear = input.getSimYear() != null ? input.getSimYear() : 2026;
        String algorithm = normalizeAlgorithmCode(input.getAlgorithmCode());
        String sceneType = (input.getSceneType() != null && !input.getSceneType().trim().isEmpty())
                ? input.getSceneType().trim().toUpperCase() : "GENERAL";
        int k = (input.getNeighborK() != null && input.getNeighborK() > 0) ? input.getNeighborK() : 3;
        double arRho = (input.getArRho() != null) ? Math.max(0.0, Math.min(0.85, input.getArRho())) : 0.55;
        double noiseSigma = (input.getNoiseSigma() != null) ? Math.max(0.0, Math.min(0.10, input.getNoiseSigma())) : 0.0;
        String splitStrategy = normalizeSplitStrategy(input.getSplitStrategy());
        double holdoutRatio = (input.getHoldoutRatio() != null)
                ? Math.max(0.10, Math.min(0.30, input.getHoldoutRatio())) : 0.20;
        long randomSeed = input.getRandomSeed() != null ? input.getRandomSeed() : 20260876L;
        boolean compareAlgorithms = input.getCompareAlgorithms() == null || input.getCompareAlgorithms();
        String requestedMeterMode = "PER_METER_INDEPENDENT".equalsIgnoreCase(input.getMultiMeterMode())
                ? "PER_METER_INDEPENDENT" : "BY_DATE_DIRECT";

        Map<LocalDate, Map<Integer, TimeSeriesInput.KnownHourSample>> knownDayMap =
                input.getKnownDayMap() != null ? input.getKnownDayMap()
                        : Collections.<LocalDate, Map<Integer, TimeSeriesInput.KnownHourSample>>emptyMap();
        Map<LocalDate, String> calendarMap =
                input.getCalendarMap() != null ? input.getCalendarMap()
                        : Collections.<LocalDate, String>emptyMap();

        int[] rawDayCounts = !knownDayMap.isEmpty()
                ? countTotalAndExcludedDays(knownDayMap)
                : countUnionMeterDays(input.getPerMeterKnownDayMaps());
        int totalInputDays = rawDayCounts[0];
        int excludedAbnormalDays = rawDayCounts[1];
        Double excludedRatioPct = totalInputDays > 0
                ? round4OrNull(excludedAbnormalDays * 100.0 / totalInputDays) : 0.0;

        List<String> warnings = new ArrayList<>();
        if (excludedRatioPct != null && excludedRatioPct > 25.0) {
            warnings.add(String.format("异常剔除日期占比 %.2f%%，已超过 ASHRAE Guideline 14 规定的 25%% 上限，基线代表性可能受影响。", excludedRatioPct));
        }

        Map<LocalDate, DailyCurve> completedAllDays = buildCompletedKnownDays(knownDayMap, calendarMap);
        Map<String, Map<LocalDate, DailyCurve>> perMeterCompleted = new LinkedHashMap<>();
        String effectiveMeterMode = "BY_DATE_DIRECT";
        Map<LocalDate, DailyCurve> evalPool = new TreeMap<>();

        if ("PER_METER_INDEPENDENT".equals(requestedMeterMode)
                && input.getPerMeterKnownDayMaps() != null
                && input.getPerMeterKnownDayMaps().size() > 1) {
            for (Map.Entry<String, Map<LocalDate, Map<Integer, TimeSeriesInput.KnownHourSample>>> entry : input.getPerMeterKnownDayMaps().entrySet()) {
                Map<LocalDate, DailyCurve> mc = buildCompletedKnownDays(
                        entry.getValue() != null ? entry.getValue() : Collections.<LocalDate, Map<Integer, TimeSeriesInput.KnownHourSample>>emptyMap(),
                        calendarMap);
                if (!mc.isEmpty()) {
                    perMeterCompleted.put(entry.getKey(), mc);
                }
            }
            if (perMeterCompleted.size() > 1) {
                Map<LocalDate, DailyCurve> commonPool = buildCommonMeterEvalPool(perMeterCompleted, calendarMap);
                if (commonPool.size() >= 2) {
                    effectiveMeterMode = "PER_METER_INDEPENDENT";
                    evalPool = commonPool;
                } else {
                    warnings.add("分表独立模式下各表计共有实测日期不足 2 天，已自动切换为按日汇聚模式进行留出验证。");
                }
            }
        }

        if ("BY_DATE_DIRECT".equals(effectiveMeterMode)) {
            Map<LocalDate, DailyCurve> nonManualDays = new TreeMap<>();
            for (Map.Entry<LocalDate, DailyCurve> entry : completedAllDays.entrySet()) {
                String mode = entry.getValue().sampleMode;
                if (!"手工录入".equals(mode) && !"手动录入".equals(mode)) {
                    nonManualDays.put(entry.getKey(), entry.getValue());
                }
            }
            if (nonManualDays.size() >= 2) {
                evalPool = nonManualDays;
            } else {
                evalPool = completedAllDays;
                if (completedAllDays.size() >= 2 && nonManualDays.size() < completedAllDays.size()) {
                    warnings.add("非手工实测日不足 2 天，已将手工录入基准日纳入留出验证样本池。");
                }
            }
        }

        int totalCleanDays = evalPool.size();
        if (totalCleanDays < 2) {
            TimeSeriesValidationResult notEval = new TimeSeriesValidationResult();
            notEval.setEvaluable(Boolean.FALSE);
            notEval.setMessage("当前有效实测天数仅 " + totalCleanDays + " 天，至少需要 2 天干净实测数据才能执行留出交叉验证。");
            notEval.setAlgorithmCode(algorithm);
            notEval.setSceneType(sceneType);
            notEval.setNeighborK(k);
            notEval.setArRho(arRho);
            notEval.setSplitStrategy(splitStrategy);
            notEval.setSplitStrategyLabel(formatSplitStrategyLabel(splitStrategy));
            notEval.setEffectiveMultiMeterMode(effectiveMeterMode);
            notEval.setHoldoutRatio(holdoutRatio);
            notEval.setFoldCount(0);
            notEval.setTotalCleanDays(totalCleanDays);
            notEval.setExcludedAbnormalDays(excludedAbnormalDays);
            notEval.setExcludedRatioPct(excludedRatioPct);
            notEval.setEvaluatedDays(0);
            notEval.setEvaluatedHours(0);
            notEval.setSampleSufficiency("INSUFFICIENT");
            notEval.setComplianceGrade("NOT_EVALUABLE");
            notEval.setComplianceLabel("样本不足，暂无法评估");
            notEval.setDayTypeMetrics(Collections.<TimeSeriesValidationResult.DayTypeValidationMetrics>emptyList());
            notEval.setAlgorithmComparisons(Collections.<TimeSeriesValidationResult.AlgorithmComparisonRow>emptyList());
            notEval.setLdcCurve(Collections.<TimeSeriesValidationResult.LdcCurvePoint>emptyList());
            notEval.setDayDetails(Collections.<TimeSeriesValidationResult.HoldoutDayDetail>emptyList());
            notEval.setWarnings(warnings);
            return notEval;
        }

        List<LocalDate> sortedEvalDates = new ArrayList<>(evalPool.keySet());
        List<List<LocalDate>> folds = buildHoldoutFolds(sortedEvalDates, evalPool, splitStrategy, holdoutRatio, randomSeed);

        EvalRunResult primaryRun = evaluateAlgorithmOnFolds(
                projectId, simYear, algorithm, sceneType, k, arRho, noiseSigma,
                effectiveMeterMode, evalPool, completedAllDays, perMeterCompleted, calendarMap, folds);

        TimeSeriesValidationResult.MetricSummary overallMetrics =
                computeMetricSummary(primaryRun.actualAll, primaryRun.simAll, primaryRun.dayDetails.size());
        List<TimeSeriesValidationResult.DayTypeValidationMetrics> dayTypeMetrics =
                buildDayTypeMetrics(primaryRun.dayDetails);
        List<TimeSeriesValidationResult.LdcCurvePoint> ldcCurve =
                buildLdcCurve(primaryRun.actualAll, primaryRun.simAll);

        primaryRun.dayDetails.sort(Comparator.comparing(TimeSeriesValidationResult.HoldoutDayDetail::getDataDate));

        List<TimeSeriesValidationResult.AlgorithmComparisonRow> comparisons = new ArrayList<>();
        String recommendedAlg = algorithm;
        if (compareAlgorithms) {
            String[] candidateAlgs = new String[]{"STL_FOURIER_AR", "IDW_WEIGHTED", "NEAREST_COPY"};
            Map<String, TimeSeriesValidationResult.MetricSummary> summaryMap = new LinkedHashMap<>();
            for (String candAlg : candidateAlgs) {
                TimeSeriesValidationResult.MetricSummary mSum;
                if (candAlg.equalsIgnoreCase(algorithm)) {
                    mSum = overallMetrics;
                } else {
                    EvalRunResult altRun = evaluateAlgorithmOnFolds(
                            projectId, simYear, candAlg, sceneType, k, arRho, noiseSigma,
                            effectiveMeterMode, evalPool, completedAllDays, perMeterCompleted, calendarMap, folds);
                    mSum = computeMetricSummary(altRun.actualAll, altRun.simAll, altRun.dayDetails.size());
                }
                summaryMap.put(candAlg, mSum);
            }
            recommendedAlg = selectRecommendedAlgorithm(summaryMap, algorithm);
            for (String candAlg : candidateAlgs) {
                TimeSeriesValidationResult.AlgorithmComparisonRow row = new TimeSeriesValidationResult.AlgorithmComparisonRow();
                row.setAlgorithmCode(candAlg);
                row.setAlgorithmLabel(formatAlgorithmLabel(candAlg));
                row.setCurrentSelected(candAlg.equalsIgnoreCase(algorithm));
                row.setRecommended(candAlg.equalsIgnoreCase(recommendedAlg));
                row.setMetrics(summaryMap.get(candAlg));
                comparisons.add(row);
            }
        }

        String sampleSufficiency = totalCleanDays < 10 ? "LOW" : (totalCleanDays < 30 ? "MEDIUM" : "SUFFICIENT");
        if (totalCleanDays < 10) {
            warnings.add("当前有效实测天数仅 " + totalCleanDays + " 天（< 10 天），验证结果统计置信度偏低，建议补充更多实测天数。");
        } else if (totalCleanDays < 30) {
            warnings.add("当前有效实测天数为 " + totalCleanDays + " 天（< 30 天），跨月及季节代表性有限。");
        }
        if (overallMetrics.getLdcTop10NmbePct() != null && Math.abs(overallMetrics.getLdcTop10NmbePct()) > 15.0) {
            String dir = overallMetrics.getLdcTop10NmbePct() > 0 ? "低估（削峰）" : "高估";
            warnings.add(String.format("LDC 头部 10%% 高负荷区平均偏差达 %.2f%%，存在高峰负荷%s风险，建议检查需量与储能定容。",
                    overallMetrics.getLdcTop10NmbePct(), dir));
        }
        if (overallMetrics.getR2() != null && overallMetrics.getR2() < 0.75) {
            warnings.add(String.format("整体拟合优度 R² = %.4f（低于 ASHRAE 14 建议阈值 0.75），日内波形或季节趋势贴合度有待提升。",
                    overallMetrics.getR2()));
        }
        int fallbackDays = 0;
        for (TimeSeriesValidationResult.HoldoutDayDetail detail : primaryRun.dayDetails) {
            if ("ADJACENT_MONTH_FALLBACK".equals(detail.getDataSourceType())) {
                fallbackDays++;
            }
        }
        if (!primaryRun.dayDetails.isEmpty() && (fallbackDays * 1.0 / primaryRun.dayDetails.size()) > 0.50) {
            warnings.add(String.format("留出日中有 %.1f%% 触发了跨月回退（ADJACENT_MONTH_FALLBACK），主因是单月同类实测样本偏少。",
                    fallbackDays * 100.0 / primaryRun.dayDetails.size()));
        }
        if (compareAlgorithms && recommendedAlg != null && !recommendedAlg.equalsIgnoreCase(algorithm)) {
            warnings.add("算法横向对比显示 [" + formatAlgorithmLabel(recommendedAlg) + "] 在当前数据集误差更低，建议切换对比。");
        }

        String complianceGrade;
        String complianceLabel;
        if (Boolean.TRUE.equals(overallMetrics.getIpmvpHourlyPass())) {
            complianceGrade = "EXCELLENT_IPMVP";
            complianceLabel = "优秀（满足 IPMVP Option D 逐时标准）";
        } else if (Boolean.TRUE.equals(overallMetrics.getAshrae14HourlyPass())) {
            complianceGrade = "PASS_ASHRAE14";
            complianceLabel = "合格（满足 ASHRAE 14 / FEMP 5.0 逐时标准）";
        } else {
            complianceGrade = "FAIL_ASHRAE14";
            complianceLabel = "未达标（超出 ASHRAE 14 逐时容差门槛）";
        }

        TimeSeriesValidationResult result = new TimeSeriesValidationResult();
        result.setEvaluable(Boolean.TRUE);
        result.setMessage("已完成 " + folds.size() + " 折留出交叉验证（共评估 " + primaryRun.dayDetails.size()
                + " 天 / " + primaryRun.actualAll.size() + " 小时）");
        result.setAlgorithmCode(algorithm);
        result.setSceneType(sceneType);
        result.setNeighborK(k);
        result.setArRho(arRho);
        result.setSplitStrategy(splitStrategy);
        result.setSplitStrategyLabel(formatSplitStrategyLabel(splitStrategy));
        result.setEffectiveMultiMeterMode(effectiveMeterMode);
        result.setHoldoutRatio(holdoutRatio);
        result.setFoldCount(folds.size());
        result.setTotalCleanDays(totalCleanDays);
        result.setExcludedAbnormalDays(excludedAbnormalDays);
        result.setExcludedRatioPct(excludedRatioPct);
        result.setEvaluatedDays(primaryRun.dayDetails.size());
        result.setEvaluatedHours(primaryRun.actualAll.size());
        result.setSampleSufficiency(sampleSufficiency);
        result.setComplianceGrade(complianceGrade);
        result.setComplianceLabel(complianceLabel);
        result.setOverallMetrics(overallMetrics);
        result.setDayTypeMetrics(dayTypeMetrics);
        result.setAlgorithmComparisons(comparisons);
        result.setRecommendedAlgorithm(recommendedAlg);
        result.setLdcCurve(ldcCurve);
        result.setDayDetails(primaryRun.dayDetails);
        result.setWarnings(warnings);
        return result;
    }

    private String normalizeAlgorithmCode(String alg) {
        if ("IDW_WEIGHTED".equalsIgnoreCase(alg)) {
            return "IDW_WEIGHTED";
        }
        if ("NEAREST_COPY".equalsIgnoreCase(alg)) {
            return "NEAREST_COPY";
        }
        return "STL_FOURIER_AR";
    }

    private String normalizeSplitStrategy(String strategy) {
        if ("WEEKLY_BLOCK".equalsIgnoreCase(strategy)) {
            return "WEEKLY_BLOCK";
        }
        if ("STRATIFIED_RANDOM".equalsIgnoreCase(strategy)) {
            return "STRATIFIED_RANDOM";
        }
        return "FIVE_FOLD_BLOCK";
    }

    private String formatSplitStrategyLabel(String strategy) {
        if ("WEEKLY_BLOCK".equals(strategy)) {
            return "单次按周块留出";
        }
        if ("STRATIFIED_RANDOM".equals(strategy)) {
            return "按日类型分层随机留出";
        }
        return "5 折按周块交叉验证";
    }

    private String formatAlgorithmLabel(String alg) {
        if ("IDW_WEIGHTED".equalsIgnoreCase(alg)) {
            return "IDW 反距离加权";
        }
        if ("NEAREST_COPY".equalsIgnoreCase(alg)) {
            return "最近单日复制";
        }
        return "STL + 傅里叶 + AR(1)";
    }

    private String formatDayTypeLabel(String dayType) {
        if ("WORKDAY".equals(dayType)) {
            return "工作日";
        }
        if ("VACATION".equals(dayType)) {
            return "寒暑假";
        }
        return "非工作日";
    }

    private int[] countUnionMeterDays(Map<String, Map<LocalDate, Map<Integer, TimeSeriesInput.KnownHourSample>>> perMeterKnownDayMaps) {
        if (perMeterKnownDayMaps == null || perMeterKnownDayMaps.isEmpty()) {
            return new int[]{0, 0};
        }
        Set<LocalDate> allDates = new HashSet<>();
        Set<LocalDate> excludedDates = new HashSet<>();
        for (Map<LocalDate, Map<Integer, TimeSeriesInput.KnownHourSample>> mMap : perMeterKnownDayMaps.values()) {
            if (mMap == null) {
                continue;
            }
            for (Map.Entry<LocalDate, Map<Integer, TimeSeriesInput.KnownHourSample>> entry : mMap.entrySet()) {
                if (entry.getValue() == null || entry.getValue().isEmpty()) {
                    continue;
                }
                allDates.add(entry.getKey());
                boolean isExcluded = entry.getValue().values().stream()
                        .anyMatch(cell -> cell != null && "ABNORMAL_EXCLUDED".equals(cell.getQualityStatus()));
                if (isExcluded) {
                    excludedDates.add(entry.getKey());
                }
            }
        }
        return new int[]{allDates.size(), excludedDates.size()};
    }

    private int[] countTotalAndExcludedDays(Map<LocalDate, Map<Integer, TimeSeriesInput.KnownHourSample>> knownDayMap) {
        int total = 0;
        int excluded = 0;
        for (Map.Entry<LocalDate, Map<Integer, TimeSeriesInput.KnownHourSample>> entry : knownDayMap.entrySet()) {
            Map<Integer, TimeSeriesInput.KnownHourSample> hourMap = entry.getValue();
            if (hourMap == null || hourMap.isEmpty()) {
                continue;
            }
            total++;
            boolean isExcluded = hourMap.values().stream()
                    .anyMatch(cell -> cell != null && "ABNORMAL_EXCLUDED".equals(cell.getQualityStatus()));
            if (isExcluded) {
                excluded++;
            }
        }
        return new int[]{total, excluded};
    }

    private Map<LocalDate, DailyCurve> buildCommonMeterEvalPool(
            Map<String, Map<LocalDate, DailyCurve>> perMeterCompleted,
            Map<LocalDate, String> calendarMap) {
        Iterator<Map<LocalDate, DailyCurve>> it = perMeterCompleted.values().iterator();
        if (!it.hasNext()) {
            return Collections.emptyMap();
        }
        Set<LocalDate> commonDates = new TreeSet<>(it.next().keySet());
        while (it.hasNext()) {
            commonDates.retainAll(it.next().keySet());
        }
        Map<LocalDate, DailyCurve> pool = new TreeMap<>();
        for (LocalDate d : commonDates) {
            double[] sumP = new double[24];
            double[] sumQ = new double[24];
            for (Map<LocalDate, DailyCurve> meterDays : perMeterCompleted.values()) {
                DailyCurve mc = meterDays.get(d);
                for (int h = 0; h < 24; h++) {
                    sumP[h] += mc.active[h];
                    sumQ[h] += mc.reactive[h];
                }
            }
            String dayType = calendarMap.getOrDefault(d, isWeekend(d) ? "NON_WORKDAY" : "WORKDAY");
            pool.put(d, new DailyCurve(d, dayType, "表计采样", sumP, sumQ));
        }
        return pool;
    }

    private List<List<LocalDate>> buildHoldoutFolds(
            List<LocalDate> sortedDates,
            Map<LocalDate, DailyCurve> evalPool,
            String splitStrategy,
            double holdoutRatio,
            long randomSeed) {

        int n = sortedDates.size();
        int blockSize = n >= 35 ? 7 : (n >= 15 ? 3 : 1);

        if ("STRATIFIED_RANDOM".equals(splitStrategy)) {
            Map<String, List<LocalDate>> byType = new LinkedHashMap<>();
            for (LocalDate d : sortedDates) {
                String dt = evalPool.get(d).dayType;
                byType.computeIfAbsent(dt, key -> new ArrayList<>()).add(d);
            }
            Random rng = new Random(randomSeed);
            Set<LocalDate> selected = new TreeSet<>();
            for (List<LocalDate> group : byType.values()) {
                if (group.size() >= 2) {
                    List<LocalDate> copy = new ArrayList<>(group);
                    Collections.shuffle(copy, rng);
                    int take = Math.max(1, Math.min(group.size() - 1, (int) Math.round(group.size() * holdoutRatio)));
                    for (int i = 0; i < take; i++) {
                        selected.add(copy.get(i));
                    }
                }
            }
            if (selected.isEmpty()) {
                List<LocalDate> copy = new ArrayList<>(sortedDates);
                Collections.shuffle(copy, rng);
                int take = Math.max(1, Math.min(n - 1, (int) Math.round(n * holdoutRatio)));
                for (int i = 0; i < take; i++) {
                    selected.add(copy.get(i));
                }
            }
            if (selected.size() >= n) {
                LocalDate first = selected.iterator().next();
                selected.remove(first);
            }
            return Collections.singletonList(new ArrayList<>(selected));
        }

        List<List<LocalDate>> blocks = new ArrayList<>();
        for (int i = 0; i < n; i += blockSize) {
            blocks.add(new ArrayList<>(sortedDates.subList(i, Math.min(n, i + blockSize))));
        }

        if ("WEEKLY_BLOCK".equals(splitStrategy)) {
            int totalBlocks = blocks.size();
            if (totalBlocks < 2) {
                int take = Math.max(1, Math.min(n - 1, (int) Math.round(n * holdoutRatio)));
                return Collections.singletonList(new ArrayList<>(sortedDates.subList(0, take)));
            }
            int targetDays = Math.max(1, (int) Math.round(n * holdoutRatio));
            int targetBlocks = Math.max(1, Math.min(totalBlocks - 1, (int) Math.round((double) targetDays / blockSize)));
            Set<Integer> chosenBlockIdx = new TreeSet<>();
            for (int i = 0; i < targetBlocks; i++) {
                int idx = targetBlocks == 1
                        ? totalBlocks / 2
                        : (int) Math.round(i * (totalBlocks - 1.0) / (targetBlocks - 1.0));
                while (chosenBlockIdx.contains(idx) && idx + 1 < totalBlocks) {
                    idx++;
                }
                while (chosenBlockIdx.contains(idx) && idx - 1 >= 0) {
                    idx--;
                }
                chosenBlockIdx.add(idx);
            }
            List<LocalDate> testDates = new ArrayList<>();
            for (Integer idx : chosenBlockIdx) {
                testDates.addAll(blocks.get(idx));
            }
            if (testDates.size() >= n) {
                testDates.remove(testDates.size() - 1);
            }
            Collections.sort(testDates);
            return Collections.singletonList(testDates);
        }

        // FIVE_FOLD_BLOCK（默认）：按块轮询分配至最多 5 折，保证每折跨季节均匀且都有训练数据
        int foldCount = Math.min(5, blocks.size());
        if (foldCount < 2) {
            foldCount = Math.min(5, n);
            List<List<LocalDate>> dayFolds = new ArrayList<>(foldCount);
            for (int f = 0; f < foldCount; f++) {
                dayFolds.add(new ArrayList<>());
            }
            for (int i = 0; i < n; i++) {
                dayFolds.get(i % foldCount).add(sortedDates.get(i));
            }
            return dayFolds;
        }
        List<List<LocalDate>> folds = new ArrayList<>(foldCount);
        for (int f = 0; f < foldCount; f++) {
            folds.add(new ArrayList<>());
        }
        for (int b = 0; b < blocks.size(); b++) {
            folds.get(b % foldCount).addAll(blocks.get(b));
        }
        return folds;
    }

    private EvalRunResult evaluateAlgorithmOnFolds(
            long projectId,
            int defaultYear,
            String algorithm,
            String sceneType,
            int k,
            double arRho,
            double noiseSigma,
            String effectiveMeterMode,
            Map<LocalDate, DailyCurve> evalPool,
            Map<LocalDate, DailyCurve> completedAllDays,
            Map<String, Map<LocalDate, DailyCurve>> perMeterCompleted,
            Map<LocalDate, String> calendarMap,
            List<List<LocalDate>> folds) {

        List<Double> actualAll = new ArrayList<>();
        List<Double> simAll = new ArrayList<>();
        List<TimeSeriesValidationResult.HoldoutDayDetail> dayDetails = new ArrayList<>();

        for (int foldIdx = 0; foldIdx < folds.size(); foldIdx++) {
            List<LocalDate> foldDates = folds.get(foldIdx);
            Set<LocalDate> testDateSet = new HashSet<>(foldDates);
            Set<Integer> testYears = new TreeSet<>();
            for (LocalDate td : foldDates) {
                testYears.add(td.getYear());
            }
            if (testYears.isEmpty()) {
                testYears.add(defaultYear);
            }

            Map<LocalDate, double[]> simHourlyByDate = new LinkedHashMap<>();
            Map<LocalDate, String> sourceTypeByDate = new LinkedHashMap<>();

            if ("PER_METER_INDEPENDENT".equals(effectiveMeterMode) && perMeterCompleted.size() > 1) {
                for (Map.Entry<String, Map<LocalDate, DailyCurve>> mEntry : perMeterCompleted.entrySet()) {
                    Map<LocalDate, DailyCurve> trainMeterDays = new TreeMap<>(mEntry.getValue());
                    trainMeterDays.keySet().removeAll(testDateSet);
                    if (trainMeterDays.isEmpty()) {
                        continue;
                    }
                    for (Integer yr : testYears) {
                        List<TimeSeriesRow> simRows = simulateYearWithCompletedDays(
                                projectId, null, yr, algorithm, sceneType, k, arRho, noiseSigma, false,
                                trainMeterDays, calendarMap);
                        for (TimeSeriesRow row : simRows) {
                            if (testDateSet.contains(row.getDataDate())) {
                                double[] arr = simHourlyByDate.computeIfAbsent(row.getDataDate(), d -> new double[24]);
                                int h = row.getHourIndex() != null ? row.getHourIndex() : 0;
                                if (h >= 0 && h < 24 && row.getActivePower() != null) {
                                    arr[h] += row.getActivePower().doubleValue();
                                }
                                String prevSrc = sourceTypeByDate.get(row.getDataDate());
                                String curSrc = row.getDataSourceType();
                                if (!"ADJACENT_MONTH_FALLBACK".equals(prevSrc)) {
                                    sourceTypeByDate.put(row.getDataDate(), curSrc);
                                }
                            }
                        }
                    }
                }
            } else {
                Map<LocalDate, DailyCurve> trainDays = new TreeMap<>(completedAllDays);
                trainDays.keySet().removeAll(testDateSet);
                if (trainDays.isEmpty()) {
                    continue;
                }
                for (Integer yr : testYears) {
                    List<TimeSeriesRow> simRows = simulateYearWithCompletedDays(
                            projectId, null, yr, algorithm, sceneType, k, arRho, noiseSigma, false,
                            trainDays, calendarMap);
                    for (TimeSeriesRow row : simRows) {
                        if (testDateSet.contains(row.getDataDate())) {
                            double[] arr = simHourlyByDate.computeIfAbsent(row.getDataDate(), d -> new double[24]);
                            int h = row.getHourIndex() != null ? row.getHourIndex() : 0;
                            if (h >= 0 && h < 24 && row.getActivePower() != null) {
                                arr[h] = row.getActivePower().doubleValue();
                            }
                            sourceTypeByDate.putIfAbsent(row.getDataDate(), row.getDataSourceType());
                        }
                    }
                }
            }

            for (LocalDate td : foldDates) {
                DailyCurve actualCurve = evalPool.get(td);
                double[] pred = simHourlyByDate.get(td);
                if (actualCurve == null || pred == null) {
                    continue;
                }
                List<Double> actualDayList = new ArrayList<>(24);
                List<Double> simDayList = new ArrayList<>(24);
                double actualSum = 0.0;
                double simSum = 0.0;
                double actualPeak = 0.0;
                double simPeak = 0.0;
                for (int h = 0; h < 24; h++) {
                    double m = actualCurve.active[h];
                    double s = pred[h];
                    actualAll.add(m);
                    simAll.add(s);
                    actualDayList.add(round4Value(m));
                    simDayList.add(round4Value(s));
                    actualSum += m;
                    simSum += s;
                    if (h == 0 || m > actualPeak) {
                        actualPeak = m;
                    }
                    if (h == 0 || s > simPeak) {
                        simPeak = s;
                    }
                }
                TimeSeriesValidationResult.MetricSummary dayMetric =
                        computeMetricSummary(actualDayList, simDayList, 1);

                TimeSeriesValidationResult.HoldoutDayDetail detail = new TimeSeriesValidationResult.HoldoutDayDetail();
                detail.setDataDate(td);
                detail.setDayType(actualCurve.dayType);
                detail.setDataSourceType(sourceTypeByDate.getOrDefault(td, "SAME_MONTH_SIM"));
                detail.setFoldIndex(foldIdx + 1);
                detail.setActualEnergyKwh(round4OrNull(actualSum));
                detail.setSimulatedEnergyKwh(round4OrNull(simSum));
                detail.setDailyBiasPct(dayMetric.getNmbePct());
                detail.setDailyCvRmsePct(dayMetric.getCvRmsePct());
                detail.setActualPeakKw(round4OrNull(actualPeak));
                detail.setSimulatedPeakKw(round4OrNull(simPeak));
                detail.setActualHourlyKw(actualDayList);
                detail.setSimulatedHourlyKw(simDayList);
                dayDetails.add(detail);
            }
        }

        return new EvalRunResult(actualAll, simAll, dayDetails);
    }

    private TimeSeriesValidationResult.MetricSummary computeMetricSummary(
            List<Double> actual, List<Double> simulated, int dayCount) {
        TimeSeriesValidationResult.MetricSummary summary = new TimeSeriesValidationResult.MetricSummary();
        int n = Math.min(actual.size(), simulated.size());
        summary.setDayCount(dayCount);
        summary.setHourCount(n);
        if (n == 0) {
            return summary;
        }

        double sumM = 0.0;
        double sumS = 0.0;
        double sumDiff = 0.0;
        double sumAbs = 0.0;
        double sumSq = 0.0;
        double actualPeak = Double.NEGATIVE_INFINITY;
        double simPeak = Double.NEGATIVE_INFINITY;

        for (int i = 0; i < n; i++) {
            double m = actual.get(i);
            double s = simulated.get(i);
            double diff = m - s;
            sumM += m;
            sumS += s;
            sumDiff += diff;
            sumAbs += Math.abs(diff);
            sumSq += diff * diff;
            if (m > actualPeak) actualPeak = m;
            if (s > simPeak) simPeak = s;
        }

        double meanM = sumM / n;
        double meanS = sumS / n;
        double mae = sumAbs / n;
        double rmse = n >= 2 ? Math.sqrt(sumSq / (n - 1.0)) : Math.abs(sumDiff);

        Double nmbePct = Math.abs(meanM) > 1e-9 ? round4OrNull((sumDiff / n) / meanM * 100.0) : null;
        Double cvRmsePct = (n >= 2 && Math.abs(meanM) > 1e-9) ? round4OrNull((rmse / meanM) * 100.0) : null;
        Double r2 = computeCenteredR2(actual, simulated, meanM, meanS, n);
        Double peakBiasPct = actualPeak > 1e-9 ? round4OrNull((actualPeak - simPeak) / actualPeak * 100.0) : null;

        // 负荷持续曲线（LDC）头部 10% / 20% 吻合度：各自降序后逐分位对比
        double[] actualDesc = sortDescending(actual, n);
        double[] simDesc = sortDescending(simulated, n);
        int top10Count = Math.min(n, Math.max(1, (int) Math.ceil(n * 0.10)));
        int top20Count = Math.min(n, Math.max(1, (int) Math.ceil(n * 0.20)));
        Double[] top10Stats = computeSliceNmbeAndCvRmse(actualDesc, simDesc, top10Count);
        Double[] top20Stats = computeSliceNmbeAndCvRmse(actualDesc, simDesc, top20Count);

        summary.setMeasuredMeanKw(round4OrNull(meanM));
        summary.setSimulatedMeanKw(round4OrNull(meanS));
        summary.setNmbePct(nmbePct);
        summary.setCvRmsePct(cvRmsePct);
        summary.setR2(r2);
        summary.setMaeKw(round4OrNull(mae));
        summary.setRmseKw(round4OrNull(rmse));
        summary.setLdcTop10NmbePct(top10Stats[0]);
        summary.setLdcTop10CvRmsePct(top10Stats[1]);
        summary.setLdcTop20NmbePct(top20Stats[0]);
        summary.setLdcTop20CvRmsePct(top20Stats[1]);
        summary.setPeakBiasPct(peakBiasPct);
        summary.setActualPeakKw(round4OrNull(actualPeak));
        summary.setSimulatedPeakKw(round4OrNull(simPeak));

        boolean ashraePass = nmbePct != null && cvRmsePct != null
                && Math.abs(nmbePct) <= 10.0 && cvRmsePct <= 30.0;
        boolean ipmvpPass = nmbePct != null && cvRmsePct != null
                && Math.abs(nmbePct) <= 5.0 && cvRmsePct <= 20.0;
        boolean r2Pass = r2 != null && r2 > 0.75;
        summary.setAshrae14HourlyPass(ashraePass);
        summary.setIpmvpHourlyPass(ipmvpPass);
        summary.setR2RecommendedPass(r2Pass);
        return summary;
    }

    private Double computeCenteredR2(List<Double> actual, List<Double> simulated, double meanM, double meanS, int n) {
        double varM = 0.0;
        double varS = 0.0;
        double cov = 0.0;
        double maxAbsDiff = 0.0;
        for (int i = 0; i < n; i++) {
            double dm = actual.get(i) - meanM;
            double ds = simulated.get(i) - meanS;
            varM += dm * dm;
            varS += ds * ds;
            cov += dm * ds;
            maxAbsDiff = Math.max(maxAbsDiff, Math.abs(actual.get(i) - simulated.get(i)));
        }
        if (varM <= 1e-12 && varS <= 1e-12) {
            return maxAbsDiff <= 1e-9 ? 1.0 : 0.0;
        }
        if (varM <= 1e-12 || varS <= 1e-12) {
            return 0.0;
        }
        double r = cov / Math.sqrt(varM * varS);
        if (r <= 0.0) {
            return 0.0;
        }
        return round4OrNull(Math.min(1.0, r * r));
    }

    private double[] sortDescending(List<Double> list, int n) {
        double[] arr = new double[n];
        for (int i = 0; i < n; i++) {
            arr[i] = list.get(i);
        }
        Arrays.sort(arr);
        for (int i = 0; i < n / 2; i++) {
            double tmp = arr[i];
            arr[i] = arr[n - 1 - i];
            arr[n - 1 - i] = tmp;
        }
        return arr;
    }

    private Double[] computeSliceNmbeAndCvRmse(double[] actualDesc, double[] simDesc, int count) {
        if (count <= 0) {
            return new Double[]{null, null};
        }
        double sumM = 0.0;
        double sumDiff = 0.0;
        double sumSq = 0.0;
        for (int i = 0; i < count; i++) {
            double m = actualDesc[i];
            double diff = m - simDesc[i];
            sumM += m;
            sumDiff += diff;
            sumSq += diff * diff;
        }
        double meanM = sumM / count;
        if (Math.abs(meanM) <= 1e-9) {
            return new Double[]{null, null};
        }
        Double nmbe = round4OrNull((sumDiff / count) / meanM * 100.0);
        double rmse = count >= 2 ? Math.sqrt(sumSq / (count - 1.0)) : Math.abs(sumDiff);
        Double cvRmse = round4OrNull((rmse / meanM) * 100.0);
        return new Double[]{nmbe, cvRmse};
    }

    private List<TimeSeriesValidationResult.DayTypeValidationMetrics> buildDayTypeMetrics(
            List<TimeSeriesValidationResult.HoldoutDayDetail> dayDetails) {
        Map<String, List<TimeSeriesValidationResult.HoldoutDayDetail>> grouped = new LinkedHashMap<>();
        grouped.put("WORKDAY", new ArrayList<>());
        grouped.put("NON_WORKDAY", new ArrayList<>());
        grouped.put("VACATION", new ArrayList<>());

        for (TimeSeriesValidationResult.HoldoutDayDetail d : dayDetails) {
            String dt = d.getDayType() != null ? d.getDayType() : "WORKDAY";
            grouped.computeIfAbsent(dt, key -> new ArrayList<>()).add(d);
        }

        List<TimeSeriesValidationResult.DayTypeValidationMetrics> out = new ArrayList<>();
        for (Map.Entry<String, List<TimeSeriesValidationResult.HoldoutDayDetail>> entry : grouped.entrySet()) {
            List<TimeSeriesValidationResult.HoldoutDayDetail> list = entry.getValue();
            if (list.isEmpty()) {
                continue;
            }
            List<Double> aList = new ArrayList<>(list.size() * 24);
            List<Double> sList = new ArrayList<>(list.size() * 24);
            for (TimeSeriesValidationResult.HoldoutDayDetail d : list) {
                aList.addAll(d.getActualHourlyKw());
                sList.addAll(d.getSimulatedHourlyKw());
            }
            TimeSeriesValidationResult.DayTypeValidationMetrics item = new TimeSeriesValidationResult.DayTypeValidationMetrics();
            item.setDayType(entry.getKey());
            item.setDayTypeLabel(formatDayTypeLabel(entry.getKey()));
            item.setMetrics(computeMetricSummary(aList, sList, list.size()));
            out.add(item);
        }
        return out;
    }

    private List<TimeSeriesValidationResult.LdcCurvePoint> buildLdcCurve(List<Double> actual, List<Double> simulated) {
        int n = Math.min(actual.size(), simulated.size());
        if (n == 0) {
            return Collections.emptyList();
        }
        double[] actualDesc = sortDescending(actual, n);
        double[] simDesc = sortDescending(simulated, n);
        int points = Math.min(100, n);
        List<TimeSeriesValidationResult.LdcCurvePoint> curve = new ArrayList<>(points);
        for (int p = 0; p < points; p++) {
            int idx = points == 1 ? 0 : (int) Math.round(p * (n - 1.0) / (points - 1.0));
            double pct = n == 1 ? 0.0 : idx * 100.0 / (n - 1.0);
            TimeSeriesValidationResult.LdcCurvePoint pt = new TimeSeriesValidationResult.LdcCurvePoint();
            pt.setPercentilePct(round2Value(pct));
            pt.setActualKw(round4OrNull(actualDesc[idx]));
            pt.setSimulatedKw(round4OrNull(simDesc[idx]));
            pt.setInTop10(pct <= 10.0 + 1e-6);
            pt.setInTop20(pct <= 20.0 + 1e-6);
            curve.add(pt);
        }
        return curve;
    }

    private String selectRecommendedAlgorithm(
            Map<String, TimeSeriesValidationResult.MetricSummary> summaryMap,
            String currentAlg) {
        String best = currentAlg;
        TimeSeriesValidationResult.MetricSummary bestM = summaryMap.get(currentAlg);
        for (Map.Entry<String, TimeSeriesValidationResult.MetricSummary> entry : summaryMap.entrySet()) {
            String alg = entry.getKey();
            TimeSeriesValidationResult.MetricSummary m = entry.getValue();
            if (isBetterMetric(m, bestM, alg, currentAlg)) {
                best = alg;
                bestM = m;
            }
        }
        return best;
    }

    private boolean isBetterMetric(
            TimeSeriesValidationResult.MetricSummary cand,
            TimeSeriesValidationResult.MetricSummary curr,
            String candAlg,
            String currentAlg) {
        if (curr == null) {
            return cand != null;
        }
        if (cand == null) {
            return false;
        }
        boolean candPass = Boolean.TRUE.equals(cand.getAshrae14HourlyPass());
        boolean currPass = Boolean.TRUE.equals(curr.getAshrae14HourlyPass());
        if (candPass != currPass) {
            return candPass;
        }
        boolean candNmbeOk = cand.getNmbePct() != null && Math.abs(cand.getNmbePct()) <= 10.0;
        boolean currNmbeOk = curr.getNmbePct() != null && Math.abs(curr.getNmbePct()) <= 10.0;
        if (candNmbeOk != currNmbeOk) {
            return candNmbeOk;
        }
        double candCv = cand.getCvRmsePct() != null ? cand.getCvRmsePct() : Double.MAX_VALUE;
        double currCv = curr.getCvRmsePct() != null ? curr.getCvRmsePct() : Double.MAX_VALUE;
        if (Math.abs(candCv - currCv) > 1e-4) {
            return candCv < currCv;
        }
        double candNmbe = cand.getNmbePct() != null ? Math.abs(cand.getNmbePct()) : Double.MAX_VALUE;
        double currNmbe = curr.getNmbePct() != null ? Math.abs(curr.getNmbePct()) : Double.MAX_VALUE;
        if (Math.abs(candNmbe - currNmbe) > 1e-4) {
            return candNmbe < currNmbe;
        }
        return candAlg.equalsIgnoreCase(currentAlg);
    }

    private Double round4OrNull(double val) {
        if (Double.isNaN(val) || Double.isInfinite(val)) {
            return null;
        }
        return BigDecimal.valueOf(val).setScale(4, RoundingMode.HALF_UP).doubleValue();
    }

    private double round4Value(double val) {
        if (Double.isNaN(val) || Double.isInfinite(val)) {
            return 0.0;
        }
        return BigDecimal.valueOf(val).setScale(4, RoundingMode.HALF_UP).doubleValue();
    }

    private double round2Value(double val) {
        if (Double.isNaN(val) || Double.isInfinite(val)) {
            return 0.0;
        }
        return BigDecimal.valueOf(val).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private static class EvalRunResult {
        final List<Double> actualAll;
        final List<Double> simAll;
        final List<TimeSeriesValidationResult.HoldoutDayDetail> dayDetails;

        EvalRunResult(List<Double> actualAll, List<Double> simAll, List<TimeSeriesValidationResult.HoldoutDayDetail> dayDetails) {
            this.actualAll = actualAll;
            this.simAll = simAll;
            this.dayDetails = dayDetails;
        }
    }

    private BigDecimal round6(double val) {
        if (Double.isNaN(val) || Double.isInfinite(val)) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf(val).setScale(6, RoundingMode.HALF_UP);
    }

    private static class DailyCurve {
        final LocalDate date;
        final String dayType;
        final String sampleMode;
        final double[] active;
        final double[] reactive;
        final double meanActive;

        DailyCurve(LocalDate date, String dayType, String sampleMode, double[] active, double[] reactive) {
            this.date = date;
            this.dayType = dayType;
            this.sampleMode = sampleMode;
            this.active = active;
            this.reactive = reactive;
            this.meanActive = Arrays.stream(active).average().orElse(0.0);
        }
    }

    private static class WeightedCandidate {
        final DailyCurve curve;
        final long dayDistance;
        double weight;
        double scaleFactor;

        WeightedCandidate(DailyCurve curve, long dayDistance, double weight, double scaleFactor) {
            this.curve = curve;
            this.dayDistance = dayDistance;
            this.weight = weight;
            this.scaleFactor = scaleFactor;
        }
    }

    private static class CandidateSelection {
        final String sourceType;
        final List<WeightedCandidate> candidates;
        final String refSummary;
        final double[] hourlyTransfer;

        CandidateSelection(String sourceType, List<WeightedCandidate> candidates, String refSummary, double[] hourlyTransfer) {
            this.sourceType = sourceType;
            this.candidates = candidates;
            this.refSummary = refSummary;
            this.hourlyTransfer = hourlyTransfer;
        }
    }
}

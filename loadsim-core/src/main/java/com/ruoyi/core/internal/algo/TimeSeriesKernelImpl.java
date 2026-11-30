package com.ruoyi.core.internal.algo;

import com.ruoyi.core.api.dto.TimeSeriesInput;
import com.ruoyi.core.api.dto.TimeSeriesRow;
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

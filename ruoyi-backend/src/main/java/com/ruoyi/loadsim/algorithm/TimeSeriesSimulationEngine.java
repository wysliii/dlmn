package com.ruoyi.loadsim.algorithm;

import com.ruoyi.loadsim.domain.LoadAggregatedData;
import com.ruoyi.loadsim.domain.LoadSimulated8760;
import com.ruoyi.loadsim.domain.SimulationRequestDto;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 电力负荷 8760 小时高级时间序列混合模拟引擎
 * <p>
 * 支持三种核心算法模式：
 * 1. STL_FOURIER_AR（默认推荐）：
 *    STL季节-趋势分解 + 4阶傅里叶日内谐波重构 + 同月同类型高斯核距离加权 + AR(1)跨日零点平滑
 * 2. IDW_WEIGHTED：
 *    同月同类型相近 K 天反距离加权插值 (Inverse Distance Weighting)
 * 3. NEAREST_COPY：
 *    同月同类型相近最近单日负荷直接替代
 * <p>
 * 缺失日期填充原则：
 * - 有数据的日期：严格按照相应日期的实测聚合数据填入 (ORIGINAL)
 * - 无数据的日期：优先在【同月 + 同类型（工作日/非工作日）】中按日期相近度选取有负荷天数进行时序建模替代；
 *   当某月无同类型实测数据时，自动启用【相邻月份同类型日 + 月度季节性度日系数】进行跨月平滑补全。
 */
@Component
public class TimeSeriesSimulationEngine {

    /**
     * 中国典型电力系统月度季节性负荷基准系数（1~12月，迎峰度夏7-8月最高、迎峰度冬12-1月次高、春秋季平缓）
     * 当某月完全无实测数据时，用于跨月同类型日补全的季节性比例缩放
     */
    private static final double[] MONTHLY_SEASONAL_FACTORS = {
        1.06, // 1月 冬季采暖负荷
        0.95, // 2月 春节低谷与初春
        0.92, // 3月 春季温和期
        0.90, // 4月 春季平稳期
        0.96, // 5月 初夏升温
        1.10, // 6月 入夏制冷启动
        1.25, // 7月 迎峰度夏高峰
        1.24, // 8月 迎峰度夏高峰
        1.04, // 9月 初秋回落
        0.91, // 10月 秋季平稳期
        0.96, // 11月 入冬前夕
        1.08  // 12月 迎峰度冬高峰
    };

    /**
     * 执行全年 8760 小时电力负荷时序模拟
     *
     * @param simTaskId     模拟任务ID
     * @param request       模拟参数配置
     * @param knownDayMap   已有聚合负荷数据: LocalDate -> (hourIndex 0..23 -> LoadAggregatedData)
     * @param calendarMap   全年工作日历: LocalDate -> "WORKDAY" | "NON_WORKDAY"
     * @return 完整的 8760 小时模拟负荷列表
     */
    public List<LoadSimulated8760> simulateYear8760(
            Long simTaskId,
            SimulationRequestDto request,
            Map<LocalDate, Map<Integer, LoadAggregatedData>> knownDayMap,
            Map<LocalDate, String> calendarMap) {

        Long projectId = request.getProjectId() != null ? request.getProjectId() : 1L;
        int year = request.getSimYear() != null ? request.getSimYear() : 2026;
        String algorithm = request.getAlgorithmCode() != null ? request.getAlgorithmCode() : "STL_FOURIER_AR";
        int k = (request.getNeighborK() != null && request.getNeighborK() > 0) ? request.getNeighborK() : 3;
        double arRho = (request.getArRho() != null) ? Math.max(0.0, Math.min(0.85, request.getArRho())) : 0.55;
        double noiseSigma = (request.getNoiseSigma() != null) ? Math.max(0.0, Math.min(0.10, request.getNoiseSigma())) : 0.0;
        boolean strict8760 = request.getStrict8760() == null || request.getStrict8760();

        // 1. 预处理完整实测日集合（若某天只有部分小时有数据，先做日内傅里叶/线性补全）
        Map<LocalDate, DailyCurve> completedKnownDays = buildCompletedKnownDays(knownDayMap, calendarMap);
        if (completedKnownDays.isEmpty()) {
            throw new IllegalArgumentException("当前没有任何已汇总的实测负荷数据，请先上传24小时负荷表并执行【同一时刻累加】！");
        }

        // 2. 统计全局的工作日 vs 非工作日小时形态比值（用于同月仅有单一类型日时的辅助校准）
        double[] workdayToNonWorkdayActiveRatio = computeDayTypeHourlyRatio(completedKnownDays);

        // 3. 统计实测数据中 23:00 -> 00:00 的平均自然过渡差值
        double avgMidnightStepActive = computeAverageMidnightStep(completedKnownDays, true);
        double avgMidnightStepReactive = computeAverageMidnightStep(completedKnownDays, false);

        // 4. 遍历目标年份每一天，生成 8760 小时序列
        List<LoadSimulated8760> result8760 = new ArrayList<>(8784);
        LocalDate startDate = LocalDate.of(year, 1, 1);
        LocalDate endDate = LocalDate.of(year, 12, 31);

        int hourOfYear = 1;
        Double prevDayHour23Active = null;
        Double prevDayHour23Reactive = null;

        // 固定随机种子，确保相同参数下模拟可复现
        Random seededRandom = new Random(year * 31L + k * 17L);

        for (LocalDate curDate = startDate; !curDate.isAfter(endDate); curDate = curDate.plusDays(1)) {
            // 若是闰年且开启 strict8760，则满 8760 小时后停止（或跳过 2月29日）
            if (strict8760 && curDate.isLeapYear() && curDate.getMonthValue() == 2 && curDate.getDayOfMonth() == 29) {
                continue;
            }

            String dayType = calendarMap.getOrDefault(curDate, isWeekend(curDate) ? "NON_WORKDAY" : "WORKDAY");
            int month = curDate.getMonthValue();

            // 情形 A：该日期已有实测汇总数据 -> 直接按对应日期数据填入
            if (completedKnownDays.containsKey(curDate)) {
                DailyCurve exactCurve = completedKnownDays.get(curDate);
                for (int h = 0; h < 24; h++) {
                    LoadSimulated8760 row = new LoadSimulated8760();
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
                    row.setActivePower(round6(exactCurve.active[h]));
                    row.setReactivePower(round6(exactCurve.reactive[h]));
                    row.setDataSourceType("ORIGINAL");
                    row.setRefDates(curDate.toString() + " (实测原值 100%)");
                    row.setAlgorithmUsed("ORIGINAL_EXACT");
                    result8760.add(row);
                }
                prevDayHour23Active = exactCurve.active[23];
                prevDayHour23Reactive = exactCurve.reactive[23];
                continue;
            }

            // 情形 B：该日期无实测数据 -> 查找候选参考日并执行高级时间序列模拟
            CandidateSelection selection = selectCandidates(
                    curDate, dayType, k, completedKnownDays, workdayToNonWorkdayActiveRatio);

            double[] simActive = new double[24];
            double[] simReactive = new double[24];

            if ("NEAREST_COPY".equalsIgnoreCase(algorithm)) {
                // 最近单日直接复制（含季节缩放系数）
                WeightedCandidate nearest = selection.candidates.get(0);
                for (int h = 0; h < 24; h++) {
                    simActive[h] = nearest.curve.active[h] * nearest.scaleFactor;
                    simReactive[h] = nearest.curve.reactive[h] * nearest.scaleFactor;
                }
            } else if ("IDW_WEIGHTED".equalsIgnoreCase(algorithm)) {
                // 反距离加权插值 (IDW)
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
                // 默认高级算法：STL_FOURIER_AR
                // 1) STL 趋势项 T(d*) + 日内归一化形态项 S(h) 合成
                synthesizeStlFourierCurve(selection.candidates, simActive, simReactive);

                // 2) AR(1) 跨日零点边界连续性平滑 (23:00 -> 00:00)
                if (prevDayHour23Active != null && arRho > 0.001) {
                    double expectedHour0P = prevDayHour23Active + avgMidnightStepActive;
                    double deltaP = expectedHour0P - simActive[0];
                    double meanP = Arrays.stream(simActive).average().orElse(0.5);
                    // 限制最大边界修正幅度不超过日均负荷的 ±22%，防止异常拉伸
                    double maxClampP = Math.abs(meanP) * 0.22;
                    deltaP = Math.max(-maxClampP, Math.min(maxClampP, deltaP));

                    double expectedHour0Q = (prevDayHour23Reactive != null ? prevDayHour23Reactive : simReactive[0]) + avgMidnightStepReactive;
                    double deltaQ = expectedHour0Q - simReactive[0];
                    double meanQ = Arrays.stream(simReactive).map(Math::abs).average().orElse(0.05);
                    double maxClampQ = Math.max(0.01, meanQ * 0.25);
                    deltaQ = Math.max(-maxClampQ, Math.min(maxClampQ, deltaQ));

                    // 在凌晨 00:00 ~ 05:00 按 AR(1) 指数衰减平滑过渡
                    for (int h = 0; h < 6; h++) {
                        double decay = Math.pow(arRho, h + 1);
                        simActive[h] = Math.max(0.0, simActive[h] + deltaP * decay);
                        simReactive[h] = simReactive[h] + deltaQ * decay;
                    }
                }

                // 3) 可选受控同方差微扰注入（模拟真实电表高频微幅波动）
                if (noiseSigma > 0.0001) {
                    for (int h = 0; h < 24; h++) {
                        double eps = seededRandom.nextGaussian() * noiseSigma;
                        simActive[h] = Math.max(0.0, simActive[h] * (1.0 + eps));
                        simReactive[h] = simReactive[h] * (1.0 + eps * 0.8);
                    }
                }
            }

            // 写入当日 24 小时模拟记录
            for (int h = 0; h < 24; h++) {
                LoadSimulated8760 row = new LoadSimulated8760();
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

    /**
     * STL 时序分解 + 4阶傅里叶日内谐波 + 高斯距离加权融合
     * 将每条候选日曲线分解为：
     * - 日均趋势水平 Trend T_i
     * - 4阶傅里叶平滑日内谐波分量 F_i(h) (周期 24h, 12h, 8h, 6h)
     * - 表计特征残差项 R_i(h) (保留如 09:00 负无功、尖峰时刻等物理特征)
     */
    private void synthesizeStlFourierCurve(
            List<WeightedCandidate> candidates,
            double[] outActive,
            double[] outReactive) {

        // 1. 计算目标日加权趋势水平 T(d*)
        double targetMeanActive = 0.0;
        for (WeightedCandidate wc : candidates) {
            targetMeanActive += wc.weight * wc.curve.meanActive * wc.scaleFactor;
        }
        if (targetMeanActive <= 1e-9) {
            targetMeanActive = 1e-6;
        }

        // 2. 合成归一化日内形态轮廓 s(h) 与无功功率序列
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

        // 3. 对合成曲线提取 4 阶离散傅里叶谐波 (DFT Harmonics m=1..4)
        double[] fourierSmoothP = computeFourierHarmonicCurve(rawProfileP, 4);

        // 4. STL 重构：85% 实测局部形态与残差 + 15% 傅里叶谐波包络平滑
        // 既消除多日拼接时的锯齿噪声，又忠实保留实测尖峰与功率因数特征
        double blendAlpha = candidates.size() > 1 ? 0.85 : 1.0;
        for (int h = 0; h < 24; h++) {
            outActive[h] = Math.max(0.0, blendAlpha * rawProfileP[h] + (1.0 - blendAlpha) * fourierSmoothP[h]);
            outReactive[h] = rawProfileQ[h];
        }
    }

    /**
     * 计算 24 小时序列的前 M 阶离散傅里叶谐波重构曲线
     * f(h) = a0 + sum_{m=1..M} [ a_m cos(2*pi*m*h/24) + b_m sin(2*pi*m*h/24) ]
     */
    public double[] computeFourierHarmonicCurve(double[] series24, int maxOrder) {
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

    /**
     * 严格遵循业务规则选取参考候选日：
     * 优先级1：同月 + 同日类型（工作日/非工作日） + 日期距离最近的前 K 天
     * 优先级2：相邻月份 + 同日类型（工作日/非工作日） + 日期距离最近的前 K 天（乘以月度季节性比例系数）
     * 优先级3：全局最近有负荷日 + 日类型转换系数与季节性比例系数
     */
    private CandidateSelection selectCandidates(
            LocalDate targetDate,
            String targetDayType,
            int k,
            Map<LocalDate, DailyCurve> completedKnownDays,
            double[] workdayToNonWorkdayRatio) {

        int targetMonth = targetDate.getMonthValue();

        // 1. 检索【同月 + 同类型】候选日
        List<DailyCurve> sameMonthSameType = completedKnownDays.values().stream()
                .filter(c -> c.date.getMonthValue() == targetMonth && targetDayType.equals(c.dayType))
                .sorted(Comparator.comparingLong(c -> Math.abs(ChronoUnit.DAYS.between(c.date, targetDate))))
                .limit(k)
                .collect(Collectors.toList());

        if (!sameMonthSameType.isEmpty()) {
            List<WeightedCandidate> weighted = buildGaussianWeightedCandidates(targetDate, sameMonthSameType, false, workdayToNonWorkdayRatio);
            String summary = formatCandidateSummary(weighted, "同月同类型");
            return new CandidateSelection("SAME_MONTH_SIM", weighted, summary);
        }

        // 2. 若同月无相同类型日，但同月有另一类型日，且同时也可参考相邻月同类型日：
        // 优先查找【同日类型】距离最近的有负荷日期（跨月同类型 + 季节性系数修正）
        List<DailyCurve> crossMonthSameType = completedKnownDays.values().stream()
                .filter(c -> targetDayType.equals(c.dayType))
                .sorted(Comparator.comparingLong(c -> Math.abs(ChronoUnit.DAYS.between(c.date, targetDate))))
                .limit(k)
                .collect(Collectors.toList());

        if (!crossMonthSameType.isEmpty()) {
            List<WeightedCandidate> weighted = buildGaussianWeightedCandidates(targetDate, crossMonthSameType, true, workdayToNonWorkdayRatio);
            String summary = formatCandidateSummary(weighted, "跨月同类型季节修正");
            return new CandidateSelection("ADJACENT_MONTH_FALLBACK", weighted, summary);
        }

        // 3. 极端兜底：所有实测数据均为另一种日类型（如全库只有工作日数据，需模拟非工作日）
        List<DailyCurve> fallbackAll = completedKnownDays.values().stream()
                .sorted(Comparator.comparingLong(c -> {
                    long sameMonthBonus = (c.date.getMonthValue() == targetMonth) ? 0L : 100L;
                    return sameMonthBonus + Math.abs(ChronoUnit.DAYS.between(c.date, targetDate));
                }))
                .limit(k)
                .collect(Collectors.toList());

        List<WeightedCandidate> weighted = buildGaussianWeightedCandidates(targetDate, fallbackAll, true, workdayToNonWorkdayRatio);
        // 附加工作日/非工作日典型转换系数
        double typeTransferFactor = "NON_WORKDAY".equals(targetDayType) ? 0.86 : 1.15;
        for (WeightedCandidate wc : weighted) {
            wc.scaleFactor *= typeTransferFactor;
        }
        String summary = formatCandidateSummary(weighted, "同月/邻月日类型转换兜底");
        return new CandidateSelection("ADJACENT_MONTH_FALLBACK", weighted, summary);
    }

    /**
     * 计算高斯距离衰减核权重 (Gaussian Kernel + Inverse Distance Hybrid)
     */
    private List<WeightedCandidate> buildGaussianWeightedCandidates(
            LocalDate targetDate,
            List<DailyCurve> selected,
            boolean applySeasonalFactor,
            double[] workdayToNonWorkdayRatio) {

        List<WeightedCandidate> list = new ArrayList<>(selected.size());
        double weightSum = 0.0;
        int targetMonth = targetDate.getMonthValue();

        // 自适应带宽 sigma：同月一般 7 天，跨月按最短距离自适应
        long minDist = Math.max(1L, Math.abs(ChronoUnit.DAYS.between(selected.get(0).date, targetDate)));
        double sigma = Math.max(4.5, minDist * 1.25);

        for (DailyCurve curve : selected) {
            long dist = Math.max(1L, Math.abs(ChronoUnit.DAYS.between(curve.date, targetDate)));
            // 高斯核与反距离混合权重，确保最近日期权重占主导且平滑衰减
            double gaussianW = Math.exp(-(dist * dist) / (2.0 * sigma * sigma));
            double idwW = 1.0 / Math.pow(dist, 1.35);
            double w = 0.6 * gaussianW + 0.4 * idwW;

            double scale = 1.0;
            if (applySeasonalFactor && curve.date.getMonthValue() != targetMonth) {
                double targetSeason = MONTHLY_SEASONAL_FACTORS[targetMonth - 1];
                double sourceSeason = MONTHLY_SEASONAL_FACTORS[curve.date.getMonthValue() - 1];
                scale = targetSeason / sourceSeason;
            }

            WeightedCandidate wc = new WeightedCandidate(curve, dist, w, scale);
            list.add(wc);
            weightSum += w;
        }

        // 归一化权重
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

    /**
     * 将已知日期的小时映射转换为完整24小时数组（若某天缺失个别小时则做线性内插补全）
     */
    private Map<LocalDate, DailyCurve> buildCompletedKnownDays(
            Map<LocalDate, Map<Integer, LoadAggregatedData>> knownDayMap,
            Map<LocalDate, String> calendarMap) {

        Map<LocalDate, DailyCurve> result = new TreeMap<>();
        for (Map.Entry<LocalDate, Map<Integer, LoadAggregatedData>> entry : knownDayMap.entrySet()) {
            LocalDate date = entry.getKey();
            Map<Integer, LoadAggregatedData> hourMap = entry.getValue();
            if (hourMap == null || hourMap.isEmpty()) {
                continue;
            }

            double[] p = new double[24];
            double[] q = new double[24];
            boolean[] present = new boolean[24];
            String sampleMode = "表计采样";

            for (int h = 0; h < 24; h++) {
                LoadAggregatedData cell = hourMap.get(h);
                if (cell != null && cell.getTotalActivePower() != null) {
                    p[h] = cell.getTotalActivePower().doubleValue();
                    q[h] = cell.getTotalReactivePower() != null ? cell.getTotalReactivePower().doubleValue() : 0.0;
                    present[h] = true;
                    if (cell.getSampleMode() != null) {
                        sampleMode = cell.getSampleMode();
                    }
                }
            }

            // 对当日可能缺失的个别小时进行环形线性插值补齐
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

    private double[] computeDayTypeHourlyRatio(Map<LocalDate, DailyCurve> knownDays) {
        double[] ratio = new double[24];
        Arrays.fill(ratio, 0.88);
        List<DailyCurve> workdays = knownDays.values().stream()
                .filter(c -> "WORKDAY".equals(c.dayType)).collect(Collectors.toList());
        List<DailyCurve> nonWorkdays = knownDays.values().stream()
                .filter(c -> "NON_WORKDAY".equals(c.dayType)).collect(Collectors.toList());
        if (!workdays.isEmpty() && !nonWorkdays.isEmpty()) {
            for (int h = 0; h < 24; h++) {
                final int hour = h;
                double wAvg = workdays.stream().mapToDouble(c -> c.active[hour]).average().orElse(1.0);
                double nwAvg = nonWorkdays.stream().mapToDouble(c -> c.active[hour]).average().orElse(0.88);
                if (wAvg > 1e-6) {
                    ratio[h] = Math.max(0.5, Math.min(1.5, nwAvg / wAvg));
                }
            }
        }
        return ratio;
    }

    private double computeAverageMidnightStep(Map<LocalDate, DailyCurve> knownDays, boolean active) {
        double sumDiff = 0.0;
        int count = 0;
        for (DailyCurve c : knownDays.values()) {
            double h23 = active ? c.active[23] : c.reactive[23];
            double h00 = active ? c.active[0] : c.reactive[0];
            sumDiff += (h00 - h23);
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

        CandidateSelection(String sourceType, List<WeightedCandidate> candidates, String refSummary) {
            this.sourceType = sourceType;
            this.candidates = candidates;
            this.refSummary = refSummary;
        }
    }
}

package com.ruoyi.loadsim.algorithm;

import com.ruoyi.loadsim.domain.LoadAggregatedData;
import com.ruoyi.loadsim.domain.LoadSimulated8760;
import com.ruoyi.loadsim.domain.SimulationRequestDto;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 电力负荷 8760 小时高级时间序列混合模拟引擎
 * <p>
 * 支持三种核心算法模式：
 * 1. STL_FOURIER_AR（默认推荐）：
 *    日均趋势分离 + 4阶傅里叶日内谐波重构 + 同月同类型高斯核距离加权(含离群阻尼) + AR(1)跨日零点平滑
 * 2. IDW_WEIGHTED：
 *    同月同类型相近 K 天反距离加权插值 (Inverse Distance Weighting)
 * 3. NEAREST_COPY：
 *    同月同类型相近最近单日负荷直接替代
 * <p>
 * 缺失与异常日填充原则：
 * - 已标为异常剔除 (ABNORMAL_EXCLUDED) 的日期不参与参考池，也不直接照搬，由时序模型自动重构补全
 * - 正常实测日期：严格按照相应日期的实测聚合数据填入 (ORIGINAL)
 * - 缺失或被剔除日期：优先在【同月(含跨年同月) + 同类型（工作日/非工作日/寒暑假）】中按日期相近度选取干净实测日建模替代；
 *   当某月无同类型实测数据时，自动启用【跨月同类型日 + 项目实测自适应月度季节系数】进行平滑补全。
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

    /** 北方采暖场景双峰季节系数（冬季电采暖 11-3月高峰 + 夏季制冷 7-8月次峰） */
    private static final double[] NORTH_HEATING_SEASONAL_FACTORS = {
        1.32, 1.22, 1.08, 0.92, 0.88, 1.02, 1.18, 1.16, 0.94, 0.95, 1.15, 1.30
    };

    /** 24小时全天候连续运行场景季节系数（如医院：全年基荷稳定，冬夏空调小幅抬升） */
    private static final double[] HOSPITAL_24H_SEASONAL_FACTORS = {
        1.05, 1.00, 0.96, 0.95, 0.98, 1.06, 1.12, 1.11, 1.00, 0.96, 1.01, 1.06
    };

    private double[] getSeasonalBaseline(String sceneType) {
        if ("NORTH_HEATING".equals(sceneType)) {
            return NORTH_HEATING_SEASONAL_FACTORS;
        }
        if ("HOSPITAL_24H".equals(sceneType)) {
            return HOSPITAL_24H_SEASONAL_FACTORS;
        }
        return MONTHLY_SEASONAL_FACTORS;
    }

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
        String sceneType = (request.getSceneType() != null && !request.getSceneType().trim().isEmpty())
                ? request.getSceneType().trim().toUpperCase() : "GENERAL";
        int k = (request.getNeighborK() != null && request.getNeighborK() > 0) ? request.getNeighborK() : 3;
        double arRho = (request.getArRho() != null) ? Math.max(0.0, Math.min(0.85, request.getArRho())) : 0.55;
        double noiseSigma = (request.getNoiseSigma() != null) ? Math.max(0.0, Math.min(0.10, request.getNoiseSigma())) : 0.0;
        boolean strict8760 = request.getStrict8760() == null || request.getStrict8760();

        // 1. 预处理完整干净实测日集合（自动过滤 ABNORMAL_EXCLUDED 异常剔除日；若某天只有部分小时有数据，先做日内线性补全）
        Map<LocalDate, DailyCurve> completedKnownDays = buildCompletedKnownDays(knownDayMap, calendarMap);
        if (completedKnownDays.isEmpty()) {
            throw new IllegalArgumentException("当前没有任何可用的干净实测负荷数据（或所有日期均被标为异常剔除），请先导入数据或保留有效日期！");
        }

        // 2. 基于项目自身干净实测数据与场景画像计算：工作日/非工作日24小时比值 与 月度自适应季节系数
        double[] workdayToNonWorkdayActiveRatio = computeDayTypeHourlyRatio(completedKnownDays, sceneType);
        double[] projectSeasonalFactors = computeProjectSeasonalFactors(completedKnownDays, sceneType);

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

            // 情形 A：该日期已有实测汇总数据或手动录入数据 -> 直接按对应日期数据填入
            if (completedKnownDays.containsKey(curDate)) {
                DailyCurve exactCurve = completedKnownDays.get(curDate);
                boolean isManual = "手工录入".equals(exactCurve.sampleMode) || "手动录入".equals(exactCurve.sampleMode);
                for (int h = 0; h < 24; h++) {
                    LoadSimulated8760 row = new LoadSimulated8760();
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

            // 情形 B：该日期无实测数据（或已被标为异常剔除） -> 查找候选参考日并执行高级时间序列模拟
            CandidateSelection selection = selectCandidates(
                    curDate, dayType, sceneType, k, completedKnownDays, workdayToNonWorkdayActiveRatio, projectSeasonalFactors);

            double[] simActive = new double[24];
            double[] simReactive = new double[24];
            boolean isStl = !"NEAREST_COPY".equalsIgnoreCase(algorithm) && !"IDW_WEIGHTED".equalsIgnoreCase(algorithm);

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
                // 1) STL 趋势项 T(d*) + 日内归一化形态项 S(h) 合成（结合场景切换谐波阶数与混成权重）
                synthesizeStlFourierCurve(selection.candidates, sceneType, simActive, simReactive);
            }

            // 若触发极端日类型转换兜底，应用 24 小时逐时形态比例向量
            if (selection.hourlyTransfer != null) {
                for (int h = 0; h < 24; h++) {
                    simActive[h] = Math.max(0.0, simActive[h] * selection.hourlyTransfer[h]);
                    simReactive[h] = simReactive[h] * selection.hourlyTransfer[h];
                }
            }

            if (isStl) {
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
            String sceneType,
            double[] outActive,
            double[] outReactive) {

        // 0. 当候选日 >= 3 天时，对日均负荷偏离中位数 > 50% 的离群候选日做阻尼降权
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

        // 3. 对合成曲线提取离散傅里叶谐波（办公/学校上下班及上下课陡变场景升级为8阶以减轻Gibbs前置振铃）
        boolean sharpStepScene = "OFFICE".equals(sceneType) || "SCHOOL".equals(sceneType);
        int fourierOrder = sharpStepScene ? 8 : 4;
        double[] fourierSmoothP = computeFourierHarmonicCurve(rawProfileP, fourierOrder);

        // 4. STL 重构：陡变场景 92% 实测局部形态 + 8% 谐波平滑，常规场景 85%/15%
        double blendAlpha = candidates.size() > 1 ? (sharpStepScene ? 0.92 : 0.85) : 1.0;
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
            String sceneType,
            int k,
            Map<LocalDate, DailyCurve> completedKnownDays,
            double[] workdayToNonWorkdayRatio,
            double[] projectSeasonalFactors) {

        int targetMonth = targetDate.getMonthValue();
        String matchType = targetDayType;

        // 1. 检索【同月(含跨年同月) + 同类型】候选日（使用年内气候相位循环距离，避免12月误匹配10月）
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

        // 2A. 优先跨月查找严格同类型日（例如 2 月寒假优先复用 7 月已测 VACATION 假期曲线）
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

        // 2B. 若目标为寒暑假/放假且全年无实测 VACATION 日，则退化为非工作日并施加假期基荷折减系数 (学校 0.55)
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

        // 3. 极端兜底：所有实测数据均为另一种日类型，使用 24 小时逐时日类型比例向量进行形态转换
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

    /**
     * 计算年内气候相位循环距离（保证 12 月末优先匹配 1 月冬寒期，而非 10 月秋凉期）
     */
    private long circularSeasonDistance(LocalDate d1, LocalDate d2) {
        int doy1 = Math.min(365, d1.getDayOfYear());
        int doy2 = Math.min(365, d2.getDayOfYear());
        int rawDiff = Math.abs(doy1 - doy2);
        int cyclicDiff = Math.min(rawDiff, 365 - rawDiff);
        long yearPenalty = (d1.getYear() == d2.getYear()) ? 0L : 2L;
        return Math.max(1L, cyclicDiff + yearPenalty);
    }

    /**
     * 计算高斯距离衰减核权重 (Gaussian Kernel + Inverse Distance Hybrid)
     */
    private List<WeightedCandidate> buildGaussianWeightedCandidates(
            LocalDate targetDate,
            List<DailyCurve> selected,
            boolean applySeasonalFactor,
            double[] projectSeasonalFactors) {

        List<WeightedCandidate> list = new ArrayList<>(selected.size());
        double weightSum = 0.0;
        int targetMonth = targetDate.getMonthValue();

        // 自适应带宽 sigma：同月一般 7 天，跨月按最短气候距离自适应
        long minDist = circularSeasonDistance(selected.get(0).date, targetDate);
        double sigma = Math.max(4.5, minDist * 1.25);

        for (DailyCurve curve : selected) {
            long dist = circularSeasonDistance(curve.date, targetDate);
            // 高斯核与反距离混合权重，确保最近气候相位日期权重占主导且平滑衰减
            double gaussianW = Math.exp(-(dist * dist) / (2.0 * sigma * sigma));
            double idwW = 1.0 / Math.pow(dist, 1.35);
            double w = 0.6 * gaussianW + 0.4 * idwW;

            double scale = 1.0;
            if (applySeasonalFactor && curve.date.getMonthValue() != targetMonth) {
                double targetSeason = projectSeasonalFactors[targetMonth - 1];
                double sourceSeason = projectSeasonalFactors[curve.date.getMonthValue() - 1];
                if (sourceSeason > 1e-6) {
                    // 放宽跨季缩放区间至 [0.45, 2.20]，贴合冬季供暖与夏季制冷的真实冬夏差
                    scale = Math.max(0.45, Math.min(2.20, targetSeason / sourceSeason));
                }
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

            // 已被标为异常剔除 (ABNORMAL_EXCLUDED) 的日期不进入参考池，不直接填入 8760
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

    /**
     * 基于项目自身干净实测数据计算 1~12 月自适应季节系数（优先仅用工作日计算以消除周末占比不均的偏差；
     * 无实测月份按基准季节系数与已测月份基准均值对齐，避免跨月缩放跳变）
     */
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
        // 计算已实测月份在对应场景季节曲线中的平均基准，使未实测月份与已实测月份保持同一归一化尺度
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

    /**
     * 统计连续相邻实测日 (d-1 的 23:00 -> d 的 00:00) 的跨午夜真实跃变差值
     */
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

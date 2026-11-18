package com.ruoyi.loadsim.rooftoppv.service;

import com.ruoyi.loadsim.rooftoppv.domain.*;
import com.ruoyi.loadsim.rooftoppv.domain.RooftopPvEvalRequest.ModuleSlot;
import com.ruoyi.loadsim.rooftoppv.domain.RooftopPvEvalResponse.CadLayoutData;
import com.ruoyi.loadsim.rooftoppv.domain.RooftopPvEvalResponse.CadModulePlacement;
import com.ruoyi.loadsim.rooftoppv.domain.RooftopPvEvalResponse.CalculationStep;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/**
 * 混凝土屋面光伏容量简要评估引擎（严格遵循工程图纸 6 步排布与消纳校核规范）
 */
@Service
public class RooftopPvCapacityEvaluatorService {

    private static final BigDecimal MIN_PARAPET_M = new BigDecimal("0.8");
    private static final BigDecimal TWO = new BigDecimal("2");
    private static final BigDecimal THOUSAND = new BigDecimal("1000");
    private static final int METER_SCALE = 4;
    private static final int KW_SCALE = 4;

    private final LoadConsumptionCalculator loadConsumptionCalculator;

    public RooftopPvCapacityEvaluatorService() {
        this.loadConsumptionCalculator = new LoadConsumptionCalculator();
    }

    @Autowired
    public RooftopPvCapacityEvaluatorService(LoadConsumptionCalculator loadConsumptionCalculator) {
        this.loadConsumptionCalculator = loadConsumptionCalculator;
    }

    /**
     * 执行混凝土屋面光伏容量 6 步评估
     */
    public RooftopPvEvalResponse evaluate(RooftopPvEvalRequest input) {
        RooftopPvEvalRequest req = (input != null) ? input : new RooftopPvEvalRequest();

        // ==================== Step 1: 参数归一化与工程安全校验 ====================
        BigDecimal roofLengthEw = requirePositive(req.getRoofLengthEw(), "屋顶东西向长度 roofLengthEw");
        BigDecimal roofWidthNs = requirePositive(req.getRoofWidthNs(), "屋顶南北向宽度 roofWidthNs");

        BigDecimal baseParapet = requireAtLeast(req.getParapetDistance(), MIN_PARAPET_M, "组件距女儿墙最小边距 parapetDistance");
        BigDecimal parapetEw = req.getParapetDistanceEw() != null
                ? requireAtLeast(req.getParapetDistanceEw(), MIN_PARAPET_M, "东西向女儿墙边距 parapetDistanceEw")
                : baseParapet;
        BigDecimal parapetNs = req.getParapetDistanceNs() != null
                ? requireAtLeast(req.getParapetDistanceNs(), MIN_PARAPET_M, "南北向女儿墙边距 parapetDistanceNs")
                : baseParapet;

        BigDecimal moduleActualLength = requirePositive(req.getModuleActualLength(), "组件实际长度 moduleActualLength");
        BigDecimal moduleWidthEw = requirePositive(req.getModuleWidthEw(), "组件宽度 moduleWidthEw");
        BigDecimal moduleGapEw = requireNonNegative(req.getModuleGapEw(), "东西向组件间距 moduleGapEw");
        BigDecimal rowSpacingNs = requireNonNegative(req.getRowSpacingNs(), "南北向前后排净行间距 rowSpacingNs");
        BigDecimal moduleRatedPowerW = requirePositive(req.getModuleRatedPowerW(), "单块组件额定功率 moduleRatedPowerW");

        ProjResult projResult = resolveModuleProjection(req, moduleActualLength);
        BigDecimal moduleProjLengthNs = projResult.projLengthM;
        BigDecimal effectiveTiltDeg = projResult.tiltAngleDeg;

        // ==================== Step 2: 东西方向单行组件数量计算 (colsPerRow) ====================
        BigDecimal availEw = roofLengthEw.subtract(TWO.multiply(parapetEw));
        int colsPerRow;
        if (availEw.compareTo(moduleWidthEw) < 0) {
            colsPerRow = 0;
        } else {
            BigDecimal pitchEw = moduleWidthEw.add(moduleGapEw);
            colsPerRow = availEw.divideToIntegralValue(pitchEw).intValueExact();
        }
        BigDecimal arrayWidthEw = colsPerRow > 0
                ? moduleWidthEw.multiply(BigDecimal.valueOf(colsPerRow))
                        .add(moduleGapEw.multiply(BigDecimal.valueOf(Math.max(0, colsPerRow - 1))))
                : BigDecimal.ZERO;
        BigDecimal eastWestRemainDistanceM = roofLengthEw.subtract(parapetEw.add(arrayWidthEw));
        BigDecimal eastWestSpareBeyondParapetM = eastWestRemainDistanceM.subtract(parapetEw);

        // ==================== Step 3: 南北方向可布置组件行数评估 (rowCount) ====================
        BigDecimal availNs = roofWidthNs.subtract(TWO.multiply(parapetNs));
        int rowCount;
        if (availNs.compareTo(moduleProjLengthNs) < 0) {
            rowCount = 0;
        } else {
            BigDecimal pitchNs = moduleProjLengthNs.add(rowSpacingNs);
            rowCount = availNs.add(rowSpacingNs).divideToIntegralValue(pitchNs).intValueExact();
        }
        BigDecimal arrayHeightNs = rowCount > 0
                ? moduleProjLengthNs.multiply(BigDecimal.valueOf(rowCount))
                        .add(rowSpacingNs.multiply(BigDecimal.valueOf(Math.max(0, rowCount - 1))))
                : BigDecimal.ZERO;
        BigDecimal northRemainDistanceM = roofWidthNs.subtract(parapetNs.add(arrayHeightNs));
        BigDecimal northSpareBeyondParapetM = northRemainDistanceM.subtract(parapetNs);

        // ==================== Step 4: 屋面排风扇、空调等障碍物避让核减 ====================
        int theoreticalModuleCount = colsPerRow * rowCount;
        int manualDeduction = req.getObstacleDeductionCount() != null ? req.getObstacleDeductionCount() : 0;
        if (manualDeduction < 0) {
            throw new IllegalArgumentException("障碍物直接核减块数 obstacleDeductionCount 不能为负数");
        }

        Map<String, ModuleSlot> uniqueValidSlots = new LinkedHashMap<>();
        if (req.getDisabledSlots() != null) {
            for (ModuleSlot slot : req.getDisabledSlots()) {
                if (slot == null || slot.getRowIndex() == null || slot.getColIndex() == null) {
                    continue;
                }
                int r = slot.getRowIndex();
                int c = slot.getColIndex();
                if (r < 0 || c < 0) {
                    throw new IllegalArgumentException("障碍物坐标索引 (rowIndex, colIndex) 不能为负数");
                }
                if (r < rowCount && c < colsPerRow) {
                    String key = r + ":" + c;
                    uniqueValidSlots.putIfAbsent(key, new ModuleSlot(r, c, slot.getObstacleType()));
                }
            }
        }
        int disabledSlotCount = uniqueValidSlots.size();
        int totalDeduction = manualDeduction + disabledSlotCount;
        int physicalModuleCount = Math.max(0, theoreticalModuleCount - totalDeduction);

        // ==================== Step 5: 屋面物理最大装机容量计算 (physicalCapacityKw) ====================
        BigDecimal physicalCapacityKw = BigDecimal.valueOf(physicalModuleCount)
                .multiply(moduleRatedPowerW)
                .divide(THOUSAND, KW_SCALE, RoundingMode.HALF_UP);

        // ==================== Step 6: 消纳角度约束校核 (consumptionConstraint) ====================
        BuildingConsumptionType consumptionType = req.getBuildingConsumptionType() != null
                ? req.getBuildingConsumptionType()
                : BuildingConsumptionType.NONE;

        LoadConsumptionCalculator.LoadCalculationOutcome loadOutcome =
                loadConsumptionCalculator.calculateLimitFromRequest(req);
        BigDecimal consumptionLimitKw = loadOutcome.getLimitKw();

        BigDecimal allowedCapacityKw;
        Integer maxModulesByConsumption;
        int recommendedModuleCount;
        LimitingFactor limitingFactor;

        if (consumptionType == BuildingConsumptionType.NONE || consumptionLimitKw == null) {
            allowedCapacityKw = physicalCapacityKw;
            maxModulesByConsumption = null;
            recommendedModuleCount = physicalModuleCount;
            limitingFactor = LimitingFactor.ROOF_AREA_LIMITED;
        } else {
            allowedCapacityKw = physicalCapacityKw.min(consumptionLimitKw);
            maxModulesByConsumption = consumptionLimitKw
                    .multiply(THOUSAND)
                    .divideToIntegralValue(moduleRatedPowerW)
                    .intValueExact();
            recommendedModuleCount = Math.min(physicalModuleCount, maxModulesByConsumption);
            limitingFactor = (consumptionLimitKw.compareTo(physicalCapacityKw) < 0)
                    ? LimitingFactor.LOAD_CONSUMPTION_LIMITED
                    : LimitingFactor.ROOF_AREA_LIMITED;
        }

        BigDecimal recommendedCapacityKw = BigDecimal.valueOf(recommendedModuleCount)
                .multiply(moduleRatedPowerW)
                .divide(THOUSAND, KW_SCALE, RoundingMode.HALF_UP);

        // ==================== 组装响应 DTO 与分步推导公式 ====================
        RooftopPvEvalResponse resp = new RooftopPvEvalResponse();
        resp.setRoofLengthEwM(scaleMeter(roofLengthEw));
        resp.setRoofWidthNsM(scaleMeter(roofWidthNs));
        resp.setParapetDistanceEwM(scaleMeter(parapetEw));
        resp.setParapetDistanceNsM(scaleMeter(parapetNs));
        resp.setModuleActualLengthM(scaleMeter(moduleActualLength));
        resp.setModuleProjLengthNsM(scaleMeter(moduleProjLengthNs));
        resp.setEffectiveTiltAngleDeg(effectiveTiltDeg);
        resp.setModuleWidthEwM(scaleMeter(moduleWidthEw));
        resp.setModuleGapEwM(scaleMeter(moduleGapEw));
        resp.setRowSpacingNsM(scaleMeter(rowSpacingNs));
        resp.setModuleRatedPowerW(moduleRatedPowerW.stripTrailingZeros().scale() < 0
                ? moduleRatedPowerW.setScale(1, RoundingMode.HALF_UP)
                : moduleRatedPowerW);

        resp.setColsPerRow(colsPerRow);
        resp.setRowCount(rowCount);
        resp.setTheoreticalModuleCount(theoreticalModuleCount);
        resp.setManualObstacleDeductionCount(manualDeduction);
        resp.setDisabledSlotCount(disabledSlotCount);
        resp.setObstacleDeductionCount(totalDeduction);
        resp.setPhysicalModuleCount(physicalModuleCount);
        resp.setPhysicalCapacityKw(normalizeKw(physicalCapacityKw));

        resp.setNorthRemainDistanceM(scaleMeter(northRemainDistanceM));
        resp.setNorthSpareBeyondParapetM(scaleMeter(northSpareBeyondParapetM));
        resp.setEastWestRemainDistanceM(scaleMeter(eastWestRemainDistanceM));
        resp.setEastWestSpareBeyondParapetM(scaleMeter(eastWestSpareBeyondParapetM));

        resp.setBuildingConsumptionType(consumptionType);
        resp.setConsumptionConstraintLabel(consumptionType.getDisplayName());
        resp.setLoadDataMode(req.getLoadDataMode() != null ? req.getLoadDataMode().name() : "MANUAL");
        resp.setConsumptionLimitKw(consumptionLimitKw != null ? normalizeKw(consumptionLimitKw) : null);
        resp.setAllowedCapacityKw(normalizeKw(allowedCapacityKw));
        resp.setMaxModulesByConsumption(maxModulesByConsumption);
        resp.setRecommendedModuleCount(recommendedModuleCount);
        resp.setRecommendedCapacityKw(normalizeKw(recommendedCapacityKw));
        resp.setLimitingFactor(limitingFactor);
        resp.setLimitingFactorLabel(limitingFactor.getDisplayName());
        resp.setLoadConsumptionStats(loadOutcome.getStats());

        List<CalculationStep> steps = buildCalculationSteps(
                req, resp, projResult.computedByTilt, availEw, availNs, uniqueValidSlots.size(), manualDeduction);
        resp.setCalculationSteps(steps);
        List<String> stepTexts = new ArrayList<>(steps.size());
        for (CalculationStep st : steps) {
            stepTexts.add("步骤" + st.getStepNo() + "【" + st.getTitle() + "】" + st.getSubstitution() + " => " + st.getResultText());
        }
        resp.setCalculationStepTexts(stepTexts);

        resp.setCadLayout(buildCadLayout(
                roofLengthEw, roofWidthNs, parapetEw, parapetNs,
                moduleWidthEw, moduleProjLengthNs, moduleGapEw, rowSpacingNs,
                northRemainDistanceM, eastWestRemainDistanceM, arrayWidthEw, arrayHeightNs,
                rowCount, colsPerRow, uniqueValidSlots, recommendedModuleCount
        ));

        return resp;
    }

    private ProjResult resolveModuleProjection(RooftopPvEvalRequest req, BigDecimal moduleActualLength) {
        boolean useTilt = Boolean.TRUE.equals(req.getCalcProjByTilt())
                || (req.getTiltAngleDeg() != null && !req.isModuleProjLengthExplicitlySet());

        if (useTilt && req.getTiltAngleDeg() != null) {
            BigDecimal tilt = req.getTiltAngleDeg();
            if (tilt.compareTo(BigDecimal.ZERO) < 0 || tilt.compareTo(new BigDecimal("90")) >= 0) {
                throw new IllegalArgumentException("组件倾角 θ 必须在 [0°, 90°) 范围内");
            }
            double rad = Math.toRadians(tilt.doubleValue());
            double cosVal = Math.cos(rad);
            BigDecimal proj = moduleActualLength.multiply(BigDecimal.valueOf(cosVal))
                    .setScale(METER_SCALE, RoundingMode.HALF_UP);
            if (proj.compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalArgumentException("计算得到的组件投影长度必须大于 0 m");
            }
            return new ProjResult(proj, tilt.setScale(2, RoundingMode.HALF_UP), true);
        }

        if (req.getModuleProjLengthNs() == null || req.getModuleProjLengthNs().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("组件南北向水平投影长度 moduleProjLengthNs 必须大于 0 m");
        }
        BigDecimal proj = req.getModuleProjLengthNs();
        BigDecimal inferredTilt = null;
        if (proj.compareTo(moduleActualLength) <= 0) {
            double ratio = Math.min(1.0, Math.max(-1.0, proj.doubleValue() / moduleActualLength.doubleValue()));
            inferredTilt = BigDecimal.valueOf(Math.toDegrees(Math.acos(ratio))).setScale(2, RoundingMode.HALF_UP);
        }
        return new ProjResult(proj, inferredTilt, false);
    }

    private List<CalculationStep> buildCalculationSteps(
            RooftopPvEvalRequest req,
            RooftopPvEvalResponse resp,
            boolean projComputedByTilt,
            BigDecimal availEw,
            BigDecimal availNs,
            int slotDeduct,
            int manualDeduct) {

        List<CalculationStep> steps = new ArrayList<>(6);

        // Step 1
        String step1Sub = String.format(
                "屋面 %s m × %s m，女儿墙边距 EW=%s m / NS=%s m，组件 %s m × %s m，%s，东西间距 %s m，行间距 %s m，单块功率 %s W",
                fmt(resp.getRoofLengthEwM()), fmt(resp.getRoofWidthNsM()),
                fmt(resp.getParapetDistanceEwM()), fmt(resp.getParapetDistanceNsM()),
                fmt(resp.getModuleActualLengthM()), fmt(resp.getModuleWidthEwM()),
                projComputedByTilt
                        ? String.format("倾角 %s° ⇒ L_proj = %s × cos(%s°) = %s m",
                                fmt(resp.getEffectiveTiltAngleDeg()), fmt(resp.getModuleActualLengthM()),
                                fmt(resp.getEffectiveTiltAngleDeg()), fmt(resp.getModuleProjLengthNsM()))
                        : String.format("水平投影 L_proj = %s m", fmt(resp.getModuleProjLengthNsM())),
                fmt(resp.getModuleGapEwM()), fmt(resp.getRowSpacingNsM()), fmt(resp.getModuleRatedPowerW())
        );
        steps.add(new CalculationStep(
                1,
                "屋面与组件基础参数校核",
                "d_parapet ≥ 0.8 m; L_proj = L_mod × cos(θ)",
                step1Sub,
                "参数校验通过",
                "所有安全边距均满足 ≥ 0.8 m (800 mm) 工程规范。"
        ));

        // Step 2
        BigDecimal pitchEw = resp.getModuleWidthEwM().add(resp.getModuleGapEwM());
        String step2Sub = availEw.compareTo(resp.getModuleWidthEwM()) < 0
                ? String.format("(%s - 2×%s) = %s < %s ⇒ 0 块/行",
                        fmt(resp.getRoofLengthEwM()), fmt(resp.getParapetDistanceEwM()),
                        fmt(availEw), fmt(resp.getModuleWidthEwM()))
                : String.format("floor((%s - 2×%s) / (%s + %s)) = floor(%s / %s) = %d 块/行；东侧余距 = %s m",
                        fmt(resp.getRoofLengthEwM()), fmt(resp.getParapetDistanceEwM()),
                        fmt(resp.getModuleWidthEwM()), fmt(resp.getModuleGapEwM()),
                        fmt(availEw), fmt(pitchEw), resp.getColsPerRow(), fmt(resp.getEastWestRemainDistanceM()));
        steps.add(new CalculationStep(
                2,
                "东西方向单行组件数量计算",
                "N_cols = floor((L - 2 × d_parapet) / (W_mod + s_ew))",
                step2Sub,
                resp.getColsPerRow() + " 块/行",
                "东侧距屋面外沿剩余 " + fmt(resp.getEastWestRemainDistanceM()) + " m（扣女儿墙后净余 " + fmt(resp.getEastWestSpareBeyondParapetM()) + " m）。"
        ));

        // Step 3
        BigDecimal pitchNs = resp.getModuleProjLengthNsM().add(resp.getRowSpacingNsM());
        BigDecimal numeratorNs = availNs.add(resp.getRowSpacingNsM());
        String step3Sub = availNs.compareTo(resp.getModuleProjLengthNsM()) < 0
                ? String.format("(%s - 2×%s) = %s < %s ⇒ 0 行",
                        fmt(resp.getRoofWidthNsM()), fmt(resp.getParapetDistanceNsM()),
                        fmt(availNs), fmt(resp.getModuleProjLengthNsM()))
                : String.format("floor((%s - 2×%s + %s) / (%s + %s)) = floor(%s / %s) = %d 行；北侧余距 = %s m",
                        fmt(resp.getRoofWidthNsM()), fmt(resp.getParapetDistanceNsM()), fmt(resp.getRowSpacingNsM()),
                        fmt(resp.getModuleProjLengthNsM()), fmt(resp.getRowSpacingNsM()),
                        fmt(numeratorNs), fmt(pitchNs), resp.getRowCount(), fmt(resp.getNorthRemainDistanceM()));
        steps.add(new CalculationStep(
                3,
                "南北方向可布置组件行数评估",
                "N_rows = floor((W - 2 × d_parapet + d_row) / (L_proj + d_row))",
                step3Sub,
                resp.getRowCount() + " 行",
                "北侧实际剩余距屋面外沿 " + fmt(resp.getNorthRemainDistanceM()) + " m（满足 ≥ " + fmt(resp.getParapetDistanceNsM()) + " m）。"
        ));

        // Step 4
        String step4Sub = String.format(
                "max(0, %d × %d - (%d 直接核减 + %d 坐标点选)) = max(0, %d - %d) = %d 块",
                resp.getColsPerRow(), resp.getRowCount(), manualDeduct, slotDeduct,
                resp.getTheoreticalModuleCount(), resp.getObstacleDeductionCount(), resp.getPhysicalModuleCount()
        );
        steps.add(new CalculationStep(
                4,
                "屋面设备/障碍物避让核减",
                "N_physical = max(0, N_cols × N_rows - N_deduct)",
                step4Sub,
                resp.getPhysicalModuleCount() + " 块（扣减 " + resp.getObstacleDeductionCount() + " 块）",
                "支持直接输入扣减块数及图纸矩阵点选排风扇/空调外机避让位置。"
        ));

        // Step 5
        String step5Sub = String.format(
                "%d 块 × %s W / 1000 = %s kW",
                resp.getPhysicalModuleCount(), fmt(resp.getModuleRatedPowerW()), fmt(resp.getPhysicalCapacityKw())
        );
        steps.add(new CalculationStep(
                5,
                "屋面物理最大装机容量计算",
                "P_physical_kW = (N_physical × P_mod) / 1000",
                step5Sub,
                fmt(resp.getPhysicalCapacityKw()) + " kW",
                "屋面物理空间可承载的最大光伏装机规模。"
        ));

        // Step 6
        String step6Sub;
        if (resp.getBuildingConsumptionType() == BuildingConsumptionType.NONE) {
            step6Sub = String.format("未开启消纳约束，按屋面物理容量推荐：%d 块 / %s kW",
                    resp.getRecommendedModuleCount(), fmt(resp.getRecommendedCapacityKw()));
        } else {
            step6Sub = String.format(
                    "[%s] 消纳上限 = %s kW ⇒ 允许上限 min(%s, %s) = %s kW；折算最大块数 floor(%s×1000/%s) = %d 块 ⇒ 最终推荐 %d 块（%s kW）",
                    resp.getBuildingConsumptionType().getDisplayName(),
                    fmt(resp.getConsumptionLimitKw()),
                    fmt(resp.getPhysicalCapacityKw()), fmt(resp.getConsumptionLimitKw()), fmt(resp.getAllowedCapacityKw()),
                    fmt(resp.getConsumptionLimitKw()), fmt(resp.getModuleRatedPowerW()), resp.getMaxModulesByConsumption(),
                    resp.getRecommendedModuleCount(), fmt(resp.getRecommendedCapacityKw())
            );
        }
        steps.add(new CalculationStep(
                6,
                "消纳角度约束校核与最终推荐方案",
                "N_recommend = min(N_physical, floor(P_limit_kW × 1000 / P_mod))",
                step6Sub,
                resp.getRecommendedModuleCount() + " 块 / " + fmt(resp.getRecommendedCapacityKw()) + " kW (" + resp.getLimitingFactorLabel() + ")",
                "瓶颈约束因素：" + resp.getLimitingFactorLabel() + "。"
        ));

        return steps;
    }

    private CadLayoutData buildCadLayout(
            BigDecimal roofLengthEw, BigDecimal roofWidthNs,
            BigDecimal parapetEw, BigDecimal parapetNs,
            BigDecimal moduleWidthEw, BigDecimal moduleProjLengthNs,
            BigDecimal moduleGapEw, BigDecimal rowSpacingNs,
            BigDecimal northRemainM, BigDecimal eastRemainM,
            BigDecimal arrayWidthEw, BigDecimal arrayHeightNs,
            int rowCount, int colsPerRow,
            Map<String, ModuleSlot> uniqueValidSlots,
            int recommendedModuleCount) {

        CadLayoutData cad = new CadLayoutData();
        double roofLMm = toMm(roofLengthEw);
        double roofWMm = toMm(roofWidthNs);
        double parEwMm = toMm(parapetEw);
        double parNsMm = toMm(parapetNs);
        double modWMm = toMm(moduleWidthEw);
        double modProjMm = toMm(moduleProjLengthNs);
        double gapEwMm = toMm(moduleGapEw);
        double rowSpMm = toMm(rowSpacingNs);

        cad.setRoofLengthMm(roofLMm);
        cad.setRoofWidthMm(roofWMm);
        cad.setParapetEwMm(parEwMm);
        cad.setParapetNsMm(parNsMm);
        cad.setModuleWidthMm(modWMm);
        cad.setModuleProjLengthMm(modProjMm);
        cad.setModuleGapEwMm(gapEwMm);
        cad.setRowSpacingNsMm(rowSpMm);
        cad.setNorthRemainMm(toMm(northRemainM));
        cad.setEastRemainMm(toMm(eastRemainM));
        cad.setArrayWidthMm(toMm(arrayWidthEw));
        cad.setArrayHeightMm(toMm(arrayHeightNs));

        List<CadModulePlacement> modules = new ArrayList<>(rowCount * colsPerRow);
        int activeSelectedCounter = 0;
        // rowIndex = 0 表示最南侧第一排，向北依次递增；在 SVG 坐标系（y=0 为北侧顶部）中自下而上排布
        for (int r = 0; r < rowCount; r++) {
            double yBottomMm = roofWMm - parNsMm - r * (modProjMm + rowSpMm);
            double yTopMm = round2(yBottomMm - modProjMm);
            for (int c = 0; c < colsPerRow; c++) {
                double xLeftMm = round2(parEwMm + c * (modWMm + gapEwMm));
                ModuleSlot obstacle = uniqueValidSlots.get(r + ":" + c);
                boolean disabled = (obstacle != null);
                boolean selected = false;
                if (!disabled && activeSelectedCounter < recommendedModuleCount) {
                    selected = true;
                    activeSelectedCounter++;
                }
                CadModulePlacement item = new CadModulePlacement();
                item.setRowIndex(r);
                item.setColIndex(c);
                item.setXMm(xLeftMm);
                item.setYMm(yTopMm);
                item.setWidthMm(modWMm);
                item.setHeightMm(modProjMm);
                item.setDisabled(disabled);
                item.setObstacleType(obstacle != null ? obstacle.getObstacleType() : null);
                item.setSelectedForInstall(selected);
                modules.add(item);
            }
        }
        cad.setModules(modules);
        return cad;
    }

    private BigDecimal requirePositive(BigDecimal val, String name) {
        if (val == null || val.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException(name + " 必须大于 0");
        }
        return val;
    }

    private BigDecimal requireNonNegative(BigDecimal val, String name) {
        if (val == null || val.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException(name + " 不能为负数");
        }
        return val;
    }

    private BigDecimal requireAtLeast(BigDecimal val, BigDecimal min, String name) {
        if (val == null || val.compareTo(min) < 0) {
            throw new IllegalArgumentException(name + " 不得小于 " + min.toPlainString() + " m");
        }
        return val;
    }

    private BigDecimal scaleMeter(BigDecimal v) {
        return v == null ? null : v.setScale(METER_SCALE, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    private BigDecimal normalizeKw(BigDecimal v) {
        if (v == null) return null;
        BigDecimal scaled = v.setScale(KW_SCALE, RoundingMode.HALF_UP).stripTrailingZeros();
        return scaled.scale() < 0 ? scaled.setScale(1, RoundingMode.HALF_UP) : scaled;
    }

    private String fmt(BigDecimal v) {
        if (v == null) return "-";
        BigDecimal s = v.stripTrailingZeros();
        if (s.scale() < 0) {
            s = s.setScale(0, RoundingMode.UNNECESSARY);
        }
        return s.toPlainString();
    }

    private double toMm(BigDecimal meters) {
        return meters == null ? 0.0 : round2(meters.multiply(THOUSAND).doubleValue());
    }

    private double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static class ProjResult {
        final BigDecimal projLengthM;
        final BigDecimal tiltAngleDeg;
        final boolean computedByTilt;

        ProjResult(BigDecimal projLengthM, BigDecimal tiltAngleDeg, boolean computedByTilt) {
            this.projLengthM = projLengthM;
            this.tiltAngleDeg = tiltAngleDeg;
            this.computedByTilt = computedByTilt;
        }
    }
}

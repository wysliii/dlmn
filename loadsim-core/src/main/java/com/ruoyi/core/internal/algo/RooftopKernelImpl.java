package com.ruoyi.core.internal.algo;

import com.ruoyi.core.api.dto.RooftopLoadOutcome;
import com.ruoyi.core.api.dto.RooftopLoadResolver;
import com.ruoyi.core.api.kernel.RooftopKernel;
import com.ruoyi.loadsim.rooftoppv.domain.*;
import com.ruoyi.loadsim.rooftoppv.domain.RooftopPvEvalRequest.BuildingRoofItem;
import com.ruoyi.loadsim.rooftoppv.domain.RooftopPvEvalRequest.ModuleSlot;
import com.ruoyi.loadsim.rooftoppv.domain.RooftopPvEvalResponse.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 混凝土屋面光伏容量 6 步排布与消纳校核算法内核实现。
 */
public final class RooftopKernelImpl implements RooftopKernel {

    private static final BigDecimal MIN_PARAPET_M = new BigDecimal("0.8");
    private static final BigDecimal TWO = new BigDecimal("2");
    private static final BigDecimal THOUSAND = new BigDecimal("1000");
    private static final int METER_SCALE = 4;
    private static final int KW_SCALE = 4;
    private static final int AVG_SCALE = 4;
    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final Runnable gateCheck;

    public RooftopKernelImpl(Runnable gateCheck) {
        this.gateCheck = gateCheck;
    }

    @Override
    public RooftopPvEvalResponse evaluate(RooftopPvEvalRequest input, RooftopLoadResolver loadResolver) {
        gateCheck.run();
        RooftopPvEvalRequest req = (input != null) ? input : new RooftopPvEvalRequest();
        if (req.getBuildings() != null && !req.getBuildings().isEmpty()) {
            return evaluateMultiBuildings(req, loadResolver);
        }
        return evaluateSingleBuildingInternal(req, loadResolver);
    }

    @Override
    public RooftopPvEvalResponse evaluateSingleBuilding(RooftopPvEvalRequest input, RooftopLoadResolver loadResolver) {
        gateCheck.run();
        return evaluateSingleBuildingInternal(input, loadResolver);
    }

    private RooftopPvEvalResponse evaluateSingleBuildingInternal(RooftopPvEvalRequest input, RooftopLoadResolver loadResolver) {
        RooftopPvEvalRequest req = (input != null) ? input : new RooftopPvEvalRequest();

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
        BigDecimal rawModPower = requirePositive(req.getModuleRatedPowerW(), "单块组件额定功率 moduleRatedPowerW");
        BigDecimal moduleRatedPowerW = rawModPower.compareTo(new BigDecimal("15")) <= 0
                ? rawModPower.multiply(THOUSAND)
                : rawModPower;

        ProjResult projResult = resolveModuleProjection(req, moduleActualLength);
        BigDecimal moduleProjLengthNs = projResult.projLengthM;
        BigDecimal effectiveTiltDeg = projResult.tiltAngleDeg;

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

        BigDecimal physicalCapacityKw = BigDecimal.valueOf(physicalModuleCount)
                .multiply(moduleRatedPowerW)
                .divide(THOUSAND, KW_SCALE, RoundingMode.HALF_UP);

        BuildingConsumptionType consumptionType = req.getBuildingConsumptionType() != null
                ? req.getBuildingConsumptionType()
                : BuildingConsumptionType.NONE;

        RooftopLoadOutcome loadOutcome = loadResolver != null
                ? loadResolver.resolve(req)
                : new RooftopLoadOutcome(null, null);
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

    private RooftopPvEvalResponse evaluateMultiBuildings(RooftopPvEvalRequest req, RooftopLoadResolver loadResolver) {
        List<BuildingRoofItem> buildings = req.getBuildings();
        String mergeMode = (req.getMultiMergeMode() != null && "INDEPENDENT_LOAD".equalsIgnoreCase(req.getMultiMergeMode().trim()))
                ? "INDEPENDENT_LOAD"
                : "UNIFIED_LOAD";
        BuildingConsumptionType projectConsumptionType = req.getBuildingConsumptionType() != null
                ? req.getBuildingConsumptionType()
                : BuildingConsumptionType.NONE;

        List<BuildingEvalDetail> details = new ArrayList<>(buildings.size());
        List<RooftopPvEvalResponse> rawResponses = new ArrayList<>(buildings.size());

        int enabledBuildingCount = 0;
        int totalTheoretical = 0;
        int totalManualDeduct = 0;
        int totalSlotDeduct = 0;
        int totalObstacleDeduct = 0;
        int totalPhysicalModules = 0;
        BigDecimal totalPhysicalCapKw = BigDecimal.ZERO;

        for (int idx = 0; idx < buildings.size(); idx++) {
            BuildingRoofItem item = buildings.get(idx);
            if (item == null) {
                continue;
            }
            String bId = (item.getBuildingId() != null && !item.getBuildingId().trim().isEmpty())
                    ? item.getBuildingId().trim()
                    : ("b_" + (idx + 1));
            String bName = (item.getBuildingName() != null && !item.getBuildingName().trim().isEmpty())
                    ? item.getBuildingName().trim()
                    : ((idx + 1) + "号楼屋面");
            boolean enabled = !Boolean.FALSE.equals(item.getEnabled());

            RooftopPvEvalRequest singleReq = buildSingleRequestFromBuildingItem(req, item, mergeMode);
            RooftopPvEvalResponse singleRes = evaluateSingleBuildingInternal(singleReq, loadResolver);
            rawResponses.add(singleRes);

            BuildingEvalDetail d = toBuildingDetail(bId, bName, enabled, singleRes);
            details.add(d);

            if (enabled) {
                enabledBuildingCount++;
                totalTheoretical += singleRes.getTheoreticalModuleCount();
                totalManualDeduct += singleRes.getManualObstacleDeductionCount();
                totalSlotDeduct += singleRes.getDisabledSlotCount();
                totalObstacleDeduct += singleRes.getObstacleDeductionCount();
                totalPhysicalModules += singleRes.getPhysicalModuleCount();
                totalPhysicalCapKw = totalPhysicalCapKw.add(
                        singleRes.getPhysicalCapacityKw() != null ? singleRes.getPhysicalCapacityKw() : BigDecimal.ZERO);
            }
        }

        if (details.isEmpty()) {
            return evaluateSingleBuildingInternal(new RooftopPvEvalRequest(), loadResolver);
        }

        RooftopLoadOutcome projectLoadOutcome =
                ("UNIFIED_LOAD".equals(mergeMode) && loadResolver != null)
                        ? loadResolver.resolve(req)
                        : new RooftopLoadOutcome(null, null);

        BigDecimal mergedConsumptionLimitKw = null;
        BigDecimal mergedAllowedCapKw;
        Integer mergedMaxModulesByConsumption = null;
        int totalRecommendedModules = 0;
        BigDecimal totalRecommendedCapKw = BigDecimal.ZERO;
        LimitingFactor mergedLimitingFactor;

        if ("INDEPENDENT_LOAD".equals(mergeMode)) {
            boolean anyLoadLimited = false;
            BigDecimal limitSum = BigDecimal.ZERO;
            boolean hasAnyLimit = false;
            for (BuildingEvalDetail d : details) {
                if (!d.isEnabled()) {
                    continue;
                }
                totalRecommendedModules += d.getRecommendedModuleCount();
                totalRecommendedCapKw = totalRecommendedCapKw.add(
                        d.getRecommendedCapacityKw() != null ? d.getRecommendedCapacityKw() : BigDecimal.ZERO);
                if (d.getLimitingFactor() == LimitingFactor.LOAD_CONSUMPTION_LIMITED) {
                    anyLoadLimited = true;
                }
            }
            for (int i = 0; i < buildings.size() && i < rawResponses.size(); i++) {
                BuildingRoofItem item = buildings.get(i);
                RooftopPvEvalResponse r = rawResponses.get(i);
                if (item != null && !Boolean.FALSE.equals(item.getEnabled()) && r.getConsumptionLimitKw() != null) {
                    limitSum = limitSum.add(r.getConsumptionLimitKw());
                    hasAnyLimit = true;
                }
            }
            mergedConsumptionLimitKw = hasAnyLimit ? normalizeKw(limitSum) : null;
            mergedAllowedCapKw = normalizeKw(totalRecommendedCapKw);
            mergedLimitingFactor = anyLoadLimited ? LimitingFactor.LOAD_CONSUMPTION_LIMITED : LimitingFactor.ROOF_AREA_LIMITED;
        } else {
            BigDecimal projectLimitKw = projectLoadOutcome.getLimitKw();
            mergedConsumptionLimitKw = projectLimitKw != null ? normalizeKw(projectLimitKw) : null;

            if (projectConsumptionType == BuildingConsumptionType.NONE
                    || projectLimitKw == null
                    || projectLimitKw.compareTo(totalPhysicalCapKw) >= 0
                    || totalPhysicalCapKw.compareTo(BigDecimal.ZERO) <= 0) {
                mergedAllowedCapKw = normalizeKw(totalPhysicalCapKw);
                mergedLimitingFactor = LimitingFactor.ROOF_AREA_LIMITED;
                for (BuildingEvalDetail d : details) {
                    if (!d.isEnabled()) {
                        d.setRecommendedModuleCount(0);
                        d.setRecommendedCapacityKw(BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP));
                        continue;
                    }
                    d.setRecommendedModuleCount(d.getPhysicalModuleCount());
                    d.setRecommendedCapacityKw(d.getPhysicalCapacityKw());
                    d.setLimitingFactor(LimitingFactor.ROOF_AREA_LIMITED);
                    d.setLimitingFactorLabel(LimitingFactor.ROOF_AREA_LIMITED.getDisplayName());
                    if (projectConsumptionType != BuildingConsumptionType.NONE && projectLimitKw != null) {
                        d.setBuildingConsumptionType(projectConsumptionType);
                        d.setConsumptionConstraintLabel(projectConsumptionType.getDisplayName());
                        updateStep6ForAllocatedBuilding(d, projectConsumptionType, projectLimitKw, totalPhysicalCapKw);
                    }
                    updateCadSelectedForInstall(d.getCadLayout(), d.getRecommendedModuleCount());
                    totalRecommendedModules += d.getRecommendedModuleCount();
                    totalRecommendedCapKw = totalRecommendedCapKw.add(d.getRecommendedCapacityKw());
                }
                if (projectConsumptionType != BuildingConsumptionType.NONE && projectLimitKw != null) {
                    BigDecimal refWatt = details.get(0).getModuleRatedPowerW() != null
                            ? details.get(0).getModuleRatedPowerW() : new BigDecimal("650.0");
                    mergedMaxModulesByConsumption = projectLimitKw.multiply(THOUSAND)
                            .divideToIntegralValue(refWatt).intValueExact();
                }
            } else {
                mergedAllowedCapKw = normalizeKw(projectLimitKw);
                mergedLimitingFactor = LimitingFactor.LOAD_CONSUMPTION_LIMITED;
                double ratio = projectLimitKw.doubleValue() / totalPhysicalCapKw.doubleValue();
                int[] allocated = new int[details.size()];
                double[] remainders = new double[details.size()];
                BigDecimal usedCapKw = BigDecimal.ZERO;

                for (int i = 0; i < details.size(); i++) {
                    BuildingEvalDetail d = details.get(i);
                    if (!d.isEnabled() || d.getPhysicalModuleCount() <= 0) {
                        allocated[i] = 0;
                        remainders[i] = -1.0;
                        continue;
                    }
                    double exact = d.getPhysicalModuleCount() * ratio;
                    int floorCnt = Math.min(d.getPhysicalModuleCount(), Math.max(0, (int) Math.floor(exact)));
                    allocated[i] = floorCnt;
                    remainders[i] = exact - floorCnt;
                    BigDecimal modKw = d.getModuleRatedPowerW().divide(THOUSAND, 6, RoundingMode.HALF_UP);
                    usedCapKw = usedCapKw.add(modKw.multiply(BigDecimal.valueOf(floorCnt)));
                }

                List<Integer> order = new ArrayList<>();
                for (int i = 0; i < details.size(); i++) {
                    if (details.get(i).isEnabled() && allocated[i] < details.get(i).getPhysicalModuleCount()) {
                        order.add(i);
                    }
                }
                order.sort((a, b) -> Double.compare(remainders[b], remainders[a]));

                boolean addedAny = true;
                while (addedAny) {
                    addedAny = false;
                    for (int idx : order) {
                        BuildingEvalDetail d = details.get(idx);
                        if (allocated[idx] >= d.getPhysicalModuleCount()) {
                            continue;
                        }
                        BigDecimal modKw = d.getModuleRatedPowerW().divide(THOUSAND, 6, RoundingMode.HALF_UP);
                        if (usedCapKw.add(modKw).compareTo(projectLimitKw.add(new BigDecimal("0.0001"))) <= 0) {
                            allocated[idx]++;
                            usedCapKw = usedCapKw.add(modKw);
                            addedAny = true;
                        }
                    }
                }

                for (int i = 0; i < details.size(); i++) {
                    BuildingEvalDetail d = details.get(i);
                    int recCnt = d.isEnabled() ? allocated[i] : 0;
                    BigDecimal recKw = normalizeKw(BigDecimal.valueOf(recCnt)
                            .multiply(d.getModuleRatedPowerW())
                            .divide(THOUSAND, KW_SCALE, RoundingMode.HALF_UP));
                    d.setRecommendedModuleCount(recCnt);
                    d.setRecommendedCapacityKw(recKw);
                    LimitingFactor bFactor = recCnt < d.getPhysicalModuleCount()
                            ? LimitingFactor.LOAD_CONSUMPTION_LIMITED
                            : LimitingFactor.ROOF_AREA_LIMITED;
                    d.setLimitingFactor(bFactor);
                    d.setLimitingFactorLabel(bFactor.getDisplayName());
                    d.setBuildingConsumptionType(projectConsumptionType);
                    d.setConsumptionConstraintLabel(projectConsumptionType.getDisplayName());
                    updateCadSelectedForInstall(d.getCadLayout(), recCnt);
                    updateStep6ForAllocatedBuilding(d, projectConsumptionType, projectLimitKw, totalPhysicalCapKw);

                    if (d.isEnabled()) {
                        totalRecommendedModules += recCnt;
                        totalRecommendedCapKw = totalRecommendedCapKw.add(recKw);
                    }
                }
                mergedMaxModulesByConsumption = totalRecommendedModules;
            }
        }

        BuildingEvalDetail activeDetail = details.get(0);
        if (req.getActiveBuildingId() != null && !req.getActiveBuildingId().trim().isEmpty()) {
            for (BuildingEvalDetail d : details) {
                if (req.getActiveBuildingId().trim().equals(d.getBuildingId())) {
                    activeDetail = d;
                    break;
                }
            }
        } else {
            for (BuildingEvalDetail d : details) {
                if (d.isEnabled()) {
                    activeDetail = d;
                    break;
                }
            }
        }

        RooftopPvEvalResponse merged = new RooftopPvEvalResponse();
        merged.setMultiBuilding(true);
        merged.setMultiMergeMode(mergeMode);
        merged.setBuildingCount(enabledBuildingCount);
        merged.setActiveBuildingId(activeDetail.getBuildingId());
        merged.setActiveBuildingName(activeDetail.getBuildingName());
        merged.setBuildingResults(details);

        merged.setRoofLengthEwM(activeDetail.getRoofLengthEwM());
        merged.setRoofWidthNsM(activeDetail.getRoofWidthNsM());
        merged.setParapetDistanceEwM(activeDetail.getParapetDistanceEwM());
        merged.setParapetDistanceNsM(activeDetail.getParapetDistanceNsM());
        merged.setModuleProjLengthNsM(activeDetail.getModuleProjLengthNsM());
        merged.setModuleRatedPowerW(activeDetail.getModuleRatedPowerW());
        merged.setColsPerRow(activeDetail.getColsPerRow());
        merged.setRowCount(activeDetail.getRowCount());
        merged.setNorthRemainDistanceM(activeDetail.getNorthRemainDistanceM());
        merged.setEastWestRemainDistanceM(activeDetail.getEastWestRemainDistanceM());
        merged.setCadLayout(activeDetail.getCadLayout());

        merged.setTheoreticalModuleCount(totalTheoretical);
        merged.setManualObstacleDeductionCount(totalManualDeduct);
        merged.setDisabledSlotCount(totalSlotDeduct);
        merged.setObstacleDeductionCount(totalObstacleDeduct);
        merged.setPhysicalModuleCount(totalPhysicalModules);
        merged.setPhysicalCapacityKw(normalizeKw(totalPhysicalCapKw));

        merged.setBuildingConsumptionType(projectConsumptionType);
        merged.setConsumptionConstraintLabel(projectConsumptionType.getDisplayName());
        merged.setLoadDataMode(req.getLoadDataMode() != null ? req.getLoadDataMode().name() : "MANUAL");
        merged.setConsumptionLimitKw(mergedConsumptionLimitKw);
        merged.setAllowedCapacityKw(mergedAllowedCapKw);
        merged.setMaxModulesByConsumption(mergedMaxModulesByConsumption);
        merged.setRecommendedModuleCount(totalRecommendedModules);
        merged.setRecommendedCapacityKw(normalizeKw(totalRecommendedCapKw));
        merged.setLimitingFactor(mergedLimitingFactor);
        merged.setLimitingFactorLabel(mergedLimitingFactor.getDisplayName());
        merged.setLoadConsumptionStats(projectLoadOutcome.getStats());

        List<CalculationStep> steps = new ArrayList<>(activeDetail.getCalculationSteps());
        StringBuilder mergeSub = new StringBuilder();
        for (int i = 0; i < details.size(); i++) {
            BuildingEvalDetail b = details.get(i);
            if (!b.isEnabled()) continue;
            if (mergeSub.length() > 0) mergeSub.append(" + ");
            mergeSub.append(String.format("%s[物理%d块/%skW→推荐%d块/%skW]",
                    b.getBuildingName(),
                    b.getPhysicalModuleCount(), fmt(b.getPhysicalCapacityKw()),
                    b.getRecommendedModuleCount(), fmt(b.getRecommendedCapacityKw())));
        }
        steps.add(new CalculationStep(
                7,
                "多栋楼分批评估合并汇总 (" + enabledBuildingCount + "栋)",
                "P_total_rec = Σ P_rec_i ≤ min(Σ P_phys_i, P_limit_total)",
                mergeSub.toString(),
                totalRecommendedModules + " 块 / " + fmt(merged.getRecommendedCapacityKw()) + " kW",
                "已完成 " + enabledBuildingCount + " 栋建筑屋面分批计算与合并汇总。"
        ));
        merged.setCalculationSteps(steps);
        List<String> stepTexts = new ArrayList<>(steps.size());
        for (CalculationStep st : steps) {
            stepTexts.add("步骤" + st.getStepNo() + "【" + st.getTitle() + "】" + st.getSubstitution() + " => " + st.getResultText());
        }
        merged.setCalculationStepTexts(stepTexts);

        return merged;
    }

    @Override
    public RooftopLoadOutcome calculateFromHourlySeries(
            BuildingConsumptionType type,
            double[] hourlyLoadKw,
            List<LocalDateTime> timeSlots,
            Map<LocalDate, String> calendarMap,
            List<String> dayTypes,
            int startHour,
            int endHour,
            String dataSourceUsed) {
        gateCheck.run();

        if (type == null || type == BuildingConsumptionType.NONE) {
            return new RooftopLoadOutcome(null, null);
        }
        if (hourlyLoadKw == null || hourlyLoadKw.length == 0) {
            throw new IllegalArgumentException("8760 负荷序列不能为空");
        }
        if (startHour < 0 || endHour > 23 || startHour > endHour) {
            throw new IllegalArgumentException("消纳时间窗口非法: [" + startHour + ", " + endHour + "]");
        }

        List<LocalDateTime> effectiveSlots = (timeSlots != null && timeSlots.size() == hourlyLoadKw.length)
                ? timeSlots
                : buildTimeSlotsForSeries(2026, hourlyLoadKw.length, null);

        BigDecimal targetSum = BigDecimal.ZERO;
        int targetCount = 0;

        BigDecimal workdaySum = BigDecimal.ZERO;
        int workdayCount = 0;

        BigDecimal allDaysSum = BigDecimal.ZERO;
        int allDaysCount = 0;

        Double minVal = null;
        Double maxVal = null;

        Set<LocalDate> matchedDays = new HashSet<>();
        Map<LocalDate, String> seenDatesType = new LinkedHashMap<>();

        for (int i = 0; i < hourlyLoadKw.length; i++) {
            double val = hourlyLoadKw[i];
            if (Double.isNaN(val) || Double.isInfinite(val)) {
                continue;
            }
            LocalDateTime dt = effectiveSlots.get(i);
            LocalDate date = dt.toLocalDate();
            int hour = dt.getHour();

            String dayType = resolveDayType(i, date, hourlyLoadKw.length, dayTypes, calendarMap);
            seenDatesType.putIfAbsent(date, dayType);

            if (hour < startHour || hour > endHour) {
                continue;
            }

            BigDecimal bdVal = BigDecimal.valueOf(val);
            allDaysSum = allDaysSum.add(bdVal);
            allDaysCount++;

            boolean isWorkday = "WORKDAY".equalsIgnoreCase(dayType);
            if (isWorkday) {
                workdaySum = workdaySum.add(bdVal);
                workdayCount++;
            }

            boolean includeForTarget;
            if (type == BuildingConsumptionType.GOV_HOSPITAL) {
                includeForTarget = isWorkday;
            } else {
                includeForTarget = !"EXCLUDED".equalsIgnoreCase(dayType);
            }

            if (includeForTarget) {
                targetSum = targetSum.add(bdVal);
                targetCount++;
                matchedDays.add(date);
                minVal = (minVal == null) ? val : Math.min(minVal, val);
                maxVal = (maxVal == null) ? val : Math.max(maxVal, val);
            }
        }

        if (targetCount == 0) {
            throw new IllegalArgumentException(
                    "在消纳类型 [" + type.getDisplayName() + "] 与时间窗口 " + formatWindowLabel(startHour, endHour)
                            + " 下未匹配到有效负荷小时数据，请检查日历类型或负荷序列！");
        }

        int workdayDays = 0;
        int nonWorkdayDays = 0;
        int vacationDays = 0;
        for (String dt : seenDatesType.values()) {
            if ("WORKDAY".equalsIgnoreCase(dt)) {
                workdayDays++;
            } else if ("VACATION".equalsIgnoreCase(dt)) {
                vacationDays++;
            } else {
                nonWorkdayDays++;
            }
        }

        BigDecimal computedAvg = targetSum.divide(BigDecimal.valueOf(targetCount), AVG_SCALE, RoundingMode.HALF_UP);
        BigDecimal workdayAvg = workdayCount > 0
                ? workdaySum.divide(BigDecimal.valueOf(workdayCount), AVG_SCALE, RoundingMode.HALF_UP)
                : null;
        BigDecimal allDaysAvg = allDaysCount > 0
                ? allDaysSum.divide(BigDecimal.valueOf(allDaysCount), AVG_SCALE, RoundingMode.HALF_UP)
                : null;

        LoadConsumptionStats stats = new LoadConsumptionStats();
        stats.setDataSourceUsed(dataSourceUsed);
        stats.setTimeWindowLabel(formatWindowLabel(startHour, endHour));
        stats.setStartHour(startHour);
        stats.setEndHour(endHour);
        stats.setTotalSeriesHours(hourlyLoadKw.length);
        stats.setMatchedDayCount(matchedDays.size());
        stats.setMatchedSampleHours(targetCount);
        stats.setWorkdayDays(workdayDays);
        stats.setNonWorkdayDays(nonWorkdayDays);
        stats.setVacationDays(vacationDays);
        stats.setComputedAvgLoadKw(computedAvg);
        stats.setWorkdayWindowAvgLoadKw(workdayAvg);
        stats.setAllDaysWindowAvgLoadKw(allDaysAvg);
        stats.setMinWindowLoadKw(minVal != null ? BigDecimal.valueOf(minVal).setScale(AVG_SCALE, RoundingMode.HALF_UP) : null);
        stats.setMaxWindowLoadKw(maxVal != null ? BigDecimal.valueOf(maxVal).setScale(AVG_SCALE, RoundingMode.HALF_UP) : null);

        return new RooftopLoadOutcome(computedAvg, stats);
    }

    private String formatWindowLabel(int startHour, int endHour) {
        return String.format("%02d:00~%02d:00 [%d, %d] (%d点/日)",
                startHour, endHour == 15 ? 16 : endHour, startHour, endHour, endHour - startHour + 1);
    }

    private String resolveDayType(
            int hourIndex,
            LocalDate date,
            int totalHours,
            List<String> dayTypes,
            Map<LocalDate, String> calendarMap) {
        if (dayTypes != null && !dayTypes.isEmpty()) {
            if (dayTypes.size() == totalHours) {
                String val = dayTypes.get(hourIndex);
                if (val != null && !val.trim().isEmpty()) {
                    return val.trim().toUpperCase();
                }
            } else {
                int dayIdx = hourIndex / 24;
                if (dayIdx >= 0 && dayIdx < dayTypes.size()) {
                    String val = dayTypes.get(dayIdx);
                    if (val != null && !val.trim().isEmpty()) {
                        return val.trim().toUpperCase();
                    }
                }
            }
        }
        if (calendarMap != null && calendarMap.containsKey(date)) {
            return calendarMap.get(date);
        }
        int dow = date.getDayOfWeek().getValue();
        return (dow >= 1 && dow <= 5) ? "WORKDAY" : "NON_WORKDAY";
    }

    private List<LocalDateTime> buildStandard8760Slots(int simYear) {
        List<LocalDateTime> slots = new ArrayList<>(8760);
        LocalDate d = LocalDate.of(simYear, 1, 1);
        LocalDate end = LocalDate.of(simYear, 12, 31);
        while (!d.isAfter(end)) {
            if (!(d.getMonthValue() == 2 && d.getDayOfMonth() == 29)) {
                for (int h = 0; h < 24; h++) {
                    slots.add(d.atTime(h, 0));
                }
            }
            d = d.plusDays(1);
        }
        return slots;
    }

    private List<LocalDateTime> buildTimeSlotsForSeries(int simYear, int length, List<String> rawTimestamps) {
        if (rawTimestamps != null && rawTimestamps.size() == length) {
            List<LocalDateTime> parsed = new ArrayList<>(length);
            boolean allOk = true;
            for (String s : rawTimestamps) {
                LocalDateTime dt = tryParseDateTime(s);
                if (dt == null) {
                    allOk = false;
                    break;
                }
                parsed.add(dt);
            }
            if (allOk) {
                return parsed;
            }
        }
        if (length == 8760) {
            return buildStandard8760Slots(simYear);
        }
        List<LocalDateTime> slots = new ArrayList<>(length);
        LocalDateTime start = LocalDateTime.of(simYear, 1, 1, 0, 0);
        for (int i = 0; i < length; i++) {
            slots.add(start.plusHours(i));
        }
        return slots;
    }

    private LocalDateTime tryParseDateTime(String s) {
        if (s == null || s.trim().isEmpty()) {
            return null;
        }
        String t = s.trim();
        try {
            if (t.length() == 16) {
                t = t + ":00";
            }
            if (t.contains("T")) {
                return LocalDateTime.parse(t);
            }
            return LocalDateTime.parse(t, TS_FMT);
        } catch (Exception e) {
            return null;
        }
    }

    private RooftopPvEvalRequest buildSingleRequestFromBuildingItem(
            RooftopPvEvalRequest parent, BuildingRoofItem b, String mergeMode) {
        RooftopPvEvalRequest r = new RooftopPvEvalRequest();
        r.setProjectId(parent.getProjectId());
        r.setSimYear(parent.getSimYear());
        r.setSimTaskId(parent.getSimTaskId());
        r.setRoofLengthEw(b.getRoofLengthEw() != null ? b.getRoofLengthEw() : parent.getRoofLengthEw());
        r.setRoofWidthNs(b.getRoofWidthNs() != null ? b.getRoofWidthNs() : parent.getRoofWidthNs());
        r.setParapetDistance(b.getParapetDistance() != null ? b.getParapetDistance() : parent.getParapetDistance());
        r.setParapetDistanceEw(b.getParapetDistanceEw());
        r.setParapetDistanceNs(b.getParapetDistanceNs());
        r.setModuleActualLength(b.getModuleActualLength() != null ? b.getModuleActualLength() : parent.getModuleActualLength());
        if (b.getModuleProjLengthNs() != null) {
            r.setModuleProjLengthNs(b.getModuleProjLengthNs());
        } else {
            r.setModuleProjLengthNs(parent.getModuleProjLengthNs());
        }
        r.setTiltAngleDeg(b.getTiltAngleDeg() != null ? b.getTiltAngleDeg() : parent.getTiltAngleDeg());
        r.setCalcProjByTilt(b.getCalcProjByTilt() != null ? b.getCalcProjByTilt() : parent.getCalcProjByTilt());
        r.setModuleWidthEw(b.getModuleWidthEw() != null ? b.getModuleWidthEw() : parent.getModuleWidthEw());
        r.setModuleGapEw(b.getModuleGapEw() != null ? b.getModuleGapEw() : parent.getModuleGapEw());
        r.setRowSpacingNs(b.getRowSpacingNs() != null ? b.getRowSpacingNs() : parent.getRowSpacingNs());
        r.setModuleRatedPowerW(b.getModuleRatedPowerW() != null ? b.getModuleRatedPowerW() : parent.getModuleRatedPowerW());
        r.setObstacleDeductionCount(b.getObstacleDeductionCount() != null ? b.getObstacleDeductionCount() : 0);
        r.setDisabledSlots(b.getDisabledSlots() != null ? b.getDisabledSlots() : Collections.emptyList());

        if ("INDEPENDENT_LOAD".equals(mergeMode)) {
            BuildingConsumptionType bType = b.getBuildingConsumptionType() != null
                    ? b.getBuildingConsumptionType()
                    : parent.getBuildingConsumptionType();
            r.setBuildingConsumptionType(bType != null ? bType : BuildingConsumptionType.NONE);
            BigDecimal independentLimit = b.getManualAvgLoadKw() != null ? b.getManualAvgLoadKw() : parent.getManualAvgLoadKw();
            if (independentLimit == null && parent.getLoadDataMode() == RooftopPvEvalRequest.LoadDataMode.SERIES_8760) {
                r.setLoadDataMode(RooftopPvEvalRequest.LoadDataMode.SERIES_8760);
                r.setHourlySeriesSource(parent.getHourlySeriesSource());
                r.setTimeWindowMode(parent.getTimeWindowMode());
                r.setLoadScaleFactor(parent.getLoadScaleFactor());
                r.setIncludeHeatPumpLoad(parent.getIncludeHeatPumpLoad());
                r.setIncludeOtherLoad(parent.getIncludeOtherLoad());
                r.setHourlyLoadsKw(parent.getHourlyLoadsKw());
                r.setDayTypes(parent.getDayTypes());
                r.setTimestamps(parent.getTimestamps());
                r.setWindowStartHour(parent.getWindowStartHour());
                r.setWindowEndHour(parent.getWindowEndHour());
            } else {
                r.setLoadDataMode(RooftopPvEvalRequest.LoadDataMode.MANUAL);
                r.setManualAvgLoadKw(independentLimit);
            }
        } else {
            r.setBuildingConsumptionType(BuildingConsumptionType.NONE);
        }
        return r;
    }

    private BuildingEvalDetail toBuildingDetail(
            String buildingId, String buildingName, boolean enabled, RooftopPvEvalResponse res) {
        BuildingEvalDetail d = new BuildingEvalDetail();
        d.setBuildingId(buildingId);
        d.setBuildingName(buildingName);
        d.setEnabled(enabled);
        d.setRoofLengthEwM(res.getRoofLengthEwM());
        d.setRoofWidthNsM(res.getRoofWidthNsM());
        if (res.getRoofLengthEwM() != null && res.getRoofWidthNsM() != null) {
            d.setRoofAreaM2(scaleMeter(res.getRoofLengthEwM().multiply(res.getRoofWidthNsM())));
        }
        d.setModuleRatedPowerW(res.getModuleRatedPowerW());
        d.setColsPerRow(res.getColsPerRow());
        d.setRowCount(res.getRowCount());
        d.setTheoreticalModuleCount(res.getTheoreticalModuleCount());
        d.setManualObstacleDeductionCount(res.getManualObstacleDeductionCount());
        d.setDisabledSlotCount(res.getDisabledSlotCount());
        d.setObstacleDeductionCount(res.getObstacleDeductionCount());
        d.setPhysicalModuleCount(res.getPhysicalModuleCount());
        d.setPhysicalCapacityKw(res.getPhysicalCapacityKw());
        d.setRecommendedModuleCount(res.getRecommendedModuleCount());
        d.setRecommendedCapacityKw(res.getRecommendedCapacityKw());
        d.setBuildingConsumptionType(res.getBuildingConsumptionType());
        d.setConsumptionConstraintLabel(res.getConsumptionConstraintLabel());
        d.setConsumptionLimitKw(res.getConsumptionLimitKw());
        d.setLimitingFactor(res.getLimitingFactor());
        d.setLimitingFactorLabel(res.getLimitingFactorLabel());
        d.setNorthRemainDistanceM(res.getNorthRemainDistanceM());
        d.setEastWestRemainDistanceM(res.getEastWestRemainDistanceM());
        d.setParapetDistanceEwM(res.getParapetDistanceEwM());
        d.setParapetDistanceNsM(res.getParapetDistanceNsM());
        d.setModuleProjLengthNsM(res.getModuleProjLengthNsM());
        d.setCalculationSteps(new ArrayList<>(res.getCalculationSteps()));
        d.setCadLayout(res.getCadLayout());
        return d;
    }

    private void updateCadSelectedForInstall(CadLayoutData cad, int recommendedCount) {
        if (cad == null || cad.getModules() == null) {
            return;
        }
        int active = 0;
        for (CadModulePlacement mod : cad.getModules()) {
            if (!mod.isDisabled() && active < recommendedCount) {
                mod.setSelectedForInstall(true);
                active++;
            } else {
                mod.setSelectedForInstall(false);
            }
        }
    }

    private void updateStep6ForAllocatedBuilding(
            BuildingEvalDetail d,
            BuildingConsumptionType type,
            BigDecimal projectLimitKw,
            BigDecimal totalPhysicalCapKw) {
        if (d.getCalculationSteps() == null || d.getCalculationSteps().size() < 6) {
            return;
        }
        String sub = String.format(
                "[%s · 同场所多栋合表消纳] 同场所共用消纳上限 %s kW / 启用楼栋物理总容量 %s kW ⇒ 本栋物理 %d 块(%s kW) 推荐 %d 块(%s kW)",
                type.getDisplayName(),
                fmt(projectLimitKw), fmt(totalPhysicalCapKw),
                d.getPhysicalModuleCount(), fmt(d.getPhysicalCapacityKw()),
                d.getRecommendedModuleCount(), fmt(d.getRecommendedCapacityKw())
        );
        d.getCalculationSteps().set(5, new CalculationStep(
                6,
                "同场所多栋合表消纳分配",
                "N_rec_i ≈ N_phys_i × min(1, P_limit_shared / Σ P_phys)",
                sub,
                d.getRecommendedModuleCount() + " 块 / " + fmt(d.getRecommendedCapacityKw()) + " kW (" + d.getLimitingFactorLabel() + ")",
                "瓶颈约束因素：" + d.getLimitingFactorLabel() + "。"
        ));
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
        BigDecimal modKw = resp.getModuleRatedPowerW() != null
                ? (resp.getModuleRatedPowerW().compareTo(new BigDecimal("15")) > 0
                        ? resp.getModuleRatedPowerW().divide(THOUSAND, 4, RoundingMode.HALF_UP)
                        : resp.getModuleRatedPowerW())
                : new BigDecimal("0.65");

        String step1Sub = String.format(
                "屋面 %s m × %s m，女儿墙边距 EW=%s m / NS=%s m，组件 %s m × %s m，%s，东西间距 %s m，行间距 %s m，单块功率 %s kW",
                fmt(resp.getRoofLengthEwM()), fmt(resp.getRoofWidthNsM()),
                fmt(resp.getParapetDistanceEwM()), fmt(resp.getParapetDistanceNsM()),
                fmt(resp.getModuleActualLengthM()), fmt(resp.getModuleWidthEwM()),
                projComputedByTilt
                        ? String.format("倾角 %s° ⇒ L_proj = %s × cos(%s°) = %s m",
                                fmt(resp.getEffectiveTiltAngleDeg()), fmt(resp.getModuleActualLengthM()),
                                fmt(resp.getEffectiveTiltAngleDeg()), fmt(resp.getModuleProjLengthNsM()))
                        : String.format("水平投影 L_proj = %s m", fmt(resp.getModuleProjLengthNsM())),
                fmt(resp.getModuleGapEwM()), fmt(resp.getRowSpacingNsM()), fmt(modKw)
        );
        steps.add(new CalculationStep(
                1,
                "屋面与组件基础参数校核",
                "d_parapet ≥ 0.8 m; L_proj = L_mod × cos(θ)",
                step1Sub,
                "参数校验通过",
                "所有安全边距均满足 ≥ 0.8 m (800 mm) 工程规范。"
        ));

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

        String step5Sub = String.format(
                "%d 块 × %s kW = %s kW",
                resp.getPhysicalModuleCount(), fmt(modKw), fmt(resp.getPhysicalCapacityKw())
        );
        steps.add(new CalculationStep(
                5,
                "屋面物理最大装机容量计算",
                "P_physical_kW = N_physical × P_mod_kW",
                step5Sub,
                fmt(resp.getPhysicalCapacityKw()) + " kW",
                "屋面物理空间可承载的最大光伏装机规模。"
        ));

        String step6Sub;
        if (resp.getBuildingConsumptionType() == BuildingConsumptionType.NONE) {
            step6Sub = String.format("未开启消纳约束，按屋面物理容量推荐：%d 块 / %s kW",
                    resp.getRecommendedModuleCount(), fmt(resp.getRecommendedCapacityKw()));
        } else {
            step6Sub = String.format(
                    "[%s] 消纳上限 = %s kW ⇒ 允许上限 min(%s, %s) = %s kW；折算最大块数 floor(%s/%s) = %d 块 ⇒ 最终推荐 %d 块（%s kW）",
                    resp.getBuildingConsumptionType().getDisplayName(),
                    fmt(resp.getConsumptionLimitKw()),
                    fmt(resp.getPhysicalCapacityKw()), fmt(resp.getConsumptionLimitKw()), fmt(resp.getAllowedCapacityKw()),
                    fmt(resp.getConsumptionLimitKw()), fmt(modKw), resp.getMaxModulesByConsumption(),
                    resp.getRecommendedModuleCount(), fmt(resp.getRecommendedCapacityKw())
            );
        }
        steps.add(new CalculationStep(
                6,
                "消纳角度约束校核与最终推荐方案",
                "N_recommend = min(N_physical, floor(P_limit_kW / P_mod_kW))",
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

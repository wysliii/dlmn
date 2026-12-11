package com.ruoyi.loadsim.streetlight.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.mapper.LoadProjectMapper;
import com.ruoyi.loadsim.streetlight.domain.SlCabinet;
import com.ruoyi.loadsim.streetlight.domain.SlPole;
import com.ruoyi.loadsim.streetlight.domain.SlRoad;
import com.ruoyi.loadsim.streetlight.domain.SlSurveyFile;
import com.ruoyi.loadsim.streetlight.mapper.SlCabinetMapper;
import com.ruoyi.loadsim.streetlight.mapper.SlPoleMapper;
import com.ruoyi.loadsim.streetlight.mapper.SlRoadMapper;
import com.ruoyi.loadsim.streetlight.mapper.SlSurveyFileMapper;
import com.ruoyi.security.ProjectAccessService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/**
 * 路灯普查核心业务服务：
 * - 三层（配电箱 / 路段模板 / 灯杆点位）幂等 UPSERT 与拓扑批量同步
 * - 支持单项目编辑与父级 GROUP 分组跨项目汇总
 * - 免登录外链本人未审核防误删校验
 * - 普查统计看板、真实功耗测算、故障清册与箱杆/路段对账预警
 */
@Service
public class StreetlightSurveyService {

    public static final Set<String> VALID_LIFECYCLE = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "SURVEY", "DESIGN", "CONSTRUCTING", "ACTIVE", "RETIRED"
    )));
    public static final Set<String> VALID_AUDIT = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "DRAFT", "SUBMITTED", "APPROVED", "REJECTED"
    )));
    public static final Set<String> VALID_POINT_ROLES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "SINGLE", "TYPICAL", "BOUNDARY", "SPECIAL_FAULT"
    )));
    public static final Set<String> VALID_LAMP_TYPES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "HPS", "LED", "METAL_HALIDE", "SOLAR", "OTHER"
    )));
    public static final Set<String> VALID_LAMP_STATUS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "UNKNOWN", "OK", "OFF", "FLICKER", "MISSING_HEAD"
    )));

    private final SlCabinetMapper cabinetMapper;
    private final SlRoadMapper roadMapper;
    private final SlPoleMapper poleMapper;
    private final SlSurveyFileMapper fileMapper;
    private final LoadProjectMapper projectMapper;
    private final ProjectAccessService projectAccessService;
    private final ObjectMapper objectMapper;

    public StreetlightSurveyService(
            SlCabinetMapper cabinetMapper,
            SlRoadMapper roadMapper,
            SlPoleMapper poleMapper,
            SlSurveyFileMapper fileMapper,
            LoadProjectMapper projectMapper,
            ProjectAccessService projectAccessService,
            ObjectMapper objectMapper) {
        this.cabinetMapper = cabinetMapper;
        this.roadMapper = roadMapper;
        this.poleMapper = poleMapper;
        this.fileMapper = fileMapper;
        this.projectMapper = projectMapper;
        this.projectAccessService = projectAccessService;
        this.objectMapper = objectMapper;
    }

    /**
     * 外链扫码上下文（非空时启用免登录本人未审核写保护）
     */
    public static class ShareWriteContext {
        private final Long projectId;
        private final Long shareId;
        private final String defaultDistrict;
        private final String surveyorName;
        private final String deviceId;

        public ShareWriteContext(Long projectId, Long shareId, String defaultDistrict, String surveyorName, String deviceId) {
            this.projectId = projectId;
            this.shareId = shareId;
            this.defaultDistrict = defaultDistrict != null ? defaultDistrict.trim() : "";
            this.surveyorName = surveyorName != null ? surveyorName.trim() : "";
            this.deviceId = deviceId != null ? deviceId.trim() : "";
        }

        public Long getProjectId() { return projectId; }
        public Long getShareId() { return shareId; }
        public String getDefaultDistrict() { return defaultDistrict; }
        public String getSurveyorName() { return surveyorName; }
        public String getDeviceId() { return deviceId; }
    }

    public static class ResolvedNodeScope {
        private final LoadProject node;
        private final boolean groupNode;
        private final List<Long> leafProjectIds;

        public ResolvedNodeScope(LoadProject node, boolean groupNode, List<Long> leafProjectIds) {
            this.node = node;
            this.groupNode = groupNode;
            this.leafProjectIds = leafProjectIds;
        }

        public LoadProject getNode() { return node; }
        public boolean isGroupNode() { return groupNode; }
        public List<Long> getLeafProjectIds() { return leafProjectIds; }
    }

    /**
     * 解析目标节点（支持单个 PROJECT 叶子节点，也支持父级 GROUP 目录向下聚合已授权叶子项目）
     */
    public ResolvedNodeScope resolveReadableScope(Long nodeId) {
        if (nodeId == null || nodeId <= 0L) {
            Long fallbackLeaf = projectAccessService.resolveTargetLeafProjectId(null);
            LoadProject p = projectMapper.selectById(fallbackLeaf);
            return new ResolvedNodeScope(p, false, Collections.singletonList(fallbackLeaf));
        }
        LoadProject target = projectMapper.selectById(nodeId);
        if (target == null) {
            throw new IllegalArgumentException("未找到指定项目或分组节点 (ID=" + nodeId + ")！");
        }
        if (!target.isGroupNode()) {
            projectAccessService.checkProjectReadable(nodeId);
            return new ResolvedNodeScope(target, false, Collections.singletonList(nodeId));
        }
        projectAccessService.checkCanViewTreeOrSummaryNode(nodeId);
        ProjectAccessService.AccessScope scope = projectAccessService.resolveCurrentScope();
        List<LoadProject> all = projectMapper.selectList(
                new LambdaQueryWrapper<LoadProject>().orderByAsc(LoadProject::getProjectId));
        List<Long> leafIds = new ArrayList<>();
        for (LoadProject p : all) {
            if (p.isGroupNode()) {
                continue;
            }
            if (!isDescendantOf(p, nodeId)) {
                continue;
            }
            if (scope.isUnrestricted() || scope.getAccessibleNodeIds().contains(p.getProjectId())) {
                leafIds.add(p.getProjectId());
            }
        }
        return new ResolvedNodeScope(target, true, leafIds);
    }

    public LoadProject assertWritableLeafProject(Long projectId) {
        return projectAccessService.checkLeafProjectExecutable(projectId);
    }

    /**
     * 查询路灯普查三层全景数据（PC 台账与地图纠偏共用）
     */
    public Map<String, Object> listOverview(
            Long nodeId,
            String district,
            String roadName,
            String auditStatus,
            String keyword,
            Boolean onlyNeedFix,
            Boolean onlyFault) {
        ResolvedNodeScope resolved = resolveReadableScope(nodeId);
        List<Long> projectIds = resolved.getLeafProjectIds();
        if (projectIds.isEmpty()) {
            Map<String, Object> empty = new LinkedHashMap<>();
            empty.put("projectId", resolved.getNode().getProjectId());
            empty.put("projectName", resolved.getNode().getProjectName());
            empty.put("isGroupNode", resolved.isGroupNode());
            empty.put("leafProjectIds", projectIds);
            empty.put("cabinets", Collections.emptyList());
            empty.put("roads", Collections.emptyList());
            empty.put("poles", Collections.emptyList());
            empty.put("districts", Collections.emptyList());
            return empty;
        }

        List<SlCabinet> cabinets = cabinetMapper.selectList(
                new LambdaQueryWrapper<SlCabinet>()
                        .in(SlCabinet::getProjectId, projectIds)
                        .orderByAsc(SlCabinet::getTempCode, SlCabinet::getCabinetId));
        List<SlRoad> roads = roadMapper.selectList(
                new LambdaQueryWrapper<SlRoad>()
                        .in(SlRoad::getProjectId, projectIds)
                        .orderByAsc(SlRoad::getRoadCode, SlRoad::getRoadId));
        List<SlPole> poles = poleMapper.selectList(
                new LambdaQueryWrapper<SlPole>()
                        .in(SlPole::getProjectId, projectIds)
                        .orderByAsc(SlPole::getRoadName, SlPole::getPoleNo, SlPole::getPoleId));
        List<SlSurveyFile> files = fileMapper.selectList(
                new LambdaQueryWrapper<SlSurveyFile>()
                        .in(SlSurveyFile::getProjectId, projectIds));

        enrichRelations(cabinets, roads, poles, files);

        // 汇总可用片区下拉选项（过滤前全量）
        Set<String> allDistricts = new TreeSet<>();
        for (SlCabinet c : cabinets) {
            if (notBlank(c.getDistrict())) allDistricts.add(c.getDistrict().trim());
        }
        for (SlRoad r : roads) {
            if (notBlank(r.getDistrict())) allDistricts.add(r.getDistrict().trim());
        }
        for (SlPole p : poles) {
            if (notBlank(p.getDistrict())) allDistricts.add(p.getDistrict().trim());
        }

        String dFilter = trimOrEmpty(district);
        String rFilter = trimOrEmpty(roadName);
        String aFilter = trimOrEmpty(auditStatus).toUpperCase();
        String kw = trimOrEmpty(keyword).toLowerCase();
        boolean needFixOnly = Boolean.TRUE.equals(onlyNeedFix);
        boolean faultOnly = Boolean.TRUE.equals(onlyFault);

        List<SlCabinet> filteredCabs = new ArrayList<>();
        for (SlCabinet c : cabinets) {
            if (!dFilter.isEmpty() && !dFilter.equals(trimOrEmpty(c.getDistrict()))) continue;
            if (!rFilter.isEmpty() && !trimOrEmpty(c.getRoadName()).contains(rFilter)) continue;
            if (!aFilter.isEmpty() && !aFilter.equalsIgnoreCase(trimOrEmpty(c.getAuditStatus()))) continue;
            if (needFixOnly && !isFlagTrue(c.getNeedMapFix())) continue;
            if (!kw.isEmpty() && !matchesCabinetKeyword(c, kw)) continue;
            filteredCabs.add(c);
        }

        List<SlRoad> filteredRoads = new ArrayList<>();
        for (SlRoad r : roads) {
            if (!dFilter.isEmpty() && !dFilter.equals(trimOrEmpty(r.getDistrict()))) continue;
            if (!rFilter.isEmpty() && !trimOrEmpty(r.getRoadName()).contains(rFilter)) continue;
            if (!kw.isEmpty() && !matchesRoadKeyword(r, kw)) continue;
            filteredRoads.add(r);
        }

        List<SlPole> filteredPoles = new ArrayList<>();
        for (SlPole p : poles) {
            if (!dFilter.isEmpty() && !dFilter.equals(trimOrEmpty(p.getDistrict()))) continue;
            if (!rFilter.isEmpty() && !trimOrEmpty(p.getRoadName()).contains(rFilter)) continue;
            if (!aFilter.isEmpty() && !aFilter.equalsIgnoreCase(trimOrEmpty(p.getAuditStatus()))) continue;
            if (needFixOnly && !isFlagTrue(p.getNeedMapFix())) continue;
            if (faultOnly && !isFaultOrHasIssue(p)) continue;
            if (!kw.isEmpty() && !matchesPoleKeyword(p, kw)) continue;
            filteredPoles.add(p);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("projectId", resolved.getNode().getProjectId());
        result.put("projectName", resolved.getNode().getProjectName());
        result.put("longitude", resolved.getNode().getLongitude());
        result.put("latitude", resolved.getNode().getLatitude());
        result.put("isGroupNode", resolved.isGroupNode());
        result.put("leafProjectIds", projectIds);
        result.put("districts", new ArrayList<>(allDistricts));
        result.put("cabinets", filteredCabs);
        result.put("roads", filteredRoads);
        result.put("poles", filteredPoles);
        return result;
    }

    /**
     * 免登录移动端引导读取同项目精简标注（防重采/漏采，不暴露敏感管理员信息）
     */
    public Map<String, Object> listPublicMapSnapshot(Long projectId) {
        List<SlCabinet> cabinets = cabinetMapper.selectList(
                new LambdaQueryWrapper<SlCabinet>()
                        .eq(SlCabinet::getProjectId, projectId)
                        .orderByAsc(SlCabinet::getTempCode, SlCabinet::getCabinetId));
        List<SlRoad> roads = roadMapper.selectList(
                new LambdaQueryWrapper<SlRoad>()
                        .eq(SlRoad::getProjectId, projectId)
                        .orderByAsc(SlRoad::getRoadCode, SlRoad::getRoadId));
        List<SlPole> poles = poleMapper.selectList(
                new LambdaQueryWrapper<SlPole>()
                        .eq(SlPole::getProjectId, projectId)
                        .orderByAsc(SlPole::getPoleId));
        List<SlSurveyFile> files = fileMapper.selectList(
                new LambdaQueryWrapper<SlSurveyFile>()
                        .eq(SlSurveyFile::getProjectId, projectId));
        enrichRelations(cabinets, roads, poles, files);

        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("cabinets", cabinets);
        snapshot.put("roads", roads);
        snapshot.put("poles", poles);
        return snapshot;
    }

    /**
     * 拓扑顺序批量幂等同步（配电箱 -> 路段 -> 灯杆），供 Dexie 离线队列一键同步与内部批量导入使用
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> syncBatch(
            Long projectId,
            List<SlCabinet> cabinets,
            List<SlRoad> roads,
            List<SlPole> poles,
            String operator,
            ShareWriteContext shareCtx) {
        if (shareCtx == null) {
            assertWritableLeafProject(projectId);
        }
        List<Map<String, Object>> syncedCabinets = new ArrayList<>();
        List<Map<String, Object>> syncedRoads = new ArrayList<>();
        List<Map<String, Object>> syncedPoles = new ArrayList<>();
        List<Map<String, Object>> errors = new ArrayList<>();

        if (cabinets != null) {
            for (SlCabinet c : cabinets) {
                try {
                    SlCabinet saved = upsertCabinetInternal(projectId, c, operator, shareCtx);
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("clientUuid", saved.getClientUuid());
                    item.put("cabinetId", saved.getCabinetId());
                    item.put("tempCode", saved.getTempCode());
                    syncedCabinets.add(item);
                } catch (Exception ex) {
                    errors.add(buildSyncError("CABINET", c != null ? c.getClientUuid() : "", ex.getMessage()));
                }
            }
        }
        if (roads != null) {
            for (SlRoad r : roads) {
                try {
                    SlRoad saved = upsertRoadInternal(projectId, r, operator, shareCtx);
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("clientUuid", saved.getClientUuid());
                    item.put("roadId", saved.getRoadId());
                    item.put("roadCode", saved.getRoadCode());
                    syncedRoads.add(item);
                } catch (Exception ex) {
                    errors.add(buildSyncError("ROAD", r != null ? r.getClientUuid() : "", ex.getMessage()));
                }
            }
        }
        if (poles != null) {
            for (SlPole p : poles) {
                try {
                    SlPole saved = upsertPoleInternal(projectId, p, operator, shareCtx);
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("clientUuid", saved.getClientUuid());
                    item.put("poleId", saved.getPoleId());
                    item.put("poleNo", saved.getPoleNo());
                    syncedPoles.add(item);
                } catch (Exception ex) {
                    errors.add(buildSyncError("POLE", p != null ? p.getClientUuid() : "", ex.getMessage()));
                }
            }
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("cabinets", syncedCabinets);
        summary.put("roads", syncedRoads);
        summary.put("poles", syncedPoles);
        summary.put("syncedCount", syncedCabinets.size() + syncedRoads.size() + syncedPoles.size());
        summary.put("errorCount", errors.size());
        summary.put("errors", errors);
        return summary;
    }

    @Transactional(rollbackFor = Exception.class)
    public SlCabinet saveCabinet(Long projectId, SlCabinet input, String operator, ShareWriteContext shareCtx) {
        if (shareCtx == null) {
            assertWritableLeafProject(projectId);
        }
        return upsertCabinetInternal(projectId, input, operator, shareCtx);
    }

    @Transactional(rollbackFor = Exception.class)
    public SlRoad saveRoad(Long projectId, SlRoad input, String operator, ShareWriteContext shareCtx) {
        if (shareCtx == null) {
            assertWritableLeafProject(projectId);
        }
        return upsertRoadInternal(projectId, input, operator, shareCtx);
    }

    @Transactional(rollbackFor = Exception.class)
    public SlPole savePole(Long projectId, SlPole input, String operator, ShareWriteContext shareCtx) {
        if (shareCtx == null) {
            assertWritableLeafProject(projectId);
        }
        return upsertPoleInternal(projectId, input, operator, shareCtx);
    }

    private SlCabinet upsertCabinetInternal(Long projectId, SlCabinet input, String operator, ShareWriteContext shareCtx) {
        if (input == null) {
            throw new IllegalArgumentException("配电箱数据不能为空！");
        }
        validateCoords(input.getLongitude(), input.getLatitude());
        String roadName = trimOrEmpty(input.getRoadName());
        if (roadName.isEmpty()) {
            throw new IllegalArgumentException("配电箱所在道路/路口不能为空！");
        }
        String clientUuid = normalizeUuid(input.getClientUuid());
        SlCabinet existing = findCabinetByUuidOrId(clientUuid, input.getCabinetId());
        if (existing != null) {
            if (!Objects.equals(existing.getProjectId(), projectId)) {
                throw new AccessDeniedException("不允许跨项目修改配电箱记录！");
            }
            if (shareCtx != null) {
                assertShareOwnerEditable(existing.getAuditStatus(), existing.getCreateDeviceId(), existing.getSurveyorName(), shareCtx);
            }
            copyCabinetFields(existing, input, shareCtx, operator, false);
            cabinetMapper.updateById(existing);
            return existing;
        }

        SlCabinet entity = new SlCabinet();
        entity.setProjectId(projectId);
        entity.setClientUuid(clientUuid);
        String tempCode = trimOrEmpty(input.getTempCode());
        if (tempCode.isEmpty()) {
            tempCode = generateNextCabinetCode(projectId);
        } else {
            tempCode = ensureUniqueCabinetCode(projectId, tempCode);
        }
        entity.setTempCode(tempCode);
        copyCabinetFields(entity, input, shareCtx, operator, true);
        if (shareCtx != null) {
            entity.setShareId(shareCtx.getShareId());
            entity.setCreateDeviceId(shareCtx.getDeviceId());
            entity.setCreateBy("share:" + safeShort(shareCtx.getSurveyorName(), 48));
        } else {
            entity.setCreateBy(notBlank(operator) ? operator : "admin");
        }
        entity.setCreateTime(new Date());
        entity.setDelFlag("0");
        entity.setDelToken(0L);
        cabinetMapper.insert(entity);
        return entity;
    }

    private SlRoad upsertRoadInternal(Long projectId, SlRoad input, String operator, ShareWriteContext shareCtx) {
        if (input == null) {
            throw new IllegalArgumentException("路段数据不能为空！");
        }
        String roadName = trimOrEmpty(input.getRoadName());
        if (roadName.isEmpty()) {
            throw new IllegalArgumentException("道路名称不能为空！");
        }
        String clientUuid = normalizeUuid(input.getClientUuid());
        SlRoad existing = findRoadByUuidOrId(clientUuid, input.getRoadId());
        if (existing != null) {
            if (!Objects.equals(existing.getProjectId(), projectId)) {
                throw new AccessDeniedException("不允许跨项目修改路段模板！");
            }
            if (shareCtx != null) {
                assertShareOwnerEditable("SUBMITTED", existing.getCreateDeviceId(), existing.getSurveyorName(), shareCtx);
            }
            copyRoadFields(existing, input, shareCtx, operator, false);
            roadMapper.updateById(existing);
            return existing;
        }

        SlRoad entity = new SlRoad();
        entity.setProjectId(projectId);
        entity.setClientUuid(clientUuid);
        String roadCode = trimOrEmpty(input.getRoadCode());
        if (roadCode.isEmpty()) {
            roadCode = generateNextRoadCode(projectId);
        } else {
            roadCode = ensureUniqueRoadCode(projectId, roadCode);
        }
        entity.setRoadCode(roadCode);
        copyRoadFields(entity, input, shareCtx, operator, true);
        if (shareCtx != null) {
            entity.setShareId(shareCtx.getShareId());
            entity.setCreateDeviceId(shareCtx.getDeviceId());
            entity.setCreateBy("share:" + safeShort(shareCtx.getSurveyorName(), 48));
        } else {
            entity.setCreateBy(notBlank(operator) ? operator : "admin");
        }
        entity.setCreateTime(new Date());
        entity.setDelFlag("0");
        entity.setDelToken(0L);
        roadMapper.insert(entity);
        return entity;
    }

    private SlPole upsertPoleInternal(Long projectId, SlPole input, String operator, ShareWriteContext shareCtx) {
        if (input == null) {
            throw new IllegalArgumentException("灯杆数据不能为空！");
        }
        validateCoords(input.getLongitude(), input.getLatitude());
        String roadName = trimOrEmpty(input.getRoadName());
        if (roadName.isEmpty()) {
            throw new IllegalArgumentException("灯杆所属道路名称不能为空！");
        }
        String clientUuid = normalizeUuid(input.getClientUuid());
        SlPole existing = findPoleByUuidOrId(clientUuid, input.getPoleId());
        if (existing != null) {
            if (!Objects.equals(existing.getProjectId(), projectId)) {
                throw new AccessDeniedException("不允许跨项目修改灯杆记录！");
            }
            if (shareCtx != null) {
                assertShareOwnerEditable(existing.getAuditStatus(), existing.getCreateDeviceId(), existing.getSurveyorName(), shareCtx);
            }
            copyPoleFields(existing, input, shareCtx, operator, false);
            poleMapper.updateById(existing);
            return existing;
        }

        SlPole entity = new SlPole();
        entity.setProjectId(projectId);
        entity.setClientUuid(clientUuid);
        copyPoleFields(entity, input, shareCtx, operator, true);
        if (shareCtx != null) {
            entity.setShareId(shareCtx.getShareId());
            entity.setCreateDeviceId(shareCtx.getDeviceId());
            entity.setCreateBy("share:" + safeShort(shareCtx.getSurveyorName(), 48));
        } else {
            entity.setCreateBy(notBlank(operator) ? operator : "admin");
        }
        entity.setCreateTime(new Date());
        entity.setDelFlag("0");
        entity.setDelToken(0L);
        poleMapper.insert(entity);
        return entity;
    }

    private void copyCabinetFields(SlCabinet dst, SlCabinet src, ShareWriteContext shareCtx, String operator, boolean creating) {
        if (!creating && notBlank(src.getTempCode()) && !src.getTempCode().trim().equals(dst.getTempCode())) {
            dst.setTempCode(ensureUniqueCabinetCode(dst.getProjectId(), src.getTempCode().trim()));
        }
        dst.setExistingCode(safeShort(src.getExistingCode(), 64));
        if (shareCtx == null && src.getAssetCode() != null) {
            dst.setAssetCode(safeShort(src.getAssetCode(), 64));
        }
        String district = trimOrEmpty(src.getDistrict());
        if (district.isEmpty() && shareCtx != null) {
            district = shareCtx.getDefaultDistrict();
        }
        dst.setDistrict(safeShort(district, 64));
        dst.setRoadName(safeShort(src.getRoadName(), 128));
        dst.setCabinetOwnership(defaultIfBlank(src.getCabinetOwnership(), "UNKNOWN"));
        dst.setPhaseType(defaultIfBlank(src.getPhaseType(), "UNKNOWN"));
        dst.setMainBreakerAmp(src.getMainBreakerAmp() != null && src.getMainBreakerAmp() >= 0 ? src.getMainBreakerAmp() : null);
        dst.setCtRatio(defaultIfBlank(src.getCtRatio(), "UNKNOWN"));
        dst.setLoopCount(src.getLoopCount() != null && src.getLoopCount() >= 0 ? src.getLoopCount() : null);
        dst.setContactorSpec(safeShort(src.getContactorSpec(), 64));
        dst.setControlMode(defaultIfBlank(src.getControlMode(), "UNKNOWN"));
        dst.setCurrentSchedule(defaultIfBlank(src.getCurrentSchedule(), "UNKNOWN"));
        dst.setMeterAccountNo(safeShort(src.getMeterAccountNo(), 64));
        dst.setMeterAssetNo(safeShort(src.getMeterAssetNo(), 64));
        dst.setMeterReading(src.getMeterReading());
        dst.setHasRcd(normalizeNullableFlag(src.getHasRcd()));
        dst.setSpaceStatus(defaultIfBlank(src.getSpaceStatus(), "ENOUGH"));
        dst.setSignalLevel(src.getSignalLevel() != null && src.getSignalLevel() >= 1 && src.getSignalLevel() <= 3 ? src.getSignalLevel() : null);
        dst.setHasMixedLoad(normalizeNullableFlag(src.getHasMixedLoad()));
        dst.setMixedLoadTypesJson(normalizeJsonArrayString(src.getMixedLoadTypesJson()));
        dst.setEstLampCount(src.getEstLampCount() != null && src.getEstLampCount() >= 0 ? src.getEstLampCount() : null);
        dst.setLongitude(src.getLongitude().setScale(6, RoundingMode.HALF_UP));
        dst.setLatitude(src.getLatitude().setScale(6, RoundingMode.HALF_UP));
        dst.setGpsAccuracy(src.getGpsAccuracy());
        dst.setIsCoordAdjusted(isFlagTrue(src.getIsCoordAdjusted()) ? 1 : 0);
        dst.setNeedMapFix(isFlagTrue(src.getNeedMapFix()) ? 1 : 0);
        if (shareCtx == null) {
            if (src.getIotDeviceUid() != null) dst.setIotDeviceUid(safeShort(src.getIotDeviceUid(), 64));
            if (src.getCommProtocol() != null) dst.setCommProtocol(safeShort(src.getCommProtocol(), 24));
            if (notBlank(src.getLifecycleStage()) && VALID_LIFECYCLE.contains(src.getLifecycleStage().trim().toUpperCase())) {
                dst.setLifecycleStage(src.getLifecycleStage().trim().toUpperCase());
            } else if (creating) {
                dst.setLifecycleStage("SURVEY");
            }
            if (notBlank(src.getAuditStatus()) && VALID_AUDIT.contains(src.getAuditStatus().trim().toUpperCase())) {
                dst.setAuditStatus(src.getAuditStatus().trim().toUpperCase());
            } else if (creating) {
                dst.setAuditStatus("SUBMITTED");
            }
            if (src.getAuditRemark() != null) dst.setAuditRemark(safeShort(src.getAuditRemark(), 500));
        } else {
            if (creating) {
                dst.setLifecycleStage("SURVEY");
                dst.setAuditStatus("SUBMITTED");
            }
        }
        dst.setRemark(safeShort(src.getRemark(), 1000));
        String surveyor = trimOrEmpty(src.getSurveyorName());
        if (surveyor.isEmpty() && shareCtx != null) {
            surveyor = shareCtx.getSurveyorName();
        }
        if (surveyor.isEmpty() && notBlank(operator)) {
            surveyor = operator;
        }
        dst.setSurveyorName(safeShort(surveyor, 64));
        dst.setUpdateBy(shareCtx != null ? "share:" + safeShort(shareCtx.getSurveyorName(), 48) : defaultIfBlank(operator, "admin"));
        dst.setUpdateTime(new Date());
    }

    private void copyRoadFields(SlRoad dst, SlRoad src, ShareWriteContext shareCtx, String operator, boolean creating) {
        if (!creating && notBlank(src.getRoadCode()) && !src.getRoadCode().trim().equals(dst.getRoadCode())) {
            dst.setRoadCode(ensureUniqueRoadCode(dst.getProjectId(), src.getRoadCode().trim()));
        }
        String district = trimOrEmpty(src.getDistrict());
        if (district.isEmpty() && shareCtx != null) {
            district = shareCtx.getDefaultDistrict();
        }
        dst.setDistrict(safeShort(district, 64));
        dst.setRoadName(safeShort(src.getRoadName(), 128));
        dst.setRoadGrade(defaultIfBlank(src.getRoadGrade(), "SECONDARY"));
        dst.setDefaultCabinetUuid(notBlank(src.getDefaultCabinetUuid()) ? src.getDefaultCabinetUuid().trim() : null);
        String gran = defaultIfBlank(src.getSurveyGranularity(), "FULL").toUpperCase();
        dst.setSurveyGranularity("SAMPLE".equals(gran) ? "SAMPLE" : "FULL");
        dst.setEstPoleCount(src.getEstPoleCount() != null && src.getEstPoleCount() >= 0 ? src.getEstPoleCount() : null);
        dst.setRoadWidth(src.getRoadWidth());
        dst.setPoleSpacing(src.getPoleSpacing());
        dst.setLayoutType(defaultIfBlank(src.getLayoutType(), "DOUBLE_SYM"));
        dst.setTypicalFixtureStyle(defaultIfBlank(src.getTypicalFixtureStyle(), "STANDARD_ARM"));
        dst.setArmDiameterMm(src.getArmDiameterMm());
        dst.setMountType(defaultIfBlank(src.getMountType(), "SIDE"));
        dst.setLedDimmingCap(defaultIfBlank(src.getLedDimmingCap(), "UNKNOWN"));
        dst.setBallastType(defaultIfBlank(src.getBallastType(), "UNKNOWN"));
        dst.setLiftTruckAccess(defaultIfBlank(src.getLiftTruckAccess(), "EASY"));
        dst.setPlannedStrategy(defaultIfBlank(src.getPlannedStrategy(), "TBD"));
        if (creating) {
            dst.setLifecycleStage("SURVEY");
        } else if (shareCtx == null && notBlank(src.getLifecycleStage()) && VALID_LIFECYCLE.contains(src.getLifecycleStage().trim().toUpperCase())) {
            dst.setLifecycleStage(src.getLifecycleStage().trim().toUpperCase());
        }
        dst.setRemark(safeShort(src.getRemark(), 1000));
        String surveyor = trimOrEmpty(src.getSurveyorName());
        if (surveyor.isEmpty() && shareCtx != null) {
            surveyor = shareCtx.getSurveyorName();
        }
        if (surveyor.isEmpty() && notBlank(operator)) {
            surveyor = operator;
        }
        dst.setSurveyorName(safeShort(surveyor, 64));
        dst.setUpdateBy(shareCtx != null ? "share:" + safeShort(shareCtx.getSurveyorName(), 48) : defaultIfBlank(operator, "admin"));
        dst.setUpdateTime(new Date());
    }

    private void copyPoleFields(SlPole dst, SlPole src, ShareWriteContext shareCtx, String operator, boolean creating) {
        dst.setRoadUuid(notBlank(src.getRoadUuid()) ? src.getRoadUuid().trim() : null);
        dst.setCabinetUuid(notBlank(src.getCabinetUuid()) ? src.getCabinetUuid().trim() : null);
        String district = trimOrEmpty(src.getDistrict());
        if (district.isEmpty() && shareCtx != null) {
            district = shareCtx.getDefaultDistrict();
        }
        dst.setDistrict(safeShort(district, 64));
        dst.setRoadName(safeShort(src.getRoadName(), 128));
        dst.setPoleNo(safeShort(src.getPoleNo(), 64));
        dst.setExistingCode(safeShort(src.getExistingCode(), 64));
        if (shareCtx == null && src.getAssetCode() != null) {
            dst.setAssetCode(safeShort(src.getAssetCode(), 64));
        }

        String role = defaultIfBlank(src.getPointRole(), "SINGLE").toUpperCase();
        if (!VALID_POINT_ROLES.contains(role)) {
            role = "SINGLE";
        }
        dst.setPointRole(role);
        int rep = src.getRepPoleCount() != null ? src.getRepPoleCount() : ("BOUNDARY".equals(role) ? 0 : 1);
        if ("SINGLE".equals(role)) {
            rep = 1;
        } else if ("BOUNDARY".equals(role)) {
            rep = 0;
        } else if (rep < 0) {
            rep = 0;
        }
        dst.setRepPoleCount(rep);

        dst.setFixtureStyle(defaultIfBlank(src.getFixtureStyle(), "STANDARD_ARM"));
        String lampType = defaultIfBlank(src.getLampType(), "HPS").toUpperCase();
        if (!VALID_LAMP_TYPES.contains(lampType)) {
            lampType = "OTHER";
        }
        dst.setLampType(lampType);
        dst.setMainHeadCount(src.getMainHeadCount() != null && src.getMainHeadCount() >= 0 ? src.getMainHeadCount() : 1);
        dst.setMainPowerW(src.getMainPowerW() != null && src.getMainPowerW() >= 0 ? src.getMainPowerW() : 0);
        dst.setSubHeadCount(src.getSubHeadCount() != null && src.getSubHeadCount() >= 0 ? src.getSubHeadCount() : 0);
        dst.setSubPowerW(src.getSubPowerW() != null && src.getSubPowerW() >= 0 ? src.getSubPowerW() : 0);
        dst.setLedDimmingCap(defaultIfBlank(src.getLedDimmingCap(), "UNKNOWN"));
        if (src.getRetrofitPowerW() != null && src.getRetrofitPowerW() >= 0) {
            dst.setRetrofitPowerW(src.getRetrofitPowerW());
        }
        dst.setPowerMode(defaultIfBlank(src.getPowerMode(), "UNKNOWN"));
        dst.setSocketType(defaultIfBlank(src.getSocketType(), "NONE"));
        dst.setPoleMaterial(defaultIfBlank(src.getPoleMaterial(), "STEEL"));
        dst.setPoleHeightBand(defaultIfBlank(src.getPoleHeightBand(), "10M"));
        dst.setAccessDoorStatus(defaultIfBlank(src.getAccessDoorStatus(), "GOOD"));
        dst.setHasPoleBreaker(normalizeNullableFlag(src.getHasPoleBreaker()));
        dst.setTreeOcclusion(defaultIfBlank(src.getTreeOcclusion(), "NONE"));
        dst.setAttachmentsJson(normalizeJsonArrayString(src.getAttachmentsJson()));
        String status = defaultIfBlank(src.getLampStatus(), "UNKNOWN").toUpperCase();
        if (!VALID_LAMP_STATUS.contains(status)) {
            status = "UNKNOWN";
        }
        dst.setLampStatus(status);
        dst.setPoleIssuesJson(normalizeJsonArrayString(src.getPoleIssuesJson()));

        dst.setLongitude(src.getLongitude().setScale(6, RoundingMode.HALF_UP));
        dst.setLatitude(src.getLatitude().setScale(6, RoundingMode.HALF_UP));
        dst.setGpsAccuracy(src.getGpsAccuracy());
        dst.setIsCoordAdjusted(isFlagTrue(src.getIsCoordAdjusted()) ? 1 : 0);
        dst.setNeedMapFix(isFlagTrue(src.getNeedMapFix()) ? 1 : 0);

        if (shareCtx == null) {
            if (src.getIotDeviceUid() != null) dst.setIotDeviceUid(safeShort(src.getIotDeviceUid(), 64));
            if (src.getCommProtocol() != null) dst.setCommProtocol(safeShort(src.getCommProtocol(), 24));
            if (notBlank(src.getLifecycleStage()) && VALID_LIFECYCLE.contains(src.getLifecycleStage().trim().toUpperCase())) {
                dst.setLifecycleStage(src.getLifecycleStage().trim().toUpperCase());
            } else if (creating) {
                dst.setLifecycleStage("SURVEY");
            }
            if (notBlank(src.getAuditStatus()) && VALID_AUDIT.contains(src.getAuditStatus().trim().toUpperCase())) {
                dst.setAuditStatus(src.getAuditStatus().trim().toUpperCase());
            } else if (creating) {
                dst.setAuditStatus("SUBMITTED");
            }
            if (src.getAuditRemark() != null) dst.setAuditRemark(safeShort(src.getAuditRemark(), 500));
        } else if (creating) {
            dst.setLifecycleStage("SURVEY");
            dst.setAuditStatus("SUBMITTED");
        }
        dst.setRemark(safeShort(src.getRemark(), 1000));
        String surveyor = trimOrEmpty(src.getSurveyorName());
        if (surveyor.isEmpty() && shareCtx != null) {
            surveyor = shareCtx.getSurveyorName();
        }
        if (surveyor.isEmpty() && notBlank(operator)) {
            surveyor = operator;
        }
        dst.setSurveyorName(safeShort(surveyor, 64));
        dst.setUpdateBy(shareCtx != null ? "share:" + safeShort(shareCtx.getSurveyorName(), 48) : defaultIfBlank(operator, "admin"));
        dst.setUpdateTime(new Date());
    }

    /**
     * PC 端批量纠偏（道路名/片区/配电箱归属）
     */
    @Transactional(rollbackFor = Exception.class)
    public int batchUpdatePoles(
            Long projectId,
            List<Long> poleIds,
            String district,
            String roadName,
            String roadUuid,
            String cabinetUuid,
            String operator) {
        assertWritableLeafProject(projectId);
        if (poleIds == null || poleIds.isEmpty()) {
            throw new IllegalArgumentException("请选择至少一条灯杆记录！");
        }
        List<SlPole> poles = poleMapper.selectList(
                new LambdaQueryWrapper<SlPole>()
                        .eq(SlPole::getProjectId, projectId)
                        .in(SlPole::getPoleId, poleIds));
        int updated = 0;
        Date now = new Date();
        for (SlPole p : poles) {
            if (district != null) p.setDistrict(safeShort(district, 64));
            if (notBlank(roadName)) p.setRoadName(safeShort(roadName, 128));
            if (roadUuid != null) p.setRoadUuid(notBlank(roadUuid) ? roadUuid.trim() : null);
            if (cabinetUuid != null) p.setCabinetUuid(notBlank(cabinetUuid) ? cabinetUuid.trim() : null);
            p.setUpdateBy(defaultIfBlank(operator, "admin"));
            p.setUpdateTime(now);
            poleMapper.updateById(p);
            updated++;
        }
        return updated;
    }

    /**
     * PC 端地图拖拽单点坐标纠偏（配电箱或灯杆）
     */
    @Transactional(rollbackFor = Exception.class)
    public void updateCoords(Long projectId, String targetType, Long targetId, BigDecimal lng, BigDecimal lat, String operator) {
        assertWritableLeafProject(projectId);
        validateCoords(lng, lat);
        String type = trimOrEmpty(targetType).toUpperCase();
        if ("CABINET".equals(type)) {
            SlCabinet cab = cabinetMapper.selectById(targetId);
            if (cab == null || !Objects.equals(cab.getProjectId(), projectId)) {
                throw new IllegalArgumentException("未找到对应配电箱记录！");
            }
            cab.setLongitude(lng.setScale(6, RoundingMode.HALF_UP));
            cab.setLatitude(lat.setScale(6, RoundingMode.HALF_UP));
            cab.setIsCoordAdjusted(1);
            cab.setNeedMapFix(0);
            cab.setUpdateBy(defaultIfBlank(operator, "admin"));
            cab.setUpdateTime(new Date());
            cabinetMapper.updateById(cab);
        } else if ("POLE".equals(type)) {
            SlPole pole = poleMapper.selectById(targetId);
            if (pole == null || !Objects.equals(pole.getProjectId(), projectId)) {
                throw new IllegalArgumentException("未找到对应灯杆记录！");
            }
            pole.setLongitude(lng.setScale(6, RoundingMode.HALF_UP));
            pole.setLatitude(lat.setScale(6, RoundingMode.HALF_UP));
            pole.setIsCoordAdjusted(1);
            pole.setNeedMapFix(0);
            pole.setUpdateBy(defaultIfBlank(operator, "admin"));
            pole.setUpdateTime(new Date());
            poleMapper.updateById(pole);
        } else {
            throw new IllegalArgumentException("不支持的坐标纠偏目标类型: " + targetType);
        }
    }

    /**
     * PC 端批量审核与二期生命周期转正（APPROVED / REJECTED + 可选 promoteToActive）
     */
    @Transactional(rollbackFor = Exception.class)
    public int batchAudit(
            Long projectId,
            String targetType,
            List<Long> ids,
            String auditStatus,
            String auditRemark,
            boolean promoteToActive,
            String operator) {
        assertWritableLeafProject(projectId);
        if (ids == null || ids.isEmpty()) {
            throw new IllegalArgumentException("请选择需要审核的记录！");
        }
        String status = trimOrEmpty(auditStatus).toUpperCase();
        if (!VALID_AUDIT.contains(status)) {
            throw new IllegalArgumentException("无效的审核状态: " + auditStatus);
        }
        String type = trimOrEmpty(targetType).toUpperCase();
        Date now = new Date();
        int count = 0;
        if ("CABINET".equals(type)) {
            List<SlCabinet> list = cabinetMapper.selectList(
                    new LambdaQueryWrapper<SlCabinet>()
                            .eq(SlCabinet::getProjectId, projectId)
                            .in(SlCabinet::getCabinetId, ids));
            for (SlCabinet c : list) {
                c.setAuditStatus(status);
                c.setAuditRemark(safeShort(auditRemark, 500));
                if ("APPROVED".equals(status) && promoteToActive) {
                    c.setLifecycleStage("ACTIVE");
                    if (!notBlank(c.getAssetCode())) {
                        c.setAssetCode("AST-" + c.getTempCode());
                    }
                }
                c.setUpdateBy(defaultIfBlank(operator, "admin"));
                c.setUpdateTime(now);
                cabinetMapper.updateById(c);
                count++;
            }
        } else if ("POLE".equals(type)) {
            List<SlPole> list = poleMapper.selectList(
                    new LambdaQueryWrapper<SlPole>()
                            .eq(SlPole::getProjectId, projectId)
                            .in(SlPole::getPoleId, ids));
            for (SlPole p : list) {
                p.setAuditStatus(status);
                p.setAuditRemark(safeShort(auditRemark, 500));
                if ("APPROVED".equals(status) && promoteToActive) {
                    p.setLifecycleStage("ACTIVE");
                    if (!notBlank(p.getAssetCode())) {
                        String suffix = notBlank(p.getPoleNo()) ? p.getPoleNo() : String.valueOf(p.getPoleId());
                        p.setAssetCode("AST-P-" + suffix);
                    }
                }
                p.setUpdateBy(defaultIfBlank(operator, "admin"));
                p.setUpdateTime(now);
                poleMapper.updateById(p);
                count++;
            }
        } else {
            throw new IllegalArgumentException("不支持的审核目标类型: " + targetType);
        }
        return count;
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteTarget(Long projectId, String targetType, Long id, String clientUuid, ShareWriteContext shareCtx) {
        if (shareCtx == null) {
            assertWritableLeafProject(projectId);
        }
        String type = trimOrEmpty(targetType).toUpperCase();
        if ("CABINET".equals(type)) {
            SlCabinet cab = findCabinetByUuidOrId(clientUuid, id);
            if (cab == null || !Objects.equals(cab.getProjectId(), projectId)) {
                throw new IllegalArgumentException("未找到对应配电箱记录！");
            }
            if (shareCtx != null) {
                assertShareOwnerEditable(cab.getAuditStatus(), cab.getCreateDeviceId(), cab.getSurveyorName(), shareCtx);
            }
            cabinetMapper.deleteById(cab.getCabinetId());
            fileMapper.delete(new LambdaQueryWrapper<SlSurveyFile>()
                    .eq(SlSurveyFile::getProjectId, projectId)
                    .eq(SlSurveyFile::getTargetType, "CABINET")
                    .eq(SlSurveyFile::getTargetUuid, cab.getClientUuid()));
        } else if ("ROAD".equals(type)) {
            SlRoad road = findRoadByUuidOrId(clientUuid, id);
            if (road == null || !Objects.equals(road.getProjectId(), projectId)) {
                throw new IllegalArgumentException("未找到对应路段记录！");
            }
            if (shareCtx != null) {
                assertShareOwnerEditable("SUBMITTED", road.getCreateDeviceId(), road.getSurveyorName(), shareCtx);
            }
            roadMapper.deleteById(road.getRoadId());
        } else if ("POLE".equals(type)) {
            SlPole pole = findPoleByUuidOrId(clientUuid, id);
            if (pole == null || !Objects.equals(pole.getProjectId(), projectId)) {
                throw new IllegalArgumentException("未找到对应灯杆记录！");
            }
            if (shareCtx != null) {
                assertShareOwnerEditable(pole.getAuditStatus(), pole.getCreateDeviceId(), pole.getSurveyorName(), shareCtx);
            }
            poleMapper.deleteById(pole.getPoleId());
            fileMapper.delete(new LambdaQueryWrapper<SlSurveyFile>()
                    .eq(SlSurveyFile::getProjectId, projectId)
                    .eq(SlSurveyFile::getTargetType, "POLE")
                    .eq(SlSurveyFile::getTargetUuid, pole.getClientUuid()));
        } else {
            throw new IllegalArgumentException("不支持的删除类型: " + targetType);
        }
    }

    /**
     * 普查统计看板：真实功率核算（含钠灯镇流器损耗、剔除太阳能）、故障清册、箱杆/路段对账预警及 BOM 初判
     */
    public Map<String, Object> getDashboardStats(Long nodeId) {
        ResolvedNodeScope resolved = resolveReadableScope(nodeId);
        List<Long> projectIds = resolved.getLeafProjectIds();

        List<SlCabinet> cabinets = projectIds.isEmpty() ? Collections.emptyList()
                : cabinetMapper.selectList(new LambdaQueryWrapper<SlCabinet>().in(SlCabinet::getProjectId, projectIds));
        List<SlRoad> roads = projectIds.isEmpty() ? Collections.emptyList()
                : roadMapper.selectList(new LambdaQueryWrapper<SlRoad>().in(SlRoad::getProjectId, projectIds));
        List<SlPole> poles = projectIds.isEmpty() ? Collections.emptyList()
                : poleMapper.selectList(new LambdaQueryWrapper<SlPole>().in(SlPole::getProjectId, projectIds));
        List<SlSurveyFile> files = projectIds.isEmpty() ? Collections.emptyList()
                : fileMapper.selectList(new LambdaQueryWrapper<SlSurveyFile>().in(SlSurveyFile::getProjectId, projectIds));

        enrichRelations(cabinets, roads, poles, files);

        Map<String, SlRoad> roadByUuid = new HashMap<>();
        for (SlRoad r : roads) {
            roadByUuid.put(r.getClientUuid(), r);
        }

        int totalPoleCount = 0;
        int singleModePoles = 0;
        int sampleModePoles = 0;
        int totalHeadCount = 0;
        int solarPoleCount = 0;
        double solarPowerKw = 0.0;
        double gridNominalPowerKw = 0.0;
        double gridRealPowerKw = 0.0;

        int testedPoleCount = 0;
        int faultPoleCount = 0;
        int issuePoleCount = 0;

        int needMapFixCount = 0;
        int lowAccuracyCount = 0;
        int unboundCabinetPoleCount = 0;
        int unknownLampStatusCount = 0;
        int unknownPowerModeCount = 0;

        // BOM 选型预判计数
        int hpsMhPoles = 0;
        int ledDimmablePoles = 0;
        int ledNonDimmablePoles = 0;
        int ledUnknownDimPoles = 0;
        int nightOnlyPoles = 0;
        int alwaysOnPoles = 0;
        int noSocketSteelPoles = 0;
        int noDoorOrSealedPoles = 0;
        int highMastPoles = 0;
        int dualAsymmetricPoles = 0;

        Map<String, Map<String, Object>> byLampType = new LinkedHashMap<>();
        Map<String, Integer> byHeightBand = new LinkedHashMap<>();
        Map<String, Integer> byFixtureStyle = new LinkedHashMap<>();
        Map<String, Map<String, Object>> byDistrict = new LinkedHashMap<>();
        Map<String, Integer> byAuditStatus = new LinkedHashMap<>();
        Map<String, Integer> byPowerMode = new LinkedHashMap<>();
        Map<String, Integer> bySocketType = new LinkedHashMap<>();

        List<Map<String, Object>> faultList = new ArrayList<>();

        for (SlPole p : poles) {
            int rep = p.getRepPoleCount() != null ? Math.max(0, p.getRepPoleCount()) : 1;
            int mainH = p.getMainHeadCount() != null ? Math.max(0, p.getMainHeadCount()) : 0;
            int mainW = p.getMainPowerW() != null ? Math.max(0, p.getMainPowerW()) : 0;
            int subH = p.getSubHeadCount() != null ? Math.max(0, p.getSubHeadCount()) : 0;
            int subW = p.getSubPowerW() != null ? Math.max(0, p.getSubPowerW()) : 0;
            int headsPerPole = mainH + subH;
            double nominalWPerPole = (double) mainH * mainW + (double) subH * subW;

            SlRoad road = p.getRoadUuid() != null ? roadByUuid.get(p.getRoadUuid()) : null;
            double ballastK = resolveBallastFactor(p.getLampType(), road != null ? road.getBallastType() : "UNKNOWN");
            double nominalKw = (rep * nominalWPerPole) / 1000.0;
            double realKw = nominalKw * ballastK;

            totalPoleCount += rep;
            if ("SINGLE".equalsIgnoreCase(p.getPointRole())) {
                singleModePoles += rep;
            } else {
                sampleModePoles += rep;
            }
            totalHeadCount += rep * headsPerPole;

            String lt = defaultIfBlank(p.getLampType(), "OTHER").toUpperCase();
            if ("SOLAR".equals(lt)) {
                solarPoleCount += rep;
                solarPowerKw += nominalKw;
            } else {
                gridNominalPowerKw += nominalKw;
                gridRealPowerKw += realKw;
            }

            // 按光源统计
            Map<String, Object> ltAgg = byLampType.computeIfAbsent(lt, k -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("lampType", k);
                m.put("poleCount", 0);
                m.put("headCount", 0);
                m.put("nominalPowerKw", 0.0);
                m.put("realPowerKw", 0.0);
                return m;
            });
            ltAgg.put("poleCount", ((Integer) ltAgg.get("poleCount")) + rep);
            ltAgg.put("headCount", ((Integer) ltAgg.get("headCount")) + rep * headsPerPole);
            ltAgg.put("nominalPowerKw", round3(((Double) ltAgg.get("nominalPowerKw")) + nominalKw));
            ltAgg.put("realPowerKw", round3(((Double) ltAgg.get("realPowerKw")) + ("SOLAR".equals(lt) ? nominalKw : realKw)));

            // 按片区统计
            String dist = notBlank(p.getDistrict()) ? p.getDistrict().trim() : "未分片区";
            Map<String, Object> dAgg = byDistrict.computeIfAbsent(dist, k -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("district", k);
                m.put("poleCount", 0);
                m.put("headCount", 0);
                m.put("realPowerKw", 0.0);
                m.put("faultCount", 0);
                return m;
            });
            dAgg.put("poleCount", ((Integer) dAgg.get("poleCount")) + rep);
            dAgg.put("headCount", ((Integer) dAgg.get("headCount")) + rep * headsPerPole);
            if (!"SOLAR".equals(lt)) {
                dAgg.put("realPowerKw", round3(((Double) dAgg.get("realPowerKw")) + realKw));
            }

            incMap(byHeightBand, defaultIfBlank(p.getPoleHeightBand(), "10M"), rep);
            incMap(byFixtureStyle, defaultIfBlank(p.getFixtureStyle(), "STANDARD_ARM"), rep);
            incMap(byAuditStatus, defaultIfBlank(p.getAuditStatus(), "SUBMITTED"), 1);
            incMap(byPowerMode, defaultIfBlank(p.getPowerMode(), "UNKNOWN"), rep);
            incMap(bySocketType, defaultIfBlank(p.getSocketType(), "NONE"), rep);

            // 故障率（严格剔除 UNKNOWN 白天未测）
            String ls = defaultIfBlank(p.getLampStatus(), "UNKNOWN").toUpperCase();
            List<String> issues = parseJsonStringList(p.getPoleIssuesJson());
            boolean lampFault = "OFF".equals(ls) || "FLICKER".equals(ls) || "MISSING_HEAD".equals(ls);
            if ("UNKNOWN".equals(ls)) {
                unknownLampStatusCount++;
            } else {
                testedPoleCount += Math.max(1, rep > 0 ? rep : 1);
                if (lampFault) {
                    int fc = Math.max(1, rep > 0 ? rep : 1);
                    faultPoleCount += fc;
                    dAgg.put("faultCount", ((Integer) dAgg.get("faultCount")) + fc);
                }
            }
            if (!issues.isEmpty()) {
                issuePoleCount++;
            }
            if (lampFault || !issues.isEmpty()) {
                Map<String, Object> fItem = new LinkedHashMap<>();
                fItem.put("poleId", p.getPoleId());
                fItem.put("district", p.getDistrict());
                fItem.put("roadName", p.getRoadName());
                fItem.put("poleNo", p.getPoleNo());
                fItem.put("cabinetTempCode", p.getCabinetTempCode());
                fItem.put("lampStatus", ls);
                fItem.put("poleIssues", issues);
                fItem.put("surveyorName", p.getSurveyorName());
                fItem.put("longitude", p.getLongitude());
                fItem.put("latitude", p.getLatitude());
                faultList.add(fItem);
            }

            // 质量统计
            if (isFlagTrue(p.getNeedMapFix())) needMapFixCount++;
            if (p.getGpsAccuracy() != null && p.getGpsAccuracy().doubleValue() > 25.0) lowAccuracyCount++;
            if (!notBlank(p.getCabinetUuid()) && !"SOLAR".equals(lt)) unboundCabinetPoleCount++;
            if ("UNKNOWN".equalsIgnoreCase(p.getPowerMode())) unknownPowerModeCount += rep;

            // BOM 初判
            if ("HPS".equals(lt) || "METAL_HALIDE".equals(lt)) {
                hpsMhPoles += rep;
            } else if ("LED".equals(lt)) {
                String dim = defaultIfBlank(p.getLedDimmingCap(), "UNKNOWN").toUpperCase();
                if (dim.startsWith("DIMMABLE")) ledDimmablePoles += rep;
                else if ("NON_DIMMABLE".equals(dim)) ledNonDimmablePoles += rep;
                else ledUnknownDimPoles += rep;
            }
            if ("NIGHT_ONLY".equalsIgnoreCase(p.getPowerMode())) nightOnlyPoles += rep;
            if ("ALWAYS_ON".equalsIgnoreCase(p.getPowerMode())) alwaysOnPoles += rep;
            if ("STEEL".equalsIgnoreCase(p.getPoleMaterial()) && "NONE".equalsIgnoreCase(p.getSocketType())) {
                noSocketSteelPoles += rep;
            }
            if ("NONE".equalsIgnoreCase(p.getAccessDoorStatus()) || "DAMAGED_SEALED".equalsIgnoreCase(p.getAccessDoorStatus())
                    || "CONCRETE".equalsIgnoreCase(p.getPoleMaterial())) {
                noDoorOrSealedPoles += rep;
            }
            if ("15M+".equalsIgnoreCase(p.getPoleHeightBand()) || "HIGH_MAST".equalsIgnoreCase(p.getFixtureStyle())) {
                highMastPoles += rep;
            }
            if (subH > 0 && subW > 0) {
                dualAsymmetricPoles += rep;
            }
        }

        // 配电箱侧统计与箱杆偏差预警（±20%）
        int mixedLoadCabinets = 0;
        int needCtCabinets = 0;
        int needExtAntennaCabinets = 0;
        int needExtBoxCabinets = 0;
        int cabinetNeedMapFix = 0;
        List<Map<String, Object>> cabinetAlerts = new ArrayList<>();
        for (SlCabinet c : cabinets) {
            if (isFlagTrue(c.getHasMixedLoad())) mixedLoadCabinets++;
            if (c.getMainBreakerAmp() != null && c.getMainBreakerAmp() > 80) needCtCabinets++;
            if (c.getSignalLevel() != null && c.getSignalLevel() == 1) needExtAntennaCabinets++;
            if ("NEED_EXT".equalsIgnoreCase(c.getSpaceStatus()) || "REPLACE_CAB".equalsIgnoreCase(c.getSpaceStatus())) {
                needExtBoxCabinets++;
            }
            if (isFlagTrue(c.getNeedMapFix())) cabinetNeedMapFix++;

            int est = c.getEstLampCount() != null ? c.getEstLampCount() : 0;
            int actual = c.getLinkedHeadCount() != null ? c.getLinkedHeadCount() : 0;
            if (est > 0) {
                double diffRatio = Math.abs(actual - est) / (double) est;
                if (diffRatio > 0.20) {
                    Map<String, Object> alert = new LinkedHashMap<>();
                    alert.put("cabinetId", c.getCabinetId());
                    alert.put("tempCode", c.getTempCode());
                    alert.put("roadName", c.getRoadName());
                    alert.put("estLampCount", est);
                    alert.put("actualHeadCount", actual);
                    alert.put("diffPct", round1(((actual - est) * 100.0) / est));
                    cabinetAlerts.add(alert);
                }
            }
        }

        // 路段偏差预警（±20%）与高空车受阻路段
        int narrowTruckRoads = 0;
        List<Map<String, Object>> roadAlerts = new ArrayList<>();
        for (SlRoad r : roads) {
            if ("NARROW_NO_TRUCK".equalsIgnoreCase(r.getLiftTruckAccess())
                    || "NIGHT_TRAFFIC_ONLY".equalsIgnoreCase(r.getLiftTruckAccess())) {
                narrowTruckRoads++;
            }
            int est = r.getEstPoleCount() != null ? r.getEstPoleCount() : 0;
            int actual = r.getSurveyedPoleCount() != null ? r.getSurveyedPoleCount() : 0;
            if (est > 0) {
                double diffRatio = Math.abs(actual - est) / (double) est;
                if (diffRatio > 0.20) {
                    Map<String, Object> alert = new LinkedHashMap<>();
                    alert.put("roadId", r.getRoadId());
                    alert.put("roadCode", r.getRoadCode());
                    alert.put("roadName", r.getRoadName());
                    alert.put("estPoleCount", est);
                    alert.put("actualPoleCount", actual);
                    alert.put("diffPct", round1(((actual - est) * 100.0) / est));
                    roadAlerts.add(alert);
                }
            }
        }

        Map<String, Object> kpi = new LinkedHashMap<>();
        kpi.put("cabinetCount", cabinets.size());
        kpi.put("roadCount", roads.size());
        kpi.put("poleRecordCount", poles.size());
        kpi.put("totalPoleCount", totalPoleCount);
        kpi.put("singleModePoleCount", singleModePoles);
        kpi.put("sampleModePoleCount", sampleModePoles);
        kpi.put("totalHeadCount", totalHeadCount);
        kpi.put("gridNominalPowerKw", round3(gridNominalPowerKw));
        kpi.put("gridRealPowerKw", round3(gridRealPowerKw));
        kpi.put("solarPoleCount", solarPoleCount);
        kpi.put("solarPowerKw", round3(solarPowerKw));
        kpi.put("photoCount", files.size());
        kpi.put("testedPoleCount", testedPoleCount);
        kpi.put("faultPoleCount", faultPoleCount);
        kpi.put("faultRatePct", testedPoleCount > 0 ? round1((faultPoleCount * 100.0) / testedPoleCount) : 0.0);
        kpi.put("issuePoleCount", issuePoleCount);

        Map<String, Object> quality = new LinkedHashMap<>();
        quality.put("needMapFixCount", needMapFixCount + cabinetNeedMapFix);
        quality.put("lowAccuracyCount", lowAccuracyCount);
        quality.put("unboundCabinetPoleCount", unboundCabinetPoleCount);
        quality.put("unknownLampStatusCount", unknownLampStatusCount);
        quality.put("unknownPowerModeCount", unknownPowerModeCount);
        quality.put("cabinetAlertCount", cabinetAlerts.size());
        quality.put("roadAlertCount", roadAlerts.size());

        Map<String, Object> bom = new LinkedHashMap<>();
        bom.put("hpsMhPoles", hpsMhPoles);
        bom.put("ledDimmablePoles", ledDimmablePoles);
        bom.put("ledNonDimmablePoles", ledNonDimmablePoles);
        bom.put("ledUnknownDimPoles", ledUnknownDimPoles);
        bom.put("nightOnlyPoles", nightOnlyPoles);
        bom.put("alwaysOnPoles", alwaysOnPoles);
        bom.put("noSocketSteelPoles", noSocketSteelPoles);
        bom.put("noDoorOrSealedPoles", noDoorOrSealedPoles);
        bom.put("highMastPoles", highMastPoles);
        bom.put("dualAsymmetricPoles", dualAsymmetricPoles);
        bom.put("mixedLoadCabinets", mixedLoadCabinets);
        bom.put("needCtCabinets", needCtCabinets);
        bom.put("needExtAntennaCabinets", needExtAntennaCabinets);
        bom.put("needExtBoxCabinets", needExtBoxCabinets);
        bom.put("narrowTruckRoads", narrowTruckRoads);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("projectId", resolved.getNode().getProjectId());
        res.put("projectName", resolved.getNode().getProjectName());
        res.put("isGroupNode", resolved.isGroupNode());
        res.put("leafProjectCount", projectIds.size());
        res.put("kpi", kpi);
        res.put("quality", quality);
        res.put("bom", bom);
        res.put("byLampType", new ArrayList<>(byLampType.values()));
        res.put("byDistrict", new ArrayList<>(byDistrict.values()));
        res.put("byHeightBand", byHeightBand);
        res.put("byFixtureStyle", byFixtureStyle);
        res.put("byAuditStatus", byAuditStatus);
        res.put("byPowerMode", byPowerMode);
        res.put("bySocketType", bySocketType);
        res.put("cabinetAlerts", cabinetAlerts);
        res.put("roadAlerts", roadAlerts);
        res.put("faultList", faultList);
        return res;
    }

    public double resolveBallastFactor(String lampType, String ballastType) {
        String lt = defaultIfBlank(lampType, "OTHER").toUpperCase();
        if ("LED".equals(lt) || "SOLAR".equals(lt)) {
            return 1.0;
        }
        if ("HPS".equals(lt) || "METAL_HALIDE".equals(lt)) {
            if ("ELECTRONIC".equalsIgnoreCase(ballastType)) {
                return 1.08;
            }
            return 1.15;
        }
        return 1.05;
    }

    public void enrichRelations(List<SlCabinet> cabinets, List<SlRoad> roads, List<SlPole> poles, List<SlSurveyFile> files) {
        Map<String, Integer> photoCntByTarget = new HashMap<>();
        if (files != null) {
            for (SlSurveyFile f : files) {
                String key = trimOrEmpty(f.getTargetType()).toUpperCase() + ":" + trimOrEmpty(f.getTargetUuid());
                photoCntByTarget.put(key, photoCntByTarget.getOrDefault(key, 0) + 1);
            }
        }
        Map<String, String> cabCodeByUuid = new HashMap<>();
        for (SlCabinet c : cabinets) {
            cabCodeByUuid.put(c.getClientUuid(), c.getTempCode());
            c.setPhotoCount(photoCntByTarget.getOrDefault("CABINET:" + c.getClientUuid(), 0));
            c.setLinkedPoleCount(0);
            c.setLinkedHeadCount(0);
        }
        Map<String, Integer> poleCntByCab = new HashMap<>();
        Map<String, Integer> headCntByCab = new HashMap<>();
        Map<String, Integer> poleCntByRoad = new HashMap<>();

        for (SlPole p : poles) {
            int rep = p.getRepPoleCount() != null ? Math.max(0, p.getRepPoleCount()) : 1;
            int heads = (p.getMainHeadCount() != null ? p.getMainHeadCount() : 0)
                    + (p.getSubHeadCount() != null ? p.getSubHeadCount() : 0);
            p.setPhotoCount(photoCntByTarget.getOrDefault("POLE:" + p.getClientUuid(), 0));
            if (notBlank(p.getCabinetUuid())) {
                p.setCabinetTempCode(cabCodeByUuid.getOrDefault(p.getCabinetUuid(), ""));
                poleCntByCab.put(p.getCabinetUuid(), poleCntByCab.getOrDefault(p.getCabinetUuid(), 0) + rep);
                headCntByCab.put(p.getCabinetUuid(), headCntByCab.getOrDefault(p.getCabinetUuid(), 0) + rep * heads);
            }
            if (notBlank(p.getRoadUuid())) {
                poleCntByRoad.put(p.getRoadUuid(), poleCntByRoad.getOrDefault(p.getRoadUuid(), 0) + rep);
            }
        }
        for (SlCabinet c : cabinets) {
            c.setLinkedPoleCount(poleCntByCab.getOrDefault(c.getClientUuid(), 0));
            c.setLinkedHeadCount(headCntByCab.getOrDefault(c.getClientUuid(), 0));
        }
        for (SlRoad r : roads) {
            r.setSurveyedPoleCount(poleCntByRoad.getOrDefault(r.getClientUuid(), 0));
            if (notBlank(r.getDefaultCabinetUuid())) {
                r.setDefaultCabinetCode(cabCodeByUuid.getOrDefault(r.getDefaultCabinetUuid(), ""));
            }
        }
    }

    public List<String> parseJsonStringList(String json) {
        if (!notBlank(json)) {
            return Collections.emptyList();
        }
        try {
            List<String> list = objectMapper.readValue(json, new TypeReference<List<String>>() {});
            return list != null ? list : Collections.emptyList();
        } catch (Exception ex) {
            return Collections.emptyList();
        }
    }

    private String normalizeJsonArrayString(String raw) {
        if (!notBlank(raw)) {
            return "[]";
        }
        String trimmed = raw.trim();
        if (trimmed.startsWith("[")) {
            List<String> parsed = parseJsonStringList(trimmed);
            try {
                return objectMapper.writeValueAsString(parsed);
            } catch (Exception ex) {
                return "[]";
            }
        }
        List<String> parts = new ArrayList<>();
        for (String item : trimmed.split(",")) {
            if (notBlank(item)) {
                parts.add(item.trim());
            }
        }
        try {
            return objectMapper.writeValueAsString(parts);
        } catch (Exception ex) {
            return "[]";
        }
    }

    private void assertShareOwnerEditable(String auditStatus, String ownerDeviceId, String ownerSurveyor, ShareWriteContext ctx) {
        if ("APPROVED".equalsIgnoreCase(auditStatus)) {
            throw new StreetlightShareInvalidException(403, "该记录已通过审核归档，现场端禁止修改或删除！");
        }
        String savedDev = trimOrEmpty(ownerDeviceId);
        String callerDev = trimOrEmpty(ctx.getDeviceId());
        if (!savedDev.isEmpty()) {
            if (callerDev.isEmpty() || !savedDev.equals(callerDev)) {
                throw new StreetlightShareInvalidException(403, "仅允许修改或删除本机采集的未审核记录！");
            }
            return;
        }
        String savedName = trimOrEmpty(ownerSurveyor);
        String callerName = trimOrEmpty(ctx.getSurveyorName());
        if (!savedName.isEmpty() && !savedName.equalsIgnoreCase(callerName)) {
            throw new StreetlightShareInvalidException(403, "仅允许修改或删除本人采集的未审核记录！");
        }
    }

    private SlCabinet findCabinetByUuidOrId(String clientUuid, Long id) {
        if (notBlank(clientUuid)) {
            SlCabinet byUuid = cabinetMapper.selectOne(
                    new LambdaQueryWrapper<SlCabinet>().eq(SlCabinet::getClientUuid, clientUuid.trim()));
            if (byUuid != null) return byUuid;
        }
        if (id != null && id > 0L) {
            return cabinetMapper.selectById(id);
        }
        return null;
    }

    private SlRoad findRoadByUuidOrId(String clientUuid, Long id) {
        if (notBlank(clientUuid)) {
            SlRoad byUuid = roadMapper.selectOne(
                    new LambdaQueryWrapper<SlRoad>().eq(SlRoad::getClientUuid, clientUuid.trim()));
            if (byUuid != null) return byUuid;
        }
        if (id != null && id > 0L) {
            return roadMapper.selectById(id);
        }
        return null;
    }

    private SlPole findPoleByUuidOrId(String clientUuid, Long id) {
        if (notBlank(clientUuid)) {
            SlPole byUuid = poleMapper.selectOne(
                    new LambdaQueryWrapper<SlPole>().eq(SlPole::getClientUuid, clientUuid.trim()));
            if (byUuid != null) return byUuid;
        }
        if (id != null && id > 0L) {
            return poleMapper.selectById(id);
        }
        return null;
    }

    private String generateNextCabinetCode(Long projectId) {
        long count = cabinetMapper.selectCount(new LambdaQueryWrapper<SlCabinet>().eq(SlCabinet::getProjectId, projectId));
        for (int i = 1; i <= 9999; i++) {
            String candidate = String.format("CAB-%03d", count + i);
            long exists = cabinetMapper.selectCount(new LambdaQueryWrapper<SlCabinet>()
                    .eq(SlCabinet::getProjectId, projectId)
                    .eq(SlCabinet::getTempCode, candidate));
            if (exists == 0) {
                return candidate;
            }
        }
        return "CAB-" + System.currentTimeMillis();
    }

    private String ensureUniqueCabinetCode(Long projectId, String desired) {
        long exists = cabinetMapper.selectCount(new LambdaQueryWrapper<SlCabinet>()
                .eq(SlCabinet::getProjectId, projectId)
                .eq(SlCabinet::getTempCode, desired));
        if (exists == 0) {
            return desired;
        }
        for (int i = 2; i <= 99; i++) {
            String cand = desired + "-" + i;
            long c = cabinetMapper.selectCount(new LambdaQueryWrapper<SlCabinet>()
                    .eq(SlCabinet::getProjectId, projectId)
                    .eq(SlCabinet::getTempCode, cand));
            if (c == 0) {
                return cand;
            }
        }
        return desired + "-" + (System.currentTimeMillis() % 10000);
    }

    private String generateNextRoadCode(Long projectId) {
        long count = roadMapper.selectCount(new LambdaQueryWrapper<SlRoad>().eq(SlRoad::getProjectId, projectId));
        for (int i = 1; i <= 9999; i++) {
            String candidate = String.format("RD-%03d", count + i);
            long exists = roadMapper.selectCount(new LambdaQueryWrapper<SlRoad>()
                    .eq(SlRoad::getProjectId, projectId)
                    .eq(SlRoad::getRoadCode, candidate));
            if (exists == 0) {
                return candidate;
            }
        }
        return "RD-" + System.currentTimeMillis();
    }

    private String ensureUniqueRoadCode(Long projectId, String desired) {
        long exists = roadMapper.selectCount(new LambdaQueryWrapper<SlRoad>()
                .eq(SlRoad::getProjectId, projectId)
                .eq(SlRoad::getRoadCode, desired));
        if (exists == 0) {
            return desired;
        }
        for (int i = 2; i <= 99; i++) {
            String cand = desired + "-" + i;
            long c = roadMapper.selectCount(new LambdaQueryWrapper<SlRoad>()
                    .eq(SlRoad::getProjectId, projectId)
                    .eq(SlRoad::getRoadCode, cand));
            if (c == 0) {
                return cand;
            }
        }
        return desired + "-" + (System.currentTimeMillis() % 10000);
    }

    private void validateCoords(BigDecimal lng, BigDecimal lat) {
        if (lng == null || lat == null) {
            throw new IllegalArgumentException("WGS-84 经纬度坐标不能为空！");
        }
        double lonV = lng.doubleValue();
        double latV = lat.doubleValue();
        if (lonV < -180.0 || lonV > 180.0 || latV < -90.0 || latV > 90.0) {
            throw new IllegalArgumentException("经纬度超出有效范围（经度 -180~180，纬度 -90~90）！");
        }
    }

    private boolean isDescendantOf(LoadProject candidate, Long ancestorId) {
        if (Objects.equals(candidate.getParentId(), ancestorId)) {
            return true;
        }
        String anc = candidate.getAncestors();
        if (!notBlank(anc)) {
            return false;
        }
        String target = String.valueOf(ancestorId);
        for (String part : anc.split(",")) {
            if (target.equals(part.trim())) {
                return true;
            }
        }
        return false;
    }

    private boolean isFaultOrHasIssue(SlPole p) {
        String ls = trimOrEmpty(p.getLampStatus()).toUpperCase();
        if ("OFF".equals(ls) || "FLICKER".equals(ls) || "MISSING_HEAD".equals(ls)) {
            return true;
        }
        return !parseJsonStringList(p.getPoleIssuesJson()).isEmpty();
    }

    private boolean matchesCabinetKeyword(SlCabinet c, String kw) {
        return containsIc(c.getTempCode(), kw)
                || containsIc(c.getExistingCode(), kw)
                || containsIc(c.getRoadName(), kw)
                || containsIc(c.getDistrict(), kw)
                || containsIc(c.getMeterAccountNo(), kw)
                || containsIc(c.getSurveyorName(), kw)
                || containsIc(c.getRemark(), kw);
    }

    private boolean matchesRoadKeyword(SlRoad r, String kw) {
        return containsIc(r.getRoadCode(), kw)
                || containsIc(r.getRoadName(), kw)
                || containsIc(r.getDistrict(), kw)
                || containsIc(r.getRemark(), kw);
    }

    private boolean matchesPoleKeyword(SlPole p, String kw) {
        return containsIc(p.getPoleNo(), kw)
                || containsIc(p.getExistingCode(), kw)
                || containsIc(p.getRoadName(), kw)
                || containsIc(p.getDistrict(), kw)
                || containsIc(p.getCabinetTempCode(), kw)
                || containsIc(p.getSurveyorName(), kw)
                || containsIc(p.getRemark(), kw);
    }

    private Map<String, Object> buildSyncError(String type, String uuid, String msg) {
        Map<String, Object> err = new LinkedHashMap<>();
        err.put("targetType", type);
        err.put("clientUuid", uuid);
        err.put("message", msg);
        return err;
    }

    private String normalizeUuid(String raw) {
        if (notBlank(raw)) {
            String trimmed = raw.trim();
            return trimmed.length() > 36 ? trimmed.substring(0, 36) : trimmed;
        }
        return UUID.randomUUID().toString();
    }

    private Integer normalizeNullableFlag(Integer v) {
        if (v == null) return null;
        return v != 0 ? 1 : 0;
    }

    private boolean isFlagTrue(Integer v) {
        return v != null && v != 0;
    }

    private void incMap(Map<String, Integer> map, String key, int delta) {
        map.put(key, map.getOrDefault(key, 0) + delta);
    }

    private double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }

    private double round3(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }

    private boolean containsIc(String haystack, String needleLower) {
        return haystack != null && haystack.toLowerCase().contains(needleLower);
    }

    private boolean notBlank(String s) {
        return s != null && !s.trim().isEmpty();
    }

    private String trimOrEmpty(String s) {
        return s != null ? s.trim() : "";
    }

    private String defaultIfBlank(String s, String def) {
        return notBlank(s) ? s.trim() : def;
    }

    private String safeShort(String s, int maxLen) {
        if (s == null) return "";
        String t = s.trim();
        return t.length() > maxLen ? t.substring(0, maxLen) : t;
    }
}

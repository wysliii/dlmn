package com.ruoyi.loadsim.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.ruoyi.loadsim.domain.*;
import com.ruoyi.loadsim.mapper.*;
import com.ruoyi.loadsim.survey.domain.LoadProjectSurvey;
import com.ruoyi.loadsim.survey.domain.LoadProjectSurveyFile;
import com.ruoyi.loadsim.survey.domain.LoadProjectSurveyShare;
import com.ruoyi.loadsim.survey.mapper.LoadProjectSurveyFileMapper;
import com.ruoyi.loadsim.survey.mapper.LoadProjectSurveyMapper;
import com.ruoyi.loadsim.survey.mapper.LoadProjectSurveyShareMapper;
import com.ruoyi.loadsim.streetlight.domain.SlCabinet;
import com.ruoyi.loadsim.streetlight.domain.SlPole;
import com.ruoyi.loadsim.streetlight.domain.SlRoad;
import com.ruoyi.loadsim.streetlight.domain.SlSurveyFile;
import com.ruoyi.loadsim.streetlight.domain.SlSurveyShare;
import com.ruoyi.loadsim.streetlight.mapper.SlCabinetMapper;
import com.ruoyi.loadsim.streetlight.mapper.SlPoleMapper;
import com.ruoyi.loadsim.streetlight.mapper.SlRoadMapper;
import com.ruoyi.loadsim.streetlight.mapper.SlSurveyFileMapper;
import com.ruoyi.loadsim.streetlight.mapper.SlSurveyShareMapper;
import com.ruoyi.security.ProjectAccessService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * 电力负荷项目维度管理服务（支持多级树形结构、层级调整与聚合统计元数据）
 */
@Service
public class LoadProjectService {

    private final LoadProjectMapper projectMapper;
    private final LoadImportBatchMapper batchMapper;
    private final LoadRawDataMapper rawDataMapper;
    private final LoadAggregatedDataMapper aggregatedDataMapper;
    private final LoadSimTaskMapper simTaskMapper;
    private final LoadSimulated8760Mapper simulated8760Mapper;
    private final LoadQualityIssueMapper qualityIssueMapper;
    private final ManualDayDataMapper manualDayDataMapper;
    private final SysLoadCalendarMapper calendarMapper;
    private final LoadProjectModuleConfigMapper moduleConfigMapper;

    @Autowired(required = false)
    private LoadCategorizedDatasetMapper categorizedDatasetMapper;

    @Autowired(required = false)
    private ProjectAccessService projectAccessService;

    @Autowired(required = false)
    private LoadProjectModuleConfigService moduleConfigService;

    @Autowired(required = false)
    private LoadProjectSurveyMapper surveyMapper;

    @Autowired(required = false)
    private LoadProjectSurveyFileMapper surveyFileMapper;

    @Autowired(required = false)
    private LoadProjectSurveyShareMapper surveyShareMapper;

    @Autowired(required = false)
    private SlCabinetMapper slCabinetMapper;

    @Autowired(required = false)
    private SlRoadMapper slRoadMapper;

    @Autowired(required = false)
    private SlPoleMapper slPoleMapper;

    @Autowired(required = false)
    private SlSurveyFileMapper slSurveyFileMapper;

    @Autowired(required = false)
    private SlSurveyShareMapper slSurveyShareMapper;

    public LoadProjectService(
            LoadProjectMapper projectMapper,
            LoadImportBatchMapper batchMapper,
            LoadRawDataMapper rawDataMapper,
            LoadAggregatedDataMapper aggregatedDataMapper,
            LoadSimTaskMapper simTaskMapper,
            LoadSimulated8760Mapper simulated8760Mapper,
            LoadQualityIssueMapper qualityIssueMapper,
            ManualDayDataMapper manualDayDataMapper,
            SysLoadCalendarMapper calendarMapper,
            LoadProjectModuleConfigMapper moduleConfigMapper) {
        this.projectMapper = projectMapper;
        this.batchMapper = batchMapper;
        this.rawDataMapper = rawDataMapper;
        this.aggregatedDataMapper = aggregatedDataMapper;
        this.simTaskMapper = simTaskMapper;
        this.simulated8760Mapper = simulated8760Mapper;
        this.qualityIssueMapper = qualityIssueMapper;
        this.manualDayDataMapper = manualDayDataMapper;
        this.calendarMapper = calendarMapper;
        this.moduleConfigMapper = moduleConfigMapper;
    }

    /**
     * 查询所有项目列表（平铺列表，按 projectId 升序保持向后兼容，附带基础及模块配置统计）
     */
    public List<LoadProject> listProjects() {
        List<LoadProject> projects = projectMapper.selectList(
                new LambdaQueryWrapper<LoadProject>().orderByAsc(LoadProject::getProjectId));
        projects = filterProjectsByAccessScope(projects);
        enrichProjectsMetadata(projects);
        return projects;
    }

    /**
     * 构建项目树形结构（同级按 orderNum, projectId 升序排列，含向下汇总计数）
     */
    public List<LoadProject> listProjectTree() {
        List<LoadProject> projects = projectMapper.selectList(
                new LambdaQueryWrapper<LoadProject>()
                        .orderByAsc(LoadProject::getOrderNum, LoadProject::getProjectId));
        projects = filterProjectsByAccessScope(projects);
        enrichProjectsMetadata(projects);
        return assembleProjectTree(projects);
    }

    private List<LoadProject> filterProjectsByAccessScope(List<LoadProject> projects) {
        if (projectAccessService == null || projects == null || projects.isEmpty()) {
            return projects;
        }
        ProjectAccessService.AccessScope scope = projectAccessService.resolveCurrentScope();
        if (scope.isUnrestricted()) {
            return projects;
        }
        List<LoadProject> visible = new ArrayList<>();
        for (LoadProject p : projects) {
            if (scope.getVisibleTreeNodeIds().contains(p.getProjectId())) {
                if (p.isGroupNode() && !scope.getAccessibleNodeIds().contains(p.getProjectId())) {
                    p.setReadOnlyNavGroup(true);
                }
                visible.add(p);
            }
        }
        return visible;
    }

    /**
     * 获取指定根节点及其全部下属子孙节点（按树前序深度遍历排序，已填充 level 和 treePath）
     */
    public List<LoadProject> getSubtreePreOrder(Long rootProjectId) {
        List<LoadProject> tree = listProjectTree();
        if (tree.isEmpty()) {
            return Collections.emptyList();
        }
        LoadProject root = null;
        if (rootProjectId == null || rootProjectId <= 0L) {
            root = findDefaultRootNode(tree);
        } else {
            root = findNodeInTree(tree, rootProjectId);
        }
        if (root == null) {
            throw new IllegalArgumentException("未找到指定项目或分组节点: " + rootProjectId);
        }
        List<LoadProject> flat = new ArrayList<>();
        collectPreOrder(root, flat);
        return flat;
    }

    public LoadProject findNodeInTree(List<LoadProject> tree, Long projectId) {
        if (tree == null || projectId == null) {
            return null;
        }
        for (LoadProject node : tree) {
            if (Objects.equals(node.getProjectId(), projectId)) {
                return node;
            }
            LoadProject found = findNodeInTree(node.getChildren(), projectId);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    public LoadProject findDefaultRootNode(List<LoadProject> tree) {
        if (tree == null || tree.isEmpty()) {
            return null;
        }
        for (LoadProject node : tree) {
            if (node.isGroupNode()) {
                return node;
            }
        }
        return tree.get(0);
    }

    public LoadProject getProject(Long projectId) {
        if (projectId == null) {
            if (projectAccessService != null) {
                Long target = projectAccessService.resolveTargetLeafProjectId(null);
                if (target != null) {
                    LoadProject resolved = projectMapper.selectById(target);
                    if (resolved != null && resolved.isGroupNode() && !projectAccessService.canAccessProject(target)) {
                        resolved.setReadOnlyNavGroup(true);
                    }
                    return resolved;
                }
            }
            List<LoadProject> list = projectMapper.selectList(
                    new LambdaQueryWrapper<LoadProject>().orderByAsc(LoadProject::getProjectId));
            return list.isEmpty() ? null : list.get(0);
        }
        if (projectAccessService != null) {
            projectAccessService.checkCanViewTreeOrSummaryNode(projectId);
        }
        LoadProject p = projectMapper.selectById(projectId);
        if (p != null && p.isGroupNode() && projectAccessService != null
                && !projectAccessService.isUnrestricted()
                && !projectAccessService.canAccessProject(projectId)) {
            p.setReadOnlyNavGroup(true);
        }
        return p;
    }

    @Transactional(rollbackFor = Exception.class)
    public LoadProject createProject(LoadProject project) {
        if (project.getProjectName() == null || project.getProjectName().trim().isEmpty()) {
            throw new IllegalArgumentException("项目名称不能为空！");
        }
        project.setProjectName(project.getProjectName().trim());

        String cleanNodeType = normalizeNodeType(project.getNodeType());
        project.setNodeType(cleanNodeType);

        Long parentId = (project.getParentId() != null && project.getParentId() > 0L) ? project.getParentId() : 0L;
        if (parentId > 0L && projectAccessService != null) {
            projectAccessService.checkProjectReadable(parentId);
        }
        String ancestors = "0";
        LoadProject parent = null;
        if (parentId > 0L) {
            parent = projectMapper.selectById(parentId);
            if (parent == null) {
                throw new IllegalArgumentException("指定的上级分组/父项目不存在或已被删除！");
            }
            if (!parent.isGroupNode()) {
                throw new IllegalArgumentException("父节点 [" + parent.getProjectName() + "] 为独立子项目(PROJECT)，禁止在其下挂载子节点；请先创建或选择【汇总目录(GROUP)】！");
            }
            String parentAnc = (parent.getAncestors() != null && !parent.getAncestors().trim().isEmpty())
                    ? parent.getAncestors().trim()
                    : "0";
            ancestors = parentAnc + "," + parent.getProjectId();
        }
        project.setParentId(parentId);
        project.setAncestors(ancestors);
        if (project.getOrderNum() == null) {
            project.setOrderNum(0);
        }

        boolean clearLocation = Boolean.TRUE.equals(project.getClearLocation());
        if (clearLocation) {
            project.setProvinceName("");
            project.setCityName("");
            project.setDistrictName("");
            project.setLocationAddress("");
            project.setLongitude(null);
            project.setLatitude(null);
        }
        validateAndNormalizeLocation(project);
        if (!clearLocation
                && parent != null
                && project.getLongitude() == null
                && project.getLatitude() == null
                && isBlankStr(project.getLocationAddress())
                && isBlankStr(project.getProvinceName())
                && isBlankStr(project.getCityName())
                && isBlankStr(project.getDistrictName())) {
            project.setProvinceName(parent.getProvinceName());
            project.setCityName(parent.getCityName());
            project.setDistrictName(parent.getDistrictName());
            project.setLocationAddress(parent.getLocationAddress());
            project.setLongitude(parent.getLongitude());
            project.setLatitude(parent.getLatitude());
        }

        if (project.getProjectCode() == null || project.getProjectCode().trim().isEmpty()) {
            String prefix = LoadProject.NODE_TYPE_GROUP.equals(cleanNodeType) ? "AREA-" : "PROJ-";
            project.setProjectCode(prefix + (System.currentTimeMillis() % 1000000));
        } else {
            project.setProjectCode(project.getProjectCode().trim());
        }
        long codeExists = projectMapper.selectCount(
                new LambdaQueryWrapper<LoadProject>().eq(LoadProject::getProjectCode, project.getProjectCode()));
        if (codeExists > 0) {
            throw new IllegalArgumentException("项目编码 [" + project.getProjectCode() + "] 已存在，请更换编码！");
        }
        if (project.getRegionName() == null || project.getRegionName().trim().isEmpty()) {
            String inferredRegion = firstNonBlankStr(
                    project.getDistrictName(),
                    project.getCityName(),
                    project.getProvinceName(),
                    project.getLocationAddress());
            if (inferredRegion != null) {
                project.setRegionName(inferredRegion);
            } else {
                project.setRegionName(LoadProject.NODE_TYPE_GROUP.equals(cleanNodeType) ? project.getProjectName() : "默认园区/台区");
            }
        } else {
            project.setRegionName(project.getRegionName().trim());
        }
        if (project.getVoltageLevel() == null || project.getVoltageLevel().trim().isEmpty()) {
            project.setVoltageLevel(LoadProject.NODE_TYPE_GROUP.equals(cleanNodeType) ? "汇总目录" : "10kV");
        }
        if (project.getDefaultYear() == null) {
            project.setDefaultYear(2026);
        }
        if (project.getSceneType() == null || project.getSceneType().trim().isEmpty()) {
            project.setSceneType("GENERAL");
        } else {
            project.setSceneType(project.getSceneType().trim().toUpperCase());
        }
        project.setCreateBy(resolveCurrentUsername());
        project.setCreateTime(new Date());
        project.setDelFlag("0");
        project.setDelToken(0L);
        projectMapper.insert(project);
        if (projectAccessService != null) {
            projectAccessService.autoGrantCreatedProjectIfRestricted(project.getProjectId());
        }
        return project;
    }

    @Transactional(rollbackFor = Exception.class)
    public LoadProject updateProject(LoadProject project) {
        if (project.getProjectId() == null) {
            throw new IllegalArgumentException("项目ID不能为空！");
        }
        if (projectAccessService != null) {
            projectAccessService.checkProjectReadable(project.getProjectId());
        }
        LoadProject existing = projectMapper.selectById(project.getProjectId());
        if (existing == null) {
            throw new IllegalArgumentException("未找到对应项目，可能已被删除！");
        }
        if (project.getProjectName() != null) {
            if (project.getProjectName().trim().isEmpty()) {
                throw new IllegalArgumentException("项目名称不能为空！");
            }
            project.setProjectName(project.getProjectName().trim());
        }
        if (project.getProjectCode() != null) {
            String trimmedCode = project.getProjectCode().trim();
            if (trimmedCode.isEmpty()) {
                throw new IllegalArgumentException("项目编码不能为空！");
            }
            long dupCount = projectMapper.selectCount(
                    new LambdaQueryWrapper<LoadProject>()
                            .eq(LoadProject::getProjectCode, trimmedCode)
                            .ne(LoadProject::getProjectId, project.getProjectId()));
            if (dupCount > 0) {
                throw new IllegalArgumentException("项目编码 [" + trimmedCode + "] 已被其他项目占用！");
            }
            project.setProjectCode(trimmedCode);
        }
        if (project.getSceneType() != null && !project.getSceneType().trim().isEmpty()) {
            project.setSceneType(project.getSceneType().trim().toUpperCase());
        }
        project.setCreateBy(null);
        project.setCreateTime(null);
        boolean clearLocation = Boolean.TRUE.equals(project.getClearLocation());
        if (clearLocation) {
            project.setProvinceName("");
            project.setCityName("");
            project.setDistrictName("");
            project.setLocationAddress("");
            project.setLongitude(null);
            project.setLatitude(null);
        }
        validateAndNormalizeLocation(project);
        if (project.getNodeType() != null && !project.getNodeType().trim().isEmpty()) {
            String nextType = normalizeNodeType(project.getNodeType());
            String curType = existing.isGroupNode() ? LoadProject.NODE_TYPE_GROUP : LoadProject.NODE_TYPE_PROJECT;
            if (!Objects.equals(curType, nextType)) {
                if (LoadProject.NODE_TYPE_PROJECT.equals(nextType)) {
                    long childCnt = projectMapper.selectCount(
                            new LambdaQueryWrapper<LoadProject>().eq(LoadProject::getParentId, project.getProjectId()));
                    if (childCnt > 0) {
                        throw new IllegalArgumentException("当前汇总目录下尚有子节点，禁止直接转换为独立子项目(PROJECT)！");
                    }
                } else {
                    if (hasLeafBusinessData(project.getProjectId())) {
                        throw new IllegalArgumentException("当前子项目已包含负荷数据或评估/测算方案，禁止直接转换为汇总目录(GROUP)！");
                    }
                }
            }
            project.setNodeType(nextType);
        }

        // 若请求中显式指定了 parentId 且与原 parentId 不同，则校验环路并级联更新祖级路径
        Long oldParentId = existing.getParentId() != null ? existing.getParentId() : 0L;
        project.setAncestors(null);
        if (project.getParentId() != null) {
            Long newParentId = project.getParentId() > 0L ? project.getParentId() : 0L;
            project.setParentId(newParentId);
            if (!Objects.equals(oldParentId, newParentId)) {
                if (newParentId > 0L && projectAccessService != null) {
                    projectAccessService.checkProjectReadable(newParentId);
                }
                applyReparenting(existing, newParentId);
                project.setAncestors(existing.getAncestors());
            }
        }

        projectMapper.updateById(project);
        if (clearLocation) {
            projectMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<LoadProject>()
                    .eq(LoadProject::getProjectId, project.getProjectId())
                    .set(LoadProject::getProvinceName, "")
                    .set(LoadProject::getCityName, "")
                    .set(LoadProject::getDistrictName, "")
                    .set(LoadProject::getLocationAddress, "")
                    .set(LoadProject::getLongitude, null)
                    .set(LoadProject::getLatitude, null));
        }
        return projectMapper.selectById(project.getProjectId());
    }

    /**
     * 调整单个节点在项目树中的父级归属与同级排序
     */
    @Transactional(rollbackFor = Exception.class)
    public LoadProject moveProject(Long projectId, Long targetParentId, Integer orderNum) {
        if (projectId == null || projectId <= 0L) {
            throw new IllegalArgumentException("项目ID不能为空！");
        }
        if (projectAccessService != null) {
            projectAccessService.checkProjectReadable(projectId);
        }
        LoadProject existing = projectMapper.selectById(projectId);
        if (existing == null) {
            throw new IllegalArgumentException("未找到对应项目或分组节点！");
        }
        Long cleanParentId = (targetParentId != null && targetParentId > 0L) ? targetParentId : 0L;
        Long oldParentId = existing.getParentId() != null ? existing.getParentId() : 0L;
        if (!Objects.equals(oldParentId, cleanParentId)) {
            if (cleanParentId > 0L && projectAccessService != null) {
                projectAccessService.checkProjectReadable(cleanParentId);
            }
            applyReparenting(existing, cleanParentId);
            existing.setParentId(cleanParentId);
        }
        if (orderNum != null) {
            existing.setOrderNum(orderNum);
        }
        projectMapper.updateById(existing);
        return projectMapper.selectById(projectId);
    }

    /**
     * 批量将多个项目或子分组归集到指定父节点下
     */
    @Transactional(rollbackFor = Exception.class)
    public int batchMoveProjects(List<Long> projectIds, Long targetParentId) {
        if (projectIds == null || projectIds.isEmpty()) {
            throw new IllegalArgumentException("请至少选择一个要移动的项目或分组！");
        }
        Long cleanParentId = (targetParentId != null && targetParentId > 0L) ? targetParentId : 0L;
        if (cleanParentId > 0L && projectAccessService != null) {
            projectAccessService.checkProjectReadable(cleanParentId);
        }
        if (cleanParentId > 0L && projectMapper.selectById(cleanParentId) == null) {
            throw new IllegalArgumentException("目标父节点不存在或已被删除！");
        }
        int moved = 0;
        Set<Long> uniqueIds = new LinkedHashSet<>(projectIds);
        for (Long pid : uniqueIds) {
            if (pid == null || pid <= 0L) {
                continue;
            }
            if (projectAccessService != null) {
                projectAccessService.checkProjectReadable(pid);
            }
            if (Objects.equals(pid, cleanParentId)) {
                throw new IllegalArgumentException("不能将节点移动到其自身目录下！");
            }
            LoadProject existing = projectMapper.selectById(pid);
            if (existing == null) {
                continue;
            }
            Long oldParentId = existing.getParentId() != null ? existing.getParentId() : 0L;
            if (!Objects.equals(oldParentId, cleanParentId)) {
                applyReparenting(existing, cleanParentId);
                existing.setParentId(cleanParentId);
                projectMapper.updateById(existing);
            }
            moved++;
        }
        return moved;
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteProject(Long projectId) {
        if (projectId == null) {
            return;
        }
        if (projectAccessService != null) {
            projectAccessService.checkProjectReadable(projectId);
        }
        LoadProject existing = projectMapper.selectById(projectId);
        if (existing == null) {
            return;
        }
        long childCnt = projectMapper.selectCount(
                new LambdaQueryWrapper<LoadProject>().eq(LoadProject::getParentId, projectId));
        if (childCnt > 0) {
            throw new IllegalArgumentException("节点 [" + existing.getProjectName() + "] 下尚有 " + childCnt + " 个下级子项目或分组，请先移出或删除子节点！");
        }

        if (!existing.isGroupNode()) {
            long projCount = projectMapper.selectCount(
                    new LambdaQueryWrapper<LoadProject>()
                            .ne(LoadProject::getNodeType, LoadProject.NODE_TYPE_GROUP));
            if (projCount <= 1) {
                throw new IllegalArgumentException("系统至少需保留一个有效项目，无法删除最后一个项目！");
            }
        } else {
            long totalCount = projectMapper.selectCount(new LambdaQueryWrapper<>());
            if (totalCount <= 1) {
                throw new IllegalArgumentException("系统至少需保留一个项目节点！");
            }
        }

        simulated8760Mapper.delete(new LambdaQueryWrapper<LoadSimulated8760>().eq(LoadSimulated8760::getProjectId, projectId));
        simTaskMapper.delete(new LambdaQueryWrapper<LoadSimTask>().eq(LoadSimTask::getProjectId, projectId));
        qualityIssueMapper.delete(new LambdaQueryWrapper<LoadQualityIssue>().eq(LoadQualityIssue::getProjectId, projectId));
        manualDayDataMapper.delete(new LambdaQueryWrapper<ManualDayData>().eq(ManualDayData::getProjectId, projectId));
        if (projectId > 0L) {
            calendarMapper.delete(new LambdaQueryWrapper<SysLoadCalendar>().eq(SysLoadCalendar::getProjectId, projectId));
        }
        aggregatedDataMapper.delete(new LambdaQueryWrapper<LoadAggregatedData>().eq(LoadAggregatedData::getProjectId, projectId));
        rawDataMapper.delete(new LambdaQueryWrapper<LoadRawData>().eq(LoadRawData::getProjectId, projectId));
        batchMapper.delete(new LambdaQueryWrapper<LoadImportBatch>().eq(LoadImportBatch::getProjectId, projectId));
        moduleConfigMapper.delete(new LambdaQueryWrapper<LoadProjectModuleConfig>().eq(LoadProjectModuleConfig::getProjectId, projectId));
        if (categorizedDatasetMapper != null) {
            categorizedDatasetMapper.delete(new LambdaQueryWrapper<LoadCategorizedDataset>().eq(LoadCategorizedDataset::getProjectId, projectId));
        }
        if (surveyShareMapper != null) {
            surveyShareMapper.delete(new LambdaQueryWrapper<LoadProjectSurveyShare>().eq(LoadProjectSurveyShare::getProjectId, projectId));
        }
        if (surveyFileMapper != null) {
            surveyFileMapper.delete(new LambdaQueryWrapper<LoadProjectSurveyFile>().eq(LoadProjectSurveyFile::getProjectId, projectId));
        }
        if (surveyMapper != null) {
            surveyMapper.delete(new LambdaQueryWrapper<LoadProjectSurvey>().eq(LoadProjectSurvey::getProjectId, projectId));
        }
        if (slSurveyShareMapper != null) {
            slSurveyShareMapper.delete(new LambdaQueryWrapper<SlSurveyShare>().eq(SlSurveyShare::getProjectId, projectId));
        }
        if (slSurveyFileMapper != null) {
            slSurveyFileMapper.delete(new LambdaQueryWrapper<SlSurveyFile>().eq(SlSurveyFile::getProjectId, projectId));
        }
        if (slPoleMapper != null) {
            slPoleMapper.delete(new LambdaQueryWrapper<SlPole>().eq(SlPole::getProjectId, projectId));
        }
        if (slRoadMapper != null) {
            slRoadMapper.delete(new LambdaQueryWrapper<SlRoad>().eq(SlRoad::getProjectId, projectId));
        }
        if (slCabinetMapper != null) {
            slCabinetMapper.delete(new LambdaQueryWrapper<SlCabinet>().eq(SlCabinet::getProjectId, projectId));
        }
        projectMapper.deleteById(projectId);
        if (projectAccessService != null) {
            projectAccessService.cleanupMappingsOnProjectDelete(projectId);
        }
    }

    private boolean hasLeafBusinessData(Long projectId) {
        if (projectId == null) {
            return false;
        }
        if (batchMapper.selectCount(new LambdaQueryWrapper<LoadImportBatch>().eq(LoadImportBatch::getProjectId, projectId)) > 0) {
            return true;
        }
        if (manualDayDataMapper.selectCount(new LambdaQueryWrapper<ManualDayData>().eq(ManualDayData::getProjectId, projectId)) > 0) {
            return true;
        }
        if (simTaskMapper.selectCount(new LambdaQueryWrapper<LoadSimTask>().eq(LoadSimTask::getProjectId, projectId)) > 0) {
            return true;
        }
        if (categorizedDatasetMapper != null && categorizedDatasetMapper.selectCount(
                new LambdaQueryWrapper<LoadCategorizedDataset>().eq(LoadCategorizedDataset::getProjectId, projectId)) > 0) {
            return true;
        }
        if (surveyMapper != null && surveyMapper.selectCount(
                new LambdaQueryWrapper<LoadProjectSurvey>().eq(LoadProjectSurvey::getProjectId, projectId)) > 0) {
            return true;
        }
        if (slCabinetMapper != null && slCabinetMapper.selectCount(
                new LambdaQueryWrapper<SlCabinet>().eq(SlCabinet::getProjectId, projectId)) > 0) {
            return true;
        }
        if (slPoleMapper != null && slPoleMapper.selectCount(
                new LambdaQueryWrapper<SlPole>().eq(SlPole::getProjectId, projectId)) > 0) {
            return true;
        }
        long modCnt = moduleConfigMapper.selectCount(
                new LambdaQueryWrapper<LoadProjectModuleConfig>()
                        .eq(LoadProjectModuleConfig::getProjectId, projectId)
                        .in(LoadProjectModuleConfig::getModuleKey,
                                Arrays.asList("PV_STORAGE", "ROOFTOP_PV", "SCADA_CANVAS", "HEAT_PUMP_CONFIG", "PV_ESTIMATE")));
        return modCnt > 0;
    }

    public Map<String, Object> getGroupSharedConfig(Long groupId) {
        if (groupId == null || groupId <= 0L) {
            throw new IllegalArgumentException("分组节点ID必须大于 0！");
        }
        if (projectAccessService != null) {
            projectAccessService.checkProjectReadable(groupId);
        }
        LoadProject group = projectMapper.selectById(groupId);
        if (group == null) {
            throw new IllegalArgumentException("未找到指定的分组目录: " + groupId);
        }
        if (!group.isGroupNode()) {
            throw new IllegalArgumentException("节点 [" + group.getProjectName() + "] 为独立子项目(PROJECT)，仅汇总目录(GROUP)支持分组共享配置！");
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("groupId", groupId);
        out.put("groupName", group.getProjectName());
        if (moduleConfigService != null) {
            Map<String, Object> saved = moduleConfigService.getSavedPayload(groupId, "GROUP_SHARED_CONFIG");
            out.put("exists", Boolean.TRUE.equals(saved.get("exists")));
            out.put("config", saved.get("config"));
            out.put("updateBy", saved.get("updateBy"));
            out.put("updateTime", saved.get("updateTime"));
        } else {
            out.put("exists", false);
        }
        return out;
    }

    @Transactional(rollbackFor = Exception.class)
    @SuppressWarnings("unchecked")
    public Map<String, Object> saveGroupSharedConfig(Long groupId, Map<String, Object> body) {
        if (groupId == null || groupId <= 0L) {
            throw new IllegalArgumentException("分组节点ID必须大于 0！");
        }
        if (projectAccessService != null) {
            projectAccessService.checkProjectReadable(groupId);
        }
        LoadProject group = projectMapper.selectById(groupId);
        if (group == null) {
            throw new IllegalArgumentException("未找到指定的分组目录: " + groupId);
        }
        if (!group.isGroupNode()) {
            throw new IllegalArgumentException("节点 [" + group.getProjectName() + "] 为独立子项目(PROJECT)，无法保存分组共享配置！");
        }
        if (moduleConfigService == null) {
            throw new IllegalStateException("模块配置服务不可用");
        }

        Object rawCfg = (body != null && body.get("config") instanceof Map) ? body.get("config") : body;
        Map<String, Object> cleanCfg = (rawCfg instanceof Map)
                ? new LinkedHashMap<>((Map<String, Object>) rawCfg)
                : new LinkedHashMap<>();
        boolean clearLocation = Boolean.TRUE.equals(cleanCfg.get("clearLocation"))
                || (body != null && Boolean.TRUE.equals(body.get("clearLocation")));
        if (clearLocation) {
            cleanCfg.put("provinceName", "");
            cleanCfg.put("cityName", "");
            cleanCfg.put("districtName", "");
            cleanCfg.put("locationAddress", "");
            cleanCfg.put("longitude", null);
            cleanCfg.put("latitude", null);
        }
        String operator = resolveCurrentUsername();
        moduleConfigService.savePayload(groupId, "GROUP_SHARED_CONFIG", cleanCfg, null, operator);

        boolean cascadeBasicAttrs = Boolean.TRUE.equals(cleanCfg.get("cascadeBasicAttrsToChildren"))
                || (body != null && Boolean.TRUE.equals(body.get("cascadeBasicAttrsToChildren")));
        boolean cascadeTariff = Boolean.TRUE.equals(cleanCfg.get("cascadeTariffToChildren"))
                || (body != null && Boolean.TRUE.equals(body.get("cascadeTariffToChildren")));

        List<LoadProject> allNodes = projectMapper.selectList(new LambdaQueryWrapper<>());
        Set<Long> descendantIds = collectDescendantIds(allNodes, groupId);
        List<Long> childLeafIds = new ArrayList<>();
        for (LoadProject node : allNodes) {
            if (descendantIds.contains(node.getProjectId()) && !node.isGroupNode()) {
                childLeafIds.add(node.getProjectId());
            }
        }

        String provinceName = trimOrNull(cleanCfg.get("provinceName"));
        String cityName = trimOrNull(cleanCfg.get("cityName"));
        String districtName = trimOrNull(cleanCfg.get("districtName"));
        String locationAddress = trimOrNull(cleanCfg.get("locationAddress"));
        Double cfgLongitude = parseFiniteDouble(cleanCfg.get("longitude"));
        Double cfgLatitude = parseFiniteDouble(cleanCfg.get("latitude"));

        LoadProject locProbe = new LoadProject();
        locProbe.setProvinceName(provinceName);
        locProbe.setCityName(cityName);
        locProbe.setDistrictName(districtName);
        locProbe.setLocationAddress(locationAddress);
        locProbe.setLongitude(cfgLongitude);
        locProbe.setLatitude(cfgLatitude);
        validateAndNormalizeLocation(locProbe);

        boolean hasGroupLocPatch = !isBlankStr(locProbe.getProvinceName())
                || !isBlankStr(locProbe.getCityName())
                || !isBlankStr(locProbe.getDistrictName())
                || !isBlankStr(locProbe.getLocationAddress())
                || (locProbe.getLongitude() != null && locProbe.getLatitude() != null);
        if (clearLocation) {
            projectMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<LoadProject>()
                    .eq(LoadProject::getProjectId, groupId)
                    .set(LoadProject::getProvinceName, "")
                    .set(LoadProject::getCityName, "")
                    .set(LoadProject::getDistrictName, "")
                    .set(LoadProject::getLocationAddress, "")
                    .set(LoadProject::getLongitude, null)
                    .set(LoadProject::getLatitude, null));
        } else if (hasGroupLocPatch) {
            LoadProject groupLocPatch = new LoadProject();
            groupLocPatch.setProjectId(groupId);
            if (!isBlankStr(locProbe.getProvinceName())) groupLocPatch.setProvinceName(locProbe.getProvinceName());
            if (!isBlankStr(locProbe.getCityName())) groupLocPatch.setCityName(locProbe.getCityName());
            if (!isBlankStr(locProbe.getDistrictName())) groupLocPatch.setDistrictName(locProbe.getDistrictName());
            if (!isBlankStr(locProbe.getLocationAddress())) groupLocPatch.setLocationAddress(locProbe.getLocationAddress());
            if (locProbe.getLongitude() != null && locProbe.getLatitude() != null) {
                groupLocPatch.setLongitude(locProbe.getLongitude());
                groupLocPatch.setLatitude(locProbe.getLatitude());
            }
            projectMapper.updateById(groupLocPatch);
        }

        int cascadedBasicCount = 0;
        if (cascadeBasicAttrs && !childLeafIds.isEmpty()) {
            String regionName = cleanCfg.get("regionName") != null ? String.valueOf(cleanCfg.get("regionName")).trim() : null;
            String voltageLevel = cleanCfg.get("voltageLevel") != null ? String.valueOf(cleanCfg.get("voltageLevel")).trim() : null;
            Integer defaultYear = null;
            if (cleanCfg.get("defaultYear") instanceof Number) {
                defaultYear = ((Number) cleanCfg.get("defaultYear")).intValue();
            }
            String sceneType = cleanCfg.get("sceneType") != null ? String.valueOf(cleanCfg.get("sceneType")).trim().toUpperCase(Locale.ROOT) : null;

            for (Long cid : childLeafIds) {
                LoadProject patch = new LoadProject();
                patch.setProjectId(cid);
                boolean changed = false;
                if (regionName != null && !regionName.isEmpty()) {
                    patch.setRegionName(regionName);
                    changed = true;
                }
                if (!isBlankStr(locProbe.getProvinceName())) {
                    patch.setProvinceName(locProbe.getProvinceName());
                    changed = true;
                }
                if (!isBlankStr(locProbe.getCityName())) {
                    patch.setCityName(locProbe.getCityName());
                    changed = true;
                }
                if (!isBlankStr(locProbe.getDistrictName())) {
                    patch.setDistrictName(locProbe.getDistrictName());
                    changed = true;
                }
                if (!isBlankStr(locProbe.getLocationAddress())) {
                    patch.setLocationAddress(locProbe.getLocationAddress());
                    changed = true;
                }
                if (locProbe.getLongitude() != null && locProbe.getLatitude() != null) {
                    patch.setLongitude(locProbe.getLongitude());
                    patch.setLatitude(locProbe.getLatitude());
                    changed = true;
                }
                if (voltageLevel != null && !voltageLevel.isEmpty()) {
                    patch.setVoltageLevel(voltageLevel);
                    changed = true;
                }
                if (defaultYear != null && defaultYear >= 2000 && defaultYear <= 2100) {
                    patch.setDefaultYear(defaultYear);
                    changed = true;
                }
                if (sceneType != null && !sceneType.isEmpty()) {
                    patch.setSceneType(sceneType);
                    changed = true;
                }
                if (changed) {
                    projectMapper.updateById(patch);
                    cascadedBasicCount++;
                }
            }
        }

        int cascadedTariffCount = 0;
        if (cascadeTariff && cleanCfg.get("tariffConfig") instanceof Map && !childLeafIds.isEmpty()) {
            Object sharedTariff = cleanCfg.get("tariffConfig");
            for (Long cid : childLeafIds) {
                Map<String, Object> saved = moduleConfigService.getSavedPayload(cid, "PV_STORAGE");
                if (Boolean.TRUE.equals(saved.get("exists")) && saved.get("config") instanceof Map) {
                    Map<String, Object> childPvCfg = new LinkedHashMap<>((Map<String, Object>) saved.get("config"));
                    childPvCfg.put("tariffConfig", sharedTariff);
                    moduleConfigService.savePayload(cid, "PV_STORAGE", childPvCfg, null, operator);
                    cascadedTariffCount++;
                }
            }
        }

        moduleConfigService.markSubtreeModulesStale(
                groupId,
                Arrays.asList("PV_STORAGE", "ROOFTOP_PV", "HEAT_PUMP_CONFIG"),
                "所属分组 [" + group.getProjectName() + "] 共享参数配置已更新，建议重新计算子项目方案");

        Map<String, Object> out = getGroupSharedConfig(groupId);
        out.put("cascadedBasicCount", cascadedBasicCount);
        out.put("cascadedTariffCount", cascadedTariffCount);
        out.put("affectedChildCount", childLeafIds.size());
        return out;
    }

    private void applyReparenting(LoadProject node, Long newParentId) {
        Long nodeId = node.getProjectId();
        if (Objects.equals(nodeId, newParentId)) {
            throw new IllegalArgumentException("不能将节点自身设为上级父节点！");
        }
        String newAncestors = "0";
        if (newParentId > 0L) {
            LoadProject targetParent = projectMapper.selectById(newParentId);
            if (targetParent == null) {
                throw new IllegalArgumentException("指定的上级分组/父项目不存在或已被删除！");
            }
            List<LoadProject> allNodes = projectMapper.selectList(new LambdaQueryWrapper<>());
            Set<Long> descendantIds = collectDescendantIds(allNodes, nodeId);
            if (descendantIds.contains(newParentId)) {
                throw new IllegalArgumentException("不能将节点移动到其下级子节点之下，请避免循环层级！");
            }
            if (!targetParent.isGroupNode()) {
                throw new IllegalArgumentException("父节点 [" + targetParent.getProjectName() + "] 为独立子项目(PROJECT)，禁止在其下挂载子节点；请先创建或选择【汇总目录(GROUP)】！");
            }
            String parentAnc = (targetParent.getAncestors() != null && !targetParent.getAncestors().trim().isEmpty())
                    ? targetParent.getAncestors().trim()
                    : "0";
            newAncestors = parentAnc + "," + targetParent.getProjectId();
        }
        String oldAncestors = (node.getAncestors() != null && !node.getAncestors().trim().isEmpty())
                ? node.getAncestors().trim()
                : "0";
        node.setAncestors(newAncestors);

        // 递归更新所有子孙节点的 ancestors
        String oldPrefix = oldAncestors + "," + nodeId;
        String newPrefix = newAncestors + "," + nodeId;
        List<LoadProject> allNodes = projectMapper.selectList(new LambdaQueryWrapper<>());
        Set<Long> descendantIds = collectDescendantIds(allNodes, nodeId);
        if (!descendantIds.isEmpty()) {
            for (LoadProject child : allNodes) {
                if (descendantIds.contains(child.getProjectId())) {
                    String childAnc = child.getAncestors() != null ? child.getAncestors() : "";
                    String updatedAnc;
                    if (childAnc.equals(oldPrefix)) {
                        updatedAnc = newPrefix;
                    } else if (childAnc.startsWith(oldPrefix + ",")) {
                        updatedAnc = newPrefix + childAnc.substring(oldPrefix.length());
                    } else {
                        updatedAnc = computeAncestorsByParentChain(allNodes, child.getParentId(), nodeId, newAncestors);
                    }
                    LoadProject patch = new LoadProject();
                    patch.setProjectId(child.getProjectId());
                    patch.setAncestors(updatedAnc);
                    projectMapper.updateById(patch);
                }
            }
        }
    }

    private String computeAncestorsByParentChain(List<LoadProject> allNodes, Long parentId, Long movedNodeId, String movedNewAnc) {
        Map<Long, LoadProject> map = new HashMap<>();
        for (LoadProject p : allNodes) {
            map.put(p.getProjectId(), p);
        }
        LinkedList<Long> chain = new LinkedList<>();
        Long curr = parentId;
        Set<Long> guard = new HashSet<>();
        while (curr != null && curr > 0L && guard.add(curr)) {
            if (Objects.equals(curr, movedNodeId)) {
                StringBuilder sb = new StringBuilder(movedNewAnc).append(",").append(movedNodeId);
                for (Long id : chain) {
                    sb.append(",").append(id);
                }
                return sb.toString();
            }
            chain.addFirst(curr);
            LoadProject p = map.get(curr);
            curr = (p != null) ? p.getParentId() : null;
        }
        return "0";
    }

    private Set<Long> collectDescendantIds(List<LoadProject> allNodes, Long rootId) {
        Map<Long, List<Long>> childrenMap = new HashMap<>();
        for (LoadProject p : allNodes) {
            Long pid = p.getParentId() != null ? p.getParentId() : 0L;
            childrenMap.computeIfAbsent(pid, k -> new ArrayList<>()).add(p.getProjectId());
        }
        Set<Long> result = new LinkedHashSet<>();
        Deque<Long> queue = new ArrayDeque<>();
        queue.add(rootId);
        while (!queue.isEmpty()) {
            Long curr = queue.poll();
            List<Long> children = childrenMap.get(curr);
            if (children != null) {
                for (Long cid : children) {
                    if (result.add(cid)) {
                        queue.add(cid);
                    }
                }
            }
        }
        return result;
    }

    private void enrichProjectsMetadata(List<LoadProject> projects) {
        if (projects == null || projects.isEmpty()) {
            return;
        }
        Map<Long, Long> batchCntMap = queryGroupedCounts(
                batchMapper.selectMaps(new QueryWrapper<LoadImportBatch>()
                        .select("project_id AS projectId, COUNT(*) AS cnt")
                        .eq("del_flag", "0")
                        .groupBy("project_id")));
        Map<Long, Long> aggDayCntMap = queryGroupedCounts(
                aggregatedDataMapper.selectMaps(new QueryWrapper<LoadAggregatedData>()
                        .select("project_id AS projectId, COUNT(DISTINCT data_date) AS cnt")
                        .eq("del_flag", "0")
                        .groupBy("project_id")));
        Map<Long, Long> simTaskCntMap = queryGroupedCounts(
                simTaskMapper.selectMaps(new QueryWrapper<LoadSimTask>()
                        .select("project_id AS projectId, COUNT(*) AS cnt")
                        .eq("del_flag", "0")
                        .groupBy("project_id")));

        Set<Long> hasPvStorageIds = new HashSet<>();
        Set<Long> hasRooftopPvIds = new HashSet<>();
        Map<Long, Integer> staleCountMap = new HashMap<>();
        List<LoadProjectModuleConfig> modConfigs = moduleConfigMapper.selectList(
                new LambdaQueryWrapper<LoadProjectModuleConfig>()
                        .select(LoadProjectModuleConfig::getProjectId,
                                LoadProjectModuleConfig::getModuleKey,
                                LoadProjectModuleConfig::getStaleFlag)
                        .in(LoadProjectModuleConfig::getModuleKey,
                                Arrays.asList("PV_STORAGE", "ROOFTOP_PV", "HEAT_PUMP_CONFIG")));
        for (LoadProjectModuleConfig mc : modConfigs) {
            if ("PV_STORAGE".equalsIgnoreCase(mc.getModuleKey())) {
                hasPvStorageIds.add(mc.getProjectId());
            } else if ("ROOFTOP_PV".equalsIgnoreCase(mc.getModuleKey())) {
                hasRooftopPvIds.add(mc.getProjectId());
            }
            if (Integer.valueOf(1).equals(mc.getStaleFlag())) {
                staleCountMap.merge(mc.getProjectId(), 1, Integer::sum);
            }
        }

        Map<Long, String> nameMap = new HashMap<>();
        for (LoadProject p : projects) {
            if (p.getParentId() == null) {
                p.setParentId(0L);
            }
            if (p.getNodeType() == null || p.getNodeType().trim().isEmpty()) {
                p.setNodeType(LoadProject.NODE_TYPE_PROJECT);
            }
            if (p.getOrderNum() == null) {
                p.setOrderNum(0);
            }
            nameMap.put(p.getProjectId(), p.getProjectName());
        }

        Map<Long, LoadProjectSurvey> surveyMetaMap = new HashMap<>();
        if (surveyMapper != null) {
            List<LoadProjectSurvey> surveys = surveyMapper.selectList(
                    new LambdaQueryWrapper<LoadProjectSurvey>()
                            .select(LoadProjectSurvey::getProjectId,
                                    LoadProjectSurvey::getTemplateType,
                                    LoadProjectSurvey::getSurveyStatus,
                                    LoadProjectSurvey::getCompletenessPct));
            for (LoadProjectSurvey sv : surveys) {
                surveyMetaMap.put(sv.getProjectId(), sv);
            }
        }

        for (LoadProject p : projects) {
            Long pid = p.getProjectId();
            p.setBatchCount(batchCntMap.getOrDefault(pid, 0L));
            p.setAggregatedDayCount(aggDayCntMap.getOrDefault(pid, 0L));
            p.setSimTaskCount(simTaskCntMap.getOrDefault(pid, 0L));
            p.setHasPvStorage(hasPvStorageIds.contains(pid));
            p.setHasRooftopPv(hasRooftopPvIds.contains(pid));
            int staleCnt = staleCountMap.getOrDefault(pid, 0);
            p.setStaleModuleCount(staleCnt);
            p.setHasStaleModules(staleCnt > 0);
            LoadProjectSurvey sv = surveyMetaMap.get(pid);
            if (sv != null) {
                p.setSurveyTemplateType(sv.getTemplateType());
                p.setSurveyStatus(sv.getSurveyStatus());
                p.setSurveyCompletenessPct(sv.getCompletenessPct() != null ? sv.getCompletenessPct() : 0);
            } else {
                p.setSurveyStatus("NOT_STARTED");
                p.setSurveyCompletenessPct(0);
            }
            if (p.getParentId() != null && p.getParentId() > 0L) {
                p.setParentName(nameMap.getOrDefault(p.getParentId(), ""));
            } else {
                p.setParentName("顶级节点");
            }
        }
    }

    private List<LoadProject> assembleProjectTree(List<LoadProject> flatList) {
        if (flatList == null || flatList.isEmpty()) {
            return Collections.emptyList();
        }
        Map<Long, LoadProject> byId = new LinkedHashMap<>();
        for (LoadProject p : flatList) {
            p.setChildren(new ArrayList<>());
            byId.put(p.getProjectId(), p);
        }

        List<LoadProject> roots = new ArrayList<>();
        for (LoadProject p : flatList) {
            Long parentId = p.getParentId() != null ? p.getParentId() : 0L;
            LoadProject parent = (parentId > 0L && !Objects.equals(parentId, p.getProjectId())) ? byId.get(parentId) : null;
            if (parent != null) {
                parent.getChildren().add(p);
            } else {
                roots.add(p);
            }
        }

        for (LoadProject root : roots) {
            computeTreeRollup(root, 1, "");
        }
        return roots;
    }

    private void computeTreeRollup(LoadProject node, int level, String parentPath) {
        node.setLevel(level);
        String currentPath = (parentPath == null || parentPath.isEmpty())
                ? node.getProjectName()
                : (parentPath + " / " + node.getProjectName());
        node.setTreePath(currentPath);

        List<LoadProject> children = node.getChildren() != null ? node.getChildren() : Collections.emptyList();
        node.setChildCount(children.size());

        int descProjCnt = node.isGroupNode() ? 0 : 1;
        long rBatch = node.getBatchCount() != null ? node.getBatchCount() : 0L;
        long rAgg = node.getAggregatedDayCount() != null ? node.getAggregatedDayCount() : 0L;
        long rSim = node.getSimTaskCount() != null ? node.getSimTaskCount() : 0L;
        int rPv = Boolean.TRUE.equals(node.getHasPvStorage()) && !node.isGroupNode() ? 1 : 0;
        int rRoof = Boolean.TRUE.equals(node.getHasRooftopPv()) && !node.isGroupNode() ? 1 : 0;
        int rStale = (!node.isGroupNode() && node.getStaleModuleCount() != null) ? node.getStaleModuleCount() : 0;

        for (LoadProject child : children) {
            computeTreeRollup(child, level + 1, currentPath);
            descProjCnt += (child.getDescendantProjectCount() != null ? child.getDescendantProjectCount() : 0);
            rBatch += (child.getRollupBatchCount() != null ? child.getRollupBatchCount() : 0L);
            rAgg += (child.getRollupAggregatedDayCount() != null ? child.getRollupAggregatedDayCount() : 0L);
            rSim += (child.getRollupSimTaskCount() != null ? child.getRollupSimTaskCount() : 0L);
            rPv += (child.getRollupPvStorageCount() != null ? child.getRollupPvStorageCount() : 0);
            rRoof += (child.getRollupRooftopPvCount() != null ? child.getRollupRooftopPvCount() : 0);
            rStale += (child.getStaleModuleCount() != null ? child.getStaleModuleCount() : 0);
        }

        node.setDescendantProjectCount(descProjCnt);
        node.setRollupBatchCount(rBatch);
        node.setRollupAggregatedDayCount(rAgg);
        node.setRollupSimTaskCount(rSim);
        node.setRollupPvStorageCount(rPv);
        node.setRollupRooftopPvCount(rRoof);
        node.setStaleModuleCount(rStale);
        node.setHasStaleModules(rStale > 0);
    }

    private void collectPreOrder(LoadProject node, List<LoadProject> out) {
        out.add(node);
        if (node.getChildren() != null) {
            for (LoadProject child : node.getChildren()) {
                collectPreOrder(child, out);
            }
        }
    }

    private Map<Long, Long> queryGroupedCounts(List<Map<String, Object>> rows) {
        Map<Long, Long> map = new HashMap<>();
        if (rows == null) {
            return map;
        }
        for (Map<String, Object> row : rows) {
            if (row == null) {
                continue;
            }
            Object pidObj = getMapValIgnoreCase(row, "projectId");
            Object cntObj = getMapValIgnoreCase(row, "cnt");
            if (pidObj instanceof Number && cntObj instanceof Number) {
                map.put(((Number) pidObj).longValue(), ((Number) cntObj).longValue());
            } else if (pidObj != null && cntObj != null) {
                try {
                    map.put(Long.parseLong(String.valueOf(pidObj)), Long.parseLong(String.valueOf(cntObj)));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return map;
    }

    private Object getMapValIgnoreCase(Map<String, Object> row, String key) {
        if (row.containsKey(key)) {
            return row.get(key);
        }
        for (Map.Entry<String, Object> e : row.entrySet()) {
            if (e.getKey() != null && e.getKey().equalsIgnoreCase(key)) {
                return e.getValue();
            }
        }
        return null;
    }

    private String normalizeNodeType(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return LoadProject.NODE_TYPE_PROJECT;
        }
        String upper = raw.trim().toUpperCase();
        if (LoadProject.NODE_TYPE_GROUP.equals(upper)) {
            return LoadProject.NODE_TYPE_GROUP;
        }
        if (LoadProject.NODE_TYPE_PROJECT.equals(upper)) {
            return LoadProject.NODE_TYPE_PROJECT;
        }
        throw new IllegalArgumentException("非法的节点类型 [" + raw + "]，仅支持 GROUP 或 PROJECT！");
    }

    private void validateAndNormalizeLocation(LoadProject project) {
        if (project == null) {
            return;
        }
        if (project.getProvinceName() != null) {
            project.setProvinceName(project.getProvinceName().trim());
        }
        if (project.getCityName() != null) {
            project.setCityName(project.getCityName().trim());
        }
        if (project.getDistrictName() != null) {
            project.setDistrictName(project.getDistrictName().trim());
        }
        if (project.getLocationAddress() != null) {
            project.setLocationAddress(project.getLocationAddress().trim());
        }
        Double lng = project.getLongitude();
        Double lat = project.getLatitude();
        if ((lng != null) != (lat != null)) {
            throw new IllegalArgumentException("请同时提供合法的经度与纬度坐标！");
        }
        if (lng != null) {
            if (!Double.isFinite(lng) || lng < -180.0 || lng > 180.0) {
                throw new IllegalArgumentException("经度范围必须在 -180° ~ 180° 之间！");
            }
            project.setLongitude(Math.round(lng * 1_000_000.0) / 1_000_000.0);
        }
        if (lat != null) {
            if (!Double.isFinite(lat) || lat < -90.0 || lat > 90.0) {
                throw new IllegalArgumentException("纬度范围必须在 -90° ~ 90° 之间！");
            }
            project.setLatitude(Math.round(lat * 1_000_000.0) / 1_000_000.0);
        }
    }

    private Double parseFiniteDouble(Object val) {
        if (val == null || String.valueOf(val).trim().isEmpty()) {
            return null;
        }
        try {
            double d = Double.parseDouble(String.valueOf(val).trim());
            if (!Double.isFinite(d)) {
                throw new IllegalArgumentException("非法的经纬度数值！");
            }
            return d;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("非法的经纬度数值: " + val);
        }
    }

    private String trimOrNull(Object val) {
        if (val == null) {
            return null;
        }
        String s = String.valueOf(val).trim();
        return s.isEmpty() ? null : s;
    }

    private boolean isBlankStr(String s) {
        return s == null || s.trim().isEmpty();
    }

    private String firstNonBlankStr(String... candidates) {
        if (candidates == null) {
            return null;
        }
        for (String c : candidates) {
            if (c != null && !c.trim().isEmpty()) {
                return c.trim();
            }
        }
        return null;
    }

    private String resolveCurrentUsername() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getName() != null && !auth.getName().trim().isEmpty()
                && !"anonymousUser".equalsIgnoreCase(auth.getName())) {
            return auth.getName().trim();
        }
        return "admin";
    }
}

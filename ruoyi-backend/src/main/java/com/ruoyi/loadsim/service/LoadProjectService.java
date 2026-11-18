package com.ruoyi.loadsim.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ruoyi.loadsim.domain.*;
import com.ruoyi.loadsim.mapper.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;

/**
 * 电力负荷项目维度管理服务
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
     * 查询所有项目列表（附带每个项目的导入表数、已汇总天数、模拟任务数统计）
     */
    public List<LoadProject> listProjects() {
        List<LoadProject> projects = projectMapper.selectList(
                new LambdaQueryWrapper<LoadProject>().orderByAsc(LoadProject::getProjectId));
        for (LoadProject p : projects) {
            Long pid = p.getProjectId();
            long batchCnt = batchMapper.selectCount(
                    new LambdaQueryWrapper<LoadImportBatch>().eq(LoadImportBatch::getProjectId, pid));
            List<LoadAggregatedData> aggList = aggregatedDataMapper.selectList(
                    new LambdaQueryWrapper<LoadAggregatedData>()
                            .select(LoadAggregatedData::getDataDate)
                            .eq(LoadAggregatedData::getProjectId, pid));
            long aggDayCnt = aggList.stream().map(LoadAggregatedData::getDataDate).distinct().count();
            long taskCnt = simTaskMapper.selectCount(
                    new LambdaQueryWrapper<LoadSimTask>().eq(LoadSimTask::getProjectId, pid));

            p.setBatchCount(batchCnt);
            p.setAggregatedDayCount(aggDayCnt);
            p.setSimTaskCount(taskCnt);
        }
        return projects;
    }

    public LoadProject getProject(Long projectId) {
        if (projectId == null) {
            List<LoadProject> list = projectMapper.selectList(
                    new LambdaQueryWrapper<LoadProject>().orderByAsc(LoadProject::getProjectId));
            return list.isEmpty() ? null : list.get(0);
        }
        return projectMapper.selectById(projectId);
    }

    @Transactional(rollbackFor = Exception.class)
    public LoadProject createProject(LoadProject project) {
        if (project.getProjectName() == null || project.getProjectName().trim().isEmpty()) {
            throw new IllegalArgumentException("项目名称不能为空！");
        }
        project.setProjectName(project.getProjectName().trim());
        if (project.getProjectCode() == null || project.getProjectCode().trim().isEmpty()) {
            project.setProjectCode("PROJ-" + (System.currentTimeMillis() % 1000000));
        } else {
            project.setProjectCode(project.getProjectCode().trim());
        }
        long codeExists = projectMapper.selectCount(
                new LambdaQueryWrapper<LoadProject>().eq(LoadProject::getProjectCode, project.getProjectCode()));
        if (codeExists > 0) {
            throw new IllegalArgumentException("项目编码 [" + project.getProjectCode() + "] 已存在，请更换编码！");
        }
        if (project.getRegionName() == null || project.getRegionName().trim().isEmpty()) {
            project.setRegionName("默认园区/台区");
        } else {
            project.setRegionName(project.getRegionName().trim());
        }
        if (project.getVoltageLevel() == null || project.getVoltageLevel().trim().isEmpty()) {
            project.setVoltageLevel("10kV");
        }
        if (project.getDefaultYear() == null) {
            project.setDefaultYear(2026);
        }
        if (project.getSceneType() == null || project.getSceneType().trim().isEmpty()) {
            project.setSceneType("GENERAL");
        } else {
            project.setSceneType(project.getSceneType().trim().toUpperCase());
        }
        project.setCreateBy("admin");
        project.setCreateTime(new Date());
        project.setDelFlag("0");
        project.setDelToken(0L);
        projectMapper.insert(project);
        return project;
    }

    @Transactional(rollbackFor = Exception.class)
    public LoadProject updateProject(LoadProject project) {
        if (project.getProjectId() == null) {
            throw new IllegalArgumentException("项目ID不能为空！");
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
        projectMapper.updateById(project);
        return projectMapper.selectById(project.getProjectId());
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteProject(Long projectId) {
        if (projectId == null) {
            return;
        }
        LoadProject existing = projectMapper.selectById(projectId);
        if (existing == null) {
            return;
        }
        long count = projectMapper.selectCount(new LambdaQueryWrapper<>());
        if (count <= 1) {
            throw new IllegalArgumentException("系统至少需保留一个项目，无法删除最后一个项目！");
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
        projectMapper.deleteById(projectId);
    }
}

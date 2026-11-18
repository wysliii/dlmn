package com.ruoyi.loadsim.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.loadsim.domain.LoadProjectModuleConfig;
import com.ruoyi.loadsim.mapper.LoadProjectModuleConfigMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 项目级模块配置与测算结果持久化服务
 */
@Service
public class LoadProjectModuleConfigService {

    private final LoadProjectModuleConfigMapper mapper;
    private final ObjectMapper objectMapper;

    public LoadProjectModuleConfigService(LoadProjectModuleConfigMapper mapper, ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.objectMapper = objectMapper;
    }

    public LoadProjectModuleConfig getEntity(Long projectId, String moduleKey) {
        Long pid = resolveProjectId(projectId);
        return mapper.selectOne(new LambdaQueryWrapper<LoadProjectModuleConfig>()
                .eq(LoadProjectModuleConfig::getProjectId, pid)
                .eq(LoadProjectModuleConfig::getModuleKey, moduleKey)
                .last("LIMIT 1"));
    }

    public Map<String, Object> getSavedPayload(Long projectId, String moduleKey) {
        LoadProjectModuleConfig entity = getEntity(projectId, moduleKey);
        Map<String, Object> out = new LinkedHashMap<>();
        if (entity == null) {
            out.put("exists", false);
            return out;
        }
        out.put("exists", true);
        out.put("projectId", entity.getProjectId());
        out.put("moduleKey", entity.getModuleKey());
        out.put("updateBy", entity.getUpdateBy());
        out.put("updateTime", entity.getUpdateTime());
        try {
            if (entity.getConfigJson() != null && !entity.getConfigJson().isEmpty()) {
                out.put("config", objectMapper.readValue(entity.getConfigJson(), Object.class));
            }
            if (entity.getResultJson() != null && !entity.getResultJson().isEmpty()) {
                out.put("result", objectMapper.readValue(entity.getResultJson(), Object.class));
            }
        } catch (Exception e) {
            out.put("configJson", entity.getConfigJson());
            out.put("resultJson", entity.getResultJson());
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> getSavedConfigMap(Long projectId, String moduleKey) {
        Map<String, Object> payload = getSavedPayload(projectId, moduleKey);
        Object cfg = payload.get("config");
        return (cfg instanceof Map) ? (Map<String, Object>) cfg : Collections.emptyMap();
    }

    @Transactional(rollbackFor = Exception.class)
    public LoadProjectModuleConfig savePayload(Long projectId, String moduleKey, Object configObj, Object resultObj, String username) {
        Long pid = resolveProjectId(projectId);
        if (moduleKey == null || moduleKey.trim().isEmpty()) {
            throw new IllegalArgumentException("模块标识 moduleKey 不能为空！");
        }
        String cleanKey = moduleKey.trim().toUpperCase();
        String cfgStr;
        String resStr = null;
        try {
            cfgStr = configObj instanceof String ? (String) configObj : objectMapper.writeValueAsString(configObj != null ? configObj : new LinkedHashMap<>());
            if (resultObj != null) {
                resStr = resultObj instanceof String ? (String) resultObj : objectMapper.writeValueAsString(resultObj);
            }
        } catch (Exception e) {
            throw new IllegalArgumentException("序列化保存参数失败: " + e.getMessage(), e);
        }

        String operator = (username != null && !username.trim().isEmpty()) ? username.trim() : "admin";
        Date now = new Date();
        LoadProjectModuleConfig existing = getEntity(pid, cleanKey);
        if (existing != null) {
            existing.setConfigJson(cfgStr);
            if (resStr != null) {
                existing.setResultJson(resStr);
            }
            existing.setUpdateBy(operator);
            existing.setUpdateTime(now);
            mapper.updateById(existing);
            return existing;
        }

        LoadProjectModuleConfig entity = new LoadProjectModuleConfig();
        entity.setProjectId(pid);
        entity.setModuleKey(cleanKey);
        entity.setConfigJson(cfgStr);
        entity.setResultJson(resStr);
        entity.setUpdateBy(operator);
        entity.setUpdateTime(now);
        entity.setDelFlag("0");
        entity.setDelToken(0L);
        try {
            mapper.insert(entity);
            return entity;
        } catch (DuplicateKeyException ex) {
            LoadProjectModuleConfig retry = getEntity(pid, cleanKey);
            if (retry == null) {
                throw ex;
            }
            retry.setConfigJson(cfgStr);
            if (resStr != null) {
                retry.setResultJson(resStr);
            }
            retry.setUpdateBy(operator);
            retry.setUpdateTime(now);
            mapper.updateById(retry);
            return retry;
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteByProjectId(Long projectId) {
        if (projectId == null) {
            return;
        }
        mapper.delete(new LambdaQueryWrapper<LoadProjectModuleConfig>()
                .eq(LoadProjectModuleConfig::getProjectId, projectId));
    }

    private Long resolveProjectId(Long projectId) {
        if (projectId == null) {
            return 1L;
        }
        if (projectId <= 0L) {
            throw new IllegalArgumentException("项目ID必须大于 0！");
        }
        return projectId;
    }
}

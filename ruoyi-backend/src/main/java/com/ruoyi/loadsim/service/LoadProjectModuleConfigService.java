package com.ruoyi.loadsim.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.domain.LoadProjectModuleConfig;
import com.ruoyi.loadsim.mapper.LoadProjectMapper;
import com.ruoyi.loadsim.mapper.LoadProjectModuleConfigMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;

/**
 * 项目级模块配置与测算结果持久化服务
 */
@Service
public class LoadProjectModuleConfigService {

    private final LoadProjectModuleConfigMapper mapper;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private LoadProjectMapper projectMapper;

    @Autowired(required = false)
    private PlatformTransactionManager transactionManager;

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
        out.put("stale", Integer.valueOf(1).equals(entity.getStaleFlag()));
        out.put("staleReason", entity.getStaleReason() != null ? entity.getStaleReason() : "");
        try {
            if (entity.getConfigJson() != null && !entity.getConfigJson().trim().isEmpty()) {
                out.put("config", objectMapper.readValue(entity.getConfigJson(), Object.class));
            }
            if (entity.getResultJson() != null && !entity.getResultJson().trim().isEmpty()) {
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

        boolean configOnly = "PV_BUILTIN_CURVES".equals(cleanKey)
                || "SCADA_CANVAS".equals(cleanKey)
                || "GROUP_SHARED_CONFIG".equals(cleanKey)
                || "SIM_CALIBRATION_CONFIG".equals(cleanKey);
        boolean hasResult = (resStr != null && !resStr.trim().isEmpty());
        int nextStaleFlag = (hasResult || configOnly) ? 0 : 1;
        String nextStaleReason = (nextStaleFlag == 0) ? "" : "参数配置已变更，待重新执行测算";

        String operator = (username != null && !username.trim().isEmpty()) ? username.trim() : "admin";
        Date now = new Date();
        LoadProjectModuleConfig existing = getEntity(pid, cleanKey);
        if (existing != null) {
            existing.setConfigJson(cfgStr);
            existing.setResultJson(resStr != null ? resStr : "");
            existing.setStaleFlag(nextStaleFlag);
            existing.setStaleReason(nextStaleReason);
            existing.setUpdateBy(operator);
            existing.setUpdateTime(now);
            mapper.updateById(existing);
            return existing;
        }

        LoadProjectModuleConfig entity = new LoadProjectModuleConfig();
        entity.setProjectId(pid);
        entity.setModuleKey(cleanKey);
        entity.setConfigJson(cfgStr);
        entity.setResultJson(resStr != null ? resStr : "");
        entity.setStaleFlag(nextStaleFlag);
        entity.setStaleReason(nextStaleReason);
        entity.setUpdateBy(operator);
        entity.setUpdateTime(now);
        entity.setDelFlag("0");
        entity.setDelToken(0L);
        try {
            mapper.insert(entity);
            return entity;
        } catch (DuplicateKeyException ex) {
            return retryUpdateInFreshTx(pid, cleanKey, cfgStr, resStr, nextStaleFlag, nextStaleReason, operator, now, ex);
        }
    }

    private LoadProjectModuleConfig retryUpdateInFreshTx(
            Long pid,
            String cleanKey,
            String cfgStr,
            String resStr,
            int nextStaleFlag,
            String nextStaleReason,
            String operator,
            Date now,
            DuplicateKeyException ex) {
        if (transactionManager != null) {
            TransactionTemplate tt = new TransactionTemplate(transactionManager);
            tt.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            return tt.execute(txStatus -> applyModuleDuplicateRetry(pid, cleanKey, cfgStr, resStr, nextStaleFlag, nextStaleReason, operator, now, ex));
        }
        return applyModuleDuplicateRetry(pid, cleanKey, cfgStr, resStr, nextStaleFlag, nextStaleReason, operator, now, ex);
    }

    private LoadProjectModuleConfig applyModuleDuplicateRetry(
            Long pid,
            String cleanKey,
            String cfgStr,
            String resStr,
            int nextStaleFlag,
            String nextStaleReason,
            String operator,
            Date now,
            DuplicateKeyException ex) {
        LoadProjectModuleConfig retry = getEntity(pid, cleanKey);
        if (retry == null) {
            throw ex;
        }
        retry.setConfigJson(cfgStr);
        retry.setResultJson(resStr != null ? resStr : "");
        retry.setStaleFlag(nextStaleFlag);
        retry.setStaleReason(nextStaleReason);
        retry.setUpdateBy(operator);
        retry.setUpdateTime(now);
        mapper.updateById(retry);
        return retry;
    }

    @Transactional(rollbackFor = Exception.class)
    public void markModulesStale(Long projectId, Collection<String> moduleKeys, String reason) {
        if (projectId == null || projectId <= 0L || moduleKeys == null || moduleKeys.isEmpty()) {
            return;
        }
        List<String> keys = normalizeKeys(moduleKeys);
        if (keys.isEmpty()) {
            return;
        }
        String cleanReason = truncateReason(reason);
        mapper.update(null,
                new LambdaUpdateWrapper<LoadProjectModuleConfig>()
                        .eq(LoadProjectModuleConfig::getProjectId, projectId)
                        .in(LoadProjectModuleConfig::getModuleKey, keys)
                        .set(LoadProjectModuleConfig::getStaleFlag, 1)
                        .set(LoadProjectModuleConfig::getStaleReason, cleanReason));
    }

    @Transactional(rollbackFor = Exception.class)
    public void markSubtreeModulesStale(Long rootProjectId, Collection<String> moduleKeys, String reason) {
        if (moduleKeys == null || moduleKeys.isEmpty()) {
            return;
        }
        List<String> keys = normalizeKeys(moduleKeys);
        if (keys.isEmpty()) {
            return;
        }
        String cleanReason = truncateReason(reason);
        if (rootProjectId == null || rootProjectId <= 0L) {
            mapper.update(null,
                    new LambdaUpdateWrapper<LoadProjectModuleConfig>()
                            .in(LoadProjectModuleConfig::getModuleKey, keys)
                            .set(LoadProjectModuleConfig::getStaleFlag, 1)
                            .set(LoadProjectModuleConfig::getStaleReason, cleanReason));
            return;
        }
        Set<Long> targetIds = new LinkedHashSet<>();
        targetIds.add(rootProjectId);
        if (projectMapper != null) {
            List<LoadProject> all = projectMapper.selectList(new LambdaQueryWrapper<>());
            String needle = "," + rootProjectId + ",";
            String suffix = "," + rootProjectId;
            for (LoadProject p : all) {
                if (Objects.equals(p.getParentId(), rootProjectId)) {
                    targetIds.add(p.getProjectId());
                    continue;
                }
                String anc = p.getAncestors();
                if (anc != null && (anc.contains(needle) || anc.endsWith(suffix) || anc.equals(String.valueOf(rootProjectId)))) {
                    targetIds.add(p.getProjectId());
                }
            }
        }
        mapper.update(null,
                new LambdaUpdateWrapper<LoadProjectModuleConfig>()
                        .in(LoadProjectModuleConfig::getProjectId, targetIds)
                        .in(LoadProjectModuleConfig::getModuleKey, keys)
                        .set(LoadProjectModuleConfig::getStaleFlag, 1)
                        .set(LoadProjectModuleConfig::getStaleReason, cleanReason));
    }

    private List<String> normalizeKeys(Collection<String> moduleKeys) {
        List<String> out = new ArrayList<>();
        for (String k : moduleKeys) {
            if (k != null && !k.trim().isEmpty()) {
                out.add(k.trim().toUpperCase(Locale.ROOT));
            }
        }
        return out;
    }

    private String truncateReason(String reason) {
        if (reason == null || reason.trim().isEmpty()) {
            return "上游依赖数据或配置已变更，建议重新测算";
        }
        String s = reason.trim();
        return s.length() > 240 ? s.substring(0, 240) : s;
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

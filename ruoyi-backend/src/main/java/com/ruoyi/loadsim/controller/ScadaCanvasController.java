package com.ruoyi.loadsim.controller;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.loadsim.service.LoadProjectModuleConfigService;
import com.ruoyi.security.PermissionService;
import com.ruoyi.security.ProjectAccessService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * 组态画布中心项目级持久化控制器
 */
@RestController
@RequestMapping("/api/loadsim/scada")
public class ScadaCanvasController {

    private static final String MODULE_KEY = "SCADA_CANVAS";

    private final LoadProjectModuleConfigService moduleConfigService;
    private final PermissionService permissionService;
    private final ProjectAccessService projectAccessService;

    public ScadaCanvasController(
            LoadProjectModuleConfigService moduleConfigService,
            PermissionService permissionService,
            ProjectAccessService projectAccessService) {
        this.moduleConfigService = moduleConfigService;
        this.permissionService = permissionService;
        this.projectAccessService = projectAccessService;
    }

    @GetMapping("/saved")
    @PreAuthorize("@ss.hasPermi('loadsim:scada:view')")
    public AjaxResult getSaved(@RequestParam(value = "projectId", required = false) Long projectId) {
        Long pid = projectAccessService.resolveTargetLeafProjectId(projectId);
        projectAccessService.checkProjectReadable(pid);
        return AjaxResult.success(moduleConfigService.getSavedPayload(pid, MODULE_KEY));
    }

    @PostMapping("/save")
    @PreAuthorize("@ss.hasPermi('loadsim:scada:edit')")
    @Log(title = "组态画布中心", businessType = BusinessType.UPDATE)
    public AjaxResult save(@RequestBody Map<String, Object> body) {
        Long rawPid = body != null && body.get("projectId") != null
                ? Long.valueOf(String.valueOf(body.get("projectId")))
                : null;
        Long projectId = projectAccessService.resolveTargetLeafProjectId(rawPid);
        projectAccessService.checkLeafProjectExecutable(projectId);
        Object config = body != null ? body.get("config") : null;
        Object result = body != null ? body.get("result") : null;

        if (!permissionService.hasPermi("loadsim:scada:remove")) {
            guardNoScadaDeletion(projectId, config);
        }

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String username = auth != null ? auth.getName() : "admin";
        moduleConfigService.savePayload(projectId, MODULE_KEY, config, result, username);
        return AjaxResult.success("组态画布方案已保存");
    }

    private void guardNoScadaDeletion(Long projectId, Object nextConfigObj) {
        Map<String, Object> prevConfig = moduleConfigService.getSavedConfigMap(projectId, MODULE_KEY);
        if (prevConfig.isEmpty()) {
            return;
        }
        Map<?, ?> nextConfig = (nextConfigObj instanceof Map) ? (Map<?, ?>) nextConfigObj : Collections.emptyMap();

        Set<String> prevDiagramIds = extractCustomDiagramIds(prevConfig.get("customDiagrams"));
        if (!prevDiagramIds.isEmpty()) {
            Set<String> nextDiagramIds = extractCustomDiagramIds(nextConfig.get("customDiagrams"));
            if (!nextDiagramIds.containsAll(prevDiagramIds)) {
                throw new AccessDeniedException("当前账号缺少组态删除权限 (loadsim:scada:remove)，禁止删除已保存的组态图！");
            }
        }

        Object prevByTplObj = prevConfig.get("byTemplate");
        if (prevByTplObj instanceof Map<?, ?>) {
            Map<?, ?> prevByTpl = (Map<?, ?>) prevByTplObj;
            Object nextByTplObj = nextConfig.get("byTemplate");
            Map<?, ?> nextByTpl = (nextByTplObj instanceof Map<?, ?>) ? (Map<?, ?>) nextByTplObj : Collections.emptyMap();
            for (Object key : prevByTpl.keySet()) {
                if (key != null && !nextByTpl.containsKey(key)) {
                    throw new AccessDeniedException("当前账号缺少组态删除权限 (loadsim:scada:remove)，禁止清空或移除已保存的组态模板！");
                }
            }
        }
    }

    private Set<String> extractCustomDiagramIds(Object rawList) {
        if (!(rawList instanceof List<?>)) {
            return Collections.emptySet();
        }
        Set<String> ids = new LinkedHashSet<>();
        for (Object item : (List<?>) rawList) {
            if (item instanceof Map<?, ?>) {
                Object id = ((Map<?, ?>) item).get("id");
                if (id != null && !String.valueOf(id).trim().isEmpty()) {
                    ids.add(String.valueOf(id).trim());
                }
            }
        }
        return ids;
    }
}

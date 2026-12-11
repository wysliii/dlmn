package com.ruoyi.loadsim.streetlight.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.mapper.LoadProjectMapper;
import com.ruoyi.loadsim.streetlight.domain.SlCabinet;
import com.ruoyi.loadsim.streetlight.domain.SlPole;
import com.ruoyi.loadsim.streetlight.domain.SlRoad;
import com.ruoyi.loadsim.streetlight.domain.SlSurveyShare;
import com.ruoyi.loadsim.streetlight.mapper.SlCabinetMapper;
import com.ruoyi.loadsim.streetlight.mapper.SlPoleMapper;
import com.ruoyi.loadsim.streetlight.mapper.SlSurveyShareMapper;
import com.ruoyi.security.ProjectAccessService;
import com.ruoyi.system.service.SysMapConfigService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.*;

/**
 * 路灯微信扫码免登录外链分享服务：
 * - 支持同一项目按片区/队伍创建多个可独立启停、设有效期的采集二维码
 * - 公开引导接口返回项目基础信息、安全高德/天地图运行态配置及同项目去重点位快照
 */
@Service
public class StreetlightShareService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final int TOKEN_BYTE_LENGTH = 24;

    private final SlSurveyShareMapper shareMapper;
    private final SlCabinetMapper cabinetMapper;
    private final SlPoleMapper poleMapper;
    private final LoadProjectMapper projectMapper;
    private final ProjectAccessService projectAccessService;
    private final StreetlightSurveyService surveyService;
    private final SysMapConfigService mapConfigService;

    public StreetlightShareService(
            SlSurveyShareMapper shareMapper,
            SlCabinetMapper cabinetMapper,
            SlPoleMapper poleMapper,
            LoadProjectMapper projectMapper,
            ProjectAccessService projectAccessService,
            StreetlightSurveyService surveyService,
            SysMapConfigService mapConfigService) {
        this.shareMapper = shareMapper;
        this.cabinetMapper = cabinetMapper;
        this.poleMapper = poleMapper;
        this.projectMapper = projectMapper;
        this.projectAccessService = projectAccessService;
        this.surveyService = surveyService;
        this.mapConfigService = mapConfigService;
    }

    public List<SlSurveyShare> listShares(Long projectId) {
        projectAccessService.checkLeafProjectExecutable(projectId);
        List<SlSurveyShare> shares = shareMapper.selectList(
                new LambdaQueryWrapper<SlSurveyShare>()
                        .eq(SlSurveyShare::getProjectId, projectId)
                        .orderByDesc(SlSurveyShare::getShareId));
        Date now = new Date();
        for (SlSurveyShare s : shares) {
            s.setExpired(s.getExpireTime() != null && s.getExpireTime().before(now));
            s.setCabinetCount(cabinetMapper.selectCount(
                    new LambdaQueryWrapper<SlCabinet>().eq(SlCabinet::getShareId, s.getShareId())));
            s.setPoleCount(poleMapper.selectCount(
                    new LambdaQueryWrapper<SlPole>().eq(SlPole::getShareId, s.getShareId())));
        }
        return shares;
    }

    @Transactional(rollbackFor = Exception.class)
    public SlSurveyShare saveShare(Map<String, Object> body, String operator) {
        Long projectId = parseLong(body.get("projectId"));
        projectAccessService.checkLeafProjectExecutable(projectId);
        Long shareId = parseLong(body.get("shareId"));

        SlSurveyShare entity;
        boolean creating = false;
        if (shareId != null && shareId > 0L) {
            entity = shareMapper.selectById(shareId);
            if (entity == null || !Objects.equals(entity.getProjectId(), projectId)) {
                throw new IllegalArgumentException("未找到指定的采集二维码配置！");
            }
        } else {
            creating = true;
            entity = new SlSurveyShare();
            entity.setProjectId(projectId);
            entity.setShareToken(generateUniqueToken());
            entity.setCreateBy(operator);
            entity.setCreateTime(new Date());
            entity.setSyncCount(0);
            entity.setDelFlag("0");
            entity.setDelToken(0L);
        }

        String shareName = body.get("shareName") != null ? String.valueOf(body.get("shareName")).trim() : "";
        if (shareName.isEmpty()) {
            shareName = creating ? "现场普查二维码" : entity.getShareName();
        }
        entity.setShareName(shareName.length() > 128 ? shareName.substring(0, 128) : shareName);
        if (body.containsKey("enabled")) {
            entity.setEnabled(parseIntFlag(body.get("enabled"), 1));
        } else if (creating) {
            entity.setEnabled(1);
        }
        if (body.containsKey("allowUpload")) {
            entity.setAllowUpload(parseIntFlag(body.get("allowUpload"), 1));
        } else if (creating) {
            entity.setAllowUpload(1);
        }
        if (body.containsKey("defaultDistrict")) {
            String d = body.get("defaultDistrict") != null ? String.valueOf(body.get("defaultDistrict")).trim() : "";
            entity.setDefaultDistrict(d.length() > 64 ? d.substring(0, 64) : d);
        }
        if (body.containsKey("remark")) {
            String r = body.get("remark") != null ? String.valueOf(body.get("remark")).trim() : "";
            entity.setRemark(r.length() > 500 ? r.substring(0, 500) : r);
        }
        if (body.containsKey("expireDays")) {
            Integer days = parseNullableInt(body.get("expireDays"));
            if (days == null || days <= 0) {
                entity.setExpireTime(null);
            } else {
                Calendar cal = Calendar.getInstance();
                cal.add(Calendar.DAY_OF_MONTH, Math.min(days, 3650));
                entity.setExpireTime(cal.getTime());
            }
        }
        entity.setUpdateBy(operator);
        entity.setUpdateTime(new Date());

        if (creating) {
            shareMapper.insert(entity);
        } else {
            shareMapper.updateById(entity);
        }
        entity.setExpired(entity.getExpireTime() != null && entity.getExpireTime().before(new Date()));
        return entity;
    }

    @Transactional(rollbackFor = Exception.class)
    public SlSurveyShare resetShareToken(Long projectId, Long shareId, String operator) {
        projectAccessService.checkLeafProjectExecutable(projectId);
        SlSurveyShare entity = shareMapper.selectById(shareId);
        if (entity == null || !Objects.equals(entity.getProjectId(), projectId)) {
            throw new IllegalArgumentException("未找到指定的采集二维码配置！");
        }
        entity.setShareToken(generateUniqueToken());
        entity.setUpdateBy(operator);
        entity.setUpdateTime(new Date());
        shareMapper.updateById(entity);
        entity.setExpired(entity.getExpireTime() != null && entity.getExpireTime().before(new Date()));
        return entity;
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteShare(Long projectId, Long shareId) {
        projectAccessService.checkLeafProjectExecutable(projectId);
        SlSurveyShare entity = shareMapper.selectById(shareId);
        if (entity == null || !Objects.equals(entity.getProjectId(), projectId)) {
            throw new IllegalArgumentException("未找到指定的采集二维码配置！");
        }
        shareMapper.deleteById(shareId);
    }

    public SlSurveyShare requireValidShare(String shareToken, boolean requireUpload) {
        if (shareToken == null || shareToken.trim().isEmpty()) {
            throw new StreetlightShareInvalidException(404, "采集链接无效，请向管理员重新索取二维码！");
        }
        SlSurveyShare share = shareMapper.selectOne(
                new LambdaQueryWrapper<SlSurveyShare>().eq(SlSurveyShare::getShareToken, shareToken.trim()));
        if (share == null) {
            throw new StreetlightShareInvalidException(404, "采集链接不存在或已被重置失效！");
        }
        if (share.getEnabled() == null || share.getEnabled() == 0) {
            throw new StreetlightShareInvalidException(403, "该采集二维码已被管理员停用！");
        }
        if (share.getExpireTime() != null && share.getExpireTime().before(new Date())) {
            throw new StreetlightShareInvalidException(403, "该采集二维码已过有效期，请联系管理员续期！");
        }
        if (requireUpload && (share.getAllowUpload() == null || share.getAllowUpload() == 0)) {
            throw new StreetlightShareInvalidException(403, "当前采集二维码未开启照片上传权限！");
        }
        LoadProject proj = projectMapper.selectById(share.getProjectId());
        if (proj == null || proj.isGroupNode()) {
            throw new StreetlightShareInvalidException(404, "该采集二维码绑定的项目不存在或已删除！");
        }
        return share;
    }

    public Map<String, Object> getPublicBootstrap(String shareToken) {
        SlSurveyShare share = requireValidShare(shareToken, false);
        LoadProject project = projectMapper.selectById(share.getProjectId());

        Map<String, Object> mapCfg = mapConfigService.getRuntimeConfig(true);
        Map<String, Object> snapshot = surveyService.listPublicMapSnapshot(share.getProjectId());

        Map<String, Object> shareMeta = new LinkedHashMap<>();
        shareMeta.put("shareId", share.getShareId());
        shareMeta.put("shareName", share.getShareName());
        shareMeta.put("defaultDistrict", share.getDefaultDistrict());
        shareMeta.put("allowUpload", share.getAllowUpload() != null && share.getAllowUpload() != 0);
        shareMeta.put("remark", share.getRemark());
        shareMeta.put("expireTime", share.getExpireTime());

        Map<String, Object> projMeta = new LinkedHashMap<>();
        projMeta.put("projectId", project.getProjectId());
        projMeta.put("projectCode", project.getProjectCode());
        projMeta.put("projectName", project.getProjectName());
        projMeta.put("regionName", project.getRegionName());
        projMeta.put("longitude", project.getLongitude());
        projMeta.put("latitude", project.getLatitude());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("share", shareMeta);
        result.put("project", projMeta);
        result.put("mapConfig", mapCfg);
        result.put("snapshot", snapshot);
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> syncPublicBatch(
            String shareToken,
            String surveyorName,
            String deviceId,
            List<SlCabinet> cabinets,
            List<SlRoad> roads,
            List<SlPole> poles) {
        SlSurveyShare share = requireValidShare(shareToken, false);
        StreetlightSurveyService.ShareWriteContext ctx = new StreetlightSurveyService.ShareWriteContext(
                share.getProjectId(),
                share.getShareId(),
                share.getDefaultDistrict(),
                surveyorName,
                deviceId
        );
        Map<String, Object> res = surveyService.syncBatch(
                share.getProjectId(),
                cabinets,
                roads,
                poles,
                "share",
                ctx
        );
        share.setLastSyncTime(new Date());
        share.setSyncCount((share.getSyncCount() != null ? share.getSyncCount() : 0) + 1);
        shareMapper.updateById(share);
        return res;
    }

    @Transactional(rollbackFor = Exception.class)
    public void deletePublicRecord(String shareToken, String targetType, String clientUuid, String surveyorName, String deviceId) {
        SlSurveyShare share = requireValidShare(shareToken, false);
        StreetlightSurveyService.ShareWriteContext ctx = new StreetlightSurveyService.ShareWriteContext(
                share.getProjectId(),
                share.getShareId(),
                share.getDefaultDistrict(),
                surveyorName,
                deviceId
        );
        surveyService.deleteTarget(share.getProjectId(), targetType, null, clientUuid, ctx);
    }

    private String generateUniqueToken() {
        for (int attempt = 0; attempt < 10; attempt++) {
            byte[] buf = new byte[TOKEN_BYTE_LENGTH];
            SECURE_RANDOM.nextBytes(buf);
            String token = Base64.getUrlEncoder().withoutPadding().encodeToString(buf);
            long exists = shareMapper.selectCount(
                    new LambdaQueryWrapper<SlSurveyShare>().eq(SlSurveyShare::getShareToken, token));
            if (exists == 0) {
                return token;
            }
        }
        return UUID.randomUUID().toString().replace("-", "") + Long.toHexString(System.nanoTime());
    }

    private Long parseLong(Object raw) {
        if (raw == null) return null;
        if (raw instanceof Number) return ((Number) raw).longValue();
        String s = String.valueOf(raw).trim();
        if (s.isEmpty()) return null;
        return Long.parseLong(s);
    }

    private Integer parseNullableInt(Object raw) {
        if (raw == null) return null;
        if (raw instanceof Number) return ((Number) raw).intValue();
        String s = String.valueOf(raw).trim();
        if (s.isEmpty()) return null;
        return Integer.parseInt(s);
    }

    private int parseIntFlag(Object raw, int def) {
        if (raw == null) return def;
        if (raw instanceof Boolean) return ((Boolean) raw) ? 1 : 0;
        if (raw instanceof Number) return ((Number) raw).intValue() != 0 ? 1 : 0;
        String s = String.valueOf(raw).trim();
        if ("false".equalsIgnoreCase(s) || "0".equals(s)) return 0;
        return 1;
    }
}

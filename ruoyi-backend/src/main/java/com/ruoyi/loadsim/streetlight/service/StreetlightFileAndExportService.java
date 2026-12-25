package com.ruoyi.loadsim.streetlight.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.license.ExcelWatermarkHelper;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.streetlight.domain.SlCabinet;
import com.ruoyi.loadsim.streetlight.domain.SlExportTask;
import com.ruoyi.loadsim.streetlight.domain.SlPole;
import com.ruoyi.loadsim.streetlight.domain.SlRoad;
import com.ruoyi.loadsim.streetlight.domain.SlSurveyFile;
import com.ruoyi.loadsim.streetlight.mapper.SlCabinetMapper;
import com.ruoyi.loadsim.streetlight.mapper.SlExportTaskMapper;
import com.ruoyi.loadsim.streetlight.mapper.SlPoleMapper;
import com.ruoyi.loadsim.streetlight.mapper.SlRoadMapper;
import com.ruoyi.loadsim.streetlight.mapper.SlSurveyFileMapper;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 路灯照片安全读写与标准化导出服务：
 * - 照片落盘 ${loadsim.upload-dir}/streetlight/project_{id}/YYYYMMDD/{fileUuid}.{ext}
 * - 5-Sheet 流式 Excel 台账导出 (POI SXSSFWorkbook)
 * - WGS-84 标准 GeoJSON & KML 地理文件导出
 * - 按路段即时 ZIP 与全量异步 @Async 照片归档包（含 24h 定时清理）
 */
@Service
public class StreetlightFileAndExportService {

    private static final Logger log = LoggerFactory.getLogger(StreetlightFileAndExportService.class);
    private static final long MAX_PHOTO_BYTES = 15L * 1024L * 1024L;
    private static final int MAX_PROJECT_PHOTOS = 20000;
    private static final int INSTANT_ZIP_MAX_FILES = 300;
    private static final long EXPORT_RETENTION_MS = 24L * 3600L * 1000L;

    private static final Map<String, String> SAFE_IMAGE_MIMES;
    static {
        Map<String, String> m = new HashMap<>();
        m.put("jpg", "image/jpeg");
        m.put("jpeg", "image/jpeg");
        m.put("png", "image/png");
        m.put("webp", "image/webp");
        m.put("gif", "image/gif");
        m.put("bmp", "image/bmp");
        SAFE_IMAGE_MIMES = Collections.unmodifiableMap(m);
    }

    @Value("${loadsim.upload-dir:./data/uploads}")
    private String uploadDir;

    private final SlSurveyFileMapper fileMapper;
    private final SlCabinetMapper cabinetMapper;
    private final SlRoadMapper roadMapper;
    private final SlPoleMapper poleMapper;
    private final SlExportTaskMapper exportTaskMapper;
    private final StreetlightSurveyService surveyService;
    private final ObjectMapper objectMapper;

    public StreetlightFileAndExportService(
            SlSurveyFileMapper fileMapper,
            SlCabinetMapper cabinetMapper,
            SlRoadMapper roadMapper,
            SlPoleMapper poleMapper,
            SlExportTaskMapper exportTaskMapper,
            StreetlightSurveyService surveyService,
            ObjectMapper objectMapper) {
        this.fileMapper = fileMapper;
        this.cabinetMapper = cabinetMapper;
        this.roadMapper = roadMapper;
        this.poleMapper = poleMapper;
        this.exportTaskMapper = exportTaskMapper;
        this.surveyService = surveyService;
        this.objectMapper = objectMapper;
    }

    public static class FileResourceBundle {
        private final SlSurveyFile meta;
        private final Resource resource;

        public FileResourceBundle(SlSurveyFile meta, Resource resource) {
            this.meta = meta;
            this.resource = resource;
        }

        public SlSurveyFile getMeta() { return meta; }
        public Resource getResource() { return resource; }
    }

    @Transactional(rollbackFor = Exception.class)
    public SlSurveyFile uploadPhoto(
            Long projectId,
            String fileUuidRaw,
            String targetTypeRaw,
            String targetUuidRaw,
            String photoTagRaw,
            String surveyorName,
            String deviceId,
            String uploadBy,
            MultipartFile file,
            boolean bypassProjectAuth) throws IOException {
        if (!bypassProjectAuth) {
            surveyService.assertWritableLeafProject(projectId);
        }
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("上传照片不能为空！");
        }
        if (file.getSize() > MAX_PHOTO_BYTES) {
            throw new IllegalArgumentException("单张照片超过 15MB 上限，请压缩后上传！");
        }
        String targetType = targetTypeRaw != null ? targetTypeRaw.trim().toUpperCase() : "";
        if (!"CABINET".equals(targetType) && !"POLE".equals(targetType) && !"ROAD".equals(targetType)) {
            throw new IllegalArgumentException("不支持的照片挂载类型: " + targetTypeRaw);
        }
        String targetUuid = targetUuidRaw != null ? targetUuidRaw.trim() : "";
        if (targetUuid.isEmpty()) {
            throw new IllegalArgumentException("目标记录 UUID 不能为空！");
        }

        String fileUuid = (fileUuidRaw != null && !fileUuidRaw.trim().isEmpty())
                ? fileUuidRaw.trim()
                : UUID.randomUUID().toString();
        if (fileUuid.length() > 36) {
            fileUuid = fileUuid.substring(0, 36);
        }

        // 幂等检查：相同 fileUuid 直接返回已有元数据
        SlSurveyFile existing = fileMapper.selectOne(
                new LambdaQueryWrapper<SlSurveyFile>().eq(SlSurveyFile::getFileUuid, fileUuid));
        if (existing != null && Objects.equals(existing.getProjectId(), projectId)) {
            return existing;
        }

        long projPhotoCount = fileMapper.selectCount(
                new LambdaQueryWrapper<SlSurveyFile>().eq(SlSurveyFile::getProjectId, projectId));
        if (projPhotoCount >= MAX_PROJECT_PHOTOS) {
            throw new IllegalArgumentException("该项目现场照片数已达上限 (" + MAX_PROJECT_PHOTOS + " 张)！");
        }

        String origName = file.getOriginalFilename() != null ? file.getOriginalFilename().trim() : "photo.jpg";
        origName = origName.replace('\\', '/');
        int slash = origName.lastIndexOf('/');
        if (slash >= 0) {
            origName = origName.substring(slash + 1);
        }
        if (origName.isEmpty()) {
            origName = "photo.jpg";
        }
        String ext = extractExt(origName);
        if (!SAFE_IMAGE_MIMES.containsKey(ext)) {
            ext = "jpg";
        }
        String safeMime = SAFE_IMAGE_MIMES.get(ext);

        String dayFolder = new SimpleDateFormat("yyyyMMdd").format(new Date());
        String relPath = "streetlight/project_" + projectId + "/" + dayFolder + "/" + sanitizeFileToken(fileUuid) + "." + ext;
        Path baseRoot = resolveUploadRoot();
        Path targetPath = baseRoot.resolve(relPath).normalize();
        if (!targetPath.startsWith(baseRoot)) {
            throw new SecurityException("非法的文件存储路径！");
        }
        Files.createDirectories(targetPath.getParent());
        try (InputStream in = file.getInputStream()) {
            Files.copy(in, targetPath, StandardCopyOption.REPLACE_EXISTING);
        }

        SlSurveyFile entity = new SlSurveyFile();
        entity.setProjectId(projectId);
        entity.setFileUuid(fileUuid);
        entity.setTargetType(targetType);
        entity.setTargetUuid(targetUuid);
        String tag = (photoTagRaw != null && !photoTagRaw.trim().isEmpty()) ? photoTagRaw.trim() : "general";
        entity.setPhotoTag(tag.length() > 32 ? tag.substring(0, 32) : tag);
        entity.setOriginalName(origName.length() > 255 ? origName.substring(0, 255) : origName);
        entity.setStoragePath(relPath);
        entity.setContentType(safeMime);
        entity.setFileSize(file.getSize());
        entity.setTakenTime(new Date());
        entity.setSurveyorName(surveyorName != null ? surveyorName.trim() : "");
        entity.setCreateDeviceId(deviceId != null ? deviceId.trim() : "");
        entity.setUploadBy(uploadBy != null && !uploadBy.trim().isEmpty() ? uploadBy.trim() : "share");
        entity.setCreateTime(new Date());
        entity.setDelFlag("0");
        entity.setDelToken(0L);
        fileMapper.insert(entity);
        return entity;
    }

    public List<SlSurveyFile> listTargetPhotos(Long projectId, String targetType, String targetUuid, boolean bypassProjectAuth) {
        LambdaQueryWrapper<SlSurveyFile> qw = new LambdaQueryWrapper<SlSurveyFile>();
        if (!bypassProjectAuth) {
            List<Long> projectIds = surveyService.resolveReadableScope(projectId).getLeafProjectIds();
            if (projectIds == null || projectIds.isEmpty()) {
                return Collections.emptyList();
            }
            qw.in(SlSurveyFile::getProjectId, projectIds);
        } else {
            qw.eq(SlSurveyFile::getProjectId, projectId);
        }
        if (targetType != null && !targetType.trim().isEmpty()) {
            qw.eq(SlSurveyFile::getTargetType, targetType.trim().toUpperCase());
        }
        if (targetUuid != null && !targetUuid.trim().isEmpty()) {
            qw.eq(SlSurveyFile::getTargetUuid, targetUuid.trim());
        }
        qw.orderByAsc(SlSurveyFile::getFileId);
        return fileMapper.selectList(qw);
    }

    public FileResourceBundle loadPhotoResource(Long fileId, Long expectedProjectId, boolean bypassProjectAuth) {
        SlSurveyFile meta = fileMapper.selectById(fileId);
        if (meta == null) {
            throw new IllegalArgumentException("未找到指定照片记录！");
        }
        if (expectedProjectId != null && !Objects.equals(meta.getProjectId(), expectedProjectId)) {
            throw new StreetlightShareInvalidException(403, "禁止越权访问其他项目照片！");
        }
        if (!bypassProjectAuth) {
            surveyService.resolveReadableScope(meta.getProjectId());
        }
        Path baseRoot = resolveUploadRoot();
        Path resolved = baseRoot.resolve(meta.getStoragePath()).normalize();
        if (!resolved.startsWith(baseRoot) || !Files.exists(resolved)) {
            throw new IllegalArgumentException("照片文件在磁盘上不存在或已清理！");
        }
        return new FileResourceBundle(meta, new FileSystemResource(resolved));
    }

    @Transactional(rollbackFor = Exception.class)
    public void deletePhoto(Long fileId, Long expectedProjectId, String callerDeviceId, boolean bypassProjectAuth) {
        SlSurveyFile meta = fileMapper.selectById(fileId);
        if (meta == null) {
            throw new IllegalArgumentException("照片记录不存在！");
        }
        if (expectedProjectId != null && !Objects.equals(meta.getProjectId(), expectedProjectId)) {
            throw new StreetlightShareInvalidException(403, "禁止越权删除其他项目照片！");
        }
        if (bypassProjectAuth) {
            String ownerDev = meta.getCreateDeviceId() != null ? meta.getCreateDeviceId().trim() : "";
            String reqDev = callerDeviceId != null ? callerDeviceId.trim() : "";
            if (!ownerDev.isEmpty() && !ownerDev.equals(reqDev)) {
                throw new StreetlightShareInvalidException(403, "仅允许删除本机上传的照片！");
            }
        } else {
            surveyService.assertWritableLeafProject(meta.getProjectId());
        }
        fileMapper.deleteById(fileId);
    }

    /**
     * 导出 5-Sheet 标准化普查 Excel 台账（流式写，支持单项目与 GROUP 分组汇总）
     */
    @SuppressWarnings("unchecked")
    public byte[] exportExcelLedger(Long nodeId) throws IOException {
        StreetlightSurveyService.ResolvedNodeScope resolved = surveyService.resolveReadableScope(nodeId);
        List<Long> projectIds = resolved.getLeafProjectIds();
        Map<String, Object> dash = surveyService.getDashboardStats(nodeId);

        List<SlCabinet> cabinets = projectIds.isEmpty() ? Collections.emptyList()
                : cabinetMapper.selectList(new LambdaQueryWrapper<SlCabinet>().in(SlCabinet::getProjectId, projectIds).orderByAsc(SlCabinet::getTempCode));
        List<SlRoad> roads = projectIds.isEmpty() ? Collections.emptyList()
                : roadMapper.selectList(new LambdaQueryWrapper<SlRoad>().in(SlRoad::getProjectId, projectIds).orderByAsc(SlRoad::getRoadCode));
        List<SlPole> poles = projectIds.isEmpty() ? Collections.emptyList()
                : poleMapper.selectList(new LambdaQueryWrapper<SlPole>().in(SlPole::getProjectId, projectIds).orderByAsc(SlPole::getRoadName, SlPole::getPoleNo));
        List<SlSurveyFile> files = projectIds.isEmpty() ? Collections.emptyList()
                : fileMapper.selectList(new LambdaQueryWrapper<SlSurveyFile>().in(SlSurveyFile::getProjectId, projectIds));
        surveyService.enrichRelations(cabinets, roads, poles, files);

        Map<String, SlRoad> roadByUuid = new HashMap<>();
        for (SlRoad r : roads) roadByUuid.put(r.getClientUuid(), r);

        try (SXSSFWorkbook wb = new SXSSFWorkbook(200);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            CellStyle headerStyle = createHeaderStyle(wb);

            // Sheet 1: 普查汇总与功率测算
            Sheet s1 = wb.createSheet("1.普查汇总与功率测算");
            writeRow(s1, 0, headerStyle, "指标项", "数值", "单位/说明");
            Map<String, Object> kpi = (Map<String, Object>) dash.get("kpi");
            Map<String, Object> quality = (Map<String, Object>) dash.get("quality");
            Map<String, Object> bom = (Map<String, Object>) dash.get("bom");
            int r1 = 1;
            writeRow(s1, r1++, null, "目标节点名称", str(dash.get("projectName")), Boolean.TRUE.equals(dash.get("isGroupNode")) ? "区域分组汇总" : "独立项目");
            writeRow(s1, r1++, null, "已摸排配电控制柜总数", str(kpi.get("cabinetCount")), "台");
            writeRow(s1, r1++, null, "已登记路段总数", str(kpi.get("roadCount")), "条");
            writeRow(s1, r1++, null, "普查折算总灯杆数", str(kpi.get("totalPoleCount")), "杆（逐杆 " + kpi.get("singleModePoleCount") + " + 抽样 " + kpi.get("sampleModePoleCount") + "）");
            writeRow(s1, r1++, null, "普查折算总灯头数", str(kpi.get("totalHeadCount")), "盏");
            writeRow(s1, r1++, null, "市电光源标称总功率", str(kpi.get("gridNominalPowerKw")), "kW（已剔除太阳能）");
            writeRow(s1, r1++, null, "市电含镇流器折算真实总功率", str(kpi.get("gridRealPowerKw")), "kW（钠灯/金卤灯电感×1.15,电子×1.08）");
            writeRow(s1, r1++, null, "太阳能路灯数量 / 功率", str(kpi.get("solarPoleCount")) + " 杆 / " + str(kpi.get("solarPowerKw")), "不计入市电改造基线");
            writeRow(s1, r1++, null, "实测亮灯故障率（剔除白天未测）", str(kpi.get("faultRatePct")) + "%", "实测故障 " + kpi.get("faultPoleCount") + " / 实测总 " + kpi.get("testedPoleCount"));
            writeRow(s1, r1++, null, "杆体结构隐患数", str(kpi.get("issuePoleCount")), "处");
            writeRow(s1, r1++, null, "现场归档照片总数", str(kpi.get("photoCount")), "张");
            writeRow(s1, r1++, null, "待纠偏盲采点 / 未绑配电箱杆", str(quality.get("needMapFixCount")) + " / " + str(quality.get("unboundCabinetPoleCount")), "个");
            writeRow(s1, r1++, null, "箱杆偏差预警 / 路段偏差预警", str(quality.get("cabinetAlertCount")) + " / " + str(quality.get("roadAlertCount")), "超 ±20% 预警项");
            writeRow(s1, r1++, null, "BOM初判-待换钠灯/金卤灯杆", str(bom.get("hpsMhPoles")), "杆");
            writeRow(s1, r1++, null, "BOM初判-需开口互感器配电箱(>80A)", str(bom.get("needCtCabinets")), "台");
            writeRow(s1, r1++, null, "BOM初判-需箱外天线配电箱(弱信号)", str(bom.get("needExtAntennaCabinets")), "台");
            writeRow(s1, r1++, null, "BOM初判-混接非路灯负载配电箱", str(bom.get("mixedLoadCabinets")), "台");
            writeRow(s1, r1++, null, "施工初判-高杆灯(15m+) / 高空车受阻路段", str(bom.get("highMastPoles")) + " 杆 / " + str(bom.get("narrowTruckRoads")) + " 条", "特种作业项");
            s1.setColumnWidth(0, 32 * 256);
            s1.setColumnWidth(1, 22 * 256);
            s1.setColumnWidth(2, 42 * 256);

            // Sheet 2: 现状故障与隐患清册
            Sheet s2 = wb.createSheet("2.现状故障与隐患清册");
            writeRow(s2, 0, headerStyle, "片区", "道路名称", "杆号", "所属配电箱", "灯具状态", "杆体隐患", "WGS-84经度", "WGS-84纬度", "调研员");
            List<Map<String, Object>> faults = (List<Map<String, Object>>) dash.get("faultList");
            int r2 = 1;
            if (faults != null) {
                for (Map<String, Object> f : faults) {
                    writeRow(s2, r2++, null,
                            str(f.get("district")),
                            str(f.get("roadName")),
                            str(f.get("poleNo")),
                            str(f.get("cabinetTempCode")),
                            str(f.get("lampStatus")),
                            String.valueOf(f.get("poleIssues")),
                            str(f.get("longitude")),
                            str(f.get("latitude")),
                            str(f.get("surveyorName")));
                }
            }

            // Sheet 3: 配电控制柜明细
            Sheet s3 = wb.createSheet("3.配电控制柜明细");
            writeRow(s3, 0, headerStyle,
                    "临时编号", "既有编号", "正式资产码", "生命周期", "片区", "所在道路", "产权形态",
                    "相数", "总空开(A)", "CT变比", "回路数", "控制方式", "亮灯策略",
                    "电表户号", "电表号", "空间状态", "4G信号", "是否混接", "混接类型",
                    "预估灯头", "已绑灯头", "照片数", "WGS-84经度", "WGS-84纬度", "审核状态", "调研员", "备注");
            int r3 = 1;
            for (SlCabinet c : cabinets) {
                writeRow(s3, r3++, null,
                        c.getTempCode(), c.getExistingCode(), c.getAssetCode(), c.getLifecycleStage(),
                        c.getDistrict(), c.getRoadName(), c.getCabinetOwnership(),
                        c.getPhaseType(), str(c.getMainBreakerAmp()), c.getCtRatio(), str(c.getLoopCount()),
                        c.getControlMode(), c.getCurrentSchedule(),
                        c.getMeterAccountNo(), c.getMeterAssetNo(), c.getSpaceStatus(), str(c.getSignalLevel()),
                        flagLabel(c.getHasMixedLoad()), c.getMixedLoadTypesJson(),
                        str(c.getEstLampCount()), str(c.getLinkedHeadCount()), str(c.getPhotoCount()),
                        str(c.getLongitude()), str(c.getLatitude()), c.getAuditStatus(), c.getSurveyorName(), c.getRemark());
            }

            // Sheet 4: 路段基础信息明细
            Sheet s4 = wb.createSheet("4.路段基础信息明细");
            writeRow(s4, 0, headerStyle,
                    "路段编码", "片区", "道路名称", "道路等级", "默认配电箱", "摸排粒度",
                    "预估杆数", "实采杆数", "典型灯具款式", "支臂口径(mm)", "安装方式",
                    "旧LED调光能力", "镇流器类型", "高空车通行", "路宽(m)", "杆距(m)", "布灯方式", "拟改造策略", "备注");
            int r4 = 1;
            for (SlRoad r : roads) {
                writeRow(s4, r4++, null,
                        r.getRoadCode(), r.getDistrict(), r.getRoadName(), r.getRoadGrade(),
                        r.getDefaultCabinetCode(), r.getSurveyGranularity(),
                        str(r.getEstPoleCount()), str(r.getSurveyedPoleCount()),
                        r.getTypicalFixtureStyle(), str(r.getArmDiameterMm()), r.getMountType(),
                        r.getLedDimmingCap(), r.getBallastType(), r.getLiftTruckAccess(),
                        str(r.getRoadWidth()), str(r.getPoleSpacing()), r.getLayoutType(), r.getPlannedStrategy(), r.getRemark());
            }

            // Sheet 5: 灯杆与灯具点位明细
            Sheet s5 = wb.createSheet("5.灯杆与灯具点位明细");
            writeRow(s5, 0, headerStyle,
                    "片区", "道路名称", "杆号", "既有杆牌号", "所属配电箱", "点位角色", "代表杆数",
                    "灯具款式", "光源类型", "主灯头数", "主灯功率(W)", "副灯头数", "副灯功率(W)", "折算真实功率(kW)",
                    "供电模式", "标准接口", "旧LED调光", "杆材", "杆高分段", "检修门", "杆内空开", "树遮挡", "附挂物",
                    "灯具状态", "杆体隐患", "照片数", "WGS-84经度", "WGS-84纬度", "定位精度(m)", "待纠偏", "审核状态", "调研员", "备注");
            int r5 = 1;
            for (SlPole p : poles) {
                int rep = p.getRepPoleCount() != null ? p.getRepPoleCount() : 1;
                double nomW = (p.getMainHeadCount() != null ? p.getMainHeadCount() : 0) * (double) (p.getMainPowerW() != null ? p.getMainPowerW() : 0)
                        + (p.getSubHeadCount() != null ? p.getSubHeadCount() : 0) * (double) (p.getSubPowerW() != null ? p.getSubPowerW() : 0);
                SlRoad road = p.getRoadUuid() != null ? roadByUuid.get(p.getRoadUuid()) : null;
                double k = surveyService.resolveBallastFactor(p.getLampType(), road != null ? road.getBallastType() : "UNKNOWN");
                double realKw = Math.round(((rep * nomW * k) / 1000.0) * 1000.0) / 1000.0;
                writeRow(s5, r5++, null,
                        p.getDistrict(), p.getRoadName(), p.getPoleNo(), p.getExistingCode(), p.getCabinetTempCode(),
                        p.getPointRole(), str(p.getRepPoleCount()),
                        p.getFixtureStyle(), p.getLampType(), str(p.getMainHeadCount()), str(p.getMainPowerW()),
                        str(p.getSubHeadCount()), str(p.getSubPowerW()), String.valueOf(realKw),
                        p.getPowerMode(), p.getSocketType(), p.getLedDimmingCap(), p.getPoleMaterial(),
                        p.getPoleHeightBand(), p.getAccessDoorStatus(), flagLabel(p.getHasPoleBreaker()),
                        p.getTreeOcclusion(), p.getAttachmentsJson(),
                        p.getLampStatus(), p.getPoleIssuesJson(), str(p.getPhotoCount()),
                        str(p.getLongitude()), str(p.getLatitude()), str(p.getGpsAccuracy()),
                        isTrue(p.getNeedMapFix()) ? "是" : "否", p.getAuditStatus(), p.getSurveyorName(), p.getRemark());
            }

            ExcelWatermarkHelper.apply(wb, null);
            wb.write(out);
            wb.dispose();
            return out.toByteArray();
        }
    }

    /**
     * 导出标准 WGS-84 GeoJSON（包含配电控制柜与灯杆全部属性，直接拖入 QGIS / 奥维）
     */
    public byte[] exportGeoJson(Long nodeId) throws IOException {
        StreetlightSurveyService.ResolvedNodeScope resolved = surveyService.resolveReadableScope(nodeId);
        List<Long> projectIds = resolved.getLeafProjectIds();
        List<SlCabinet> cabinets = projectIds.isEmpty() ? Collections.emptyList()
                : cabinetMapper.selectList(new LambdaQueryWrapper<SlCabinet>().in(SlCabinet::getProjectId, projectIds));
        List<SlRoad> roads = projectIds.isEmpty() ? Collections.emptyList()
                : roadMapper.selectList(new LambdaQueryWrapper<SlRoad>().in(SlRoad::getProjectId, projectIds));
        List<SlPole> poles = projectIds.isEmpty() ? Collections.emptyList()
                : poleMapper.selectList(new LambdaQueryWrapper<SlPole>().in(SlPole::getProjectId, projectIds));
        List<SlSurveyFile> files = projectIds.isEmpty() ? Collections.emptyList()
                : fileMapper.selectList(new LambdaQueryWrapper<SlSurveyFile>().in(SlSurveyFile::getProjectId, projectIds));
        surveyService.enrichRelations(cabinets, roads, poles, files);

        List<Map<String, Object>> features = new ArrayList<>();
        for (SlCabinet c : cabinets) {
            if (c.getLongitude() == null || c.getLatitude() == null) continue;
            Map<String, Object> props = new LinkedHashMap<>();
            props.put("featureType", "CABINET");
            props.put("cabinetId", c.getCabinetId());
            props.put("tempCode", c.getTempCode());
            props.put("existingCode", c.getExistingCode());
            props.put("district", c.getDistrict());
            props.put("roadName", c.getRoadName());
            props.put("phaseType", c.getPhaseType());
            props.put("loopCount", c.getLoopCount());
            props.put("estLampCount", c.getEstLampCount());
            props.put("linkedHeadCount", c.getLinkedHeadCount());
            props.put("hasMixedLoad", c.getHasMixedLoad());
            props.put("auditStatus", c.getAuditStatus());
            props.put("lifecycleStage", c.getLifecycleStage());
            features.add(buildPointFeature(c.getLongitude().doubleValue(), c.getLatitude().doubleValue(), props));
        }
        for (SlPole p : poles) {
            if (p.getLongitude() == null || p.getLatitude() == null) continue;
            Map<String, Object> props = new LinkedHashMap<>();
            props.put("featureType", "POLE");
            props.put("poleId", p.getPoleId());
            props.put("district", p.getDistrict());
            props.put("roadName", p.getRoadName());
            props.put("poleNo", p.getPoleNo());
            props.put("existingCode", p.getExistingCode());
            props.put("cabinetTempCode", p.getCabinetTempCode());
            props.put("pointRole", p.getPointRole());
            props.put("repPoleCount", p.getRepPoleCount());
            props.put("lampType", p.getLampType());
            props.put("mainHeadCount", p.getMainHeadCount());
            props.put("mainPowerW", p.getMainPowerW());
            props.put("subHeadCount", p.getSubHeadCount());
            props.put("subPowerW", p.getSubPowerW());
            props.put("poleHeightBand", p.getPoleHeightBand());
            props.put("powerMode", p.getPowerMode());
            props.put("socketType", p.getSocketType());
            props.put("lampStatus", p.getLampStatus());
            props.put("auditStatus", p.getAuditStatus());
            props.put("lifecycleStage", p.getLifecycleStage());
            features.add(buildPointFeature(p.getLongitude().doubleValue(), p.getLatitude().doubleValue(), props));
        }

        Map<String, Object> fc = new LinkedHashMap<>();
        fc.put("type", "FeatureCollection");
        fc.put("name", resolved.getNode().getProjectName());
        fc.put("features", features);
        return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(fc);
    }

    /**
     * 导出标准 WGS-84 KML（可直接拖入奥维互动地图 / Google Earth）
     */
    public byte[] exportKml(Long nodeId) {
        StreetlightSurveyService.ResolvedNodeScope resolved = surveyService.resolveReadableScope(nodeId);
        List<Long> projectIds = resolved.getLeafProjectIds();
        List<SlCabinet> cabinets = projectIds.isEmpty() ? Collections.emptyList()
                : cabinetMapper.selectList(new LambdaQueryWrapper<SlCabinet>().in(SlCabinet::getProjectId, projectIds));
        List<SlPole> poles = projectIds.isEmpty() ? Collections.emptyList()
                : poleMapper.selectList(new LambdaQueryWrapper<SlPole>().in(SlPole::getProjectId, projectIds));

        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        sb.append("<kml xmlns=\"http://www.opengis.net/kml/2.2\">\n<Document>\n");
        sb.append("  <name>").append(escapeXml(resolved.getNode().getProjectName())).append(" - 路灯普查GIS</name>\n");

        sb.append("  <Folder><name>配电控制柜</name>\n");
        for (SlCabinet c : cabinets) {
            if (c.getLongitude() == null || c.getLatitude() == null) continue;
            sb.append("    <Placemark>\n");
            sb.append("      <name>").append(escapeXml(c.getTempCode() + " " + c.getRoadName())).append("</name>\n");
            sb.append("      <description>").append(escapeXml("片区:" + c.getDistrict() + " | 回路:" + str(c.getLoopCount()) + " | 预估灯头:" + str(c.getEstLampCount()))).append("</description>\n");
            sb.append("      <Point><coordinates>").append(c.getLongitude()).append(",").append(c.getLatitude()).append(",0</coordinates></Point>\n");
            sb.append("    </Placemark>\n");
        }
        sb.append("  </Folder>\n");

        sb.append("  <Folder><name>路灯灯杆</name>\n");
        for (SlPole p : poles) {
            if (p.getLongitude() == null || p.getLatitude() == null) continue;
            String title = (p.getRoadName() != null ? p.getRoadName() : "") + " " + (p.getPoleNo() != null ? p.getPoleNo() : "");
            String desc = "光源:" + p.getLampType() + " | 主灯:" + p.getMainHeadCount() + "x" + p.getMainPowerW() + "W"
                    + (p.getSubHeadCount() != null && p.getSubHeadCount() > 0 ? (" | 副灯:" + p.getSubHeadCount() + "x" + p.getSubPowerW() + "W") : "")
                    + " | 状态:" + p.getLampStatus();
            sb.append("    <Placemark>\n");
            sb.append("      <name>").append(escapeXml(title.trim())).append("</name>\n");
            sb.append("      <description>").append(escapeXml(desc)).append("</description>\n");
            sb.append("      <Point><coordinates>").append(p.getLongitude()).append(",").append(p.getLatitude()).append(",0</coordinates></Point>\n");
            sb.append("    </Placemark>\n");
        }
        sb.append("  </Folder>\n");
        sb.append("</Document>\n</kml>\n");
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * 按道路/片区即时打包照片 ZIP（超过 300 张提示走异步任务，避免 HTTP 504）
     */
    public byte[] exportInstantPhotoZip(Long projectId, String district, String roadName) throws IOException {
        surveyService.resolveReadableScope(projectId);
        List<PhotoArchiveEntry> entries = collectPhotoArchiveEntries(projectId, district, roadName);
        if (entries.size() > INSTANT_ZIP_MAX_FILES) {
            throw new IllegalArgumentException("当前范围内照片共 " + entries.size() + " 张，超过即时导出上限(" + INSTANT_ZIP_MAX_FILES + "张)，请点击「后台异步打包全量照片」！");
        }
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            writePhotoZip(entries, baos, null);
            return baos.toByteArray();
        }
    }

    /**
     * 创建全量异步照片 ZIP 打包任务（落表后由 @Async 后台执行）
     */
    public SlExportTask createPhotoZipTask(Long projectId, String district, String roadName, String operator) {
        surveyService.resolveReadableScope(projectId);
        SlExportTask task = new SlExportTask();
        task.setProjectId(projectId);
        task.setExportType("PHOTO_ZIP");
        String scope = (district != null ? district.trim() : "") + "|" + (roadName != null ? roadName.trim() : "");
        task.setScopeFilter(scope);
        task.setTaskStatus("PENDING");
        task.setProgressPct(0);
        task.setCreateBy(operator != null ? operator : "admin");
        task.setCreateTime(new Date());
        exportTaskMapper.insert(task);
        return task;
    }

    @Async("streetlightExportExecutor")
    public void runPhotoZipTaskAsync(Long taskId, Long projectId, List<Long> authorizedLeafProjectIds, String district, String roadName) {
        SlExportTask task = exportTaskMapper.selectById(taskId);
        if (task == null) {
            return;
        }
        try {
            task.setTaskStatus("RUNNING");
            task.setProgressPct(5);
            exportTaskMapper.updateById(task);

            List<PhotoArchiveEntry> entries = collectPhotoArchiveEntriesByProjectIds(authorizedLeafProjectIds, district, roadName);
            Path baseRoot = resolveUploadRoot();
            String relPath = "streetlight/exports/sl_photos_p" + projectId + "_t" + taskId + "_" + System.currentTimeMillis() + ".zip";
            Path outPath = baseRoot.resolve(relPath).normalize();
            Files.createDirectories(outPath.getParent());

            try (OutputStream fos = new BufferedOutputStream(Files.newOutputStream(outPath))) {
                writePhotoZip(entries, fos, pct -> {
                    task.setProgressPct(pct);
                    exportTaskMapper.updateById(task);
                });
            }

            task.setTaskStatus("DONE");
            task.setProgressPct(100);
            task.setFilePath(relPath);
            task.setFileSize(Files.size(outPath));
            task.setFinishTime(new Date());
            exportTaskMapper.updateById(task);
        } catch (Exception ex) {
            log.error("路灯照片异步打包失败 taskId={}", taskId, ex);
            task.setTaskStatus("FAILED");
            String msg = ex.getMessage() != null ? ex.getMessage() : "打包失败";
            task.setErrorMsg(msg.length() > 480 ? msg.substring(0, 480) : msg);
            task.setFinishTime(new Date());
            exportTaskMapper.updateById(task);
        }
    }

    public List<SlExportTask> listExportTasks(Long projectId) {
        surveyService.resolveReadableScope(projectId);
        return exportTaskMapper.selectList(
                new LambdaQueryWrapper<SlExportTask>()
                        .eq(SlExportTask::getProjectId, projectId)
                        .orderByDesc(SlExportTask::getTaskId)
                        .last("LIMIT 20"));
    }

    public SlExportTask getExportTask(Long taskId) {
        SlExportTask task = exportTaskMapper.selectById(taskId);
        if (task == null) {
            throw new IllegalArgumentException("未找到导出任务 #" + taskId);
        }
        surveyService.resolveReadableScope(task.getProjectId());
        return task;
    }

    public Resource loadExportTaskResource(Long taskId) {
        SlExportTask task = getExportTask(taskId);
        if (!"DONE".equals(task.getTaskStatus()) || task.getFilePath() == null || task.getFilePath().isEmpty()) {
            throw new IllegalArgumentException("导出任务尚未完成或文件已过期清理！");
        }
        Path baseRoot = resolveUploadRoot();
        Path resolved = baseRoot.resolve(task.getFilePath()).normalize();
        if (!resolved.startsWith(baseRoot) || !Files.exists(resolved)) {
            throw new IllegalArgumentException("导出压缩包已过期被清理，请重新发起打包！");
        }
        return new FileSystemResource(resolved);
    }

    /**
     * 每天凌晨 03:30 定时清理超过 24 小时的临时异步照片 ZIP 包
     */
    @Scheduled(cron = "0 30 3 * * ?")
    public void cleanupExpiredExportZips() {
        try {
            Path exportsDir = resolveUploadRoot().resolve("streetlight/exports").normalize();
            if (!Files.exists(exportsDir)) {
                return;
            }
            long cutoff = System.currentTimeMillis() - EXPORT_RETENTION_MS;
            Files.list(exportsDir).forEach(p -> {
                try {
                    if (Files.isRegularFile(p) && Files.getLastModifiedTime(p).toMillis() < cutoff) {
                        Files.deleteIfExists(p);
                    }
                } catch (Exception ignored) {
                }
            });
        } catch (Exception ex) {
            log.warn("清理过期路灯照片导出包时提示: {}", ex.getMessage());
        }
    }

    private static class PhotoArchiveEntry {
        final String zipEntryName;
        final Path diskPath;

        PhotoArchiveEntry(String zipEntryName, Path diskPath) {
            this.zipEntryName = zipEntryName;
            this.diskPath = diskPath;
        }
    }

    private List<PhotoArchiveEntry> collectPhotoArchiveEntries(Long nodeId, String districtFilter, String roadFilter) {
        StreetlightSurveyService.ResolvedNodeScope resolved = surveyService.resolveReadableScope(nodeId);
        return collectPhotoArchiveEntriesByProjectIds(resolved.getLeafProjectIds(), districtFilter, roadFilter);
    }

    private List<PhotoArchiveEntry> collectPhotoArchiveEntriesByProjectIds(List<Long> projectIds, String districtFilter, String roadFilter) {
        if (projectIds == null || projectIds.isEmpty()) {
            return Collections.emptyList();
        }
        List<SlCabinet> cabinets = cabinetMapper.selectList(new LambdaQueryWrapper<SlCabinet>().in(SlCabinet::getProjectId, projectIds));
        List<SlPole> poles = poleMapper.selectList(new LambdaQueryWrapper<SlPole>().in(SlPole::getProjectId, projectIds));
        List<SlSurveyFile> files = fileMapper.selectList(
                new LambdaQueryWrapper<SlSurveyFile>().in(SlSurveyFile::getProjectId, projectIds).orderByAsc(SlSurveyFile::getFileId));

        Map<String, SlCabinet> cabByUuid = new HashMap<>();
        for (SlCabinet c : cabinets) cabByUuid.put(c.getClientUuid(), c);
        Map<String, SlPole> poleByUuid = new HashMap<>();
        for (SlPole p : poles) poleByUuid.put(p.getClientUuid(), p);

        String dFilter = districtFilter != null ? districtFilter.trim() : "";
        String rFilter = roadFilter != null ? roadFilter.trim() : "";
        Path baseRoot = resolveUploadRoot();

        Map<String, Integer> seqByPrefix = new HashMap<>();
        List<PhotoArchiveEntry> entries = new ArrayList<>();
        for (SlSurveyFile f : files) {
            String district = "未分片区";
            String roadName = "未分道路";
            String codePart = f.getTargetUuid();

            if ("CABINET".equalsIgnoreCase(f.getTargetType())) {
                SlCabinet c = cabByUuid.get(f.getTargetUuid());
                if (c != null) {
                    if (c.getDistrict() != null && !c.getDistrict().trim().isEmpty()) district = c.getDistrict().trim();
                    if (c.getRoadName() != null && !c.getRoadName().trim().isEmpty()) roadName = c.getRoadName().trim();
                    codePart = c.getTempCode();
                }
            } else if ("POLE".equalsIgnoreCase(f.getTargetType())) {
                SlPole p = poleByUuid.get(f.getTargetUuid());
                if (p != null) {
                    if (p.getDistrict() != null && !p.getDistrict().trim().isEmpty()) district = p.getDistrict().trim();
                    if (p.getRoadName() != null && !p.getRoadName().trim().isEmpty()) roadName = p.getRoadName().trim();
                    SlCabinet cab = p.getCabinetUuid() != null ? cabByUuid.get(p.getCabinetUuid()) : null;
                    String cabCode = cab != null ? cab.getTempCode() : "NOCAB";
                    String poleNo = (p.getPoleNo() != null && !p.getPoleNo().trim().isEmpty()) ? p.getPoleNo().trim() : ("P" + p.getPoleId());
                    codePart = cabCode + "_" + poleNo;
                }
            }
            if (!dFilter.isEmpty() && !dFilter.equals(district)) continue;
            if (!rFilter.isEmpty() && !roadName.contains(rFilter)) continue;

            Path diskPath = baseRoot.resolve(f.getStoragePath()).normalize();
            if (!diskPath.startsWith(baseRoot) || !Files.exists(diskPath)) {
                continue;
            }
            String ext = extractExt(f.getOriginalName());
            if (!SAFE_IMAGE_MIMES.containsKey(ext)) ext = "jpg";

            String prefix = sanitizeSegment(district) + "/" + sanitizeSegment(roadName) + "/"
                    + sanitizeSegment(codePart) + "_" + sanitizeSegment(f.getPhotoTag());
            int seq = seqByPrefix.getOrDefault(prefix, 0) + 1;
            seqByPrefix.put(prefix, seq);
            String entryName = String.format("%s_%02d.%s", prefix, seq, ext);
            entries.add(new PhotoArchiveEntry(entryName, diskPath));
        }
        return entries;
    }

    private interface ProgressCallback {
        void onProgress(int pct);
    }

    private void writePhotoZip(List<PhotoArchiveEntry> entries, OutputStream out, ProgressCallback cb) throws IOException {
        try (ZipOutputStream zos = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            if (entries.isEmpty()) {
                zos.putNextEntry(new ZipEntry("README.txt"));
                zos.write("当前筛选范围内暂无现场普查照片。".getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
                return;
            }
            int total = entries.size();
            int done = 0;
            int lastPct = 5;
            byte[] buf = new byte[8192];
            for (PhotoArchiveEntry e : entries) {
                zos.putNextEntry(new ZipEntry(e.zipEntryName));
                try (InputStream in = Files.newInputStream(e.diskPath)) {
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        zos.write(buf, 0, n);
                    }
                }
                zos.closeEntry();
                done++;
                if (cb != null) {
                    int pct = Math.min(95, 10 + (int) ((done * 85L) / total));
                    if (pct >= lastPct + 10) {
                        lastPct = pct;
                        cb.onProgress(pct);
                    }
                }
            }
        }
    }

    private Map<String, Object> buildPointFeature(double lng, double lat, Map<String, Object> properties) {
        Map<String, Object> geom = new LinkedHashMap<>();
        geom.put("type", "Point");
        geom.put("coordinates", Arrays.asList(lng, lat));
        Map<String, Object> feat = new LinkedHashMap<>();
        feat.put("type", "Feature");
        feat.put("geometry", geom);
        feat.put("properties", properties);
        return feat;
    }

    private CellStyle createHeaderStyle(SXSSFWorkbook wb) {
        CellStyle style = wb.createCellStyle();
        style.setFillForegroundColor(IndexedColors.DARK_TEAL.getIndex());
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        Font font = wb.createFont();
        font.setBold(true);
        font.setColor(IndexedColors.WHITE.getIndex());
        style.setFont(font);
        return style;
    }

    private void writeRow(Sheet sheet, int rowIdx, CellStyle style, String... values) {
        Row row = sheet.createRow(rowIdx);
        for (int i = 0; i < values.length; i++) {
            Cell cell = row.createCell(i);
            cell.setCellValue(values[i] != null ? values[i] : "");
            if (style != null) {
                cell.setCellStyle(style);
            }
        }
    }

    private Path resolveUploadRoot() {
        return Paths.get(uploadDir != null && !uploadDir.trim().isEmpty() ? uploadDir.trim() : "./data/uploads")
                .toAbsolutePath()
                .normalize();
    }

    private String extractExt(String fileName) {
        if (fileName == null) return "jpg";
        int idx = fileName.lastIndexOf('.');
        if (idx < 0 || idx >= fileName.length() - 1) return "jpg";
        return fileName.substring(idx + 1).toLowerCase();
    }

    private String sanitizeFileToken(String raw) {
        return raw.replaceAll("[^a-zA-Z0-9_-]", "");
    }

    private String sanitizeSegment(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "unknown";
        return raw.trim().replaceAll("[\\\\/:*?\"<>|\\s]+", "_");
    }

    private String escapeXml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private String flagLabel(Integer v) {
        if (v == null) return "未知";
        return v != 0 ? "是" : "否";
    }

    private boolean isTrue(Integer v) {
        return v != null && v != 0;
    }

    private String str(Object o) {
        return o != null ? String.valueOf(o) : "";
    }
}

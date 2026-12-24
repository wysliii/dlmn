package com.ruoyi.ai.config;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.ruoyi.ai.domain.AiScene;
import com.ruoyi.ai.mapper.AiSceneMapper;
import com.ruoyi.system.domain.SysMenu;
import com.ruoyi.system.mapper.SysMenuMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * AI 智能中心独立初始化器（零侵入 DataSeedInitializer 与 schema-h2.sql）：
 * 在 ApplicationReadyEvent 阶段幂等完成：
 * 1. 创建 4 张 ai_* 独立表（同时兼容 MySQL 8.0+ 与 H2 MySQL 模式）；
 * 2. 注册独立一级菜单「AI 智能中心」(9000) 及 4 个子页面与按钮权限；
 * 3. 预置 P0 阶段 4 个核心业务场景与两段式默认 Prompt。
 */
@Component
public class AiDataInitializer {

    private static final Logger log = LoggerFactory.getLogger(AiDataInitializer.class);

    private final JdbcTemplate jdbcTemplate;
    private final SysMenuMapper sysMenuMapper;
    private final AiSceneMapper aiSceneMapper;

    public AiDataInitializer(
            JdbcTemplate jdbcTemplate,
            SysMenuMapper sysMenuMapper,
            AiSceneMapper aiSceneMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.sysMenuMapper = sysMenuMapper;
        this.aiSceneMapper = aiSceneMapper;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void initialize() {
        try {
            ensureTables();
            ensureMenus();
            ensureDefaultScenes();
        } catch (Exception ex) {
            log.error("AI 智能中心初始化异常（不影响主系统启动）: {}", ex.getMessage(), ex);
        }
    }

    private void ensureTables() {
        jdbcTemplate.execute(
                "CREATE TABLE IF NOT EXISTS ai_gateway_config (" +
                        "id BIGINT AUTO_INCREMENT PRIMARY KEY," +
                        "config_key VARCHAR(32) NOT NULL DEFAULT 'DEFAULT'," +
                        "enabled TINYINT NOT NULL DEFAULT 0," +
                        "gateway_name VARCHAR(100) NOT NULL DEFAULT 'Magpie Gateway'," +
                        "base_url VARCHAR(500) NOT NULL DEFAULT ''," +
                        "api_key_enc TEXT," +
                        "protocol_type VARCHAR(32) NOT NULL DEFAULT 'OPENAI_CHAT'," +
                        "custom_headers_enc TEXT," +
                        "timeout_seconds INT NOT NULL DEFAULT 60," +
                        "max_concurrency INT NOT NULL DEFAULT 8," +
                        "batch_max_concurrency INT NOT NULL DEFAULT 3," +
                        "skip_ssl_verify TINYINT NOT NULL DEFAULT 0," +
                        "default_text_model VARCHAR(160) NOT NULL DEFAULT ''," +
                        "default_vision_model VARCHAR(160) NOT NULL DEFAULT ''," +
                        "default_reasoning_model VARCHAR(160) NOT NULL DEFAULT ''," +
                        "default_fast_model VARCHAR(160) NOT NULL DEFAULT ''," +
                        "default_embedding_model VARCHAR(160) NOT NULL DEFAULT ''," +
                        "rate_limit_per_min INT NOT NULL DEFAULT 20," +
                        "desensitize_enabled TINYINT NOT NULL DEFAULT 1," +
                        "desensitize_rules_json TEXT," +
                        "debug_log_snapshot TINYINT NOT NULL DEFAULT 0," +
                        "log_retention_days INT NOT NULL DEFAULT 30," +
                        "remark VARCHAR(500) DEFAULT ''," +
                        "update_by VARCHAR(64) DEFAULT ''," +
                        "update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                        "del_flag CHAR(1) NOT NULL DEFAULT '0'," +
                        "del_token BIGINT NOT NULL DEFAULT 0," +
                        "CONSTRAINT uk_ai_gateway_key UNIQUE (config_key, del_token)" +
                        ")"
        );

        jdbcTemplate.execute(
                "CREATE TABLE IF NOT EXISTS ai_model (" +
                        "id BIGINT AUTO_INCREMENT PRIMARY KEY," +
                        "model_id VARCHAR(160) NOT NULL," +
                        "display_name VARCHAR(160) NOT NULL DEFAULT ''," +
                        "provider_hint VARCHAR(64) NOT NULL DEFAULT 'custom'," +
                        "source VARCHAR(16) NOT NULL DEFAULT 'SYNCED'," +
                        "sync_status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE'," +
                        "enabled TINYINT NOT NULL DEFAULT 1," +
                        "sort_order INT NOT NULL DEFAULT 100," +
                        "model_type VARCHAR(24) NOT NULL DEFAULT 'CHAT'," +
                        "capabilities_json VARCHAR(500) NOT NULL DEFAULT '[\"TEXT\"]'," +
                        "capability_locked TINYINT NOT NULL DEFAULT 0," +
                        "protocol_type VARCHAR(32) NOT NULL DEFAULT 'INHERIT'," +
                        "custom_endpoint_path VARCHAR(200) NOT NULL DEFAULT ''," +
                        "context_window INT DEFAULT 128000," +
                        "max_output_tokens INT DEFAULT 4096," +
                        "thinking_enabled TINYINT NOT NULL DEFAULT 0," +
                        "thinking_adapter VARCHAR(32) NOT NULL DEFAULT 'AUTO'," +
                        "reasoning_effort VARCHAR(16) NOT NULL DEFAULT 'medium'," +
                        "thinking_budget_tokens INT DEFAULT NULL," +
                        "temperature DECIMAL(4,2) DEFAULT 0.30," +
                        "top_p DECIMAL(4,2) DEFAULT NULL," +
                        "frequency_penalty DECIMAL(4,2) DEFAULT NULL," +
                        "presence_penalty DECIMAL(4,2) DEFAULT NULL," +
                        "stream_enabled TINYINT NOT NULL DEFAULT 1," +
                        "extra_body_json TEXT," +
                        "custom_headers_enc TEXT," +
                        "last_test_status VARCHAR(16) NOT NULL DEFAULT ''," +
                        "last_test_ttft_ms INT DEFAULT NULL," +
                        "last_test_latency_ms INT DEFAULT NULL," +
                        "last_test_time TIMESTAMP NULL," +
                        "last_test_message VARCHAR(500) DEFAULT ''," +
                        "last_probe_json TEXT," +
                        "remark VARCHAR(500) DEFAULT ''," +
                        "update_by VARCHAR(64) DEFAULT ''," +
                        "update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                        "del_flag CHAR(1) NOT NULL DEFAULT '0'," +
                        "del_token BIGINT NOT NULL DEFAULT 0," +
                        "CONSTRAINT uk_ai_model_id UNIQUE (model_id, del_token)" +
                        ")"
        );

        jdbcTemplate.execute(
                "CREATE TABLE IF NOT EXISTS ai_scene (" +
                        "id BIGINT AUTO_INCREMENT PRIMARY KEY," +
                        "scene_code VARCHAR(64) NOT NULL," +
                        "scene_name VARCHAR(120) NOT NULL," +
                        "scene_group VARCHAR(16) NOT NULL DEFAULT 'P0'," +
                        "scene_mode VARCHAR(32) NOT NULL DEFAULT 'TEXT'," +
                        "implemented TINYINT NOT NULL DEFAULT 0," +
                        "required_capability VARCHAR(32) NOT NULL DEFAULT 'TEXT'," +
                        "enabled TINYINT NOT NULL DEFAULT 0," +
                        "model_id VARCHAR(160) NOT NULL DEFAULT ''," +
                        "fallback_model_id VARCHAR(160) NOT NULL DEFAULT ''," +
                        "override_params_json TEXT," +
                        "prompt_instruction LONGTEXT," +
                        "default_prompt_instruction LONGTEXT," +
                        "output_schema_prompt LONGTEXT," +
                        "output_schema_json LONGTEXT," +
                        "prompt_version INT NOT NULL DEFAULT 1," +
                        "prompt_history_json LONGTEXT," +
                        "desensitize_enabled TINYINT DEFAULT NULL," +
                        "description VARCHAR(500) DEFAULT ''," +
                        "sort_order INT NOT NULL DEFAULT 100," +
                        "update_by VARCHAR(64) DEFAULT ''," +
                        "update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                        "del_flag CHAR(1) NOT NULL DEFAULT '0'," +
                        "del_token BIGINT NOT NULL DEFAULT 0," +
                        "CONSTRAINT uk_ai_scene_code UNIQUE (scene_code, del_token)" +
                        ")"
        );

        jdbcTemplate.execute(
                "CREATE TABLE IF NOT EXISTS ai_call_log (" +
                        "log_id BIGINT AUTO_INCREMENT PRIMARY KEY," +
                        "request_id VARCHAR(64) NOT NULL," +
                        "trace_id VARCHAR(64) DEFAULT ''," +
                        "session_id VARCHAR(64) DEFAULT ''," +
                        "parent_call_id VARCHAR(64) DEFAULT ''," +
                        "batch_id VARCHAR(64) DEFAULT ''," +
                        "call_type VARCHAR(24) NOT NULL DEFAULT 'CHAT'," +
                        "scene_code VARCHAR(64) NOT NULL DEFAULT 'PLAYGROUND'," +
                        "model_id VARCHAR(160) NOT NULL DEFAULT ''," +
                        "fallback_used TINYINT NOT NULL DEFAULT 0," +
                        "user_id BIGINT DEFAULT NULL," +
                        "user_name VARCHAR(64) DEFAULT ''," +
                        "project_id BIGINT DEFAULT NULL," +
                        "project_name VARCHAR(200) DEFAULT ''," +
                        "status VARCHAR(24) NOT NULL DEFAULT 'SUCCESS'," +
                        "stream_mode TINYINT NOT NULL DEFAULT 0," +
                        "ttft_ms INT DEFAULT NULL," +
                        "latency_ms INT DEFAULT NULL," +
                        "prompt_tokens INT DEFAULT 0," +
                        "completion_tokens INT DEFAULT 0," +
                        "reasoning_tokens INT DEFAULT 0," +
                        "total_tokens INT DEFAULT 0," +
                        "usage_unknown TINYINT NOT NULL DEFAULT 0," +
                        "tool_calls_count INT NOT NULL DEFAULT 0," +
                        "feedback_score TINYINT DEFAULT 0," +
                        "feedback_note VARCHAR(300) DEFAULT ''," +
                        "error_code VARCHAR(64) DEFAULT ''," +
                        "error_msg VARCHAR(1000) DEFAULT ''," +
                        "request_snapshot TEXT," +
                        "response_snapshot TEXT," +
                        "create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP" +
                        ")"
        );
    }

    private void ensureMenus() {
        List<SysMenu> menus = new ArrayList<>();
        menus.add(buildMenu(9000L, "AI 智能中心", 0L, 5, "/ai", null, "M", "", "MagicStick", "独立AI网关、模型、场景提示词、调测台与日志中心"));
        menus.add(buildMenu(9001L, "网关与模型", 9000L, 1, "/ai/gateway", "ai/AiGatewayModelView", "C", "ai:gateway:view", "Connection", "网关连接、默认模型槽位、模型自动拉取与专项能力探针"));
        menus.add(buildMenu(90011L, "网关与模型维护", 9001L, 1, "", "", "F", "ai:gateway:edit", "#", "保存网关配置、同步/编辑/删除模型与执行测试"));
        menus.add(buildMenu(9002L, "场景与提示词", 9000L, 2, "/ai/scenes", "ai/AiSceneManageView", "C", "ai:scene:view", "Collection", "业务场景启停、模型绑定、两段式提示词与版本回滚"));
        menus.add(buildMenu(90021L, "场景与提示词维护", 9002L, 1, "", "", "F", "ai:scene:edit", "#", "修改场景绑定、参数覆盖、编辑与回滚提示词"));
        menus.add(buildMenu(9003L, "在线调测台", 9000L, 3, "/ai/playground", "ai/AiPlaygroundView", "C", "ai:playground:use", "ChatDotRound", "多轮对话/识图/深度思考流式调测与请求体排障"));
        menus.add(buildMenu(9004L, "调用日志与统计", 9000L, 4, "/ai/logs", "ai/AiCallLogView", "C", "ai:log:view", "DataLine", "AI调用审计日志、Token与延迟统计、采纳率看板"));
        menus.add(buildMenu(90041L, "日志清理", 9004L, 1, "", "", "F", "ai:log:clean", "#", "手动清理历史AI调用日志"));

        for (SysMenu m : menus) {
            Integer cnt = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM sys_menu WHERE menu_id = ?",
                    Integer.class,
                    m.getMenuId());
            if (cnt == null || cnt == 0) {
                sysMenuMapper.insert(m);
            }
        }
    }

    private void ensureDefaultScenes() {
        List<AiScene> defaults = buildDefaultP0Scenes();
        Date now = new Date();
        for (AiScene seed : defaults) {
            AiScene existing = aiSceneMapper.selectOne(new LambdaQueryWrapper<AiScene>()
                    .eq(AiScene::getSceneCode, seed.getSceneCode())
                    .last("LIMIT 1"));
            if (existing == null && "SURVEY_EXTRACT".equals(seed.getSceneCode())) {
                // 自愈修复：若存量库曾被旧版 updateById(new AiScene()) 默认值污染为空 scene_code，就地恢复元数据并保留 model_id/fallback_model_id
                AiScene corrupted = aiSceneMapper.selectOne(new LambdaQueryWrapper<AiScene>()
                        .eq(AiScene::getSceneCode, "")
                        .like(AiScene::getOutputSchemaJson, "\"missingItems\"")
                        .last("LIMIT 1"));
                if (corrupted != null) {
                    LambdaUpdateWrapper<AiScene> heal = new LambdaUpdateWrapper<AiScene>()
                            .eq(AiScene::getId, corrupted.getId())
                            .set(AiScene::getSceneCode, seed.getSceneCode())
                            .set(AiScene::getSceneName, seed.getSceneName())
                            .set(AiScene::getSceneGroup, seed.getSceneGroup())
                            .set(AiScene::getSceneMode, seed.getSceneMode())
                            .set(AiScene::getRequiredCapability, seed.getRequiredCapability())
                            .set(AiScene::getImplemented, 1)
                            .set(AiScene::getPromptInstruction, seed.getPromptInstruction())
                            .set(AiScene::getDefaultPromptInstruction, seed.getDefaultPromptInstruction())
                            .set(AiScene::getOutputSchemaPrompt, seed.getOutputSchemaPrompt())
                            .set(AiScene::getOutputSchemaJson, seed.getOutputSchemaJson())
                            .set(AiScene::getDescription, seed.getDescription())
                            .set(AiScene::getSortOrder, seed.getSortOrder())
                            .set(AiScene::getUpdateTime, now);
                    if (corrupted.getOverrideParamsJson() == null || corrupted.getOverrideParamsJson().trim().isEmpty()) {
                        heal.set(AiScene::getOverrideParamsJson, seed.getOverrideParamsJson());
                    }
                    aiSceneMapper.update(null, heal);
                    log.warn("已自动修复损坏的 AI 场景记录 id={} -> {}", corrupted.getId(), seed.getSceneCode());
                    continue;
                }
            }
            if (existing == null) {
                seed.setUpdateBy("system");
                seed.setUpdateTime(now);
                seed.setDelFlag("0");
                seed.setDelToken(0L);
                aiSceneMapper.insert(seed);
            } else if ("SURVEY_EXTRACT".equals(seed.getSceneCode()) && !Integer.valueOf(1).equals(existing.getImplemented())) {
                // 存量库幂等升级：使用 LambdaUpdateWrapper 仅精确更新指定列，严禁使用 new AiScene() + updateById 避免非空默认值覆盖既有字段
                LambdaUpdateWrapper<AiScene> uw = new LambdaUpdateWrapper<AiScene>()
                        .eq(AiScene::getId, existing.getId())
                        .set(AiScene::getImplemented, 1)
                        .set(AiScene::getOutputSchemaPrompt, seed.getOutputSchemaPrompt())
                        .set(AiScene::getOutputSchemaJson, seed.getOutputSchemaJson())
                        .set(AiScene::getUpdateTime, now);
                String curParams = existing.getOverrideParamsJson();
                if (curParams == null || curParams.trim().isEmpty()) {
                    uw.set(AiScene::getOverrideParamsJson, seed.getOverrideParamsJson());
                } else if (!curParams.contains("maxOutputTokens")) {
                    String trimmed = curParams.trim();
                    if (trimmed.endsWith("}")) {
                        String inner = trimmed.substring(0, trimmed.length() - 1).trim();
                        String sep = inner.endsWith("{") ? "" : ",";
                        uw.set(AiScene::getOverrideParamsJson, inner + sep + "\"maxOutputTokens\":8192}");
                    }
                }
                aiSceneMapper.update(null, uw);
            }
        }
    }

    private List<AiScene> buildDefaultP0Scenes() {
        List<AiScene> list = new ArrayList<>();

        AiScene bill = new AiScene();
        bill.setSceneCode("BILL_RECOGNIZE");
        bill.setSceneName("电费账单图片/PDF识别");
        bill.setSceneGroup("P0");
        bill.setSceneMode("VISION_JSON");
        bill.setImplemented(0);
        bill.setRequiredCapability("VISION");
        bill.setEnabled(0);
        bill.setOverrideParamsJson("{\"temperature\":0.1,\"jsonMode\":true,\"streamEnabled\":false}");
        bill.setPromptInstruction(
                "你是电力负荷与综合能源测算助理，负责从电费账单照片、国网/南网 App 截图或 PDF 账单中精确提取逐月用电量信息。\n"
                        + "要求：\n"
                        + "1. 严格读取原始数字，禁止猜测或自行推导未出现的月份；\n"
                        + "2. 若原始单位为“万kWh/万度”，请在原样记录的同时统一换算为 kWh（乘以 10000）；\n"
                        + "3. 识别到户号/表号、尖/峰/平/谷分时电量与总电费时一并提取；缺失字段置 null；\n"
                        + "4. 若图片模糊或数字有歧义，请降低 confidence（0~1）并在 warnings 中说明。"
        );
        bill.setDefaultPromptInstruction(bill.getPromptInstruction());
        bill.setOutputSchemaPrompt(
                "【输出格式约束（系统锁定，不可违反）】仅输出合法 JSON 对象，禁止输出任何额外说明或 Markdown 围栏，结构如下：\n"
                        + "{\"meterCode\":string|null,\"customerName\":string|null,\"records\":[{\"year\":int,\"month\":int(1-12),\"totalKwh\":number,\"sharpKwh\":number|null,\"peakKwh\":number|null,\"flatKwh\":number|null,\"valleyKwh\":number|null,\"totalFeeYuan\":number|null,\"confidence\":number(0-1)}],\"warnings\":[string]}"
        );
        bill.setOutputSchemaJson("{\"type\":\"object\",\"required\":[\"records\"]}");
        bill.setDescription("挂载点：8760模拟 -> 分月电量校准弹窗。识别电费单后先预览确认，再填入月度格子。");
        bill.setSortOrder(10);
        list.add(bill);

        AiScene quality = new AiScene();
        quality.setSceneCode("QUALITY_EXPLAIN");
        quality.setSceneName("数据质量异常解读与处置建议");
        quality.setSceneGroup("P0");
        quality.setSceneMode("TEXT");
        quality.setImplemented(0);
        quality.setRequiredCapability("TEXT");
        quality.setEnabled(0);
        quality.setOverrideParamsJson("{\"temperature\":0.25,\"streamEnabled\":true}");
        quality.setPromptInstruction(
                "你是综合能源数据质量分析专家。请基于输入的 R0~R7 电力负荷异常检出统计、项目行业类型与工作日历信息，用简洁清晰的工程语言输出：\n"
                        + "1. 异常整体概览（高/中/低危分布与主要集中在哪些日期/规则）；\n"
                        + "2. 典型误报排查（例如学校寒暑假或法定节假日导致的休息日倒挂/低负荷）；\n"
                        + "3. 逐类处置建议（建议“保留 / 剔除 / 典型日修复”及理由）。\n"
                        + "约束：严格引用输入数据中的数值，严禁虚构不存在的日期或功率数字。"
        );
        quality.setDefaultPromptInstruction(quality.getPromptInstruction());
        quality.setOutputSchemaPrompt("");
        quality.setOutputSchemaJson("");
        quality.setDescription("挂载点：电力负荷分析 -> 数据质量检查。帮助工程师快速理解并处置 R0~R7 异常。");
        quality.setSortOrder(20);
        list.add(quality);

        AiScene report = new AiScene();
        report.setSceneCode("RESULT_REPORT");
        report.setSceneName("测算结果解读与报告草稿");
        report.setSceneGroup("P0");
        report.setSceneMode("TEXT");
        report.setImplemented(0);
        report.setRequiredCapability("TEXT");
        report.setEnabled(0);
        report.setOverrideParamsJson("{\"temperature\":0.3,\"streamEnabled\":true}");
        report.setPromptInstruction(
                "你是能源费用托管与光储荷综合能源方案高级工程师。请基于输入的结构化测算结果（8760 模拟精度指标 R²/NMBE/CV(RMSE)/IPMVP 判定、屋面光伏装机、源网荷储自发自用率、削峰与电费节省等），撰写面向汇报与可研的中文结论与报告草稿。\n"
                        + "要求：\n"
                        + "1. 严格使用输入 JSON 中已算出的数字与单位（kW / kWh / 元 / 万元），禁止重新计算或编造新数字；\n"
                        + "2. 先给出一句话核心结论，再按“基础负荷特征 → 改造与装机规模 → 消纳与经济效益 → 风险与补数建议”分段呈现。"
        );
        report.setDefaultPromptInstruction(report.getPromptInstruction());
        report.setOutputSchemaPrompt("");
        report.setOutputSchemaJson("");
        report.setDescription("挂载点：8760模拟验证卡片 / 源网荷储联合测算 / 项目综合汇总与总表。");
        report.setSortOrder(30);
        list.add(report);

        AiScene survey = new AiScene();
        survey.setSceneCode("SURVEY_EXTRACT");
        survey.setSceneName("收资资料抽取预填与矛盾校验");
        survey.setSceneGroup("P0");
        survey.setSceneMode("STRUCTURED_JSON");
        survey.setImplemented(1);
        survey.setRequiredCapability("VISION");
        survey.setEnabled(0);
        survey.setOverrideParamsJson("{\"temperature\":0.1,\"jsonMode\":true,\"streamEnabled\":false,\"maxOutputTokens\":16384,\"thinkingEnabled\":false}");
        survey.setPromptInstruction(
                "你是能源费用托管前期收资审核工程师，负责从业主提供的 Word/Excel/PDF 资料或设备铭牌照片中抽取收资表字段，并交叉核验数据合理性。\n"
                        + "要求：\n"
                        + "1. 仅提取资料中明确出现的指标，严格按提示中给出的 fieldKey 白名单输出，并附上原文依据与置信度（0~1）；未提及的字段不要输出；\n"
                        + "2. 务必带回原文真实单位（如 元、万元、kWh、万kWh、m³、万m³、t、万t、W、kW），若原文单位与目标单位不同可按原值+原单位输出或精确换算并注明；\n"
                        + "3. 检查跨文档与表内逻辑矛盾（例如供暖面积大于总建筑面积、变压器容量与年用电量严重不匹配、同一指标在不同资料中数值不一致、分时电价高低倒挂等）；\n"
                        + "4. 列出当前资料中缺失且对测算关键的收资清单，方便直接发送业主补充。"
        );
        survey.setDefaultPromptInstruction(survey.getPromptInstruction());
        survey.setOutputSchemaPrompt(
                "【输出格式约束（系统锁定，不可违反）】仅输出合法 JSON 对象，禁止输出任何额外说明或 Markdown 围栏，结构如下：\n"
                        + "{\"fields\":[{\"fieldKey\":string,\"value\":any,\"unit\":string|null,\"confidence\":number(0-1),\"evidence\":string}],"
                        + "\"conflicts\":[{\"severity\":\"HIGH\"|\"MEDIUM\"|\"LOW\",\"title\":string,\"message\":string,\"suggestion\":string,\"relatedFieldKeys\":[string]}],"
                        + "\"missingItems\":[string]}"
        );
        survey.setOutputSchemaJson("{\"type\":\"object\",\"required\":[\"fields\",\"conflicts\",\"missingItems\"]}");
        survey.setDescription("挂载点：项目与前期管理 -> 项目收资情况表（仅内部页面使用，公开填报页不开放）。");
        survey.setSortOrder(40);
        list.add(survey);

        return list;
    }

    private SysMenu buildMenu(
            Long id,
            String name,
            Long parentId,
            int orderNum,
            String path,
            String component,
            String menuType,
            String perms,
            String icon,
            String remark) {
        SysMenu m = new SysMenu();
        m.setMenuId(id);
        m.setMenuName(name);
        m.setParentId(parentId);
        m.setOrderNum(orderNum);
        m.setPath(path);
        m.setComponent(component);
        m.setMenuType(menuType);
        m.setVisible("0");
        m.setStatus("0");
        m.setPerms(perms);
        m.setIcon(icon);
        m.setRemark(remark);
        m.setDelFlag("0");
        return m;
    }
}

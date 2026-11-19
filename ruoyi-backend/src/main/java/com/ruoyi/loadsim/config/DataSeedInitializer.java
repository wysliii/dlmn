package com.ruoyi.loadsim.config;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ruoyi.loadsim.domain.LoadProject;
import com.ruoyi.loadsim.domain.SimulationRequestDto;
import com.ruoyi.loadsim.service.CalendarService;
import com.ruoyi.loadsim.service.LoadProjectService;
import com.ruoyi.loadsim.service.LoadRawImportService;
import com.ruoyi.loadsim.service.LoadSimulationService;
import com.ruoyi.system.domain.SysMenu;
import com.ruoyi.system.domain.SysRole;
import com.ruoyi.system.domain.SysRoleMenu;
import com.ruoyi.system.mapper.SysMenuMapper;
import com.ruoyi.system.mapper.SysRoleMapper;
import com.ruoyi.system.mapper.SysRoleMenuMapper;
import com.ruoyi.system.service.SysMenuService;
import com.ruoyi.system.service.SysUserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.util.*;

/**
 * 系统启动初始化器：
 * 1. 自动初始化标准菜单树 (sys_menu)、角色 (sys_role)、角色菜单关联 (sys_role_menu) 与账号 (sys_user)
 * 2. 自动创建示例项目并导入用户提供的 2026-07-21 真实表计采样数据
 */
@Component
public class DataSeedInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataSeedInitializer.class);

    private final CalendarService calendarService;
    private final LoadProjectService projectService;
    private final LoadRawImportService rawImportService;
    private final LoadSimulationService simulationService;
    private final SysMenuMapper menuMapper;
    private final SysRoleMapper roleMapper;
    private final SysRoleMenuMapper roleMenuMapper;
    private final SysMenuService menuService;
    private final SysUserService userService;
    private final JdbcTemplate jdbcTemplate;

    public DataSeedInitializer(
            CalendarService calendarService,
            LoadProjectService projectService,
            LoadRawImportService rawImportService,
            LoadSimulationService simulationService,
            SysMenuMapper menuMapper,
            SysRoleMapper roleMapper,
            SysRoleMenuMapper roleMenuMapper,
            SysMenuService menuService,
            SysUserService userService,
            JdbcTemplate jdbcTemplate) {
        this.calendarService = calendarService;
        this.projectService = projectService;
        this.rawImportService = rawImportService;
        this.simulationService = simulationService;
        this.menuMapper = menuMapper;
        this.roleMapper = roleMapper;
        this.roleMenuMapper = roleMenuMapper;
        this.menuService = menuService;
        this.userService = userService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void run(String... args) {
        try {
            ensureManualDayTableExists();
            ensureModuleConfigTableExists();
            ensureAuditLogTablesExist();
            ensureSceneAndCalendarSchemaUpgrades();
            ensureLogicalDeleteSchemaUpgrades();
            initMenusAndRolesAndUsers();
            calendarService.ensureAndGetYearCalendarMap(2026);

            List<LoadProject> projects = projectService.listProjects();
            Long proj1Id;
            if (projects.isEmpty()) {
                LoadProject p1 = new LoadProject();
                p1.setProjectCode("PROJ-2026-001");
                p1.setProjectName("默认示范项目 - 1号台区负荷工程");
                p1.setRegionName("中心城区配网");
                p1.setVoltageLevel("10kV");
                p1.setDefaultYear(2026);
                p1.setRemark("预置2026-07-21真实表计采样数据与8760小时模拟");
                proj1Id = projectService.createProject(p1).getProjectId();

                LoadProject p2 = new LoadProject();
                p2.setProjectCode("PROJ-2026-002");
                p2.setProjectName("东部产业园光储充负荷项目");
                p2.setRegionName("东部高新园区");
                p2.setVoltageLevel("35kV");
                p2.setDefaultYear(2026);
                p2.setRemark("独立项目示例，可单独上传该项目的多份24小时负荷表并模拟8760数据");
                projectService.createProject(p2);
            } else {
                proj1Id = projects.get(0).getProjectId();
            }

            if (rawImportService.listBatches(proj1Id).isEmpty()) {
                log.info("正在为项目 [{}] 导入用户提供的 2026-07-21 标准表计采样数据...", proj1Id);

                String userJuly21Csv =
                        "数据日期,采样方式,时间,总有功功率(W),总无功功率(W)\n" +
                        "2026-07-21,表计采样,00:00,0.3507,0.0504\n" +
                        "2026-07-21,表计采样,01:00,0.3623,0.0536\n" +
                        "2026-07-21,表计采样,02:00,0.2761,0.0537\n" +
                        "2026-07-21,表计采样,03:00,0.2717,0.0521\n" +
                        "2026-07-21,表计采样,04:00,0.3117,0.0535\n" +
                        "2026-07-21,表计采样,05:00,0.2783,0.0569\n" +
                        "2026-07-21,表计采样,06:00,0.2824,0.0509\n" +
                        "2026-07-21,表计采样,07:00,0.3021,0.051\n" +
                        "2026-07-21,表计采样,08:00,0.3266,0.0512\n" +
                        "2026-07-21,表计采样,09:00,0.5061,-0.0639\n" +
                        "2026-07-21,表计采样,10:00,0.6145,0.0274\n" +
                        "2026-07-21,表计采样,11:00,0.6118,0.0301\n" +
                        "2026-07-21,表计采样,12:00,0.5536,0.0294\n" +
                        "2026-07-21,表计采样,13:00,0.4055,0.0378\n" +
                        "2026-07-21,表计采样,14:00,0.375,0.0445\n" +
                        "2026-07-21,表计采样,15:00,0.6629,0.0428\n" +
                        "2026-07-21,表计采样,16:00,0.7591,0.0636\n" +
                        "2026-07-21,表计采样,17:00,0.7287,0.0332\n" +
                        "2026-07-21,表计采样,18:00,0.5257,0.0358\n" +
                        "2026-07-21,表计采样,19:00,0.4084,0.05\n" +
                        "2026-07-21,表计采样,20:00,0.3694,0.0491\n" +
                        "2026-07-21,表计采样,21:00,0.3611,0.0465\n" +
                        "2026-07-21,表计采样,22:00,0.3429,0.0524\n" +
                        "2026-07-21,表计采样,23:00,0.3264,0.0493";

                rawImportService.importCsvText(
                        proj1Id,
                        userJuly21Csv,
                        "2026-07-21_1号表计原始负荷表.csv",
                        "1号主变表计",
                        "用户提供的标准24小时电力负荷采样数据");
            }

            if (simulationService.listTasks(proj1Id).isEmpty()) {
                SimulationRequestDto defaultReq = new SimulationRequestDto();
                defaultReq.setProjectId(proj1Id);
                defaultReq.setTaskName("默认示范项目 - 2026全年8760小时基准模拟");
                defaultReq.setSimYear(2026);
                defaultReq.setAlgorithmCode("STL_FOURIER_AR");
                defaultReq.setNeighborK(3);
                defaultReq.setArRho(0.55);
                defaultReq.setNoiseSigma(0.0);
                defaultReq.setStrict8760(true);
                simulationService.generate8760Simulation(defaultReq);
                log.info("已完成初始项目 8760 小时全年负荷模拟任务创建！");
            }
        } catch (Exception e) {
            log.warn("初始化默认数据时提示: {}", e.getMessage());
        }
    }

    private void ensureManualDayTableExists() {
        try {
            jdbcTemplate.execute(
                    "CREATE TABLE IF NOT EXISTS manual_day_data (" +
                    "  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY," +
                    "  project_id BIGINT NOT NULL DEFAULT 1," +
                    "  data_date DATE NOT NULL," +
                    "  hourly_values TEXT NOT NULL," +
                    "  remark VARCHAR(500) DEFAULT NULL," +
                    "  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                    "  del_flag CHAR(1) NOT NULL DEFAULT '0'," +
                    "  del_token BIGINT NOT NULL DEFAULT 0," +
                    "  CONSTRAINT uk_manual_proj_date UNIQUE (project_id, data_date, del_token)" +
                    ")"
            );
        } catch (Exception e) {
            log.warn("检查或创建 manual_day_data 表时提示: {}", e.getMessage());
        }
    }

    private void ensureModuleConfigTableExists() {
        try {
            jdbcTemplate.execute(
                    "CREATE TABLE IF NOT EXISTS load_project_module_config (" +
                    "  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY," +
                    "  project_id BIGINT NOT NULL DEFAULT 1," +
                    "  module_key VARCHAR(64) NOT NULL," +
                    "  config_json LONGTEXT NOT NULL," +
                    "  result_json LONGTEXT DEFAULT NULL," +
                    "  update_by VARCHAR(64) DEFAULT 'admin'," +
                    "  update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                    "  del_flag CHAR(1) NOT NULL DEFAULT '0'," +
                    "  del_token BIGINT NOT NULL DEFAULT 0," +
                    "  CONSTRAINT uk_proj_module_cfg UNIQUE (project_id, module_key, del_token)" +
                    ")"
            );
        } catch (Exception e) {
            log.warn("检查或创建 load_project_module_config 表时提示: {}", e.getMessage());
        }
    }

    private void ensureAuditLogTablesExist() {
        try {
            jdbcTemplate.execute(
                    "CREATE TABLE IF NOT EXISTS sys_logininfor (" +
                    "  info_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY," +
                    "  user_name VARCHAR(64) NOT NULL DEFAULT ''," +
                    "  nick_name VARCHAR(64) DEFAULT ''," +
                    "  role_key VARCHAR(64) DEFAULT ''," +
                    "  ipaddr VARCHAR(128) DEFAULT ''," +
                    "  login_location VARCHAR(255) DEFAULT ''," +
                    "  browser VARCHAR(128) DEFAULT ''," +
                    "  os VARCHAR(128) DEFAULT ''," +
                    "  user_agent VARCHAR(512) DEFAULT ''," +
                    "  login_type VARCHAR(32) NOT NULL DEFAULT 'LOGIN'," +
                    "  status CHAR(1) NOT NULL DEFAULT '0'," +
                    "  msg VARCHAR(500) DEFAULT ''," +
                    "  login_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                    "  del_flag CHAR(1) NOT NULL DEFAULT '0'" +
                    ")"
            );
            jdbcTemplate.execute(
                    "CREATE TABLE IF NOT EXISTS sys_oper_log (" +
                    "  oper_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY," +
                    "  title VARCHAR(64) NOT NULL DEFAULT ''," +
                    "  business_type INT NOT NULL DEFAULT 0," +
                    "  method VARCHAR(200) DEFAULT ''," +
                    "  request_method VARCHAR(16) DEFAULT ''," +
                    "  operator_type INT NOT NULL DEFAULT 1," +
                    "  oper_name VARCHAR(64) DEFAULT ''," +
                    "  oper_nick_name VARCHAR(64) DEFAULT ''," +
                    "  role_key VARCHAR(64) DEFAULT ''," +
                    "  project_id BIGINT DEFAULT NULL," +
                    "  oper_url VARCHAR(255) DEFAULT ''," +
                    "  oper_ip VARCHAR(128) DEFAULT ''," +
                    "  oper_location VARCHAR(255) DEFAULT ''," +
                    "  browser VARCHAR(128) DEFAULT ''," +
                    "  os VARCHAR(128) DEFAULT ''," +
                    "  oper_param LONGTEXT DEFAULT NULL," +
                    "  json_result LONGTEXT DEFAULT NULL," +
                    "  status INT NOT NULL DEFAULT 0," +
                    "  error_msg VARCHAR(2000) DEFAULT ''," +
                    "  oper_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                    "  cost_time BIGINT NOT NULL DEFAULT 0," +
                    "  del_flag CHAR(1) NOT NULL DEFAULT '0'" +
                    ")"
            );
        } catch (Exception e) {
            log.warn("检查或创建审计日志表时提示: {}", e.getMessage());
        }
    }

    private void ensureSceneAndCalendarSchemaUpgrades() {
        try (Connection conn = Objects.requireNonNull(jdbcTemplate.getDataSource()).getConnection()) {
            String product = conn.getMetaData().getDatabaseProductName();
            if (product == null || !product.toLowerCase().contains("mysql")) {
                return;
            }
            Integer sceneCol = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS " +
                    "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'load_project' AND COLUMN_NAME = 'scene_type'",
                    Integer.class);
            if (sceneCol != null && sceneCol == 0) {
                jdbcTemplate.execute(
                        "ALTER TABLE load_project ADD COLUMN scene_type VARCHAR(32) NOT NULL DEFAULT 'GENERAL' " +
                        "COMMENT '场景画像: GENERAL / OFFICE / SCHOOL / HOSPITAL_24H / NORTH_HEATING' AFTER default_year");
                log.info("已自动为 load_project 表新增 scene_type 字段");
            }
            Integer calProjCol = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS " +
                    "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_load_calendar' AND COLUMN_NAME = 'project_id'",
                    Integer.class);
            if (calProjCol != null && calProjCol == 0) {
                jdbcTemplate.execute(
                        "ALTER TABLE sys_load_calendar " +
                        "DROP PRIMARY KEY, " +
                        "ADD COLUMN id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY FIRST, " +
                        "ADD COLUMN project_id BIGINT NOT NULL DEFAULT 0 COMMENT '0=全局基准, >0=项目覆盖' AFTER id, " +
                        "ADD UNIQUE KEY uk_cal_proj_date (project_id, cal_date), " +
                        "ADD INDEX idx_cal_proj_ym_type (project_id, cal_year, cal_month, day_type)");
                log.info("已自动升级 sys_load_calendar 表为支持项目级日历隔离 (project_id)");
            }
        } catch (Exception e) {
            log.warn("检查场景画像与日历结构升级时提示: {}", e.getMessage());
        }
    }

    private void ensureLogicalDeleteSchemaUpgrades() {
        try (Connection conn = Objects.requireNonNull(jdbcTemplate.getDataSource()).getConnection()) {
            String product = conn.getMetaData().getDatabaseProductName();
            if (product == null || !product.toLowerCase().contains("mysql")) {
                return;
            }
            List<String> allTables = Arrays.asList(
                    "load_project", "load_import_batch", "load_raw_data", "load_aggregated_data",
                    "load_sim_task", "load_simulated_8760", "sys_load_calendar", "sys_menu",
                    "load_quality_issue", "sys_user", "sys_role", "manual_day_data",
                    "load_project_module_config", "sys_logininfor", "sys_oper_log"
            );
            for (String table : allTables) {
                ensureColumnExists(table, "del_flag",
                        "CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）'");
            }
            Map<String, String[]> tokenUniqueSpecs = new LinkedHashMap<>();
            tokenUniqueSpecs.put("load_project", new String[]{"uk_project_code", "project_code, del_token"});
            tokenUniqueSpecs.put("load_aggregated_data", new String[]{"uk_proj_date_hour", "project_id, data_date, hour_index, del_token"});
            tokenUniqueSpecs.put("sys_load_calendar", new String[]{"uk_cal_proj_date", "project_id, cal_date, del_token"});
            tokenUniqueSpecs.put("sys_user", new String[]{"uk_username", "username, del_token"});
            tokenUniqueSpecs.put("sys_role", new String[]{"uk_role_key", "role_key, del_token"});
            tokenUniqueSpecs.put("manual_day_data", new String[]{"uk_manual_proj_date", "project_id, data_date, del_token"});
            tokenUniqueSpecs.put("load_project_module_config", new String[]{"uk_proj_module_cfg", "project_id, module_key, del_token"});

            for (Map.Entry<String, String[]> entry : tokenUniqueSpecs.entrySet()) {
                String table = entry.getKey();
                String indexName = entry.getValue()[0];
                String indexCols = entry.getValue()[1];
                ensureColumnExists(table, "del_token",
                        "BIGINT NOT NULL DEFAULT 0 COMMENT '逻辑删除防冲突令牌(0=有效, >0=已删除主键ID)'");
                ensureUniqueIndexIncludesDelToken(table, indexName, indexCols);
            }
        } catch (Exception e) {
            log.warn("检查逻辑删除表结构升级时提示: {}", e.getMessage());
        }
    }

    private void ensureColumnExists(String table, String column, String columnDef) {
        Integer cnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS " +
                "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?",
                Integer.class, table, column);
        if (cnt != null && cnt == 0) {
            jdbcTemplate.execute("ALTER TABLE `" + table + "` ADD COLUMN `" + column + "` " + columnDef);
            log.info("已自动为 {} 表新增 {} 字段", table, column);
        }
    }

    private void ensureUniqueIndexIncludesDelToken(String table, String indexName, String indexCols) {
        Integer hasTokenInIdx = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.STATISTICS " +
                "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND INDEX_NAME = ? AND COLUMN_NAME = 'del_token'",
                Integer.class, table, indexName);
        if (hasTokenInIdx != null && hasTokenInIdx > 0) {
            return;
        }
        Integer idxExists = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.STATISTICS " +
                "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND INDEX_NAME = ?",
                Integer.class, table, indexName);
        if (idxExists != null && idxExists > 0) {
            jdbcTemplate.execute("ALTER TABLE `" + table + "` DROP INDEX `" + indexName + "`, ADD UNIQUE KEY `" + indexName + "` (" + indexCols + ")");
        } else {
            jdbcTemplate.execute("ALTER TABLE `" + table + "` ADD UNIQUE KEY `" + indexName + "` (" + indexCols + ")");
        }
        log.info("已自动升级 {} 表的唯一索引 {} 为 ({})", table, indexName, indexCols);
    }

    private boolean isMenuTablePhysicallyEmpty() {
        Integer cnt = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sys_menu", Integer.class);
        return cnt == null || cnt == 0;
    }

    private boolean menuExistsInDbIncludingDeleted(Long menuId) {
        Integer cnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_menu WHERE menu_id = ?", Integer.class, menuId);
        return cnt != null && cnt > 0;
    }

    private void initMenusAndRolesAndUsers() {
        // 1. 确保标准菜单树存在 (H2 测试或空库时插入)
        if (isMenuTablePhysicallyEmpty()) {
            List<SysMenu> seeds = new ArrayList<>();
            seeds.add(buildMenu(2000L, "电力负荷模拟中心", 0L, 1, "/loadsim", null, "M", "", "DataLine"));
            seeds.add(buildMenu(2001L, "负荷项目管理", 2000L, 1, "/loadsim/project-manage", "loadsim/ProjectManageView", "C", "loadsim:project:list", "FolderOpened"));
            seeds.add(buildMenu(20011L, "项目新增", 2001L, 1, "", "", "F", "loadsim:project:add", "#"));
            seeds.add(buildMenu(20012L, "项目修改", 2001L, 2, "", "", "F", "loadsim:project:edit", "#"));
            seeds.add(buildMenu(20013L, "项目删除", 2001L, 3, "", "", "F", "loadsim:project:remove", "#"));
            seeds.add(buildMenu(2002L, "原始负荷导入管理", 2000L, 2, "/loadsim/raw-import", "loadsim/RawImportView", "C", "loadsim:raw:list", "Upload"));
            seeds.add(buildMenu(20021L, "原始负荷导入", 2002L, 1, "", "", "F", "loadsim:raw:import", "#"));
            seeds.add(buildMenu(20022L, "原始批次删除", 2002L, 2, "", "", "F", "loadsim:raw:remove", "#"));
            seeds.add(buildMenu(2003L, "同一时刻负荷累加", 2000L, 3, "/loadsim/aggregation", "loadsim/AggregationView", "C", "loadsim:agg:list", "Histogram"));
            seeds.add(buildMenu(20031L, "执行同一时刻累加", 2003L, 1, "", "", "F", "loadsim:agg:exec", "#"));
            seeds.add(buildMenu(2004L, "8760小时时序模拟", 2000L, 5, "/loadsim/simulation-8760", "loadsim/Simulation8760View", "C", "loadsim:sim:list", "TrendCharts"));
            seeds.add(buildMenu(20041L, "执行8760模拟", 2004L, 1, "", "", "F", "loadsim:sim:exec", "#"));
            seeds.add(buildMenu(20042L, "导出8760负荷表", 2004L, 2, "", "", "F", "loadsim:sim:export", "#"));
            seeds.add(buildMenu(2005L, "工作日历与节假日", 2000L, 6, "/loadsim/calendar-config", "loadsim/CalendarConfigView", "C", "loadsim:calendar:list", "Calendar"));
            seeds.add(buildMenu(20051L, "修改工作日历", 2005L, 1, "", "", "F", "loadsim:calendar:edit", "#"));
            seeds.add(buildMenu(2006L, "数据质量检查", 2000L, 4, "/loadsim/data-quality", "loadsim/DataQualityView", "C", "loadsim:quality:list", "WarnTriangleFilled"));
            seeds.add(buildMenu(20061L, "异常处理", 2006L, 1, "", "", "F", "loadsim:quality:handle", "#"));

            seeds.add(buildMenu(4000L, "光伏测算中心", 0L, 2, "/pv-center", null, "M", "", "Sunny"));
            seeds.add(buildMenu(2008L, "混凝土屋面光伏评估", 4000L, 1, "/loadsim/rooftop-pv", "loadsim/RooftopPvEvaluationView", "C", "loadsim:rooftop:view", "Grid"));
            seeds.add(buildMenu(20081L, "屋面评估保存", 2008L, 1, "", "", "F", "loadsim:rooftop:edit", "#"));
            seeds.add(buildMenu(2007L, "光伏情况测算", 4000L, 2, "/loadsim/pv-storage", "loadsim/PvStorageCalculation", "C", "loadsim:pvstorage:view", "Odometer"));
            seeds.add(buildMenu(20071L, "执行光储仿真测算", 2007L, 1, "", "", "F", "loadsim:pvstorage:exec", "#"));
            seeds.add(buildMenu(20072L, "导出光储8760报表", 2007L, 2, "", "", "F", "loadsim:pvstorage:export", "#"));

            seeds.add(buildMenu(3000L, "组态画布中心", 0L, 3, "/scada-canvas", "loadsim/ScadaCanvasView", "C", "loadsim:scada:view", "Cpu"));
            seeds.add(buildMenu(3001L, "组态画布编辑", 3000L, 1, "", "", "F", "loadsim:scada:edit", "#"));
            seeds.add(buildMenu(3002L, "组态画布删除", 3000L, 2, "", "", "F", "loadsim:scada:remove", "#"));

            seeds.add(buildMenu(100L, "系统管理", 0L, 4, "/system", null, "M", "", "Setting"));
            seeds.add(buildMenu(101L, "用户管理", 100L, 1, "/system/user", "system/UserManageView", "C", "system:user:list", "User"));
            seeds.add(buildMenu(1011L, "用户新增", 101L, 1, "", "", "F", "system:user:add", "#"));
            seeds.add(buildMenu(1012L, "用户修改", 101L, 2, "", "", "F", "system:user:edit", "#"));
            seeds.add(buildMenu(1013L, "用户删除", 101L, 3, "", "", "F", "system:user:remove", "#"));
            seeds.add(buildMenu(102L, "角色管理", 100L, 2, "/system/role", "system/RoleManageView", "C", "system:role:list", "UserFilled"));
            seeds.add(buildMenu(1021L, "角色新增/修改", 102L, 1, "", "", "F", "system:role:edit", "#"));
            seeds.add(buildMenu(1022L, "角色删除", 102L, 2, "", "", "F", "system:role:remove", "#"));
            seeds.add(buildMenu(103L, "菜单管理", 100L, 3, "/system/menu", "system/MenuManageView", "C", "system:menu:list", "Menu"));
            seeds.add(buildMenu(1031L, "菜单新增/修改", 103L, 1, "", "", "F", "system:menu:edit", "#"));
            seeds.add(buildMenu(1032L, "菜单删除", 103L, 2, "", "", "F", "system:menu:remove", "#"));
            seeds.add(buildMenu(104L, "登录日志", 100L, 4, "/system/loginlog", "system/LoginLogView", "C", "system:loginlog:list", "Key"));
            seeds.add(buildMenu(1041L, "登录日志删除", 104L, 1, "", "", "F", "system:loginlog:remove", "#"));
            seeds.add(buildMenu(1042L, "登录日志导出", 104L, 2, "", "", "F", "system:loginlog:export", "#"));
            seeds.add(buildMenu(1043L, "账号安全解锁", 104L, 3, "", "", "F", "system:loginlog:unlock", "#"));
            seeds.add(buildMenu(105L, "操作日志", 100L, 5, "/system/operlog", "system/OperLogView", "C", "system:operlog:list", "Tickets"));
            seeds.add(buildMenu(1051L, "操作日志删除", 105L, 1, "", "", "F", "system:operlog:remove", "#"));
            seeds.add(buildMenu(1052L, "操作日志导出", 105L, 2, "", "", "F", "system:operlog:export", "#"));
            for (SysMenu m : seeds) {
                menuMapper.insert(m);
            }
        } else {
            if (!menuExistsInDbIncludingDeleted(3000L)) {
                menuMapper.insert(buildMenu(3000L, "组态画布中心", 0L, 3, "/scada-canvas", "loadsim/ScadaCanvasView", "C", "loadsim:scada:view", "Cpu"));
            }
            if (!menuExistsInDbIncludingDeleted(3001L)) {
                menuMapper.insert(buildMenu(3001L, "组态画布编辑", 3000L, 1, "", "", "F", "loadsim:scada:edit", "#"));
                grantEditMenuToExistingNonViewerRoles(3000L, 3001L, "loadsim:scada:edit");
            }
            if (!menuExistsInDbIncludingDeleted(3002L)) {
                menuMapper.insert(buildMenu(3002L, "组态画布删除", 3000L, 2, "", "", "F", "loadsim:scada:remove", "#"));
            }
            if (!menuExistsInDbIncludingDeleted(4000L)) {
                menuMapper.insert(buildMenu(4000L, "光伏测算中心", 0L, 2, "/pv-center", null, "M", "", "Sunny"));
            }
            SysMenu pvMenu = menuMapper.selectById(2007L);
            if (pvMenu == null && !menuExistsInDbIncludingDeleted(2007L)) {
                menuMapper.insert(buildMenu(2007L, "光伏情况测算", 4000L, 2, "/loadsim/pv-storage", "loadsim/PvStorageCalculation", "C", "loadsim:pvstorage:view", "Odometer"));
                if (!menuExistsInDbIncludingDeleted(20071L)) {
                    menuMapper.insert(buildMenu(20071L, "执行光储仿真测算", 2007L, 1, "", "", "F", "loadsim:pvstorage:exec", "#"));
                }
                if (!menuExistsInDbIncludingDeleted(20072L)) {
                    menuMapper.insert(buildMenu(20072L, "导出光储8760报表", 2007L, 2, "", "", "F", "loadsim:pvstorage:export", "#"));
                }
                grantPvStorageMenusToExistingRoles();
            } else if (pvMenu != null && !Objects.equals(pvMenu.getParentId(), 4000L)) {
                pvMenu.setParentId(4000L);
                pvMenu.setOrderNum(2);
                menuMapper.updateById(pvMenu);
                grantPvStorageMenusToExistingRoles();
            }
            if (!menuExistsInDbIncludingDeleted(2008L)) {
                menuMapper.insert(buildMenu(2008L, "混凝土屋面光伏评估", 4000L, 1, "/loadsim/rooftop-pv", "loadsim/RooftopPvEvaluationView", "C", "loadsim:rooftop:view", "Grid"));
                grantRooftopPvMenusToExistingRoles();
            }
            if (!menuExistsInDbIncludingDeleted(20081L)) {
                menuMapper.insert(buildMenu(20081L, "屋面评估保存", 2008L, 1, "", "", "F", "loadsim:rooftop:edit", "#"));
                grantEditMenuToExistingNonViewerRoles(2008L, 20081L, "loadsim:rooftop:edit");
            }
            if (!menuExistsInDbIncludingDeleted(1022L)) {
                menuMapper.insert(buildMenu(1022L, "角色删除", 102L, 2, "", "", "F", "system:role:remove", "#"));
            }
            if (!menuExistsInDbIncludingDeleted(1032L)) {
                menuMapper.insert(buildMenu(1032L, "菜单删除", 103L, 2, "", "", "F", "system:menu:remove", "#"));
            }
            if (!menuExistsInDbIncludingDeleted(104L)) {
                menuMapper.insert(buildMenu(104L, "登录日志", 100L, 4, "/system/loginlog", "system/LoginLogView", "C", "system:loginlog:list", "Key"));
            }
            if (!menuExistsInDbIncludingDeleted(1041L)) {
                menuMapper.insert(buildMenu(1041L, "登录日志删除", 104L, 1, "", "", "F", "system:loginlog:remove", "#"));
            }
            if (!menuExistsInDbIncludingDeleted(1042L)) {
                menuMapper.insert(buildMenu(1042L, "登录日志导出", 104L, 2, "", "", "F", "system:loginlog:export", "#"));
            }
            if (!menuExistsInDbIncludingDeleted(1043L)) {
                menuMapper.insert(buildMenu(1043L, "账号安全解锁", 104L, 3, "", "", "F", "system:loginlog:unlock", "#"));
            }
            if (!menuExistsInDbIncludingDeleted(105L)) {
                menuMapper.insert(buildMenu(105L, "操作日志", 100L, 5, "/system/operlog", "system/OperLogView", "C", "system:operlog:list", "Tickets"));
            }
            if (!menuExistsInDbIncludingDeleted(1051L)) {
                menuMapper.insert(buildMenu(1051L, "操作日志删除", 105L, 1, "", "", "F", "system:operlog:remove", "#"));
            }
            if (!menuExistsInDbIncludingDeleted(1052L)) {
                menuMapper.insert(buildMenu(1052L, "操作日志导出", 105L, 2, "", "", "F", "system:operlog:export", "#"));
            }
        }

        // 2. 初始化角色并绑定默认菜单权限树
        if (roleMapper.selectCount(new LambdaQueryWrapper<>()) == 0) {
            SysRole adminRole = new SysRole();
            adminRole.setRoleKey("admin");
            adminRole.setRoleName("超级管理员");
            adminRole.setStatus("0");
            adminRole.setRemark("拥有系统全部菜单及按钮权限");
            menuService.saveRoleWithMenus(adminRole, Collections.emptyList());

            SysRole operatorRole = new SysRole();
            operatorRole.setRoleKey("operator");
            operatorRole.setRoleName("负荷分析员");
            operatorRole.setStatus("0");
            operatorRole.setRemark("拥有电力负荷模拟中心全部业务权限（不含删除项目及系统管理）");
            menuService.saveRoleWithMenus(operatorRole, Arrays.asList(
                    2000L, 2001L, 20011L, 20012L,
                    2002L, 20021L,
                    2003L, 20031L,
                    2004L, 20041L, 20042L,
                    2005L, 20051L,
                    2006L, 20061L,
                    4000L, 2007L, 20071L, 20072L, 2008L, 20081L,
                    3000L, 3001L
            ));

            SysRole viewerRole = new SysRole();
            viewerRole.setRoleKey("viewer");
            viewerRole.setRoleName("只读访客");
            viewerRole.setStatus("0");
            viewerRole.setRemark("仅可查看各项目负荷曲线与导出8760结果表");
            menuService.saveRoleWithMenus(viewerRole, Arrays.asList(
                    2000L, 2001L, 2002L, 2003L, 2004L, 20042L, 2005L, 2006L, 4000L, 2007L, 20072L, 2008L, 3000L
            ));
        }

        // 3. 初始化默认账号
        if (userService.listUsers().isEmpty()) {
            userService.createUser("admin", "系统管理员", "admin123", "admin", "超级管理员");
            userService.createUser("operator", "电力分析员", "123456", "operator", "负荷分析员");
            userService.createUser("viewer", "只读访客", "123456", "viewer", "只读访客");
        }
    }

    private void grantPvStorageMenusToExistingRoles() {
        try {
            List<SysRole> roles = roleMapper.selectList(new LambdaQueryWrapper<>());
            for (SysRole r : roles) {
                if ("operator".equalsIgnoreCase(r.getRoleKey())) {
                    jdbcTemplate.update("INSERT IGNORE INTO sys_role_menu (role_id, menu_id) VALUES (?, ?), (?, ?), (?, ?), (?, ?)",
                            r.getRoleId(), 4000L, r.getRoleId(), 2007L, r.getRoleId(), 20071L, r.getRoleId(), 20072L);
                } else if ("viewer".equalsIgnoreCase(r.getRoleKey())) {
                    jdbcTemplate.update("INSERT IGNORE INTO sys_role_menu (role_id, menu_id) VALUES (?, ?), (?, ?), (?, ?)",
                            r.getRoleId(), 4000L, r.getRoleId(), 2007L, r.getRoleId(), 20072L);
                }
            }
        } catch (Exception e) {
            log.warn("为已有角色补充光伏测算菜单权限时提示: {}", e.getMessage());
        }
    }

    private void grantRooftopPvMenusToExistingRoles() {
        try {
            List<SysRole> roles = roleMapper.selectList(new LambdaQueryWrapper<>());
            for (SysRole r : roles) {
                if ("operator".equalsIgnoreCase(r.getRoleKey()) || "viewer".equalsIgnoreCase(r.getRoleKey())) {
                    jdbcTemplate.update("INSERT IGNORE INTO sys_role_menu (role_id, menu_id) VALUES (?, ?), (?, ?)",
                            r.getRoleId(), 4000L, r.getRoleId(), 2008L);
                }
            }
        } catch (Exception e) {
            log.warn("为已有角色补充屋面光伏评估菜单权限时提示: {}", e.getMessage());
        }
    }

    private void grantEditMenuToExistingNonViewerRoles(Long requiredMenuId, Long editMenuId, String editPerm) {
        try {
            List<SysRole> roles = roleMapper.selectList(new LambdaQueryWrapper<>());
            for (SysRole r : roles) {
                if ("admin".equalsIgnoreCase(r.getRoleKey()) || !"0".equals(r.getStatus())) {
                    continue;
                }
                Set<Long> menuIds = menuService.getMenuIdsByRoleId(r.getRoleId());
                if (!menuIds.contains(requiredMenuId) || menuIds.contains(editMenuId)) {
                    continue;
                }
                Set<String> perms = menuService.getPermissionsByRole(r);
                boolean hasWriteCapability = perms.contains("loadsim:project:edit")
                        || perms.contains("loadsim:project:add")
                        || perms.contains("loadsim:raw:import")
                        || perms.contains("loadsim:sim:exec")
                        || perms.contains("loadsim:pvstorage:exec")
                        || perms.contains("loadsim:calendar:edit");
                if (!hasWriteCapability) {
                    continue;
                }
                roleMenuMapper.insert(new SysRoleMenu(r.getRoleId(), editMenuId));
                if (editPerm != null && !editPerm.isEmpty()) {
                    String current = r.getPermissions() != null ? r.getPermissions().trim() : "";
                    r.setPermissions(current.isEmpty() ? editPerm : (current + "," + editPerm));
                    roleMapper.updateById(r);
                }
            }
        } catch (Exception e) {
            log.warn("为已有非只读角色补充编辑菜单权限时提示: {}", e.getMessage());
        }
    }

    private SysMenu buildMenu(
            Long id, String name, Long parentId, int orderNum,
            String path, String component, String type, String perms, String icon) {
        SysMenu m = new SysMenu();
        m.setMenuId(id);
        m.setMenuName(name);
        m.setParentId(parentId);
        m.setOrderNum(orderNum);
        m.setPath(path);
        m.setComponent(component);
        m.setMenuType(type);
        m.setVisible("0");
        m.setStatus("0");
        m.setPerms(perms);
        m.setIcon(icon);
        m.setDelFlag("0");
        return m;
    }
}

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
import com.ruoyi.system.service.SysWeatherParamService;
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
    private final SysWeatherParamService weatherParamService;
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
            SysWeatherParamService weatherParamService,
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
        this.weatherParamService = weatherParamService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void run(String... args) {
        try {
            // 第一阶段：确保所有业务与系统表存在 (CREATE TABLE IF NOT EXISTS)
            ensureManualDayTableExists();
            ensureModuleConfigTableExists();
            ensureCategorizedDatasetTableExists();
            ensureAuditLogTablesExist();
            ensureMapConfigTableExists();
            ensureWeatherParamTableExists();
            ensureQualityIssueTableExists();
            ensureSecurityPolicyTableExists();
            ensureProjectDataScopeTablesExist();
            ensureSurveyTablesExist();
            ensureStreetlightTablesExist();

            // 第二阶段：存量 MySQL 字段、长度扩容与索引升级 (ALTER TABLE)
            ensureSceneAndCalendarSchemaUpgrades();
            boolean parentColNewlyAdded = ensureProjectTreeColumnsAndIndexUpgrades();
            ensureProjectLocationSchemaUpgrades();
            ensureLogicalDeleteSchemaUpgrades();
            ensureProjectDataScopeAndAuditColumnUpgrades();
            ensureUserProfileColumnUpgrades();
            ensureSecondaryIndexesExist();

            // 第三阶段：数据迁移与种子初始化（此时所有表结构与字段已完整就绪）
            migratePreTreeProjectsIfNeeded(parentColNewlyAdded);
            initMenusAndRolesAndUsers();
            weatherParamService.seedDefaultIfEmpty();
            calendarService.ensureAndGetYearCalendarMap(2026);

            List<LoadProject> projects = projectService.listProjects();
            if (projects.isEmpty()) {
                LoadProject p1 = new LoadProject();
                p1.setProjectCode("PROJ-2026-001");
                p1.setProjectName("默认示范项目 - 1号台区负荷工程");
                p1.setRegionName("中心城区配网");
                p1.setProvinceName("内蒙古自治区");
                p1.setCityName("巴彦淖尔市");
                p1.setDistrictName("乌拉特后旗");
                p1.setLocationAddress("内蒙古自治区巴彦淖尔市乌拉特后旗中心城区");
                p1.setLongitude(107.0714);
                p1.setLatitude(41.0846);
                p1.setVoltageLevel("10kV");
                p1.setDefaultYear(2026);
                p1.setOrderNum(1);
                p1.setRemark("预置2026-07-21真实表计采样数据与8760小时模拟");
                Long proj1Id = projectService.createProject(p1).getProjectId();

                LoadProject p2 = new LoadProject();
                p2.setProjectCode("PROJ-2026-002");
                p2.setProjectName("东部产业园光储充负荷项目");
                p2.setRegionName("东部高新园区");
                p2.setProvinceName("内蒙古自治区");
                p2.setCityName("巴彦淖尔市");
                p2.setDistrictName("乌拉特后旗");
                p2.setLocationAddress("内蒙古自治区巴彦淖尔市乌拉特后旗东部产业园");
                p2.setLongitude(107.0950);
                p2.setLatitude(41.0920);
                p2.setVoltageLevel("35kV");
                p2.setDefaultYear(2026);
                p2.setOrderNum(2);
                p2.setRemark("独立项目示例，可单独上传该项目的多份24小时负荷表并模拟8760数据");
                Long proj2Id = projectService.createProject(p2).getProjectId();

                LoadProject rootGroup = new LoadProject();
                rootGroup.setProjectCode("AREA-WLTHQ");
                rootGroup.setProjectName("乌拉特后旗");
                rootGroup.setNodeType(LoadProject.NODE_TYPE_GROUP);
                rootGroup.setParentId(0L);
                rootGroup.setOrderNum(1);
                rootGroup.setRegionName("乌拉特后旗");
                rootGroup.setProvinceName("内蒙古自治区");
                rootGroup.setCityName("巴彦淖尔市");
                rootGroup.setDistrictName("乌拉特后旗");
                rootGroup.setLocationAddress("内蒙古自治区巴彦淖尔市乌拉特后旗");
                rootGroup.setLongitude(107.0714);
                rootGroup.setLatitude(41.0846);
                rootGroup.setVoltageLevel("全旗汇总");
                rootGroup.setDefaultYear(2026);
                rootGroup.setRemark("乌拉特后旗全域负荷与光伏测算项目汇总根节点");
                Long rootGroupId = projectService.createProject(rootGroup).getProjectId();
                projectService.batchMoveProjects(Arrays.asList(proj1Id, proj2Id), rootGroupId);

                if (rawImportService.listBatches(proj1Id).isEmpty()) {
                    log.info("正在为项目 [{}] 导入用户提供的 2026-07-21 标准表计采样数据...", proj1Id);

                    String userJuly21Csv =
                            "数据日期,采样方式,时间,总有功功率(kW),总无功功率(kW)\n" +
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
                    "  stale_flag INT NOT NULL DEFAULT 0," +
                    "  stale_reason VARCHAR(255) DEFAULT NULL," +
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

    private void ensureCategorizedDatasetTableExists() {
        try {
            jdbcTemplate.execute(
                    "CREATE TABLE IF NOT EXISTS load_categorized_dataset (" +
                    "  dataset_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY," +
                    "  project_id BIGINT NOT NULL DEFAULT 1," +
                    "  category VARCHAR(32) NOT NULL," +
                    "  dataset_name VARCHAR(128) NOT NULL," +
                    "  file_name VARCHAR(255) DEFAULT NULL," +
                    "  unit VARCHAR(16) NOT NULL DEFAULT 'kW'," +
                    "  scale_factor DECIMAL(12, 6) NOT NULL DEFAULT 1.000000," +
                    "  reference_cap_kw DECIMAL(12, 2) DEFAULT NULL," +
                    "  point_count INT NOT NULL DEFAULT 0," +
                    "  series_mode VARCHAR(32) NOT NULL DEFAULT 'FULL_8760'," +
                    "  total_energy_kwh DECIMAL(20, 4) DEFAULT 0," +
                    "  peak_power_kw DECIMAL(16, 4) DEFAULT 0," +
                    "  timestamps_json LONGTEXT DEFAULT NULL," +
                    "  series_json LONGTEXT NOT NULL," +
                    "  is_default INT NOT NULL DEFAULT 1," +
                    "  remark VARCHAR(500) DEFAULT NULL," +
                    "  create_by VARCHAR(64) DEFAULT 'admin'," +
                    "  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                    "  del_flag CHAR(1) NOT NULL DEFAULT '0'" +
                    ")"
            );
        } catch (Exception e) {
            log.warn("检查或创建 load_categorized_dataset 表时提示: {}", e.getMessage());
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
                    "  project_name VARCHAR(128) DEFAULT NULL," +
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
                    "  record_hash VARCHAR(64) DEFAULT NULL," +
                    "  del_flag CHAR(1) NOT NULL DEFAULT '0'" +
                    ")"
            );
        } catch (Exception e) {
            log.warn("检查或创建审计日志表时提示: {}", e.getMessage());
        }
    }

    private void ensureMapConfigTableExists() {
        try {
            jdbcTemplate.execute(
                    "CREATE TABLE IF NOT EXISTS sys_map_config (" +
                    "  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY," +
                    "  provider VARCHAR(32) NOT NULL DEFAULT 'AMAP'," +
                    "  enabled INT NOT NULL DEFAULT 1," +
                    "  amap_key VARCHAR(256) NOT NULL DEFAULT ''," +
                    "  amap_security_code VARCHAR(256) NOT NULL DEFAULT ''," +
                    "  remark VARCHAR(500) DEFAULT ''," +
                    "  config_json TEXT," +
                    "  update_by VARCHAR(64) DEFAULT ''," +
                    "  update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                    "  del_flag CHAR(1) NOT NULL DEFAULT '0'," +
                    "  del_token BIGINT NOT NULL DEFAULT 0," +
                    "  CONSTRAINT uk_map_provider UNIQUE (provider, del_token)" +
                    ")"
            );
        } catch (Exception e) {
            log.warn("检查或创建 sys_map_config 表时提示: {}", e.getMessage());
        }
    }

    private void ensureWeatherParamTableExists() {
        try {
            jdbcTemplate.execute(
                    "CREATE TABLE IF NOT EXISTS sys_weather_param (" +
                    "  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY," +
                    "  city_key VARCHAR(64) NOT NULL," +
                    "  province_name VARCHAR(64) NOT NULL DEFAULT '内蒙古自治区'," +
                    "  league_city VARCHAR(64) NOT NULL DEFAULT ''," +
                    "  city_name VARCHAR(64) NOT NULL," +
                    "  station_name VARCHAR(64) NOT NULL DEFAULT ''," +
                    "  station_id VARCHAR(32) NOT NULL DEFAULT ''," +
                    "  is_estimated INT NOT NULL DEFAULT 0," +
                    "  source_desc VARCHAR(128) NOT NULL DEFAULT ''," +
                    "  statistics_years VARCHAR(32) NOT NULL DEFAULT '1971-2000'," +
                    "  latitude_dms VARCHAR(32) DEFAULT ''," +
                    "  longitude_dms VARCHAR(32) DEFAULT ''," +
                    "  latitude DECIMAL(10, 6) DEFAULT NULL," +
                    "  longitude DECIMAL(10, 6) DEFAULT NULL," +
                    "  elevation_m DECIMAL(8, 2) DEFAULT NULL," +
                    "  heating_outdoor_temp_c DECIMAL(6, 2) NOT NULL," +
                    "  winter_ventilation_temp_c DECIMAL(6, 2) DEFAULT NULL," +
                    "  winter_ac_temp_c DECIMAL(6, 2) DEFAULT NULL," +
                    "  winter_ac_rh_pct INT DEFAULT NULL," +
                    "  winter_avg_wind_speed DECIMAL(6, 2) DEFAULT NULL," +
                    "  winter_prevailing_dir VARCHAR(32) DEFAULT ''," +
                    "  winter_pressure_hpa DECIMAL(8, 2) DEFAULT NULL," +
                    "  winter_sunshine_pct INT DEFAULT NULL," +
                    "  max_frost_depth_cm INT DEFAULT NULL," +
                    "  annual_mean_temp_c DECIMAL(6, 2) DEFAULT NULL," +
                    "  summer_ac_dry_bulb_c DECIMAL(6, 2) DEFAULT NULL," +
                    "  summer_ac_wet_bulb_c DECIMAL(6, 2) DEFAULT NULL," +
                    "  summer_ac_daily_mean_c DECIMAL(6, 2) DEFAULT NULL," +
                    "  summer_ventilation_temp_c DECIMAL(6, 2) DEFAULT NULL," +
                    "  summer_ventilation_rh_pct INT DEFAULT NULL," +
                    "  summer_avg_wind_speed DECIMAL(6, 2) DEFAULT NULL," +
                    "  summer_pressure_hpa DECIMAL(8, 2) DEFAULT NULL," +
                    "  days_le_5c INT DEFAULT NULL," +
                    "  period_le_5c VARCHAR(32) DEFAULT ''," +
                    "  avg_temp_le_5c DECIMAL(6, 2) DEFAULT NULL," +
                    "  days_le_8c INT DEFAULT NULL," +
                    "  period_le_8c VARCHAR(32) DEFAULT ''," +
                    "  avg_temp_le_8c DECIMAL(6, 2) DEFAULT NULL," +
                    "  extreme_max_temp_c DECIMAL(6, 2) DEFAULT NULL," +
                    "  extreme_min_temp_c DECIMAL(6, 2) DEFAULT NULL," +
                    "  aliases VARCHAR(500) DEFAULT ''," +
                    "  sort_order INT NOT NULL DEFAULT 0," +
                    "  status CHAR(1) NOT NULL DEFAULT '0'," +
                    "  remark VARCHAR(500) DEFAULT ''," +
                    "  create_by VARCHAR(64) DEFAULT 'system'," +
                    "  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                    "  update_by VARCHAR(64) DEFAULT 'system'," +
                    "  update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                    "  del_flag CHAR(1) NOT NULL DEFAULT '0'," +
                    "  del_token BIGINT NOT NULL DEFAULT 0," +
                    "  CONSTRAINT uk_weather_city_key UNIQUE (city_key, del_token)" +
                    ")"
            );
        } catch (Exception e) {
            log.warn("检查或创建 sys_weather_param 表时提示: {}", e.getMessage());
        }
    }

    private void ensureQualityIssueTableExists() {
        try {
            jdbcTemplate.execute(
                    "CREATE TABLE IF NOT EXISTS load_quality_issue (" +
                    "  issue_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY," +
                    "  project_id BIGINT NOT NULL," +
                    "  data_date DATE DEFAULT NULL," +
                    "  rule_code VARCHAR(64) NOT NULL," +
                    "  severity VARCHAR(16) NOT NULL DEFAULT 'MEDIUM'," +
                    "  status VARCHAR(32) NOT NULL DEFAULT 'PENDING'," +
                    "  summary VARCHAR(1000) NOT NULL," +
                    "  day_avg_power DECIMAL(16, 6) DEFAULT NULL," +
                    "  night_avg_power DECIMAL(16, 6) DEFAULT NULL," +
                    "  daily_energy DECIMAL(20, 6) DEFAULT NULL," +
                    "  handle_action VARCHAR(32) DEFAULT NULL," +
                    "  handle_by VARCHAR(64) DEFAULT NULL," +
                    "  handle_time TIMESTAMP DEFAULT NULL," +
                    "  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                    "  del_flag CHAR(1) NOT NULL DEFAULT '0'" +
                    ")"
            );
        } catch (Exception e) {
            log.warn("检查或创建 load_quality_issue 表时提示: {}", e.getMessage());
        }
    }

    private void ensureSecurityPolicyTableExists() {
        try {
            jdbcTemplate.execute(
                    "CREATE TABLE IF NOT EXISTS sys_security_policy (" +
                    "  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY," +
                    "  policy_key VARCHAR(32) NOT NULL DEFAULT 'DEFAULT'," +
                    "  login_lock_enabled INT NOT NULL DEFAULT 1," +
                    "  max_login_attempts INT NOT NULL DEFAULT 5," +
                    "  lock_mode VARCHAR(16) NOT NULL DEFAULT 'TIMED'," +
                    "  lock_duration_minutes INT NOT NULL DEFAULT 10," +
                    "  ip_lock_enabled INT NOT NULL DEFAULT 1," +
                    "  ip_max_attempts INT NOT NULL DEFAULT 30," +
                    "  ip_lock_minutes INT NOT NULL DEFAULT 5," +
                    "  pwd_min_length INT NOT NULL DEFAULT 6," +
                    "  pwd_require_uppercase INT NOT NULL DEFAULT 0," +
                    "  pwd_require_lowercase INT NOT NULL DEFAULT 0," +
                    "  pwd_require_digit INT NOT NULL DEFAULT 0," +
                    "  pwd_require_special INT NOT NULL DEFAULT 0," +
                    "  force_pwd_change_on_reset INT NOT NULL DEFAULT 0," +
                    "  remark VARCHAR(500) DEFAULT ''," +
                    "  update_by VARCHAR(64) DEFAULT 'admin'," +
                    "  update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                    "  del_flag CHAR(1) NOT NULL DEFAULT '0'," +
                    "  del_token BIGINT NOT NULL DEFAULT 0," +
                    "  CONSTRAINT uk_sec_policy_key UNIQUE (policy_key, del_token)" +
                    ")"
            );
        } catch (Exception e) {
            log.warn("检查或创建 sys_security_policy 表时提示: {}", e.getMessage());
        }
    }

    private void ensureProjectDataScopeTablesExist() {
        try {
            jdbcTemplate.execute(
                    "CREATE TABLE IF NOT EXISTS sys_role_project (" +
                    "  role_id BIGINT NOT NULL," +
                    "  project_id BIGINT NOT NULL," +
                    "  PRIMARY KEY (role_id, project_id)" +
                    ")"
            );
            jdbcTemplate.execute(
                    "CREATE TABLE IF NOT EXISTS sys_user_project (" +
                    "  user_id BIGINT NOT NULL," +
                    "  project_id BIGINT NOT NULL," +
                    "  PRIMARY KEY (user_id, project_id)" +
                    ")"
            );
        } catch (Exception e) {
            log.warn("检查项目数据权限关联表时提示: {}", e.getMessage());
        }
    }

    private void ensureSurveyTablesExist() {
        try {
            jdbcTemplate.execute(
                    "CREATE TABLE IF NOT EXISTS load_project_survey (" +
                    "  survey_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY," +
                    "  project_id BIGINT NOT NULL," +
                    "  template_type VARCHAR(32) NOT NULL DEFAULT 'GOV_AGENCY'," +
                    "  survey_status VARCHAR(32) NOT NULL DEFAULT 'DRAFT'," +
                    "  unit_name VARCHAR(200) DEFAULT ''," +
                    "  contact_name VARCHAR(64) DEFAULT ''," +
                    "  contact_phone VARCHAR(64) DEFAULT ''," +
                    "  building_area_m2 DECIMAL(16, 2) DEFAULT NULL," +
                    "  roof_area_m2 DECIMAL(16, 2) DEFAULT NULL," +
                    "  heating_area_m2 DECIMAL(16, 2) DEFAULT NULL," +
                    "  transformer_total_kva DECIMAL(16, 2) DEFAULT NULL," +
                    "  annual_elec_fee_wan DECIMAL(16, 4) DEFAULT NULL," +
                    "  annual_water_fee_wan DECIMAL(16, 4) DEFAULT NULL," +
                    "  annual_gas_fee_wan DECIMAL(16, 4) DEFAULT NULL," +
                    "  annual_heating_fee_wan DECIMAL(16, 4) DEFAULT NULL," +
                    "  total_energy_fee_wan DECIMAL(16, 4) DEFAULT NULL," +
                    "  completeness_pct INT NOT NULL DEFAULT 0," +
                    "  filled_item_count INT NOT NULL DEFAULT 0," +
                    "  total_item_count INT NOT NULL DEFAULT 0," +
                    "  survey_json LONGTEXT NOT NULL," +
                    "  remark VARCHAR(1000) DEFAULT ''," +
                    "  survey_date VARCHAR(32) DEFAULT ''," +
                    "  surveyor_name VARCHAR(64) DEFAULT ''," +
                    "  update_by VARCHAR(64) DEFAULT 'admin'," +
                    "  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                    "  update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                    "  del_flag CHAR(1) NOT NULL DEFAULT '0'," +
                    "  del_token BIGINT NOT NULL DEFAULT 0," +
                    "  CONSTRAINT uk_survey_proj UNIQUE (project_id, del_token)" +
                    ")"
            );
            jdbcTemplate.execute(
                    "CREATE TABLE IF NOT EXISTS load_project_survey_file (" +
                    "  file_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY," +
                    "  project_id BIGINT NOT NULL," +
                    "  survey_id BIGINT DEFAULT NULL," +
                    "  section_code VARCHAR(64) NOT NULL DEFAULT 'OTHER'," +
                    "  item_label VARCHAR(128) DEFAULT ''," +
                    "  original_name VARCHAR(255) NOT NULL," +
                    "  storage_path VARCHAR(512) NOT NULL," +
                    "  content_type VARCHAR(128) DEFAULT 'application/octet-stream'," +
                    "  file_size BIGINT NOT NULL DEFAULT 0," +
                    "  is_image INT NOT NULL DEFAULT 0," +
                    "  upload_by VARCHAR(64) DEFAULT 'admin'," +
                    "  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                    "  del_flag CHAR(1) NOT NULL DEFAULT '0'" +
                    ")"
            );
            jdbcTemplate.execute(
                    "CREATE TABLE IF NOT EXISTS load_project_survey_share (" +
                    "  share_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY," +
                    "  project_id BIGINT NOT NULL," +
                    "  share_token VARCHAR(64) NOT NULL," +
                    "  enabled INT NOT NULL DEFAULT 1," +
                    "  expire_time DATETIME DEFAULT NULL," +
                    "  allow_upload INT NOT NULL DEFAULT 1," +
                    "  remark VARCHAR(500) DEFAULT ''," +
                    "  create_by VARCHAR(64) DEFAULT 'admin'," +
                    "  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                    "  update_by VARCHAR(64) DEFAULT 'admin'," +
                    "  update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                    "  last_access_time DATETIME DEFAULT NULL," +
                    "  last_save_time DATETIME DEFAULT NULL," +
                    "  last_filler_name VARCHAR(64) DEFAULT ''," +
                    "  save_count INT NOT NULL DEFAULT 0," +
                    "  del_flag CHAR(1) NOT NULL DEFAULT '0'," +
                    "  del_token BIGINT NOT NULL DEFAULT 0," +
                    "  CONSTRAINT uk_survey_share_proj UNIQUE (project_id, del_token)," +
                    "  CONSTRAINT uk_survey_share_token UNIQUE (share_token)" +
                    ")"
            );
        } catch (Exception e) {
            log.warn("检查或创建项目调研收资表时提示: {}", e.getMessage());
        }
    }

    private void ensureStreetlightTablesExist() {
        try {
            jdbcTemplate.execute(
                    "CREATE TABLE IF NOT EXISTS sl_cabinet (" +
                    "  cabinet_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY," +
                    "  project_id BIGINT NOT NULL," +
                    "  client_uuid VARCHAR(36) NOT NULL," +
                    "  lifecycle_stage VARCHAR(24) NOT NULL DEFAULT 'SURVEY'," +
                    "  temp_code VARCHAR(64) NOT NULL," +
                    "  existing_code VARCHAR(64) DEFAULT ''," +
                    "  asset_code VARCHAR(64) DEFAULT ''," +
                    "  district VARCHAR(64) NOT NULL DEFAULT ''," +
                    "  road_name VARCHAR(128) NOT NULL," +
                    "  cabinet_ownership VARCHAR(32) NOT NULL DEFAULT 'UNKNOWN'," +
                    "  phase_type VARCHAR(16) NOT NULL DEFAULT 'UNKNOWN'," +
                    "  main_breaker_amp INT DEFAULT NULL," +
                    "  ct_ratio VARCHAR(32) NOT NULL DEFAULT 'UNKNOWN'," +
                    "  loop_count INT DEFAULT NULL," +
                    "  contactor_spec VARCHAR(64) DEFAULT ''," +
                    "  control_mode VARCHAR(32) NOT NULL DEFAULT 'UNKNOWN'," +
                    "  current_schedule VARCHAR(32) NOT NULL DEFAULT 'UNKNOWN'," +
                    "  meter_account_no VARCHAR(64) DEFAULT ''," +
                    "  meter_asset_no VARCHAR(64) DEFAULT ''," +
                    "  meter_reading DECIMAL(12, 2) DEFAULT NULL," +
                    "  has_rcd INT DEFAULT NULL," +
                    "  space_status VARCHAR(24) NOT NULL DEFAULT 'ENOUGH'," +
                    "  signal_level INT DEFAULT NULL," +
                    "  has_mixed_load INT DEFAULT NULL," +
                    "  mixed_load_types_json VARCHAR(512) NOT NULL DEFAULT '[]'," +
                    "  est_lamp_count INT DEFAULT NULL," +
                    "  longitude DECIMAL(10, 6) NOT NULL," +
                    "  latitude DECIMAL(10, 6) NOT NULL," +
                    "  gps_accuracy DECIMAL(6, 1) DEFAULT NULL," +
                    "  is_coord_adjusted INT NOT NULL DEFAULT 0," +
                    "  need_map_fix INT NOT NULL DEFAULT 0," +
                    "  iot_device_uid VARCHAR(64) DEFAULT ''," +
                    "  comm_protocol VARCHAR(24) DEFAULT ''," +
                    "  audit_status VARCHAR(16) NOT NULL DEFAULT 'SUBMITTED'," +
                    "  audit_remark VARCHAR(500) DEFAULT ''," +
                    "  remark VARCHAR(1000) DEFAULT ''," +
                    "  surveyor_name VARCHAR(64) NOT NULL DEFAULT ''," +
                    "  create_device_id VARCHAR(64) DEFAULT ''," +
                    "  share_id BIGINT DEFAULT NULL," +
                    "  create_by VARCHAR(64) DEFAULT 'share'," +
                    "  update_by VARCHAR(64) DEFAULT 'share'," +
                    "  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                    "  update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                    "  del_flag CHAR(1) NOT NULL DEFAULT '0'," +
                    "  del_token BIGINT NOT NULL DEFAULT 0," +
                    "  CONSTRAINT uk_sl_cab_uuid UNIQUE (client_uuid, del_token)," +
                    "  CONSTRAINT uk_sl_cab_proj_code UNIQUE (project_id, temp_code, del_token)" +
                    ")"
            );
            jdbcTemplate.execute(
                    "CREATE TABLE IF NOT EXISTS sl_road (" +
                    "  road_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY," +
                    "  project_id BIGINT NOT NULL," +
                    "  client_uuid VARCHAR(36) NOT NULL," +
                    "  lifecycle_stage VARCHAR(24) NOT NULL DEFAULT 'SURVEY'," +
                    "  road_code VARCHAR(64) NOT NULL," +
                    "  district VARCHAR(64) NOT NULL DEFAULT ''," +
                    "  road_name VARCHAR(128) NOT NULL," +
                    "  road_grade VARCHAR(24) NOT NULL DEFAULT 'SECONDARY'," +
                    "  default_cabinet_uuid VARCHAR(36) DEFAULT NULL," +
                    "  survey_granularity VARCHAR(16) NOT NULL DEFAULT 'FULL'," +
                    "  est_pole_count INT DEFAULT NULL," +
                    "  road_width DECIMAL(5, 1) DEFAULT NULL," +
                    "  pole_spacing DECIMAL(5, 1) DEFAULT NULL," +
                    "  layout_type VARCHAR(24) NOT NULL DEFAULT 'DOUBLE_SYM'," +
                    "  typical_fixture_style VARCHAR(24) NOT NULL DEFAULT 'STANDARD_ARM'," +
                    "  arm_diameter_mm INT DEFAULT NULL," +
                    "  mount_type VARCHAR(16) NOT NULL DEFAULT 'SIDE'," +
                    "  led_dimming_cap VARCHAR(24) NOT NULL DEFAULT 'UNKNOWN'," +
                    "  ballast_type VARCHAR(24) NOT NULL DEFAULT 'UNKNOWN'," +
                    "  lift_truck_access VARCHAR(24) NOT NULL DEFAULT 'EASY'," +
                    "  planned_strategy VARCHAR(32) NOT NULL DEFAULT 'TBD'," +
                    "  remark VARCHAR(1000) DEFAULT ''," +
                    "  surveyor_name VARCHAR(64) NOT NULL DEFAULT ''," +
                    "  create_device_id VARCHAR(64) DEFAULT ''," +
                    "  share_id BIGINT DEFAULT NULL," +
                    "  create_by VARCHAR(64) DEFAULT 'share'," +
                    "  update_by VARCHAR(64) DEFAULT 'share'," +
                    "  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                    "  update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                    "  del_flag CHAR(1) NOT NULL DEFAULT '0'," +
                    "  del_token BIGINT NOT NULL DEFAULT 0," +
                    "  CONSTRAINT uk_sl_road_uuid UNIQUE (client_uuid, del_token)," +
                    "  CONSTRAINT uk_sl_road_proj_code UNIQUE (project_id, road_code, del_token)" +
                    ")"
            );
            jdbcTemplate.execute(
                    "CREATE TABLE IF NOT EXISTS sl_pole (" +
                    "  pole_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY," +
                    "  project_id BIGINT NOT NULL," +
                    "  client_uuid VARCHAR(36) NOT NULL," +
                    "  lifecycle_stage VARCHAR(24) NOT NULL DEFAULT 'SURVEY'," +
                    "  road_uuid VARCHAR(36) DEFAULT NULL," +
                    "  cabinet_uuid VARCHAR(36) DEFAULT NULL," +
                    "  district VARCHAR(64) NOT NULL DEFAULT ''," +
                    "  road_name VARCHAR(128) NOT NULL," +
                    "  pole_no VARCHAR(64) DEFAULT ''," +
                    "  existing_code VARCHAR(64) DEFAULT ''," +
                    "  asset_code VARCHAR(64) DEFAULT ''," +
                    "  point_role VARCHAR(24) NOT NULL DEFAULT 'SINGLE'," +
                    "  rep_pole_count INT NOT NULL DEFAULT 1," +
                    "  fixture_style VARCHAR(24) NOT NULL DEFAULT 'STANDARD_ARM'," +
                    "  lamp_type VARCHAR(24) NOT NULL," +
                    "  main_head_count INT NOT NULL DEFAULT 1," +
                    "  main_power_w INT NOT NULL DEFAULT 0," +
                    "  sub_head_count INT NOT NULL DEFAULT 0," +
                    "  sub_power_w INT NOT NULL DEFAULT 0," +
                    "  led_dimming_cap VARCHAR(24) NOT NULL DEFAULT 'UNKNOWN'," +
                    "  retrofit_power_w INT DEFAULT NULL," +
                    "  power_mode VARCHAR(16) NOT NULL DEFAULT 'UNKNOWN'," +
                    "  socket_type VARCHAR(16) NOT NULL DEFAULT 'NONE'," +
                    "  pole_material VARCHAR(16) NOT NULL DEFAULT 'STEEL'," +
                    "  pole_height_band VARCHAR(16) NOT NULL DEFAULT '10M'," +
                    "  access_door_status VARCHAR(24) NOT NULL DEFAULT 'GOOD'," +
                    "  has_pole_breaker INT DEFAULT NULL," +
                    "  tree_occlusion VARCHAR(16) NOT NULL DEFAULT 'NONE'," +
                    "  attachments_json VARCHAR(512) NOT NULL DEFAULT '[]'," +
                    "  lamp_status VARCHAR(24) NOT NULL DEFAULT 'UNKNOWN'," +
                    "  pole_issues_json VARCHAR(512) NOT NULL DEFAULT '[]'," +
                    "  longitude DECIMAL(10, 6) NOT NULL," +
                    "  latitude DECIMAL(10, 6) NOT NULL," +
                    "  gps_accuracy DECIMAL(6, 1) DEFAULT NULL," +
                    "  is_coord_adjusted INT NOT NULL DEFAULT 0," +
                    "  need_map_fix INT NOT NULL DEFAULT 0," +
                    "  iot_device_uid VARCHAR(64) DEFAULT ''," +
                    "  comm_protocol VARCHAR(24) DEFAULT ''," +
                    "  audit_status VARCHAR(16) NOT NULL DEFAULT 'SUBMITTED'," +
                    "  audit_remark VARCHAR(500) DEFAULT ''," +
                    "  remark VARCHAR(1000) DEFAULT ''," +
                    "  surveyor_name VARCHAR(64) NOT NULL DEFAULT ''," +
                    "  create_device_id VARCHAR(64) DEFAULT ''," +
                    "  share_id BIGINT DEFAULT NULL," +
                    "  create_by VARCHAR(64) DEFAULT 'share'," +
                    "  update_by VARCHAR(64) DEFAULT 'share'," +
                    "  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                    "  update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                    "  del_flag CHAR(1) NOT NULL DEFAULT '0'," +
                    "  del_token BIGINT NOT NULL DEFAULT 0," +
                    "  CONSTRAINT uk_sl_pole_uuid UNIQUE (client_uuid, del_token)" +
                    ")"
            );
            jdbcTemplate.execute(
                    "CREATE TABLE IF NOT EXISTS sl_survey_file (" +
                    "  file_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY," +
                    "  project_id BIGINT NOT NULL," +
                    "  file_uuid VARCHAR(36) NOT NULL," +
                    "  target_type VARCHAR(16) NOT NULL," +
                    "  target_uuid VARCHAR(36) NOT NULL," +
                    "  photo_tag VARCHAR(32) NOT NULL DEFAULT 'general'," +
                    "  original_name VARCHAR(255) NOT NULL," +
                    "  storage_path VARCHAR(512) NOT NULL," +
                    "  content_type VARCHAR(128) NOT NULL DEFAULT 'image/jpeg'," +
                    "  file_size BIGINT NOT NULL DEFAULT 0," +
                    "  taken_time TIMESTAMP DEFAULT NULL," +
                    "  surveyor_name VARCHAR(64) DEFAULT ''," +
                    "  create_device_id VARCHAR(64) DEFAULT ''," +
                    "  upload_by VARCHAR(64) DEFAULT 'share'," +
                    "  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                    "  del_flag CHAR(1) NOT NULL DEFAULT '0'," +
                    "  del_token BIGINT NOT NULL DEFAULT 0," +
                    "  CONSTRAINT uk_sl_file_uuid UNIQUE (file_uuid, del_token)" +
                    ")"
            );
            jdbcTemplate.execute(
                    "CREATE TABLE IF NOT EXISTS sl_survey_share (" +
                    "  share_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY," +
                    "  project_id BIGINT NOT NULL," +
                    "  share_name VARCHAR(128) NOT NULL DEFAULT '默认普查二维码'," +
                    "  share_token VARCHAR(64) NOT NULL," +
                    "  enabled INT NOT NULL DEFAULT 1," +
                    "  expire_time DATETIME DEFAULT NULL," +
                    "  allow_upload INT NOT NULL DEFAULT 1," +
                    "  default_district VARCHAR(64) DEFAULT ''," +
                    "  remark VARCHAR(500) DEFAULT ''," +
                    "  create_by VARCHAR(64) DEFAULT 'admin'," +
                    "  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                    "  update_by VARCHAR(64) DEFAULT 'admin'," +
                    "  update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                    "  last_sync_time DATETIME DEFAULT NULL," +
                    "  sync_count INT NOT NULL DEFAULT 0," +
                    "  del_flag CHAR(1) NOT NULL DEFAULT '0'," +
                    "  del_token BIGINT NOT NULL DEFAULT 0," +
                    "  CONSTRAINT uk_sl_share_token UNIQUE (share_token)" +
                    ")"
            );
            jdbcTemplate.execute(
                    "CREATE TABLE IF NOT EXISTS sl_export_task (" +
                    "  task_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY," +
                    "  project_id BIGINT NOT NULL," +
                    "  export_type VARCHAR(32) NOT NULL DEFAULT 'PHOTO_ZIP'," +
                    "  scope_filter VARCHAR(256) DEFAULT ''," +
                    "  task_status VARCHAR(16) NOT NULL DEFAULT 'PENDING'," +
                    "  progress_pct INT NOT NULL DEFAULT 0," +
                    "  file_path VARCHAR(512) DEFAULT ''," +
                    "  file_size BIGINT NOT NULL DEFAULT 0," +
                    "  error_msg VARCHAR(500) DEFAULT ''," +
                    "  create_by VARCHAR(64) DEFAULT 'admin'," +
                    "  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
                    "  finish_time DATETIME DEFAULT NULL" +
                    ")"
            );
        } catch (Exception e) {
            log.warn("检查或创建路灯普查建档表时提示: {}", e.getMessage());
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

    private boolean ensureProjectTreeColumnsAndIndexUpgrades() {
        boolean parentColNewlyAdded = false;
        try (Connection conn = Objects.requireNonNull(jdbcTemplate.getDataSource()).getConnection()) {
            String product = conn.getMetaData().getDatabaseProductName();
            if (product == null || !product.toLowerCase().contains("mysql")) {
                return false;
            }
            Integer parentCol = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS " +
                    "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'load_project' AND COLUMN_NAME = 'parent_id'",
                    Integer.class);
            parentColNewlyAdded = (parentCol != null && parentCol == 0);
            if (parentColNewlyAdded) {
                jdbcTemplate.execute(
                        "ALTER TABLE load_project " +
                        "ADD COLUMN parent_id BIGINT NOT NULL DEFAULT 0 COMMENT '父节点项目ID(0代表顶级根节点)' AFTER project_id");
                log.info("已自动为 load_project 表新增 parent_id 字段");
            }
            ensureColumnExists("load_project", "ancestors",
                    "VARCHAR(500) NOT NULL DEFAULT '0' COMMENT '祖级列表(如 0,1,5)'");
            ensureColumnExists("load_project", "node_type",
                    "VARCHAR(16) NOT NULL DEFAULT 'PROJECT' COMMENT '节点类型: GROUP-区域/分组目录, PROJECT-独立测算项目'");
            ensureColumnExists("load_project", "order_num",
                    "INT NOT NULL DEFAULT 0 COMMENT '同级显示排序'");
            ensureIndexExists(true, "load_project", "idx_proj_parent", "parent_id, order_num");
        } catch (Exception e) {
            log.warn("检查项目树形结构升级时提示: {}", e.getMessage());
        }
        return parentColNewlyAdded;
    }

    private void migratePreTreeProjectsIfNeeded(boolean parentColNewlyAdded) {
        if (!parentColNewlyAdded) {
            return;
        }
        try {
            Integer activeCnt = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM load_project WHERE del_flag = '0'", Integer.class);
            if (activeCnt != null && activeCnt > 0) {
                List<Long> existingRootIds = jdbcTemplate.queryForList(
                        "SELECT project_id FROM load_project WHERE del_flag = '0' AND parent_id = 0 ORDER BY project_id ASC",
                        Long.class);
                LoadProject rootGroup = new LoadProject();
                rootGroup.setProjectCode("AREA-WLTHQ");
                rootGroup.setProjectName("乌拉特后旗");
                rootGroup.setNodeType(LoadProject.NODE_TYPE_GROUP);
                rootGroup.setParentId(0L);
                rootGroup.setOrderNum(1);
                rootGroup.setRegionName("乌拉特后旗");
                rootGroup.setProvinceName("内蒙古自治区");
                rootGroup.setCityName("巴彦淖尔市");
                rootGroup.setDistrictName("乌拉特后旗");
                rootGroup.setLocationAddress("内蒙古自治区巴彦淖尔市乌拉特后旗");
                rootGroup.setLongitude(107.0714);
                rootGroup.setLatitude(41.0846);
                rootGroup.setVoltageLevel("全旗汇总");
                rootGroup.setDefaultYear(2026);
                rootGroup.setRemark("乌拉特后旗全域负荷与光伏测算项目汇总根节点");
                Long rootGroupId = projectService.createProject(rootGroup).getProjectId();
                if (!existingRootIds.isEmpty()) {
                    projectService.batchMoveProjects(existingRootIds, rootGroupId);
                }
                log.info("已自动建立「乌拉特后旗」树形根节点(#{}) 并归集 {} 个存量项目", rootGroupId, existingRootIds.size());
            }
        } catch (Exception e) {
            log.warn("迁移历史无树形结构项目时提示: {}", e.getMessage());
        }
    }

    private void ensureProjectLocationSchemaUpgrades() {
        try (Connection conn = Objects.requireNonNull(jdbcTemplate.getDataSource()).getConnection()) {
            String product = conn.getMetaData().getDatabaseProductName();
            if (product == null || !product.toLowerCase().contains("mysql")) {
                return;
            }
            ensureColumnExists("load_project", "province_name",
                    "VARCHAR(64) DEFAULT '' COMMENT '所在省份/自治区/直辖市'");
            ensureColumnExists("load_project", "city_name",
                    "VARCHAR(64) DEFAULT '' COMMENT '所在城市/盟市'");
            ensureColumnExists("load_project", "district_name",
                    "VARCHAR(64) DEFAULT '' COMMENT '所在区县/旗'");
            ensureColumnExists("load_project", "location_address",
                    "VARCHAR(255) DEFAULT '' COMMENT '详细地址/地标'");
            ensureColumnExists("load_project", "longitude",
                    "DECIMAL(10, 6) DEFAULT NULL COMMENT '标准WGS-84经度(°E)'");
            ensureColumnExists("load_project", "latitude",
                    "DECIMAL(10, 6) DEFAULT NULL COMMENT '标准WGS-84纬度(°N)'");
        } catch (Exception e) {
            log.warn("检查项目地理位置字段升级时提示: {}", e.getMessage());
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
                    "load_project_module_config", "load_categorized_dataset", "sys_logininfor", "sys_oper_log",
                    "sys_map_config", "sys_security_policy", "load_project_survey", "load_project_survey_file",
                    "load_project_survey_share"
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
            tokenUniqueSpecs.put("sys_map_config", new String[]{"uk_map_provider", "provider, del_token"});
            tokenUniqueSpecs.put("sys_security_policy", new String[]{"uk_sec_policy_key", "policy_key, del_token"});
            tokenUniqueSpecs.put("load_project_survey", new String[]{"uk_survey_proj", "project_id, del_token"});
            tokenUniqueSpecs.put("load_project_survey_share", new String[]{"uk_survey_share_proj", "project_id, del_token"});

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

    private void ensureProjectDataScopeAndAuditColumnUpgrades() {
        try (Connection conn = Objects.requireNonNull(jdbcTemplate.getDataSource()).getConnection()) {
            String product = conn.getMetaData().getDatabaseProductName();
            if (product == null || !product.toLowerCase().contains("mysql")) {
                return;
            }
            ensureColumnExists("sys_role", "data_scope",
                    "CHAR(1) NOT NULL DEFAULT '1' COMMENT '项目数据权限范围(1全部 2指定项目/子项目 3仅本人创建)'");
            ensureColumnExists("sys_user", "data_scope",
                    "CHAR(1) NOT NULL DEFAULT '0' COMMENT '项目数据权限范围(0继承角色 1全部 2指定项目/子项目 3仅本人创建)'");
            ensureColumnExists("sys_user", "pwd_ver",
                    "BIGINT NOT NULL DEFAULT 0 COMMENT '密码安全版本号'");
            ensureColumnExists("sys_oper_log", "project_name",
                    "VARCHAR(128) DEFAULT NULL COMMENT '关联项目名称快照'");
            ensureColumnExists("sys_oper_log", "record_hash",
                    "VARCHAR(64) DEFAULT NULL COMMENT 'SHA-256防篡改完整性摘要'");
            ensureColumnExists("load_project_module_config", "stale_flag",
                    "INT NOT NULL DEFAULT 0 COMMENT '过期失效标志(0最新有效 1上游变更待重算)'");
            ensureColumnExists("load_project_module_config", "stale_reason",
                    "VARCHAR(255) DEFAULT NULL COMMENT '过期失效原因说明'");
            ensureColumnExists("sys_map_config", "config_json",
                    "TEXT COMMENT '扩展配置JSON(如GIS_HOME大屏配置)'");
            ensureRolePermissionsColumnLengthUpgrade();
        } catch (Exception e) {
            log.warn("检查权限与审计字段升级时提示: {}", e.getMessage());
        }
    }

    private void ensureRolePermissionsColumnLengthUpgrade() {
        Long maxLen = jdbcTemplate.queryForObject(
                "SELECT CHARACTER_MAXIMUM_LENGTH FROM INFORMATION_SCHEMA.COLUMNS " +
                "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_role' AND COLUMN_NAME = 'permissions'",
                Long.class);
        if (maxLen != null && maxLen < 4000L) {
            jdbcTemplate.execute(
                    "ALTER TABLE `sys_role` MODIFY COLUMN `permissions` VARCHAR(4000) NOT NULL DEFAULT '' COMMENT '权限标识缓存'");
            log.info("已自动将 sys_role.permissions 从 {} 扩容至 VARCHAR(4000)", maxLen);
        }
    }

    private void ensureUserProfileColumnUpgrades() {
        try (Connection conn = Objects.requireNonNull(jdbcTemplate.getDataSource()).getConnection()) {
            String product = conn.getMetaData().getDatabaseProductName();
            if (product == null || !product.toLowerCase().contains("mysql")) {
                return;
            }
            ensureColumnExists("sys_user", "department", "VARCHAR(128) DEFAULT '' COMMENT '所属部门'");
            ensureColumnExists("sys_user", "post_name", "VARCHAR(64) DEFAULT '' COMMENT '岗位/职务'");
            ensureColumnExists("sys_user", "phone", "VARCHAR(32) DEFAULT '' COMMENT '联系电话'");
            ensureColumnExists("sys_user", "email", "VARCHAR(128) DEFAULT '' COMMENT '电子邮箱'");
            ensureColumnExists("sys_user", "login_fail_count", "INT NOT NULL DEFAULT 0 COMMENT '连续登录失败次数'");
            ensureColumnExists("sys_user", "locked_flag", "INT NOT NULL DEFAULT 0 COMMENT '锁定状态(0未锁定 1定时锁定 2永久/手动锁定)'");
            ensureColumnExists("sys_user", "lock_until", "DATETIME DEFAULT NULL COMMENT '定时锁定截止时间'");
            ensureColumnExists("sys_user", "lock_reason", "VARCHAR(255) DEFAULT '' COMMENT '账号锁定原因'");
            ensureColumnExists("sys_user", "last_login_time", "DATETIME DEFAULT NULL COMMENT '最后登录时间'");
            ensureColumnExists("sys_user", "last_login_ip", "VARCHAR(128) DEFAULT '' COMMENT '最后登录IP'");
            ensureColumnExists("sys_user", "pwd_update_time", "DATETIME DEFAULT NULL COMMENT '密码最后修改时间'");
            ensureColumnExists("sys_user", "must_change_pwd", "INT NOT NULL DEFAULT 0 COMMENT '是否强制下次登录修改密码(0否 1是)'");
            ensureColumnExists("sys_user", "account_expire_time", "DATETIME DEFAULT NULL COMMENT '账号有效期截止时间(NULL为永久有效)'");
            ensureColumnExists("sys_user", "create_by", "VARCHAR(64) DEFAULT 'admin' COMMENT '创建人'");
            ensureColumnExists("sys_user", "update_by", "VARCHAR(64) DEFAULT '' COMMENT '更新人'");
            ensureColumnExists("sys_user", "update_time", "DATETIME DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间'");
        } catch (Exception e) {
            log.warn("检查用户安全与档案扩展字段升级时提示: {}", e.getMessage());
        }
    }

    private void ensureSecondaryIndexesExist() {
        try (Connection conn = Objects.requireNonNull(jdbcTemplate.getDataSource()).getConnection()) {
            String product = conn.getMetaData().getDatabaseProductName();
            boolean isMySql = product != null && product.toLowerCase().contains("mysql");
            ensureIndexExists(isMySql, "load_categorized_dataset", "idx_cat_ds_proj_cat", "project_id, category");
            ensureIndexExists(isMySql, "sys_logininfor", "idx_login_user_time", "user_name, login_time");
            ensureIndexExists(isMySql, "sys_logininfor", "idx_login_status_time", "status, login_time");
            ensureIndexExists(isMySql, "sys_logininfor", "idx_login_time", "login_time");
            ensureIndexExists(isMySql, "sys_oper_log", "idx_oper_name_time", "oper_name, oper_time");
            ensureIndexExists(isMySql, "sys_oper_log", "idx_oper_proj_time", "project_id, oper_time");
            ensureIndexExists(isMySql, "sys_oper_log", "idx_oper_btype_time", "business_type, oper_time");
            ensureIndexExists(isMySql, "sys_oper_log", "idx_oper_time", "oper_time");
            ensureIndexExists(isMySql, "load_quality_issue", "idx_qual_proj_date", "project_id, data_date");
            ensureIndexExists(isMySql, "load_quality_issue", "idx_qual_proj_status", "project_id, status");
            ensureIndexExists(isMySql, "load_project_survey", "idx_survey_type_status", "template_type, survey_status");
            ensureIndexExists(isMySql, "load_project_survey_file", "idx_survey_file_proj_sec", "project_id, section_code");
        } catch (Exception e) {
            log.warn("检查二级索引补齐时提示: {}", e.getMessage());
        }
    }

    private boolean mysqlTableExists(String table) {
        Integer tblCnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES " +
                "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?",
                Integer.class, table);
        return tblCnt != null && tblCnt > 0;
    }

    private void ensureIndexExists(boolean isMySql, String table, String indexName, String columns) {
        try {
            if (!isMySql) {
                jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS " + indexName + " ON " + table + " (" + columns + ")");
                return;
            }
            if (!mysqlTableExists(table)) {
                return;
            }
            Integer idxCnt = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM INFORMATION_SCHEMA.STATISTICS " +
                    "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND INDEX_NAME = ?",
                    Integer.class, table, indexName);
            if (idxCnt != null && idxCnt == 0) {
                jdbcTemplate.execute("ALTER TABLE `" + table + "` ADD INDEX `" + indexName + "` (" + columns + ")");
                log.info("已自动为 {} 表补建索引 {} ({})", table, indexName, columns);
            }
        } catch (Exception e) {
            log.warn("补建 {} 表索引 {} 时提示: {}", table, indexName, e.getMessage());
        }
    }

    private void ensureColumnExists(String table, String column, String columnDef) {
        if (!mysqlTableExists(table)) {
            log.warn("跳过表 {} 字段 {} 升级：目标表不存在", table, column);
            return;
        }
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
        if (!mysqlTableExists(table)) {
            log.warn("跳过表 {} 唯一索引 {} 升级：目标表不存在", table, indexName);
            return;
        }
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
            // 顶级页面：全域地图首页
            seeds.add(buildMenu(900L, "全域地图首页", 0L, 0, "/home", "home/HomeView", "C", "loadsim:home:view", "Compass"));
            // 一级菜单 1：项目与前期管理
            seeds.add(buildMenu(1000L, "项目与前期管理", 0L, 1, "/project-center", null, "M", "", "FolderOpened"));
            seeds.add(buildMenu(2001L, "项目树形管理", 1000L, 1, "/loadsim/project-manage", "loadsim/ProjectManageView", "C", "loadsim:project:list", "FolderOpened"));
            seeds.add(buildMenu(20011L, "项目新增", 2001L, 1, "", "", "F", "loadsim:project:add", "#"));
            seeds.add(buildMenu(20012L, "项目修改", 2001L, 2, "", "", "F", "loadsim:project:edit", "#"));
            seeds.add(buildMenu(20013L, "项目删除", 2001L, 3, "", "", "F", "loadsim:project:remove", "#"));
            seeds.add(buildMenu(1001L, "项目收资情况表", 1000L, 2, "/project/survey", "loadsim/ProjectSurveyView", "C", "loadsim:survey:view", "DocumentChecked"));
            seeds.add(buildMenu(10011L, "收资表编辑保存", 1001L, 1, "", "", "F", "loadsim:survey:edit", "#"));
            seeds.add(buildMenu(10012L, "收资表导入导出", 1001L, 2, "", "", "F", "loadsim:survey:export", "#"));
            seeds.add(buildMenu(10013L, "收资附件删除", 1001L, 3, "", "", "F", "loadsim:survey:remove", "#"));
            seeds.add(buildMenu(10014L, "收资外链分享", 1001L, 4, "", "", "F", "loadsim:survey:share", "#"));
            seeds.add(buildMenu(10015L, "收资AI智能抽取", 1001L, 5, "", "", "F", "loadsim:survey:ai", "#"));
            seeds.add(buildMenu(2005L, "工作日历与节假日", 1000L, 3, "/loadsim/calendar-config", "loadsim/CalendarConfigView", "C", "loadsim:calendar:list", "Calendar"));
            seeds.add(buildMenu(20051L, "修改工作日历", 2005L, 1, "", "", "F", "loadsim:calendar:edit", "#"));

            // 一级菜单 2：电力负荷分析
            seeds.add(buildMenu(2000L, "电力负荷分析", 0L, 2, "/loadsim", null, "M", "", "DataLine"));
            seeds.add(buildMenu(2002L, "电力负荷数据管理", 2000L, 1, "/loadsim/raw-import", "loadsim/RawImportView", "C", "loadsim:raw:list", "Upload"));
            seeds.add(buildMenu(20021L, "原始负荷导入", 2002L, 1, "", "", "F", "loadsim:raw:import", "#"));
            seeds.add(buildMenu(20022L, "原始批次删除", 2002L, 2, "", "", "F", "loadsim:raw:remove", "#"));
            seeds.add(buildMenu(2003L, "同一时刻负荷累加", 2000L, 2, "/loadsim/aggregation", "loadsim/AggregationView", "C", "loadsim:agg:list", "Histogram"));
            seeds.add(buildMenu(20031L, "执行同一时刻累加", 2003L, 1, "", "", "F", "loadsim:agg:exec", "#"));
            seeds.add(buildMenu(2006L, "数据质量检查", 2000L, 3, "/loadsim/data-quality", "loadsim/DataQualityView", "C", "loadsim:quality:list", "WarnTriangleFilled"));
            seeds.add(buildMenu(20061L, "异常处理", 2006L, 1, "", "", "F", "loadsim:quality:handle", "#"));
            seeds.add(buildMenu(2004L, "8760小时时序模拟", 2000L, 4, "/loadsim/simulation-8760", "loadsim/Simulation8760View", "C", "loadsim:sim:list", "TrendCharts"));
            seeds.add(buildMenu(20041L, "执行8760模拟", 2004L, 1, "", "", "F", "loadsim:sim:exec", "#"));
            seeds.add(buildMenu(20042L, "导出8760负荷表", 2004L, 2, "", "", "F", "loadsim:sim:export", "#"));

            // 一级菜单 3：专项改造计算（三级分组）
            seeds.add(buildMenu(7000L, "专项改造计算", 0L, 3, "/retrofit-center", null, "M", "", "Operation"));
            // 3.1 供暖与热泵改造
            seeds.add(buildMenu(5000L, "供暖与热泵改造", 7000L, 1, "/heatpump-center", null, "M", "", "Odometer"));
            seeds.add(buildMenu(5004L, "供暖设计热负荷计算", 5000L, 1, "/heatpump/heat-load", "loadsim/heatload/HeatLoadCalcView", "C", "loadsim:heatload:view", "HotWater"));
            seeds.add(buildMenu(50041L, "热负荷导入与保存", 5004L, 1, "", "", "F", "loadsim:heatload:edit", "#"));
            seeds.add(buildMenu(50042L, "热负荷报告导出", 5004L, 2, "", "", "F", "loadsim:heatload:export", "#"));
            seeds.add(buildMenu(5003L, "热泵选型与改造计算", 5000L, 2, "/retrofit/heatpump-calc", "loadsim/RetrofitWorkspaceView", "C", "loadsim:retrofit:view", "Cpu"));
            seeds.add(buildMenu(50031L, "热泵选型保存", 5003L, 1, "", "", "F", "loadsim:retrofit:edit", "#"));
            seeds.add(buildMenu(5001L, "热泵负荷数据管理", 5000L, 3, "/heatpump/data-manage", "loadsim/HeatPumpDataManageView", "C", "loadsim:heatpump:view", "Upload"));
            seeds.add(buildMenu(50011L, "热泵数据导入与维护", 5001L, 1, "", "", "F", "loadsim:heatpump:edit", "#"));
            seeds.add(buildMenu(50012L, "热泵数据删除", 5001L, 2, "", "", "F", "loadsim:heatpump:remove", "#"));
            seeds.add(buildMenu(5002L, "热泵策略与电费测算", 5000L, 4, "/heatpump/strategy-calc", "loadsim/HeatPumpStrategyView", "C", "loadsim:heatpump:view", "SetUp"));
            seeds.add(buildMenu(50021L, "热泵策略保存与测算", 5002L, 1, "", "", "F", "loadsim:heatpump:edit", "#"));
            // 3.2 光伏改造
            seeds.add(buildMenu(4000L, "光伏改造", 7000L, 2, "/pv-center", null, "M", "", "Sunny"));
            seeds.add(buildMenu(2008L, "屋面光伏排布评估", 4000L, 1, "/loadsim/rooftop-pv", "loadsim/RooftopPvEvaluationView", "C", "loadsim:rooftop:view", "Grid"));
            seeds.add(buildMenu(20081L, "屋面评估保存", 2008L, 1, "", "", "F", "loadsim:rooftop:edit", "#"));
            seeds.add(buildMenu(20082L, "屋面CAD图纸导出", 2008L, 2, "", "", "F", "loadsim:rooftop:export", "#"));
            seeds.add(buildMenu(4003L, "光伏发电量计算", 4000L, 2, "/pv/generation-estimate", "loadsim/PvGenerationEstimateView", "C", "loadsim:pvestimate:view", "Sunny"));
            seeds.add(buildMenu(40031L, "光伏测算执行与保存", 4003L, 1, "", "", "F", "loadsim:pvestimate:edit", "#"));
            seeds.add(buildMenu(40032L, "光伏8760结果导出", 4003L, 2, "", "", "F", "loadsim:pvestimate:export", "#"));
            seeds.add(buildMenu(4001L, "光伏出力数据管理", 4000L, 3, "/pv/baseline-data", "loadsim/PvBaselineDataManageView", "C", "loadsim:pvdata:view", "Upload"));
            seeds.add(buildMenu(40011L, "光伏数据导入与维护", 4001L, 1, "", "", "F", "loadsim:pvdata:edit", "#"));
            seeds.add(buildMenu(40012L, "光伏数据删除", 4001L, 2, "", "", "F", "loadsim:pvdata:remove", "#"));
            // 3.3 ~ 3.5 水、照明、其他改造
            seeds.add(buildMenu(7001L, "节水改造计算", 7000L, 3, "/retrofit/water", "loadsim/RetrofitWorkspaceView", "C", "loadsim:retrofit:view", "Pouring"));
            seeds.add(buildMenu(70011L, "节水方案保存", 7001L, 1, "", "", "F", "loadsim:retrofit:edit", "#"));
            seeds.add(buildMenu(7002L, "照明改造计算", 7000L, 4, "/retrofit/lighting", "loadsim/RetrofitWorkspaceView", "C", "loadsim:retrofit:view", "Opportunity"));
            seeds.add(buildMenu(70021L, "照明方案保存", 7002L, 1, "", "", "F", "loadsim:retrofit:edit", "#"));
            seeds.add(buildMenu(7003L, "其他改造计算", 7000L, 5, "/retrofit/other", "loadsim/RetrofitWorkspaceView", "C", "loadsim:retrofit:view", "MagicStick"));
            seeds.add(buildMenu(70031L, "其他改造保存", 7003L, 1, "", "", "F", "loadsim:retrofit:edit", "#"));
            // 3.6 路灯普查与智慧照明（为二期正式路灯模块预留独立三级目录）
            seeds.add(buildMenu(7100L, "路灯普查与智慧照明", 7000L, 6, "/streetlight-center", null, "M", "", "Sunny"));
            seeds.add(buildMenu(7101L, "路灯普查与地图台账", 7100L, 1, "/streetlight/survey-manage", "loadsim/streetlight/StreetlightSurveyManageView", "C", "loadsim:streetlight:view", "MapLocation"));
            seeds.add(buildMenu(71011L, "路灯数据编辑纠偏", 7101L, 1, "", "", "F", "loadsim:streetlight:edit", "#"));
            seeds.add(buildMenu(71012L, "路灯数据审核转正", 7101L, 2, "", "", "F", "loadsim:streetlight:audit", "#"));
            seeds.add(buildMenu(71013L, "路灯数据删除", 7101L, 3, "", "", "F", "loadsim:streetlight:remove", "#"));
            seeds.add(buildMenu(71014L, "台账与照片包导出", 7101L, 4, "", "", "F", "loadsim:streetlight:export", "#"));
            seeds.add(buildMenu(71015L, "扫码二维码管理", 7101L, 5, "", "", "F", "loadsim:streetlight:share", "#"));
            seeds.add(buildMenu(7102L, "路灯普查统计与功率看板", 7100L, 2, "/streetlight/dashboard", "loadsim/streetlight/StreetlightDashboardView", "C", "loadsim:streetlight:view", "DataBoard"));

            // 一级菜单 4：综合仿真与汇总
            seeds.add(buildMenu(8000L, "综合仿真与汇总", 0L, 4, "/comprehensive-center", null, "M", "", "DataAnalysis"));
            seeds.add(buildMenu(2007L, "源网荷储联合测算", 8000L, 1, "/loadsim/pv-storage", "loadsim/PvStorageCalculation", "C", "loadsim:pvstorage:view", "Odometer"));
            seeds.add(buildMenu(20071L, "执行光储仿真测算", 2007L, 1, "", "", "F", "loadsim:pvstorage:exec", "#"));
            seeds.add(buildMenu(20072L, "导出光储8760报表", 2007L, 2, "", "", "F", "loadsim:pvstorage:export", "#"));
            seeds.add(buildMenu(2009L, "项目综合汇总与总表", 8000L, 2, "/loadsim/tree-summary", "loadsim/ProjectTreeSummaryView", "C", "loadsim:project:summary", "DataAnalysis"));
            seeds.add(buildMenu(20091L, "导出树级统计总表", 2009L, 1, "", "", "F", "loadsim:project:export", "#"));

            // 一级菜单 5：组态画布中心
            seeds.add(buildMenu(3000L, "组态画布中心", 0L, 5, "/scada-canvas", "loadsim/ScadaCanvasView", "C", "loadsim:scada:view", "Cpu"));
            seeds.add(buildMenu(3001L, "组态画布编辑", 3000L, 1, "", "", "F", "loadsim:scada:edit", "#"));
            seeds.add(buildMenu(3002L, "组态画布删除", 3000L, 2, "", "", "F", "loadsim:scada:remove", "#"));
            seeds.add(buildMenu(3003L, "组态图纸与模型导出", 3000L, 3, "", "", "F", "loadsim:scada:export", "#"));

            // 一级菜单 6：运维管理
            seeds.add(buildMenu(6000L, "运维管理", 0L, 6, "/ops", null, "M", "", "Tools"));
            seeds.add(buildMenu(6001L, "地图管理", 6000L, 1, "/ops/map-manage", "ops/MapManageView", "C", "ops:map:view", "MapLocation"));
            seeds.add(buildMenu(60011L, "地图配置修改", 6001L, 1, "", "", "F", "ops:map:edit", "#"));
            seeds.add(buildMenu(6002L, "气象参数管理", 6000L, 2, "/ops/weather-param", "ops/WeatherParamManageView", "C", "ops:weather:view", "PartlyCloudy"));
            seeds.add(buildMenu(60021L, "气象参数维护", 6002L, 1, "", "", "F", "ops:weather:edit", "#"));
            seeds.add(buildMenu(60022L, "气象参数删除", 6002L, 2, "", "", "F", "ops:weather:remove", "#"));

            // 一级菜单 7：系统管理
            seeds.add(buildMenu(100L, "系统管理", 0L, 7, "/system", null, "M", "", "Setting"));
            seeds.add(buildMenu(101L, "用户管理", 100L, 1, "/system/user", "system/UserManageView", "C", "system:user:list", "User"));
            seeds.add(buildMenu(1011L, "用户新增", 101L, 1, "", "", "F", "system:user:add", "#"));
            seeds.add(buildMenu(1012L, "用户修改", 101L, 2, "", "", "F", "system:user:edit", "#"));
            seeds.add(buildMenu(1013L, "用户删除", 101L, 3, "", "", "F", "system:user:remove", "#"));
            seeds.add(buildMenu(1014L, "安全策略配置", 101L, 4, "", "", "F", "system:user:policy", "#"));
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
            // 仅当尚未完成 Plan A 菜单体系重组时，一次性调整历史菜单的父级/排序/名称，避免每次重启覆盖管理员自定义修改
            boolean applyPlanARestructure = !menuExistsInDbIncludingDeleted(7000L)
                    || !menuExistsInDbIncludingDeleted(8000L)
                    || !menuExistsInDbIncludingDeleted(1001L);

            // 增量升级：全域地图首页 (900L) 与 Plan A 全生命周期一级目录重组与历史命名正名
            if (!menuExistsInDbIncludingDeleted(900L)) {
                menuMapper.insert(buildMenu(900L, "全域地图首页", 0L, 0, "/home", "home/HomeView", "C", "loadsim:home:view", "Compass"));
                grantMenuIfRoleHasAnyRequired(900L, "loadsim:home:view", Arrays.asList(2001L, 1000L, 2000L));
            } else if (applyPlanARestructure) {
                updateMenuParentAndOrderIfPresent(900L, 0L, 0, "全域地图首页");
            }
            if (!menuExistsInDbIncludingDeleted(1000L)) {
                menuMapper.insert(buildMenu(1000L, "项目与前期管理", 0L, 1, "/project-center", null, "M", "", "FolderOpened"));
                grantMenuIfRoleHasAnyRequired(1000L, "", Arrays.asList(2000L, 2001L, 2009L, 2005L));
            } else if (applyPlanARestructure) {
                updateMenuParentAndOrderIfPresent(1000L, 0L, 1, "项目与前期管理");
            }
            if (applyPlanARestructure) {
                updateMenuParentAndOrderIfPresent(2001L, 1000L, 1, "项目树形管理");
            }
            if (!menuExistsInDbIncludingDeleted(1001L)) {
                menuMapper.insert(buildMenu(1001L, "项目收资情况表", 1000L, 2, "/project/survey", "loadsim/ProjectSurveyView", "C", "loadsim:survey:view", "DocumentChecked"));
                grantMenuIfRoleHasAnyRequired(1001L, "loadsim:survey:view", Arrays.asList(2001L, 1000L));
            } else if (applyPlanARestructure) {
                updateMenuParentAndOrderIfPresent(1001L, 1000L, 2, "项目收资情况表");
            }
            if (!menuExistsInDbIncludingDeleted(10011L)) {
                menuMapper.insert(buildMenu(10011L, "收资表编辑保存", 1001L, 1, "", "", "F", "loadsim:survey:edit", "#"));
                grantEditMenuToExistingNonViewerRoles(1001L, 10011L, "loadsim:survey:edit");
            }
            if (!menuExistsInDbIncludingDeleted(10012L)) {
                menuMapper.insert(buildMenu(10012L, "收资表导入导出", 1001L, 2, "", "", "F", "loadsim:survey:export", "#"));
                grantMenuIfRoleHasAnyRequired(10012L, "loadsim:survey:export", Arrays.asList(2001L, 20091L, 20042L));
            }
            if (!menuExistsInDbIncludingDeleted(10013L)) {
                menuMapper.insert(buildMenu(10013L, "收资附件删除", 1001L, 3, "", "", "F", "loadsim:survey:remove", "#"));
            }
            if (!menuExistsInDbIncludingDeleted(10014L)) {
                menuMapper.insert(buildMenu(10014L, "收资外链分享", 1001L, 4, "", "", "F", "loadsim:survey:share", "#"));
                grantMenuIfRoleHasAnyRequired(10014L, "loadsim:survey:share", Collections.singletonList(10011L));
            }
            if (!menuExistsInDbIncludingDeleted(10015L)) {
                menuMapper.insert(buildMenu(10015L, "收资AI智能抽取", 1001L, 5, "", "", "F", "loadsim:survey:ai", "#"));
                grantMenuIfRoleHasAnyRequired(10015L, "loadsim:survey:ai", Collections.singletonList(10011L));
            }
            if (applyPlanARestructure) {
                updateMenuParentAndOrderIfPresent(2005L, 1000L, 3, null);
                // 2. 电力负荷分析 (2000L)
                updateMenuParentAndOrderIfPresent(2000L, 0L, 2, "电力负荷分析");
                updateMenuParentAndOrderIfPresent(2002L, 2000L, 1, "电力负荷数据管理");
                updateMenuParentAndOrderIfPresent(2003L, 2000L, 2, null);
                updateMenuParentAndOrderIfPresent(2006L, 2000L, 3, null);
                updateMenuParentAndOrderIfPresent(2004L, 2000L, 4, null);
            }
            // 下线已废弃的「通用基准曲线配置」(4002)，负荷与光伏均统一走 8760 模拟链路
            retireDeprecatedBuiltinCurveMenu();

            // 3. 专项改造计算 (7000L)
            if (!menuExistsInDbIncludingDeleted(7000L)) {
                menuMapper.insert(buildMenu(7000L, "专项改造计算", 0L, 3, "/retrofit-center", null, "M", "", "Operation"));
                grantMenuIfRoleHasAnyRequired(7000L, "", Arrays.asList(2000L, 4000L, 5000L, 2007L));
            } else if (applyPlanARestructure) {
                updateMenuParentAndOrderIfPresent(7000L, 0L, 3, "专项改造计算");
            }
            if (!menuExistsInDbIncludingDeleted(5000L)) {
                menuMapper.insert(buildMenu(5000L, "供暖与热泵改造", 7000L, 1, "/heatpump-center", null, "M", "", "Odometer"));
                grantMenuIfRoleHasAnyRequired(5000L, "", Arrays.asList(2000L, 4000L, 2007L));
            } else if (applyPlanARestructure) {
                updateMenuParentAndOrderIfPresent(5000L, 7000L, 1, "供暖与热泵改造");
            }
            boolean firstSeedHeatLoad = !menuExistsInDbIncludingDeleted(5004L);
            if (firstSeedHeatLoad) {
                updateMenuParentAndOrderIfPresent(5000L, 7000L, 1, "供暖与热泵改造");
                menuMapper.insert(buildMenu(5004L, "供暖设计热负荷计算", 5000L, 1, "/heatpump/heat-load", "loadsim/heatload/HeatLoadCalcView", "C", "loadsim:heatload:view", "HotWater"));
                grantMenuIfRoleHasAnyRequired(5004L, "loadsim:heatload:view", Arrays.asList(5001L, 5002L, 5003L));
            }
            if (!menuExistsInDbIncludingDeleted(50041L)) {
                menuMapper.insert(buildMenu(50041L, "热负荷导入与保存", 5004L, 1, "", "", "F", "loadsim:heatload:edit", "#"));
                grantEditMenuToExistingNonViewerRoles(5004L, 50041L, "loadsim:heatload:edit");
            }
            if (!menuExistsInDbIncludingDeleted(50042L)) {
                menuMapper.insert(buildMenu(50042L, "热负荷报告导出", 5004L, 2, "", "", "F", "loadsim:heatload:export", "#"));
                grantMenuIfRoleHasAnyRequired(50042L, "loadsim:heatload:export", Arrays.asList(5004L, 5001L, 5002L));
            }
            if (!menuExistsInDbIncludingDeleted(5003L)) {
                menuMapper.insert(buildMenu(5003L, "热泵选型与改造计算", 5000L, 2, "/retrofit/heatpump-calc", "loadsim/RetrofitWorkspaceView", "C", "loadsim:retrofit:view", "Cpu"));
                grantMenuIfRoleHasAnyRequired(5003L, "loadsim:retrofit:view", Arrays.asList(5001L, 5002L, 2001L));
            } else if (applyPlanARestructure || firstSeedHeatLoad) {
                updateMenuParentAndOrderIfPresent(5003L, 5000L, 2, "热泵选型与改造计算");
            }
            if (!menuExistsInDbIncludingDeleted(50031L)) {
                menuMapper.insert(buildMenu(50031L, "热泵选型保存", 5003L, 1, "", "", "F", "loadsim:retrofit:edit", "#"));
                grantEditMenuToExistingNonViewerRoles(5003L, 50031L, "loadsim:retrofit:edit");
            }
            if (!menuExistsInDbIncludingDeleted(5001L)) {
                menuMapper.insert(buildMenu(5001L, "热泵负荷数据管理", 5000L, 3, "/heatpump/data-manage", "loadsim/HeatPumpDataManageView", "C", "loadsim:heatpump:view", "Upload"));
                grantMenuIfRoleHasAnyRequired(5001L, "loadsim:heatpump:view", Arrays.asList(2002L, 2007L));
            } else if (applyPlanARestructure || firstSeedHeatLoad) {
                updateMenuParentAndOrderIfPresent(5001L, 5000L, 3, null);
            }
            if (!menuExistsInDbIncludingDeleted(50011L)) {
                menuMapper.insert(buildMenu(50011L, "热泵数据导入与维护", 5001L, 1, "", "", "F", "loadsim:heatpump:edit", "#"));
                grantEditMenuToExistingNonViewerRoles(5001L, 50011L, "loadsim:heatpump:edit");
            }
            if (!menuExistsInDbIncludingDeleted(50012L)) {
                menuMapper.insert(buildMenu(50012L, "热泵数据删除", 5001L, 2, "", "", "F", "loadsim:heatpump:remove", "#"));
                grantMenuIfRoleHasAnyRequired(50012L, "loadsim:heatpump:remove", Arrays.asList(20022L, 20013L));
            }
            if (!menuExistsInDbIncludingDeleted(5002L)) {
                menuMapper.insert(buildMenu(5002L, "热泵策略与电费测算", 5000L, 4, "/heatpump/strategy-calc", "loadsim/HeatPumpStrategyView", "C", "loadsim:heatpump:view", "SetUp"));
                grantMenuIfRoleHasAnyRequired(5002L, "loadsim:heatpump:view", Arrays.asList(2002L, 2007L));
            } else if (applyPlanARestructure || firstSeedHeatLoad) {
                updateMenuParentAndOrderIfPresent(5002L, 5000L, 4, null);
            }
            if (!menuExistsInDbIncludingDeleted(50021L)) {
                menuMapper.insert(buildMenu(50021L, "热泵策略保存与测算", 5002L, 1, "", "", "F", "loadsim:heatpump:edit", "#"));
                grantEditMenuToExistingNonViewerRoles(5002L, 50021L, "loadsim:heatpump:edit");
            }

            // 光伏改造 (4000L)
            if (!menuExistsInDbIncludingDeleted(4000L)) {
                menuMapper.insert(buildMenu(4000L, "光伏改造", 7000L, 2, "/pv-center", null, "M", "", "Sunny"));
            } else if (applyPlanARestructure) {
                updateMenuParentAndOrderIfPresent(4000L, 7000L, 2, "光伏改造");
            }
            if (!menuExistsInDbIncludingDeleted(2008L)) {
                menuMapper.insert(buildMenu(2008L, "屋面光伏排布评估", 4000L, 1, "/loadsim/rooftop-pv", "loadsim/RooftopPvEvaluationView", "C", "loadsim:rooftop:view", "Grid"));
                grantRooftopPvMenusToExistingRoles();
            } else if (applyPlanARestructure) {
                updateMenuParentAndOrderIfPresent(2008L, 4000L, 1, "屋面光伏排布评估");
            }
            if (!menuExistsInDbIncludingDeleted(20081L)) {
                menuMapper.insert(buildMenu(20081L, "屋面评估保存", 2008L, 1, "", "", "F", "loadsim:rooftop:edit", "#"));
                grantEditMenuToExistingNonViewerRoles(2008L, 20081L, "loadsim:rooftop:edit");
            }
            if (!menuExistsInDbIncludingDeleted(20082L)) {
                menuMapper.insert(buildMenu(20082L, "屋面CAD图纸导出", 2008L, 2, "", "", "F", "loadsim:rooftop:export", "#"));
                grantMenuIfRoleHasAnyRequired(20082L, "loadsim:rooftop:export", Arrays.asList(2008L, 20072L));
            }
            if (!menuExistsInDbIncludingDeleted(4003L)) {
                menuMapper.insert(buildMenu(4003L, "光伏发电量计算", 4000L, 2, "/pv/generation-estimate", "loadsim/PvGenerationEstimateView", "C", "loadsim:pvestimate:view", "Sunny"));
                grantMenuIfRoleHasAnyRequired(4003L, "loadsim:pvestimate:view", Arrays.asList(2007L, 4000L));
            } else if (applyPlanARestructure) {
                updateMenuParentAndOrderIfPresent(4003L, 4000L, 2, "光伏发电量计算");
            }
            if (!menuExistsInDbIncludingDeleted(40031L)) {
                menuMapper.insert(buildMenu(40031L, "光伏测算执行与保存", 4003L, 1, "", "", "F", "loadsim:pvestimate:edit", "#"));
                grantEditMenuToExistingNonViewerRoles(4003L, 40031L, "loadsim:pvestimate:edit");
            }
            if (!menuExistsInDbIncludingDeleted(40032L)) {
                menuMapper.insert(buildMenu(40032L, "光伏8760结果导出", 4003L, 2, "", "", "F", "loadsim:pvestimate:export", "#"));
                grantMenuIfRoleHasAnyRequired(40032L, "loadsim:pvestimate:export", Arrays.asList(4003L, 20072L));
            }
            if (!menuExistsInDbIncludingDeleted(4001L)) {
                menuMapper.insert(buildMenu(4001L, "光伏出力数据管理", 4000L, 3, "/pv/baseline-data", "loadsim/PvBaselineDataManageView", "C", "loadsim:pvdata:view", "Upload"));
                grantMenuIfRoleHasAnyRequired(4001L, "loadsim:pvdata:view", Arrays.asList(2007L, 2008L));
            } else if (applyPlanARestructure) {
                updateMenuParentAndOrderIfPresent(4001L, 4000L, 3, null);
            }
            if (!menuExistsInDbIncludingDeleted(40011L)) {
                menuMapper.insert(buildMenu(40011L, "光伏数据导入与维护", 4001L, 1, "", "", "F", "loadsim:pvdata:edit", "#"));
                grantEditMenuToExistingNonViewerRoles(4001L, 40011L, "loadsim:pvdata:edit");
            }
            if (!menuExistsInDbIncludingDeleted(40012L)) {
                menuMapper.insert(buildMenu(40012L, "光伏数据删除", 4001L, 2, "", "", "F", "loadsim:pvdata:remove", "#"));
                grantMenuIfRoleHasAnyRequired(40012L, "loadsim:pvdata:remove", Arrays.asList(20022L, 20013L));
            }

            // 节水、照明、其他改造 (7001/7002/7003)
            if (!menuExistsInDbIncludingDeleted(7001L)) {
                menuMapper.insert(buildMenu(7001L, "节水改造计算", 7000L, 3, "/retrofit/water", "loadsim/RetrofitWorkspaceView", "C", "loadsim:retrofit:view", "Pouring"));
                grantMenuIfRoleHasAnyRequired(7001L, "loadsim:retrofit:view", Arrays.asList(2001L, 2007L));
            }
            if (!menuExistsInDbIncludingDeleted(70011L)) {
                menuMapper.insert(buildMenu(70011L, "节水方案保存", 7001L, 1, "", "", "F", "loadsim:retrofit:edit", "#"));
                grantEditMenuToExistingNonViewerRoles(7001L, 70011L, "loadsim:retrofit:edit");
            }
            if (!menuExistsInDbIncludingDeleted(7002L)) {
                menuMapper.insert(buildMenu(7002L, "照明改造计算", 7000L, 4, "/retrofit/lighting", "loadsim/RetrofitWorkspaceView", "C", "loadsim:retrofit:view", "Opportunity"));
                grantMenuIfRoleHasAnyRequired(7002L, "loadsim:retrofit:view", Arrays.asList(2001L, 2007L));
            }
            if (!menuExistsInDbIncludingDeleted(70021L)) {
                menuMapper.insert(buildMenu(70021L, "照明方案保存", 7002L, 1, "", "", "F", "loadsim:retrofit:edit", "#"));
                grantEditMenuToExistingNonViewerRoles(7002L, 70021L, "loadsim:retrofit:edit");
            }
            if (!menuExistsInDbIncludingDeleted(7003L)) {
                menuMapper.insert(buildMenu(7003L, "其他改造计算", 7000L, 5, "/retrofit/other", "loadsim/RetrofitWorkspaceView", "C", "loadsim:retrofit:view", "MagicStick"));
                grantMenuIfRoleHasAnyRequired(7003L, "loadsim:retrofit:view", Arrays.asList(2001L, 2007L));
            }
            if (!menuExistsInDbIncludingDeleted(70031L)) {
                menuMapper.insert(buildMenu(70031L, "其他改造保存", 7003L, 1, "", "", "F", "loadsim:retrofit:edit", "#"));
                grantEditMenuToExistingNonViewerRoles(7003L, 70031L, "loadsim:retrofit:edit");
            }
            // 路灯普查与智慧照明 (7100L / 7101L / 7102L)
            if (!menuExistsInDbIncludingDeleted(7100L)) {
                menuMapper.insert(buildMenu(7100L, "路灯普查与智慧照明", 7000L, 6, "/streetlight-center", null, "M", "", "Sunny"));
                grantMenuIfRoleHasAnyRequired(7100L, "", Arrays.asList(7000L, 7002L, 2001L));
            }
            if (!menuExistsInDbIncludingDeleted(7101L)) {
                menuMapper.insert(buildMenu(7101L, "路灯普查与地图台账", 7100L, 1, "/streetlight/survey-manage", "loadsim/streetlight/StreetlightSurveyManageView", "C", "loadsim:streetlight:view", "MapLocation"));
                grantMenuIfRoleHasAnyRequired(7101L, "loadsim:streetlight:view", Arrays.asList(7002L, 2001L));
            }
            if (!menuExistsInDbIncludingDeleted(71011L)) {
                menuMapper.insert(buildMenu(71011L, "路灯数据编辑纠偏", 7101L, 1, "", "", "F", "loadsim:streetlight:edit", "#"));
                grantEditMenuToExistingNonViewerRoles(7101L, 71011L, "loadsim:streetlight:edit");
            }
            if (!menuExistsInDbIncludingDeleted(71012L)) {
                menuMapper.insert(buildMenu(71012L, "路灯数据审核转正", 7101L, 2, "", "", "F", "loadsim:streetlight:audit", "#"));
            }
            if (!menuExistsInDbIncludingDeleted(71013L)) {
                menuMapper.insert(buildMenu(71013L, "路灯数据删除", 7101L, 3, "", "", "F", "loadsim:streetlight:remove", "#"));
            }
            if (!menuExistsInDbIncludingDeleted(71014L)) {
                menuMapper.insert(buildMenu(71014L, "台账与照片包导出", 7101L, 4, "", "", "F", "loadsim:streetlight:export", "#"));
                grantMenuIfRoleHasAnyRequired(71014L, "loadsim:streetlight:export", Arrays.asList(7101L, 10012L));
            }
            if (!menuExistsInDbIncludingDeleted(71015L)) {
                menuMapper.insert(buildMenu(71015L, "扫码二维码管理", 7101L, 5, "", "", "F", "loadsim:streetlight:share", "#"));
                grantEditMenuToExistingNonViewerRoles(7101L, 71015L, "loadsim:streetlight:share");
            }
            if (!menuExistsInDbIncludingDeleted(7102L)) {
                menuMapper.insert(buildMenu(7102L, "路灯普查统计与功率看板", 7100L, 2, "/streetlight/dashboard", "loadsim/streetlight/StreetlightDashboardView", "C", "loadsim:streetlight:view", "DataBoard"));
                grantMenuIfRoleHasAnyRequired(7102L, "loadsim:streetlight:view", Arrays.asList(7002L, 2001L));
            }

            // 4. 综合仿真与汇总 (8000L)
            if (!menuExistsInDbIncludingDeleted(8000L)) {
                menuMapper.insert(buildMenu(8000L, "综合仿真与汇总", 0L, 4, "/comprehensive-center", null, "M", "", "DataAnalysis"));
                grantMenuIfRoleHasAnyRequired(8000L, "", Arrays.asList(2007L, 2009L, 2000L));
            } else if (applyPlanARestructure) {
                updateMenuParentAndOrderIfPresent(8000L, 0L, 4, "综合仿真与汇总");
            }
            SysMenu pvMenu = menuMapper.selectById(2007L);
            if (pvMenu == null && !menuExistsInDbIncludingDeleted(2007L)) {
                menuMapper.insert(buildMenu(2007L, "源网荷储联合测算", 8000L, 1, "/loadsim/pv-storage", "loadsim/PvStorageCalculation", "C", "loadsim:pvstorage:view", "Odometer"));
                if (!menuExistsInDbIncludingDeleted(20071L)) {
                    menuMapper.insert(buildMenu(20071L, "执行光储仿真测算", 2007L, 1, "", "", "F", "loadsim:pvstorage:exec", "#"));
                }
                if (!menuExistsInDbIncludingDeleted(20072L)) {
                    menuMapper.insert(buildMenu(20072L, "导出光储8760报表", 2007L, 2, "", "", "F", "loadsim:pvstorage:export", "#"));
                }
                grantPvStorageMenusToExistingRoles();
            } else if (pvMenu != null && applyPlanARestructure) {
                updateMenuParentAndOrderIfPresent(2007L, 8000L, 1, "源网荷储联合测算");
            }
            if (!menuExistsInDbIncludingDeleted(2009L)) {
                menuMapper.insert(buildMenu(2009L, "项目综合汇总与总表", 8000L, 2, "/loadsim/tree-summary", "loadsim/ProjectTreeSummaryView", "C", "loadsim:project:summary", "DataAnalysis"));
                grantMenuIfRoleHasAnyRequired(2009L, "loadsim:project:summary", Arrays.asList(2001L, 2007L));
            } else if (applyPlanARestructure) {
                updateMenuParentAndOrderIfPresent(2009L, 8000L, 2, "项目综合汇总与总表");
            }
            if (!menuExistsInDbIncludingDeleted(20091L)) {
                menuMapper.insert(buildMenu(20091L, "导出树级统计总表", 2009L, 1, "", "", "F", "loadsim:project:export", "#"));
                grantMenuIfRoleHasAnyRequired(20091L, "loadsim:project:export", Arrays.asList(20042L, 20072L));
            }

            // 5. 组态画布中心
            if (!menuExistsInDbIncludingDeleted(3000L)) {
                menuMapper.insert(buildMenu(3000L, "组态画布中心", 0L, 5, "/scada-canvas", "loadsim/ScadaCanvasView", "C", "loadsim:scada:view", "Cpu"));
                grantMenuIfRoleHasAnyRequired(3000L, "loadsim:scada:view", Arrays.asList(2001L, 2007L));
            } else if (applyPlanARestructure) {
                updateMenuParentAndOrderIfPresent(3000L, 0L, 5, null);
            }
            if (!menuExistsInDbIncludingDeleted(3001L)) {
                menuMapper.insert(buildMenu(3001L, "组态画布编辑", 3000L, 1, "", "", "F", "loadsim:scada:edit", "#"));
                grantEditMenuToExistingNonViewerRoles(3000L, 3001L, "loadsim:scada:edit");
            }
            if (!menuExistsInDbIncludingDeleted(3002L)) {
                menuMapper.insert(buildMenu(3002L, "组态画布删除", 3000L, 2, "", "", "F", "loadsim:scada:remove", "#"));
            }
            if (!menuExistsInDbIncludingDeleted(3003L)) {
                menuMapper.insert(buildMenu(3003L, "组态图纸与模型导出", 3000L, 3, "", "", "F", "loadsim:scada:export", "#"));
                grantMenuIfRoleHasAnyRequired(3003L, "loadsim:scada:export", Collections.singletonList(3000L));
            }

            // 6. 运维管理 & 7. 系统管理
            if (!menuExistsInDbIncludingDeleted(6000L)) {
                menuMapper.insert(buildMenu(6000L, "运维管理", 0L, 6, "/ops", null, "M", "", "Tools"));
            } else if (applyPlanARestructure) {
                updateMenuParentAndOrderIfPresent(6000L, 0L, 6, "运维管理");
            }
            if (!menuExistsInDbIncludingDeleted(6001L)) {
                menuMapper.insert(buildMenu(6001L, "地图管理", 6000L, 1, "/ops/map-manage", "ops/MapManageView", "C", "ops:map:view", "MapLocation"));
            } else if (applyPlanARestructure) {
                updateMenuParentAndOrderIfPresent(6001L, 6000L, 1, "地图管理");
            }
            if (!menuExistsInDbIncludingDeleted(60011L)) {
                menuMapper.insert(buildMenu(60011L, "地图配置修改", 6001L, 1, "", "", "F", "ops:map:edit", "#"));
            }
            if (!menuExistsInDbIncludingDeleted(6002L)) {
                menuMapper.insert(buildMenu(6002L, "气象参数管理", 6000L, 2, "/ops/weather-param", "ops/WeatherParamManageView", "C", "ops:weather:view", "PartlyCloudy"));
                grantMenuIfRoleHasAnyRequired(6002L, "ops:weather:view", Collections.singletonList(6001L));
            }
            if (!menuExistsInDbIncludingDeleted(60021L)) {
                menuMapper.insert(buildMenu(60021L, "气象参数维护", 6002L, 1, "", "", "F", "ops:weather:edit", "#"));
                grantMenuIfRoleHasAnyRequired(60021L, "ops:weather:edit", Collections.singletonList(60011L));
            }
            if (!menuExistsInDbIncludingDeleted(60022L)) {
                menuMapper.insert(buildMenu(60022L, "气象参数删除", 6002L, 2, "", "", "F", "ops:weather:remove", "#"));
                grantMenuIfRoleHasAnyRequired(60022L, "ops:weather:remove", Collections.singletonList(60011L));
            }
            if (applyPlanARestructure) {
                updateMenuParentAndOrderIfPresent(100L, 0L, 7, null);
            }
            if (!menuExistsInDbIncludingDeleted(1014L)) {
                menuMapper.insert(buildMenu(1014L, "安全策略配置", 101L, 4, "", "", "F", "system:user:policy", "#"));
                grantMenuIfRoleHasAnyRequired(1014L, "system:user:policy", Collections.singletonList(1012L));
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
            operatorRole.setRemark("拥有项目前期收资、电力负荷、热泵/光伏/水/照明改造及综合仿真全部业务权限（不含删除及系统管理）");
            menuService.saveRoleWithMenus(operatorRole, Arrays.asList(
                    900L,
                    1000L, 2001L, 20011L, 20012L, 1001L, 10011L, 10012L, 10014L, 10015L, 2005L, 20051L,
                    2000L, 2002L, 20021L, 2003L, 20031L, 2006L, 20061L, 2004L, 20041L, 20042L,
                    7000L, 5000L, 5004L, 50041L, 50042L, 5003L, 50031L, 5001L, 50011L, 5002L, 50021L,
                    4000L, 2008L, 20081L, 20082L, 4003L, 40031L, 40032L, 4001L, 40011L,
                    7001L, 70011L, 7002L, 70021L, 7003L, 70031L,
                    7100L, 7101L, 71011L, 71014L, 71015L, 7102L,
                    8000L, 2007L, 20071L, 20072L, 2009L, 20091L,
                    3000L, 3001L, 3003L
            ));

            SysRole viewerRole = new SysRole();
            viewerRole.setRoleKey("viewer");
            viewerRole.setRoleName("只读访客");
            viewerRole.setStatus("0");
            viewerRole.setDataScope("1");
            viewerRole.setRemark("仅可查看各项目收资、负荷曲线、改造方案与导出结果表");
            menuService.saveRoleWithMenus(viewerRole, Arrays.asList(
                    900L,
                    1000L, 2001L, 1001L, 10012L, 2005L,
                    2000L, 2002L, 2003L, 2006L, 2004L, 20042L,
                    7000L, 5000L, 5004L, 50042L, 5003L, 5001L, 5002L,
                    4000L, 2008L, 20082L, 4003L, 40032L, 4001L,
                    7001L, 7002L, 7003L,
                    7100L, 7101L, 71014L, 7102L,
                    8000L, 2007L, 20072L, 2009L, 20091L,
                    3000L, 3003L
            ));

            SysRole auditorRole = new SysRole();
            auditorRole.setRoleKey("auditor");
            auditorRole.setRoleName("安全审计员");
            auditorRole.setStatus("0");
            auditorRole.setDataScope("1");
            auditorRole.setRemark("专责审计系统登录日志与操作审计日志（仅查看与导出，不含删除及业务修改）");
            menuService.saveRoleWithMenus(auditorRole, Arrays.asList(
                    100L, 104L, 1042L, 105L, 1052L
            ));
        } else {
            Integer auditorExists = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM sys_role WHERE role_key = 'auditor'", Integer.class);
            if (auditorExists == null || auditorExists == 0) {
                SysRole auditorRole = new SysRole();
                auditorRole.setRoleKey("auditor");
                auditorRole.setRoleName("安全审计员");
                auditorRole.setStatus("0");
                auditorRole.setDataScope("1");
                auditorRole.setRemark("专责审计系统登录日志与操作审计日志（仅查看与导出，不含删除及业务修改）");
                menuService.saveRoleWithMenus(auditorRole, Arrays.asList(
                        100L, 104L, 1042L, 105L, 1052L
                ));
            }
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
                    if (!Arrays.asList(current.split(",")).contains(editPerm)) {
                        r.setPermissions(current.isEmpty() ? editPerm : (current + "," + editPerm));
                        roleMapper.updateById(r);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("为已有非只读角色补充编辑菜单权限时提示: {}", e.getMessage());
        }
    }

    private void grantMenuIfRoleHasAnyRequired(Long newMenuId, String newPerm, List<Long> anyRequiredMenuIds) {
        try {
            List<SysRole> roles = roleMapper.selectList(new LambdaQueryWrapper<>());
            for (SysRole r : roles) {
                if ("admin".equalsIgnoreCase(r.getRoleKey()) || !"0".equals(r.getStatus())) {
                    continue;
                }
                Set<Long> menuIds = menuService.getMenuIdsByRoleId(r.getRoleId());
                if (menuIds.contains(newMenuId)) {
                    continue;
                }
                boolean matches = false;
                for (Long reqId : anyRequiredMenuIds) {
                    if (menuIds.contains(reqId)) {
                        matches = true;
                        break;
                    }
                }
                if (!matches) {
                    continue;
                }
                roleMenuMapper.insert(new SysRoleMenu(r.getRoleId(), newMenuId));
                if (newPerm != null && !newPerm.isEmpty()) {
                    String current = r.getPermissions() != null ? r.getPermissions().trim() : "";
                    if (!Arrays.asList(current.split(",")).contains(newPerm)) {
                        r.setPermissions(current.isEmpty() ? newPerm : (current + "," + newPerm));
                        roleMapper.updateById(r);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("为已有角色补充树级统计权限时提示: {}", e.getMessage());
        }
    }

    private void updateMenuParentAndOrderIfPresent(Long menuId, Long newParentId, int newOrderNum, String newName) {
        try {
            SysMenu menu = menuMapper.selectById(menuId);
            if (menu == null) {
                return;
            }
            boolean changed = false;
            if (!Objects.equals(menu.getParentId(), newParentId)) {
                menu.setParentId(newParentId);
                changed = true;
            }
            if (!Objects.equals(menu.getOrderNum(), newOrderNum)) {
                menu.setOrderNum(newOrderNum);
                changed = true;
            }
            if (newName != null && !newName.isEmpty() && !Objects.equals(menu.getMenuName(), newName)) {
                menu.setMenuName(newName);
                changed = true;
            }
            if (changed) {
                menuMapper.updateById(menu);
            }
        } catch (Exception e) {
            log.warn("更新已有菜单 #{} 层级时提示: {}", menuId, e.getMessage());
        }
    }

    private void retireDeprecatedBuiltinCurveMenu() {
        try {
            Integer cnt = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM sys_menu WHERE menu_id = 4002 AND (path = '/pv/builtin-curves' OR component = 'loadsim/BuiltinCurveConfigView')",
                    Integer.class);
            if (cnt != null && cnt > 0) {
                jdbcTemplate.update("DELETE FROM sys_role_menu WHERE menu_id = 4002");
                jdbcTemplate.update(
                        "DELETE FROM sys_menu WHERE menu_id = 4002 AND (path = '/pv/builtin-curves' OR component = 'loadsim/BuiltinCurveConfigView')");
                log.info("已清理废弃菜单 #4002 (通用基准曲线配置 /pv/builtin-curves)");
            }
        } catch (Exception e) {
            log.warn("清理废弃菜单 #4002 时提示: {}", e.getMessage());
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

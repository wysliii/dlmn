-- ============================================================================
-- 基于 RuoYi-Vue3 的多项目电力负荷汇聚与 8760 小时高级时序模拟系统数据库脚本
-- Database: ry_loadsim (MySQL 8.0+)
-- ============================================================================

CREATE DATABASE IF NOT EXISTS `ry_loadsim` DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE `ry_loadsim`;

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

-- ----------------------------
-- 0. 电力负荷模拟项目主表 (load_project)
-- ----------------------------
DROP TABLE IF EXISTS `load_project`;
CREATE TABLE `load_project` (
  `project_id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '项目ID',
  `parent_id` BIGINT NOT NULL DEFAULT 0 COMMENT '父节点项目ID(0代表顶级根节点)',
  `ancestors` VARCHAR(500) NOT NULL DEFAULT '0' COMMENT '祖级列表(如 0,1,5)',
  `node_type` VARCHAR(16) NOT NULL DEFAULT 'PROJECT' COMMENT '节点类型: GROUP-区域/分组目录, PROJECT-独立测算项目',
  `order_num` INT NOT NULL DEFAULT 0 COMMENT '同级显示排序',
  `project_code` VARCHAR(64) NOT NULL COMMENT '项目编码',
  `project_name` VARCHAR(128) NOT NULL COMMENT '项目名称',
  `region_name` VARCHAR(128) DEFAULT '默认区域' COMMENT '所属园区/台区/地区',
  `province_name` VARCHAR(64) DEFAULT '' COMMENT '所在省份/自治区/直辖市',
  `city_name` VARCHAR(64) DEFAULT '' COMMENT '所在城市/盟市',
  `district_name` VARCHAR(64) DEFAULT '' COMMENT '所在区县/旗',
  `location_address` VARCHAR(255) DEFAULT '' COMMENT '详细地址/地标',
  `longitude` DECIMAL(10, 6) DEFAULT NULL COMMENT '标准WGS-84经度(°E)',
  `latitude` DECIMAL(10, 6) DEFAULT NULL COMMENT '标准WGS-84纬度(°N)',
  `voltage_level` VARCHAR(32) DEFAULT '10kV' COMMENT '电压等级 (如 0.4kV / 10kV / 35kV / 110kV)',
  `default_year` INT NOT NULL DEFAULT 2026 COMMENT '默认模拟年份',
  `scene_type` VARCHAR(32) NOT NULL DEFAULT 'GENERAL' COMMENT '场景画像: GENERAL / OFFICE / SCHOOL / HOSPITAL_24H / NORTH_HEATING / MUNICIPAL_STREETLIGHT',
  `remark` VARCHAR(500) DEFAULT NULL COMMENT '项目说明',
  `create_by` VARCHAR(64) DEFAULT 'admin' COMMENT '创建人',
  `create_time` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `del_token` BIGINT NOT NULL DEFAULT 0 COMMENT '逻辑删除防冲突令牌(0=有效, >0=已删除主键ID)',
  PRIMARY KEY (`project_id`),
  UNIQUE KEY `uk_project_code` (`project_code`, `del_token`),
  KEY `idx_proj_parent` (`parent_id`, `order_num`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='电力负荷模拟项目表';

-- ----------------------------
-- 1. 原始负荷导入批次表 (load_import_batch)
-- ----------------------------
DROP TABLE IF EXISTS `load_import_batch`;
CREATE TABLE `load_import_batch` (
  `batch_id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '导入批次ID',
  `project_id` BIGINT NOT NULL DEFAULT 1 COMMENT '所属项目ID',
  `batch_no` VARCHAR(64) NOT NULL COMMENT '批次流水号',
  `file_name` VARCHAR(255) NOT NULL COMMENT '原始文件名',
  `meter_code` VARCHAR(128) NOT NULL DEFAULT 'DEFAULT_METER' COMMENT '表计编码(同表计同日同时刻去重，不同表计累加)',
  `meter_name` VARCHAR(128) DEFAULT '默认表计' COMMENT '表计/台区标识',
  `granularity_min` INT NOT NULL DEFAULT 60 COMMENT '原始采样粒度(分钟: 15/30/60)',
  `record_count` INT NOT NULL DEFAULT 0 COMMENT '导入记录条数',
  `date_range` VARCHAR(128) DEFAULT NULL COMMENT '涵盖日期范围',
  `remark` VARCHAR(500) DEFAULT NULL COMMENT '备注',
  `create_by` VARCHAR(64) DEFAULT 'admin' COMMENT '创建者',
  `create_time` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '导入时间',
  `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  PRIMARY KEY (`batch_id`),
  KEY `idx_project_id` (`project_id`),
  KEY `idx_batch_no` (`batch_no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='原始负荷曲线导入批次表';

-- ----------------------------
-- 2. 原始24小时电力负荷采样明细表 (load_raw_data)
-- 对应表头: 数据日期,采样方式,时间,总有功功率(kW),总无功功率(kW)
-- ----------------------------
DROP TABLE IF EXISTS `load_raw_data`;
CREATE TABLE `load_raw_data` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `project_id` BIGINT NOT NULL DEFAULT 1 COMMENT '所属项目ID',
  `batch_id` BIGINT NOT NULL COMMENT '所属导入批次ID',
  `meter_code` VARCHAR(128) NOT NULL DEFAULT 'DEFAULT_METER' COMMENT '表计编码',
  `source_file` VARCHAR(255) DEFAULT NULL COMMENT '来源文件名/表计名称',
  `data_date` DATE NOT NULL COMMENT '数据日期 (如 2026-07-21)',
  `sample_mode` VARCHAR(64) NOT NULL DEFAULT '表计采样' COMMENT '采样方式',
  `time_point` CHAR(5) NOT NULL COMMENT '时间点 (00:00 ~ 23:00)',
  `hour_index` TINYINT NOT NULL COMMENT '小时序号 (0 ~ 23)',
  `active_power` DECIMAL(16, 6) NOT NULL COMMENT '总有功功率(kW)',
  `reactive_power` DECIMAL(16, 6) NOT NULL COMMENT '总无功功率(kW)',
  `sample_count` INT NOT NULL DEFAULT 1 COMMENT '该小时内归并的原始采样点数',
  `create_time` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  PRIMARY KEY (`id`),
  KEY `idx_proj_date_hour` (`project_id`, `data_date`, `hour_index`),
  KEY `idx_batch_id` (`batch_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='原始24小时电力负荷采样明细表';

-- ----------------------------
-- 3. 同一时刻累加总负荷表 (load_aggregated_data)
-- ----------------------------
DROP TABLE IF EXISTS `load_aggregated_data`;
CREATE TABLE `load_aggregated_data` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `project_id` BIGINT NOT NULL DEFAULT 1 COMMENT '所属项目ID',
  `data_date` DATE NOT NULL COMMENT '数据日期',
  `sample_mode` VARCHAR(64) NOT NULL DEFAULT '表计采样' COMMENT '采样方式',
  `time_point` CHAR(5) NOT NULL COMMENT '时间点 (00:00 ~ 23:00)',
  `hour_index` TINYINT NOT NULL COMMENT '小时序号 (0 ~ 23)',
  `total_active_power` DECIMAL(16, 6) NOT NULL COMMENT '同一时刻累加总有功功率(kW)',
  `total_reactive_power` DECIMAL(16, 6) NOT NULL COMMENT '同一时刻累加总无功功率(kW)',
  `source_table_count` INT NOT NULL DEFAULT 1 COMMENT '参与相加的表/批次数量',
  `is_complete_day` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '当日是否包含完整24小时(1是 0否)',
  `quality_status` VARCHAR(32) NOT NULL DEFAULT 'NORMAL' COMMENT '数据质量状态: NORMAL-正常, SUSPECT-待核查, ABNORMAL_EXCLUDED-异常剔除, FIXED-已修复',
  `update_time` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `del_token` BIGINT NOT NULL DEFAULT 0 COMMENT '逻辑删除防冲突令牌(0=有效, >0=已删除主键ID)',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_proj_date_hour` (`project_id`, `data_date`, `hour_index`, `del_token`),
  KEY `idx_proj_date` (`project_id`, `data_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='同一时刻累加总用电负荷表';

-- ----------------------------
-- 4. 8760小时模拟任务记录表 (load_sim_task)
-- ----------------------------
DROP TABLE IF EXISTS `load_sim_task`;
CREATE TABLE `load_sim_task` (
  `task_id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '模拟任务ID',
  `project_id` BIGINT NOT NULL DEFAULT 1 COMMENT '所属项目ID',
  `task_name` VARCHAR(128) NOT NULL COMMENT '任务名称',
  `sim_year` INT NOT NULL COMMENT '模拟目标年份 (如 2026)',
  `algorithm_code` VARCHAR(64) NOT NULL DEFAULT 'STL_FOURIER_AR' COMMENT '算法模型: STL_FOURIER_AR / IDW_WEIGHTED / NEAREST_COPY',
  `neighbor_k` INT NOT NULL DEFAULT 3 COMMENT '同月同类型相近参考天数K',
  `ar_rho` DECIMAL(6, 3) NOT NULL DEFAULT 0.550 COMMENT '跨日边界AR(1)平滑衰减系数',
  `noise_sigma` DECIMAL(6, 4) NOT NULL DEFAULT 0.0000 COMMENT '随机扰动强度(0表示确定性输出)',
  `known_days_count` INT NOT NULL DEFAULT 0 COMMENT '实测已有负荷天数',
  `simulated_days_count` INT NOT NULL DEFAULT 0 COMMENT '模拟填充天数',
  `total_hours` INT NOT NULL DEFAULT 8760 COMMENT '生成总小时数(8760)',
  `total_active_energy` DECIMAL(20, 6) DEFAULT 0 COMMENT '全年累计总有功电量(kWh)',
  `peak_active_power` DECIMAL(16, 6) DEFAULT 0 COMMENT '全年最高有功负荷(kW)',
  `create_time` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '生成时间',
  `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  PRIMARY KEY (`task_id`),
  KEY `idx_proj_year` (`project_id`, `sim_year`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='8760小时负荷模拟任务主表';

-- ----------------------------
-- 5. 8760小时全年模拟负荷结果表 (load_simulated_8760)
-- ----------------------------
DROP TABLE IF EXISTS `load_simulated_8760`;
CREATE TABLE `load_simulated_8760` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `project_id` BIGINT NOT NULL DEFAULT 1 COMMENT '所属项目ID',
  `sim_task_id` BIGINT NOT NULL COMMENT '所属模拟任务ID',
  `sim_year` INT NOT NULL COMMENT '模拟年份 (如 2026)',
  `hour_of_year` INT NOT NULL COMMENT '全年小时序号 (1 ~ 8760)',
  `data_date` DATE NOT NULL COMMENT '数据日期',
  `month_num` TINYINT NOT NULL COMMENT '月份 (1 ~ 12)',
  `day_type` VARCHAR(20) NOT NULL COMMENT '日期类型: WORKDAY-工作日, NON_WORKDAY-非工作日',
  `sample_mode` VARCHAR(64) NOT NULL COMMENT '采样方式 (表计采样)',
  `time_point` CHAR(5) NOT NULL COMMENT '时间点 (00:00 ~ 23:00)',
  `hour_index` TINYINT NOT NULL COMMENT '小时序号 (0 ~ 23)',
  `active_power` DECIMAL(16, 6) NOT NULL COMMENT '总有功功率(kW)',
  `reactive_power` DECIMAL(16, 6) NOT NULL COMMENT '总无功功率(kW)',
  `data_source_type` VARCHAR(32) NOT NULL COMMENT '来源分类: ORIGINAL / SAME_MONTH_SIM / ADJACENT_MONTH_FALLBACK',
  `ref_dates` VARCHAR(500) DEFAULT NULL COMMENT '参考相近有负荷日期及权重明细',
  `algorithm_used` VARCHAR(64) DEFAULT NULL COMMENT '使用的具体填充算法标识',
  `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_task_date_hour` (`sim_task_id`, `data_date`, `hour_index`),
  KEY `idx_proj_task_hoy` (`project_id`, `sim_task_id`, `hour_of_year`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='8760小时全年电力负荷总表';

-- ----------------------------
-- 6. 工作日/非工作日节假日日历表 (sys_load_calendar)
-- ----------------------------
DROP TABLE IF EXISTS `sys_load_calendar`;
CREATE TABLE `sys_load_calendar` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `project_id` BIGINT NOT NULL DEFAULT 0 COMMENT '所属项目ID (0=全局基准日历, >0=项目独立覆盖)',
  `cal_date` DATE NOT NULL COMMENT '日期',
  `cal_year` INT NOT NULL COMMENT '年份',
  `cal_month` TINYINT NOT NULL COMMENT '月份 (1~12)',
  `day_of_week` TINYINT NOT NULL COMMENT '星期几 (1=周一 ... 7=周日)',
  `day_type` VARCHAR(20) NOT NULL COMMENT 'WORKDAY-工作日, NON_WORKDAY-非工作日, VACATION-寒暑假/连续停产',
  `holiday_name` VARCHAR(64) DEFAULT NULL COMMENT '节假日或调休说明',
  `update_time` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `del_token` BIGINT NOT NULL DEFAULT 0 COMMENT '逻辑删除防冲突令牌(0=有效, >0=已删除主键ID)',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_cal_proj_date` (`project_id`, `cal_date`, `del_token`),
  KEY `idx_cal_proj_ym_type` (`project_id`, `cal_year`, `cal_month`, `day_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='电力负荷工作日/非工作日历配置表';

-- ----------------------------
-- 7. 若依系统菜单注册 SQL
-- ----------------------------
DROP TABLE IF EXISTS `sys_menu`;
CREATE TABLE IF NOT EXISTS `sys_menu` (
  `menu_id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '菜单ID',
  `menu_name` VARCHAR(50) NOT NULL COMMENT '菜单名称',
  `parent_id` BIGINT DEFAULT 0 COMMENT '父菜单ID',
  `order_num` INT DEFAULT 0 COMMENT '显示顺序',
  `path` VARCHAR(200) DEFAULT '' COMMENT '路由地址',
  `component` VARCHAR(255) DEFAULT NULL COMMENT '组件路径',
  `menu_type` CHAR(1) DEFAULT '' COMMENT '菜单类型（M目录 C菜单 F按钮）',
  `visible` CHAR(1) DEFAULT '0' COMMENT '菜单状态（0显示 1隐藏）',
  `status` CHAR(1) DEFAULT '0' COMMENT '菜单状态（0正常 1停用）',
  `perms` VARCHAR(100) DEFAULT NULL COMMENT '权限标识',
  `icon` VARCHAR(100) DEFAULT '#' COMMENT '菜单图标',
  `remark` VARCHAR(500) DEFAULT '' COMMENT '备注',
  `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  PRIMARY KEY (`menu_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='若依菜单权限表';

INSERT INTO `sys_menu` (`menu_id`, `menu_name`, `parent_id`, `order_num`, `path`, `component`, `menu_type`, `visible`, `status`, `perms`, `icon`, `remark`) VALUES
(900, '全域地图首页', 0, 0, '/home', 'home/HomeView', 'C', '0', '0', 'loadsim:home:view', 'Compass', '全域GIS能源态势与项目地图首页'),
(100, '系统管理', 0, 7, '/system', NULL, 'M', '0', '0', '', 'Setting', '系统用户、角色与菜单权限管理'),
(101, '用户管理', 100, 1, '/system/user', 'system/UserManageView', 'C', '0', '0', 'system:user:list', 'User', '用户账号与角色分配'),
(102, '角色管理', 100, 2, '/system/role', 'system/RoleManageView', 'C', '0', '0', 'system:role:list', 'UserFilled', '角色创建与菜单权限树分配'),
(103, '菜单管理', 100, 3, '/system/menu', 'system/MenuManageView', 'C', '0', '0', 'system:menu:list', 'Menu', '系统菜单与按钮权限标识配置'),
(104, '登录日志', 100, 4, '/system/loginlog', 'system/LoginLogView', 'C', '0', '0', 'system:loginlog:list', 'Key', '系统登录/退出审计日志与防爆破解锁'),
(105, '操作日志', 100, 5, '/system/operlog', 'system/OperLogView', 'C', '0', '0', 'system:operlog:list', 'Tickets', '系统操作行为审计、参数溯源与异常追踪'),
(1011, '用户新增', 101, 1, '', '', 'F', '0', '0', 'system:user:add', '#', ''),
(1012, '用户修改', 101, 2, '', '', 'F', '0', '0', 'system:user:edit', '#', ''),
(1013, '用户删除', 101, 3, '', '', 'F', '0', '0', 'system:user:remove', '#', ''),
(1014, '安全策略配置', 101, 4, '', '', 'F', '0', '0', 'system:user:policy', '#', '修改登录防爆破与密码安全策略'),
(1021, '角色新增/修改', 102, 1, '', '', 'F', '0', '0', 'system:role:edit', '#', ''),
(1022, '角色删除', 102, 2, '', '', 'F', '0', '0', 'system:role:remove', '#', ''),
(1031, '菜单新增/修改', 103, 1, '', '', 'F', '0', '0', 'system:menu:edit', '#', ''),
(1032, '菜单删除', 103, 2, '', '', 'F', '0', '0', 'system:menu:remove', '#', ''),
(1041, '登录日志删除', 104, 1, '', '', 'F', '0', '0', 'system:loginlog:remove', '#', ''),
(1042, '登录日志导出', 104, 2, '', '', 'F', '0', '0', 'system:loginlog:export', '#', ''),
(1043, '账号安全解锁', 104, 3, '', '', 'F', '0', '0', 'system:loginlog:unlock', '#', ''),
(1051, '操作日志删除', 105, 1, '', '', 'F', '0', '0', 'system:operlog:remove', '#', ''),
(1052, '操作日志导出', 105, 2, '', '', 'F', '0', '0', 'system:operlog:export', '#', ''),

(1000, '项目与前期管理', 0, 1, '/project-center', NULL, 'M', '0', '0', '', 'FolderOpened', '项目立项、前期收资与日历管理'),
(2001, '项目树形管理', 1000, 1, '/loadsim/project-manage', 'loadsim/ProjectManageView', 'C', '0', '0', 'loadsim:project:list', 'FolderOpened', '树形多项目层级创建、分组调整与切换管理'),
(20011, '项目新增', 2001, 1, '', '', 'F', '0', '0', 'loadsim:project:add', '#', ''),
(20012, '项目修改', 2001, 2, '', '', 'F', '0', '0', 'loadsim:project:edit', '#', ''),
(20013, '项目删除', 2001, 3, '', '', 'F', '0', '0', 'loadsim:project:remove', '#', ''),
(1001, '项目收资情况表', 1000, 2, '/project/survey', 'loadsim/ProjectSurveyView', 'C', '0', '0', 'loadsim:survey:view', 'DocumentChecked', '学校/医院/机关能源费用托管项目调研收资表'),
(10011, '收资表编辑保存', 1001, 1, '', '', 'F', '0', '0', 'loadsim:survey:edit', '#', ''),
(10012, '收资表导入导出', 1001, 2, '', '', 'F', '0', '0', 'loadsim:survey:export', '#', ''),
(10013, '收资附件删除', 1001, 3, '', '', 'F', '0', '0', 'loadsim:survey:remove', '#', ''),
(10014, '收资外链分享', 1001, 4, '', '', 'F', '0', '0', 'loadsim:survey:share', '#', ''),
(10015, '收资AI智能抽取', 1001, 5, '', '', 'F', '0', '0', 'loadsim:survey:ai', '#', ''),
(2005, '工作日历与节假日', 1000, 3, '/loadsim/calendar-config', 'loadsim/CalendarConfigView', 'C', '0', '0', 'loadsim:calendar:list', 'Calendar', '工作日/非工作日历与寒暑假维护'),
(20051, '修改工作日历', 2005, 1, '', '', 'F', '0', '0', 'loadsim:calendar:edit', '#', ''),

(2000, '电力负荷分析', 0, 2, '/loadsim', NULL, 'M', '0', '0', '', 'DataLine', '电力负荷聚合、质量核查与8760小时模拟'),
(2002, '电力负荷数据管理', 2000, 1, '/loadsim/raw-import', 'loadsim/RawImportView', 'C', '0', '0', 'loadsim:raw:list', 'Upload', '按项目导入多表24小时负荷'),
(20021, '原始负荷导入', 2002, 1, '', '', 'F', '0', '0', 'loadsim:raw:import', '#', ''),
(20022, '原始批次删除', 2002, 2, '', '', 'F', '0', '0', 'loadsim:raw:remove', '#', ''),
(2003, '同一时刻负荷累加', 2000, 2, '/loadsim/aggregation', 'loadsim/AggregationView', 'C', '0', '0', 'loadsim:agg:list', 'Histogram', '按项目同一时刻有功/无功累加汇总'),
(20031, '执行同一时刻累加', 2003, 1, '', '', 'F', '0', '0', 'loadsim:agg:exec', '#', ''),
(2006, '数据质量检查', 2000, 3, '/loadsim/data-quality', 'loadsim/DataQualityView', 'C', '0', '0', 'loadsim:quality:list', 'WarnTriangleFilled', '负荷异常日检测、寒暑假识别与人工处置'),
(20061, '异常处理', 2006, 1, '', '', 'F', '0', '0', 'loadsim:quality:handle', '#', ''),
(2004, '8760小时时序模拟', 2000, 4, '/loadsim/simulation-8760', 'loadsim/Simulation8760View', 'C', '0', '0', 'loadsim:sim:list', 'TrendCharts', '按项目全年8760小时模拟与标准5列导出'),
(20041, '执行8760模拟', 2004, 1, '', '', 'F', '0', '0', 'loadsim:sim:exec', '#', ''),
(20042, '导出8760负荷表', 2004, 2, '', '', 'F', '0', '0', 'loadsim:sim:export', '#', ''),

(7000, '专项改造计算', 0, 3, '/retrofit-center', NULL, 'M', '0', '0', '', 'Operation', '热泵、光伏、节水、照明与其他专项改造计算'),
(5000, '供暖与热泵改造', 7000, 1, '/heatpump-center', NULL, 'M', '0', '0', '', 'Odometer', '供暖设计热负荷计算、热泵选型、负荷数据管理与策略测算'),
(5004, '供暖设计热负荷计算', 5000, 1, '/heatpump/heat-load', 'loadsim/heatload/HeatLoadCalcView', 'C', '0', '0', 'loadsim:heatload:view', 'HotWater', 'GB 50736-2012 方案阶段峰值设计热负荷与热指标计算'),
(50041, '热负荷导入与保存', 5004, 1, '', '', 'F', '0', '0', 'loadsim:heatload:edit', '#', ''),
(50042, '热负荷报告导出', 5004, 2, '', '', 'F', '0', '0', 'loadsim:heatload:export', '#', ''),
(5003, '热泵选型与改造计算', 5000, 2, '/retrofit/heatpump-calc', 'loadsim/RetrofitWorkspaceView', 'C', '0', '0', 'loadsim:retrofit:view', 'Cpu', '热泵负荷初判、主机选型与节能经济性对比'),
(50031, '热泵选型保存', 5003, 1, '', '', 'F', '0', '0', 'loadsim:retrofit:edit', '#', ''),
(5001, '热泵负荷数据管理', 5000, 3, '/heatpump/data-manage', 'loadsim/HeatPumpDataManageView', 'C', '0', '0', 'loadsim:heatpump:view', 'Upload', '热泵负荷时序数据集管理'),
(50011, '热泵数据导入与维护', 5001, 1, '', '', 'F', '0', '0', 'loadsim:heatpump:edit', '#', ''),
(50012, '热泵数据删除', 5001, 2, '', '', 'F', '0', '0', 'loadsim:heatpump:remove', '#', ''),
(5002, '热泵策略与电费测算', 5000, 4, '/heatpump/strategy-calc', 'loadsim/HeatPumpStrategyView', 'C', '0', '0', 'loadsim:heatpump:view', 'SetUp', '热泵12时段运行策略与全年电费测算'),
(50021, '热泵策略保存与测算', 5002, 1, '', '', 'F', '0', '0', 'loadsim:heatpump:edit', '#', ''),
(4000, '光伏改造', 7000, 2, '/pv-center', NULL, 'M', '0', '0', '', 'Sunny', '屋面光伏排布评估、发电量计算与出力数据管理'),
(2008, '屋面光伏排布评估', 4000, 1, '/loadsim/rooftop-pv', 'loadsim/RooftopPvEvaluationView', 'C', '0', '0', 'loadsim:rooftop:view', 'Grid', '混凝土平屋面光伏排布与消纳容量评估'),
(20081, '屋面评估保存', 2008, 1, '', '', 'F', '0', '0', 'loadsim:rooftop:edit', '#', ''),
(20082, '屋面CAD图纸导出', 2008, 2, '', '', 'F', '0', '0', 'loadsim:rooftop:export', '#', ''),
(4003, '光伏发电量计算', 4000, 2, '/pv/generation-estimate', 'loadsim/PvGenerationEstimateView', 'C', '0', '0', 'loadsim:pvestimate:view', 'Sunny', '基于pvlib的8760小时光伏发电量计算'),
(40031, '光伏测算执行与保存', 4003, 1, '', '', 'F', '0', '0', 'loadsim:pvestimate:edit', '#', ''),
(40032, '光伏8760结果导出', 4003, 2, '', '', 'F', '0', '0', 'loadsim:pvestimate:export', '#', ''),
(4001, '光伏出力数据管理', 4000, 3, '/pv/baseline-data', 'loadsim/PvBaselineDataManageView', 'C', '0', '0', 'loadsim:pvdata:view', 'Upload', '光伏基准出力时序数据管理'),
(40011, '光伏数据导入与维护', 4001, 1, '', '', 'F', '0', '0', 'loadsim:pvdata:edit', '#', ''),
(40012, '光伏数据删除', 4001, 2, '', '', 'F', '0', '0', 'loadsim:pvdata:remove', '#', ''),
(7001, '节水改造计算', 7000, 3, '/retrofit/water', 'loadsim/RetrofitWorkspaceView', 'C', '0', '0', 'loadsim:retrofit:view', 'Pouring', '节水器具、管网漏损与中水回用改造计算'),
(70011, '节水方案保存', 7001, 1, '', '', 'F', '0', '0', 'loadsim:retrofit:edit', '#', ''),
(7002, '照明改造计算', 7000, 4, '/retrofit/lighting', 'loadsim/RetrofitWorkspaceView', 'C', '0', '0', 'loadsim:retrofit:view', 'Opportunity', '分区域老旧灯具替换与智能照明节电计算'),
(70021, '照明方案保存', 7002, 1, '', '', 'F', '0', '0', 'loadsim:retrofit:edit', '#', ''),
(7003, '其他改造计算', 7000, 5, '/retrofit/other', 'loadsim/RetrofitWorkspaceView', 'C', '0', '0', 'loadsim:retrofit:view', 'MagicStick', '空调群控、围护保温、分项计量等其他改造计算'),
(70031, '其他改造保存', 7003, 1, '', '', 'F', '0', '0', 'loadsim:retrofit:edit', '#', ''),
(7100, '路灯普查与智慧照明', 7000, 6, '/streetlight-center', NULL, 'M', '0', '0', '', 'Sunny', '市政路灯前期普查建档与二期智慧照明运维'),
(7101, '路灯普查与地图台账', 7100, 1, '/streetlight/survey-manage', 'loadsim/streetlight/StreetlightSurveyManageView', 'C', '0', '0', 'loadsim:streetlight:view', 'MapLocation', '配电箱/路段/灯杆台账、地图批量纠偏、审核与微信扫码发码'),
(71011, '路灯数据编辑纠偏', 7101, 1, '', '', 'F', '0', '0', 'loadsim:streetlight:edit', '#', ''),
(71012, '路灯数据审核转正', 7101, 2, '', '', 'F', '0', '0', 'loadsim:streetlight:audit', '#', ''),
(71013, '路灯数据删除', 7101, 3, '', '', 'F', '0', '0', 'loadsim:streetlight:remove', '#', ''),
(71014, '台账与照片包导出', 7101, 4, '', '', 'F', '0', '0', 'loadsim:streetlight:export', '#', ''),
(71015, '扫码二维码管理', 7101, 5, '', '', 'F', '0', '0', 'loadsim:streetlight:share', '#', ''),
(7102, '路灯普查统计与功率看板', 7100, 2, '/streetlight/dashboard', 'loadsim/streetlight/StreetlightDashboardView', 'C', '0', '0', 'loadsim:streetlight:view', 'DataBoard', '单项目及分组汇总统计、真实功率、故障清单与对账预警'),

(8000, '综合仿真与汇总', 0, 4, '/comprehensive-center', NULL, 'M', '0', '0', '', 'DataAnalysis', '源网荷储联合测算与项目综合汇总总表'),
(2007, '源网荷储联合测算', 8000, 1, '/loadsim/pv-storage', 'loadsim/PvStorageCalculation', 'C', '0', '0', 'loadsim:pvstorage:view', 'Odometer', '光储荷8760小时联合仿真与全年节假日收益外推'),
(20071, '执行光储仿真测算', 2007, 1, '', '', 'F', '0', '0', 'loadsim:pvstorage:exec', '#', ''),
(20072, '导出光储8760报表', 2007, 2, '', '', 'F', '0', '0', 'loadsim:pvstorage:export', '#', ''),
(2009, '项目综合汇总与总表', 8000, 2, '/loadsim/tree-summary', 'loadsim/ProjectTreeSummaryView', 'C', '0', '0', 'loadsim:project:summary', 'DataAnalysis', '树形项目节点综合测算汇总与总表导出'),
(20091, '导出树级统计总表', 2009, 1, '', '', 'F', '0', '0', 'loadsim:project:export', '#', ''),

(3000, '组态画布中心', 0, 5, '/scada-canvas', 'loadsim/ScadaCanvasView', 'C', '0', '0', 'loadsim:scada:view', 'Cpu', '源网荷储与热泵组态画布编辑、运行展示及SVG导出'),
(3001, '组态画布编辑', 3000, 1, '', '', 'F', '0', '0', 'loadsim:scada:edit', '#', ''),
(3002, '组态画布删除', 3000, 2, '', '', 'F', '0', '0', 'loadsim:scada:remove', '#', ''),
(3003, '组态图纸与模型导出', 3000, 3, '', '', 'F', '0', '0', 'loadsim:scada:export', '#', ''),
(6000, '运维管理', 0, 6, '/ops', NULL, 'M', '0', '0', '', 'Tools', '运维配置与基础能力管理'),
(6001, '地图管理', 6000, 1, '/ops/map-manage', 'ops/MapManageView', 'C', '0', '0', 'ops:map:view', 'MapLocation', '高德地图 Key 与安全密钥配置化管理'),
(60011, '地图配置修改', 6001, 1, '', '', 'F', '0', '0', 'ops:map:edit', '#', '保存、启用/停用或清空高德地图配置'),
(6002, '气象参数管理', 6000, 2, '/ops/weather-param', 'ops/WeatherParamManageView', 'C', '0', '0', 'ops:weather:view', 'PartlyCloudy', 'GB 50736-2012 室外空气计算参数与城市气象台站库管理'),
(60021, '气象参数维护', 6002, 1, '', '', 'F', '0', '0', 'ops:weather:edit', '#', '新增、修改、启停或恢复 GB 50736 规范气象参数'),
(60022, '气象参数删除', 6002, 2, '', '', 'F', '0', '0', 'ops:weather:remove', '#', '删除气象参数条目');

-- ----------------------------
-- 7.1 数据质量异常问题表 (load_quality_issue)
-- ----------------------------
DROP TABLE IF EXISTS `load_quality_issue`;
CREATE TABLE `load_quality_issue` (
  `issue_id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '异常记录ID',
  `project_id` BIGINT NOT NULL COMMENT '所属项目ID',
  `data_date` DATE DEFAULT NULL COMMENT '异常日期(项目级汇总告警可为空)',
  `rule_code` VARCHAR(64) NOT NULL COMMENT '规则编码',
  `severity` VARCHAR(16) NOT NULL DEFAULT 'MEDIUM' COMMENT '严重程度: HIGH / MEDIUM / INFO',
  `status` VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT '处置状态: PENDING / AUTO_EXCLUDED / KEPT / EXCLUDED / FIXED',
  `summary` VARCHAR(1000) NOT NULL COMMENT '异常说明',
  `day_avg_power` DECIMAL(16, 6) DEFAULT NULL COMMENT '白天(08:00-17:00)平均有功功率(kW)',
  `night_avg_power` DECIMAL(16, 6) DEFAULT NULL COMMENT '夜间(00:00-05:00)平均有功功率(kW)',
  `daily_energy` DECIMAL(20, 6) DEFAULT NULL COMMENT '当日总电量(kWh)',
  `handle_action` VARCHAR(32) DEFAULT NULL COMMENT '处置动作: KEEP / EXCLUDE / FIX_BY_TYPICAL / MARK_VACATION',
  `handle_by` VARCHAR(64) DEFAULT NULL COMMENT '处置人',
  `handle_time` DATETIME DEFAULT NULL COMMENT '处置时间',
  `create_time` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '检出时间',
  `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  PRIMARY KEY (`issue_id`),
  KEY `idx_qual_proj_date` (`project_id`, `data_date`),
  KEY `idx_qual_proj_status` (`project_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='负荷数据质量异常记录表';

-- ----------------------------
-- 8. 蒙科能碳系统用户表 (sys_user)、角色表 (sys_role) 与菜单关联表
-- ----------------------------
DROP TABLE IF EXISTS `sys_user`;
CREATE TABLE `sys_user` (
  `user_id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '用户ID',
  `username` VARCHAR(64) NOT NULL COMMENT '登录账号',
  `nick_name` VARCHAR(64) NOT NULL COMMENT '用户昵称',
  `password` VARCHAR(200) NOT NULL COMMENT 'BCrypt加密密码',
  `status` CHAR(1) NOT NULL DEFAULT '0' COMMENT '账号状态 (0正常 1停用)',
  `data_scope` CHAR(1) NOT NULL DEFAULT '0' COMMENT '项目数据权限范围(0继承角色 1全部 2指定项目/子项目 3仅本人创建)',
  `pwd_ver` BIGINT NOT NULL DEFAULT 0 COMMENT '密码安全版本号(修改或重置密码后自增，使旧Token立即失效)',
  `department` VARCHAR(128) DEFAULT '' COMMENT '所属部门',
  `post_name` VARCHAR(64) DEFAULT '' COMMENT '岗位/职务',
  `phone` VARCHAR(32) DEFAULT '' COMMENT '联系电话',
  `email` VARCHAR(128) DEFAULT '' COMMENT '电子邮箱',
  `login_fail_count` INT NOT NULL DEFAULT 0 COMMENT '连续登录失败次数',
  `locked_flag` INT NOT NULL DEFAULT 0 COMMENT '锁定状态(0未锁定 1定时锁定 2永久/手动锁定)',
  `lock_until` DATETIME DEFAULT NULL COMMENT '定时锁定截止时间',
  `lock_reason` VARCHAR(255) DEFAULT '' COMMENT '账号锁定原因',
  `last_login_time` DATETIME DEFAULT NULL COMMENT '最后登录时间',
  `last_login_ip` VARCHAR(128) DEFAULT '' COMMENT '最后登录IP',
  `pwd_update_time` DATETIME DEFAULT NULL COMMENT '密码最后修改时间',
  `must_change_pwd` INT NOT NULL DEFAULT 0 COMMENT '是否强制下次登录修改密码(0否 1是)',
  `account_expire_time` DATETIME DEFAULT NULL COMMENT '账号有效期截止时间(NULL为永久有效)',
  `create_by` VARCHAR(64) DEFAULT 'admin' COMMENT '创建人',
  `update_by` VARCHAR(64) DEFAULT '' COMMENT '更新人',
  `update_time` DATETIME DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark` VARCHAR(500) DEFAULT NULL COMMENT '备注',
  `create_time` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `del_token` BIGINT NOT NULL DEFAULT 0 COMMENT '逻辑删除防冲突令牌(0=有效, >0=已删除主键ID)',
  PRIMARY KEY (`user_id`),
  UNIQUE KEY `uk_username` (`username`, `del_token`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统用户信息表';

DROP TABLE IF EXISTS `sys_role`;
CREATE TABLE `sys_role` (
  `role_id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '角色ID',
  `role_key` VARCHAR(64) NOT NULL COMMENT '角色权限字符串 (admin / operator / viewer)',
  `role_name` VARCHAR(64) NOT NULL COMMENT '角色名称',
  `permissions` VARCHAR(4000) NOT NULL DEFAULT '' COMMENT '权限标识缓存',
  `status` CHAR(1) NOT NULL DEFAULT '0' COMMENT '状态 (0正常 1停用)',
  `data_scope` CHAR(1) NOT NULL DEFAULT '1' COMMENT '项目数据权限范围(1全部 2指定项目/子项目 3仅本人创建)',
  `remark` VARCHAR(500) DEFAULT NULL COMMENT '备注',
  `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `del_token` BIGINT NOT NULL DEFAULT 0 COMMENT '逻辑删除防冲突令牌(0=有效, >0=已删除主键ID)',
  PRIMARY KEY (`role_id`),
  UNIQUE KEY `uk_role_key` (`role_key`, `del_token`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统角色权限表';

DROP TABLE IF EXISTS `sys_user_role`;
CREATE TABLE `sys_user_role` (
  `user_id` BIGINT NOT NULL COMMENT '用户ID',
  `role_id` BIGINT NOT NULL COMMENT '角色ID',
  PRIMARY KEY (`user_id`, `role_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户与角色关联表';

DROP TABLE IF EXISTS `sys_role_menu`;
CREATE TABLE `sys_role_menu` (
  `role_id` BIGINT NOT NULL COMMENT '角色ID',
  `menu_id` BIGINT NOT NULL COMMENT '菜单ID',
  PRIMARY KEY (`role_id`, `menu_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='角色与菜单权限关联表';

DROP TABLE IF EXISTS `sys_role_project`;
CREATE TABLE `sys_role_project` (
  `role_id` BIGINT NOT NULL COMMENT '角色ID',
  `project_id` BIGINT NOT NULL COMMENT '授权项目或分组ID',
  PRIMARY KEY (`role_id`, `project_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='角色与项目数据权限关联表';

DROP TABLE IF EXISTS `sys_user_project`;
CREATE TABLE `sys_user_project` (
  `user_id` BIGINT NOT NULL COMMENT '用户ID',
  `project_id` BIGINT NOT NULL COMMENT '授权项目或分组ID',
  PRIMARY KEY (`user_id`, `project_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户与单个子项目数据权限关联表';

-- ----------------------------
-- 8. 手动录入单日24点负荷数据表 (manual_day_data)
-- ----------------------------
DROP TABLE IF EXISTS `manual_day_data`;
CREATE TABLE `manual_day_data` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `project_id` BIGINT NOT NULL DEFAULT 1 COMMENT '所属项目ID',
  `data_date` DATE NOT NULL COMMENT '数据日期',
  `hourly_values` TEXT NOT NULL COMMENT '24小时有功负荷值(逗号分隔)',
  `remark` VARCHAR(500) DEFAULT NULL COMMENT '备注',
  `create_time` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `del_token` BIGINT NOT NULL DEFAULT 0 COMMENT '逻辑删除防冲突令牌(0=有效, >0=已删除主键ID)',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_manual_proj_date` (`project_id`, `data_date`, `del_token`),
  KEY `idx_manual_proj` (`project_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='手动录入单日24小时负荷数据表';

-- ----------------------------
-- 9. 项目级模块配置与测算结果持久化表 (load_project_module_config)
-- ----------------------------
DROP TABLE IF EXISTS `load_project_module_config`;
CREATE TABLE `load_project_module_config` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `project_id` BIGINT NOT NULL DEFAULT 1 COMMENT '所属项目ID',
  `module_key` VARCHAR(64) NOT NULL COMMENT '模块标识 (ROOFTOP_PV / PV_STORAGE 等)',
  `config_json` LONGTEXT NOT NULL COMMENT '模块配置参数 JSON',
  `result_json` LONGTEXT DEFAULT NULL COMMENT '最近一次测算结果 JSON',
  `stale_flag` INT NOT NULL DEFAULT 0 COMMENT '过期失效标志(0最新有效 1上游变更待重算)',
  `stale_reason` VARCHAR(255) DEFAULT NULL COMMENT '过期失效原因说明',
  `update_by` VARCHAR(64) DEFAULT 'admin' COMMENT '更新人',
  `update_time` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `del_token` BIGINT NOT NULL DEFAULT 0 COMMENT '逻辑删除防冲突令牌(0=有效, >0=已删除主键ID)',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_proj_module_cfg` (`project_id`, `module_key`, `del_token`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目级模块配置与测算结果表';

-- ----------------------------
-- 9.1 分类保存时序负荷与出力数据集表 (load_categorized_dataset)
-- ----------------------------
DROP TABLE IF EXISTS `load_categorized_dataset`;
CREATE TABLE `load_categorized_dataset` (
  `dataset_id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '数据集主键ID',
  `project_id` BIGINT NOT NULL DEFAULT 1 COMMENT '所属项目ID',
  `category` VARCHAR(32) NOT NULL COMMENT '数据分类: ELECTRIC_BASE / ELECTRIC_EXT / HEAT_PUMP_LOAD / PV_BASELINE',
  `dataset_name` VARCHAR(128) NOT NULL COMMENT '数据集名称',
  `file_name` VARCHAR(255) DEFAULT NULL COMMENT '原始文件名',
  `unit` VARCHAR(16) NOT NULL DEFAULT 'kW' COMMENT '功率单位: kW 或 W',
  `scale_factor` DECIMAL(12, 6) NOT NULL DEFAULT 1.000000 COMMENT '缩放系数',
  `reference_cap_kw` DECIMAL(12, 2) DEFAULT NULL COMMENT '光伏基准对应参考装机容量(kWp)',
  `point_count` INT NOT NULL DEFAULT 0 COMMENT '时序点数(24 / 样本日 / 8760)',
  `series_mode` VARCHAR(32) NOT NULL DEFAULT 'FULL_8760' COMMENT '序列模式: TYPICAL_24H / SAMPLE_DAYS / FULL_8760',
  `total_energy_kwh` DECIMAL(20, 4) DEFAULT 0 COMMENT '折算全年总电量(kWh)',
  `peak_power_kw` DECIMAL(16, 4) DEFAULT 0 COMMENT '峰值功率(kW)',
  `timestamps_json` LONGTEXT DEFAULT NULL COMMENT '时间戳列表JSON',
  `series_json` LONGTEXT NOT NULL COMMENT '数值序列JSON',
  `is_default` INT NOT NULL DEFAULT 1 COMMENT '是否当前项目该分类默认激活(1=默认, 0=备选)',
  `remark` VARCHAR(500) DEFAULT NULL COMMENT '备注说明',
  `create_by` VARCHAR(64) DEFAULT 'admin' COMMENT '创建人',
  `create_time` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志(0=正常, 2=已删除)',
  PRIMARY KEY (`dataset_id`),
  KEY `idx_cat_ds_proj_cat` (`project_id`, `category`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='分类保存时序负荷与出力数据集表';

-- ----------------------------
-- 10. 系统访问(登录/退出)审计日志表 (sys_logininfor)
-- ----------------------------
DROP TABLE IF EXISTS `sys_logininfor`;
CREATE TABLE `sys_logininfor` (
  `info_id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '访问ID',
  `user_name` VARCHAR(64) NOT NULL DEFAULT '' COMMENT '用户账号',
  `nick_name` VARCHAR(64) DEFAULT '' COMMENT '用户昵称',
  `role_key` VARCHAR(64) DEFAULT '' COMMENT '角色标识',
  `ipaddr` VARCHAR(128) DEFAULT '' COMMENT '登录IP地址',
  `login_location` VARCHAR(255) DEFAULT '' COMMENT '登录地点',
  `browser` VARCHAR(128) DEFAULT '' COMMENT '浏览器类型',
  `os` VARCHAR(128) DEFAULT '' COMMENT '操作系统',
  `user_agent` VARCHAR(512) DEFAULT '' COMMENT '原始User-Agent',
  `login_type` VARCHAR(32) NOT NULL DEFAULT 'LOGIN' COMMENT '事件类型(LOGIN登录/LOGOUT退出)',
  `status` CHAR(1) NOT NULL DEFAULT '0' COMMENT '登录状态(0成功 1失败)',
  `msg` VARCHAR(500) DEFAULT '' COMMENT '提示消息',
  `login_time` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '访问时间',
  `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  PRIMARY KEY (`info_id`),
  KEY `idx_login_user_time` (`user_name`, `login_time`),
  KEY `idx_login_status_time` (`status`, `login_time`),
  KEY `idx_login_time` (`login_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统访问(登录/退出)审计日志表';

-- ----------------------------
-- 11. 系统操作审计日志表 (sys_oper_log)
-- ----------------------------
DROP TABLE IF EXISTS `sys_oper_log`;
CREATE TABLE `sys_oper_log` (
  `oper_id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '日志主键',
  `title` VARCHAR(64) NOT NULL DEFAULT '' COMMENT '模块标题',
  `business_type` INT NOT NULL DEFAULT 0 COMMENT '业务类型(0其它 1新增 2修改 3删除 4授权 5导出 6导入 7执行计算 8清空重置)',
  `method` VARCHAR(200) DEFAULT '' COMMENT '方法名称',
  `request_method` VARCHAR(16) DEFAULT '' COMMENT '请求方式',
  `operator_type` INT NOT NULL DEFAULT 1 COMMENT '操作类别(0其它 1后台用户 2手机端用户)',
  `oper_name` VARCHAR(64) DEFAULT '' COMMENT '操作人员账号',
  `oper_nick_name` VARCHAR(64) DEFAULT '' COMMENT '操作人员昵称',
  `role_key` VARCHAR(64) DEFAULT '' COMMENT '角色标识',
  `project_id` BIGINT DEFAULT NULL COMMENT '关联项目ID',
  `project_name` VARCHAR(128) DEFAULT NULL COMMENT '关联项目名称快照',
  `oper_url` VARCHAR(255) DEFAULT '' COMMENT '请求URL',
  `oper_ip` VARCHAR(128) DEFAULT '' COMMENT '主机地址',
  `oper_location` VARCHAR(255) DEFAULT '' COMMENT '操作地点',
  `browser` VARCHAR(128) DEFAULT '' COMMENT '浏览器类型',
  `os` VARCHAR(128) DEFAULT '' COMMENT '操作系统',
  `oper_param` LONGTEXT DEFAULT NULL COMMENT '请求参数',
  `json_result` LONGTEXT DEFAULT NULL COMMENT '返回结果',
  `status` INT NOT NULL DEFAULT 0 COMMENT '操作状态(0正常 1异常)',
  `error_msg` VARCHAR(2000) DEFAULT '' COMMENT '错误消息',
  `oper_time` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '操作时间',
  `cost_time` BIGINT NOT NULL DEFAULT 0 COMMENT '消耗时间(毫秒)',
  `record_hash` VARCHAR(64) DEFAULT NULL COMMENT 'SHA-256防篡改完整性摘要',
  `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  PRIMARY KEY (`oper_id`),
  KEY `idx_oper_name_time` (`oper_name`, `oper_time`),
  KEY `idx_oper_proj_time` (`project_id`, `oper_time`),
  KEY `idx_oper_btype_time` (`business_type`, `oper_time`),
  KEY `idx_oper_time` (`oper_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统操作审计日志表';

-- ----------------------------
-- 12. 中国区本地典型气象年(TMY)网格索引表 (weather_grid_index)
-- ----------------------------
DROP TABLE IF EXISTS `weather_grid_index`;
CREATE TABLE `weather_grid_index` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `region_code` VARCHAR(16) NOT NULL COMMENT '中国行政区划代码(GB/T 2260 6位代码或自定义网格编码，如 310100)',
  `province` VARCHAR(64) NOT NULL COMMENT '省份/直辖市/自治区名称',
  `city` VARCHAR(64) NOT NULL COMMENT '地级市/区县名称',
  `lat` DECIMAL(9, 6) NOT NULL COMMENT '气象网格中心纬度(WGS-84)',
  `lon` DECIMAL(9, 6) NOT NULL COMMENT '气象网格中心经度(WGS-84)',
  `altitude` DECIMAL(8, 2) NOT NULL DEFAULT 0.00 COMMENT '网格点海拔高度(m)',
  `data_source` VARCHAR(32) NOT NULL COMMENT '数据源: NSRDB / PVGIS',
  `file_path` VARCHAR(512) NOT NULL COMMENT '本地/共享挂载卷标准8760小时CSV路径(如 /data/weather/310100_31.2304_121.4737.csv)',
  `row_count` INT NOT NULL DEFAULT 8760 COMMENT '标准气象记录行数(必须为8760)',
  `checksum_sha256` CHAR(64) DEFAULT NULL COMMENT 'CSV文件SHA-256校验和',
  `status` VARCHAR(16) NOT NULL DEFAULT 'READY' COMMENT '状态: READY-就绪 / FAILED-失败 / STALE-待刷新',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '首次入库时间',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_weather_region_code` (`region_code`),
  KEY `idx_weather_lat_lon` (`lat`, `lon`),
  KEY `idx_weather_province_city` (`province`, `city`),
  KEY `idx_weather_source_status` (`data_source`, `status`),
  CONSTRAINT `chk_weather_lat` CHECK (`lat` BETWEEN -90.000000 AND 90.000000),
  CONSTRAINT `chk_weather_lon` CHECK (`lon` BETWEEN -180.000000 AND 180.000000),
  CONSTRAINT `chk_weather_source` CHECK (`data_source` IN ('NSRDB', 'PVGIS'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='中国区本地典型气象年(TMY)网格索引表';

-- ----------------------------
-- 13. 系统地图配置表 (sys_map_config)
-- ----------------------------
DROP TABLE IF EXISTS `sys_map_config`;
CREATE TABLE `sys_map_config` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `provider` VARCHAR(32) NOT NULL DEFAULT 'AMAP' COMMENT '地图服务商标识(AMAP=高德地图 / TIANDITU=天地图 / GIS_HOME=GIS首页与大屏配置)',
  `enabled` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否启用(1启用 0停用)',
  `amap_key` VARCHAR(256) NOT NULL DEFAULT '' COMMENT '高德地图 Web 端 JS API Key',
  `amap_security_code` VARCHAR(256) NOT NULL DEFAULT '' COMMENT '高德地图安全密钥(securityJsCode)',
  `remark` VARCHAR(500) DEFAULT '' COMMENT '备注说明',
  `config_json` TEXT COMMENT '扩展配置JSON(如GIS_HOME大屏配置)',
  `update_by` VARCHAR(64) DEFAULT '' COMMENT '最后更新人',
  `update_time` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后更新时间',
  `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `del_token` BIGINT NOT NULL DEFAULT 0 COMMENT '逻辑删除防冲突令牌(0=有效, >0=已删除主键ID)',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_map_provider` (`provider`, `del_token`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='运维管理-地图配置表';

-- ----------------------------
-- 13.1 GB 50736-2012 室外空气计算气象参数表 (sys_weather_param)
-- ----------------------------
DROP TABLE IF EXISTS `sys_weather_param`;
CREATE TABLE `sys_weather_param` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `city_key` VARCHAR(64) NOT NULL COMMENT '城市唯一编码(如 HOHHOT / BAYANNUR_LINHE)',
  `province_name` VARCHAR(64) NOT NULL DEFAULT '内蒙古自治区' COMMENT '省份/自治区',
  `league_city` VARCHAR(64) NOT NULL DEFAULT '' COMMENT '所属盟市/地级市',
  `city_name` VARCHAR(64) NOT NULL COMMENT '展示城市名(如 巴彦淖尔(临河))',
  `station_name` VARCHAR(64) NOT NULL DEFAULT '' COMMENT '气象台站名(如 临河)',
  `station_id` VARCHAR(32) NOT NULL DEFAULT '' COMMENT '国家气象台站编号(如 53513)',
  `is_estimated` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否概算参考(0=GB50736附录A台站, 1=无独立台站概算)',
  `source_desc` VARCHAR(128) NOT NULL DEFAULT '' COMMENT '规范出处说明',
  `statistics_years` VARCHAR(32) NOT NULL DEFAULT '1971-2000' COMMENT '规范统计年份',
  `latitude_dms` VARCHAR(32) DEFAULT '' COMMENT '北纬(度分)',
  `longitude_dms` VARCHAR(32) DEFAULT '' COMMENT '东经(度分)',
  `latitude` DECIMAL(10, 6) DEFAULT NULL COMMENT 'WGS-84 纬度',
  `longitude` DECIMAL(10, 6) DEFAULT NULL COMMENT 'WGS-84 经度',
  `elevation_m` DECIMAL(8, 2) DEFAULT NULL COMMENT '台站海拔(m)',
  `heating_outdoor_temp_c` DECIMAL(6, 2) NOT NULL COMMENT '供暖室外计算温度(℃)',
  `winter_ventilation_temp_c` DECIMAL(6, 2) DEFAULT NULL COMMENT '冬季通风室外计算温度(℃)',
  `winter_ac_temp_c` DECIMAL(6, 2) DEFAULT NULL COMMENT '冬季空调室外计算温度(℃)',
  `winter_ac_rh_pct` INT DEFAULT NULL COMMENT '冬季空调室外计算相对湿度(%)',
  `winter_avg_wind_speed` DECIMAL(6, 2) DEFAULT NULL COMMENT '冬季室外平均风速(m/s)',
  `winter_prevailing_dir` VARCHAR(32) DEFAULT '' COMMENT '冬季最多风向',
  `winter_pressure_hpa` DECIMAL(8, 2) DEFAULT NULL COMMENT '冬季大气压力(hPa)',
  `winter_sunshine_pct` INT DEFAULT NULL COMMENT '冬季日照率(%)',
  `max_frost_depth_cm` INT DEFAULT NULL COMMENT '最大冻土深度(cm)',
  `annual_mean_temp_c` DECIMAL(6, 2) DEFAULT NULL COMMENT '年平均温度(℃)',
  `summer_ac_dry_bulb_c` DECIMAL(6, 2) DEFAULT NULL COMMENT '夏季空调室外计算干球温度(℃)',
  `summer_ac_wet_bulb_c` DECIMAL(6, 2) DEFAULT NULL COMMENT '夏季空调室外计算湿球温度(℃)',
  `summer_ac_daily_mean_c` DECIMAL(6, 2) DEFAULT NULL COMMENT '夏季空调室外计算日平均温度(℃)',
  `summer_ventilation_temp_c` DECIMAL(6, 2) DEFAULT NULL COMMENT '夏季通风室外计算温度(℃)',
  `summer_ventilation_rh_pct` INT DEFAULT NULL COMMENT '夏季通风室外计算相对湿度(%)',
  `summer_avg_wind_speed` DECIMAL(6, 2) DEFAULT NULL COMMENT '夏季室外平均风速(m/s)',
  `summer_pressure_hpa` DECIMAL(8, 2) DEFAULT NULL COMMENT '夏季大气压力(hPa)',
  `days_le_5c` INT DEFAULT NULL COMMENT '日平均温度<=5℃天数(d)',
  `period_le_5c` VARCHAR(32) DEFAULT '' COMMENT '日平均温度<=5℃起止日期',
  `avg_temp_le_5c` DECIMAL(6, 2) DEFAULT NULL COMMENT '日平均温度<=5℃期间平均温度(℃)',
  `days_le_8c` INT DEFAULT NULL COMMENT '日平均温度<=8℃天数(d)',
  `period_le_8c` VARCHAR(32) DEFAULT '' COMMENT '日平均温度<=8℃起止日期',
  `avg_temp_le_8c` DECIMAL(6, 2) DEFAULT NULL COMMENT '日平均温度<=8℃期间平均温度(℃)',
  `extreme_max_temp_c` DECIMAL(6, 2) DEFAULT NULL COMMENT '极端最高气温(℃)',
  `extreme_min_temp_c` DECIMAL(6, 2) DEFAULT NULL COMMENT '极端最低气温(℃)',
  `aliases` VARCHAR(500) DEFAULT '' COMMENT '下辖旗县区匹配别名(逗号分隔)',
  `sort_order` INT NOT NULL DEFAULT 0 COMMENT '展示排序',
  `status` CHAR(1) NOT NULL DEFAULT '0' COMMENT '状态(0正常启用 1停用)',
  `remark` VARCHAR(500) DEFAULT '' COMMENT '备注说明',
  `create_by` VARCHAR(64) DEFAULT 'system' COMMENT '创建人',
  `create_time` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by` VARCHAR(64) DEFAULT 'system' COMMENT '最后更新人',
  `update_time` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后更新时间',
  `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志(0存在 2删除)',
  `del_token` BIGINT NOT NULL DEFAULT 0 COMMENT '逻辑删除唯一防冲突令牌(0=有效, >0=已删除ID)',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_weather_city_key` (`city_key`, `del_token`),
  KEY `idx_weather_prov_status` (`province_name`, `status`, `sort_order`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='运维管理-GB50736室外空气计算气象参数表';

-- ----------------------------
-- 14. 系统登录安全与密码策略配置表 (sys_security_policy)
-- ----------------------------
DROP TABLE IF EXISTS `sys_security_policy`;
CREATE TABLE `sys_security_policy` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `policy_key` VARCHAR(32) NOT NULL DEFAULT 'DEFAULT' COMMENT '策略标识(DEFAULT=系统全局策略)',
  `login_lock_enabled` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否开启登录失败锁定(1开启 0关闭)',
  `max_login_attempts` INT NOT NULL DEFAULT 5 COMMENT '最大连续登录失败次数(1~20)',
  `lock_mode` VARCHAR(16) NOT NULL DEFAULT 'TIMED' COMMENT '锁定方式: TIMED=定时自动解锁, PERMANENT=永久锁定需管理员手动解锁',
  `lock_duration_minutes` INT NOT NULL DEFAULT 10 COMMENT '定时锁定时长(分钟, 1~10080)',
  `ip_lock_enabled` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否开启来源IP防爆破保护(1开启 0关闭)',
  `ip_max_attempts` INT NOT NULL DEFAULT 30 COMMENT '来源IP最大连续失败次数(5~500)',
  `ip_lock_minutes` INT NOT NULL DEFAULT 5 COMMENT '来源IP锁定时长(分钟, 1~1440)',
  `pwd_min_length` INT NOT NULL DEFAULT 6 COMMENT '密码最小长度(6~32)',
  `pwd_require_uppercase` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '密码是否必须包含大写字母(1是 0否)',
  `pwd_require_lowercase` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '密码是否必须包含小写字母(1是 0否)',
  `pwd_require_digit` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '密码是否必须包含数字(1是 0否)',
  `pwd_require_special` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '密码是否必须包含特殊字符(1是 0否)',
  `force_pwd_change_on_reset` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '创建或重置密码时默认强制下次登录修改密码(1是 0否)',
  `remark` VARCHAR(500) DEFAULT '' COMMENT '策略备注说明',
  `update_by` VARCHAR(64) DEFAULT 'admin' COMMENT '最后更新人',
  `update_time` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后更新时间',
  `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `del_token` BIGINT NOT NULL DEFAULT 0 COMMENT '逻辑删除防冲突令牌(0=有效, >0=已删除主键ID)',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_sec_policy_key` (`policy_key`, `del_token`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统登录安全与密码策略配置表';

-- ----------------------------
-- 15. 项目前期调研收资表 (load_project_survey)
-- ----------------------------
DROP TABLE IF EXISTS `load_project_survey`;
CREATE TABLE `load_project_survey` (
  `survey_id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '收资表主键ID',
  `project_id` BIGINT NOT NULL COMMENT '所属项目ID',
  `template_type` VARCHAR(32) NOT NULL DEFAULT 'GOV_AGENCY' COMMENT '收资模板类型: SCHOOL-学校 / HOSPITAL-医院 / GOV_AGENCY-机关单位',
  `survey_status` VARCHAR(32) NOT NULL DEFAULT 'DRAFT' COMMENT '填报状态: DRAFT-草稿 / COMPLETED-已完备 / REVIEWED-已审核',
  `unit_name` VARCHAR(200) DEFAULT '' COMMENT '单位名称(全称)',
  `contact_name` VARCHAR(64) DEFAULT '' COMMENT '联系人',
  `contact_phone` VARCHAR(64) DEFAULT '' COMMENT '联系方式',
  `building_area_m2` DECIMAL(16, 2) DEFAULT NULL COMMENT '总建筑面积(㎡)',
  `roof_area_m2` DECIMAL(16, 2) DEFAULT NULL COMMENT '屋顶面积(㎡)',
  `heating_area_m2` DECIMAL(16, 2) DEFAULT NULL COMMENT '供暖面积(㎡)',
  `transformer_total_kva` DECIMAL(16, 2) DEFAULT NULL COMMENT '变压器总容量(kVA)',
  `annual_elec_fee_wan` DECIMAL(16, 4) DEFAULT NULL COMMENT '最近完整年度电费(万元)',
  `annual_water_fee_wan` DECIMAL(16, 4) DEFAULT NULL COMMENT '最近完整年度水费(万元)',
  `annual_gas_fee_wan` DECIMAL(16, 4) DEFAULT NULL COMMENT '最近完整年度燃气费(万元)',
  `annual_heating_fee_wan` DECIMAL(16, 4) DEFAULT NULL COMMENT '最近完整年度供暖费(万元)',
  `total_energy_fee_wan` DECIMAL(16, 4) DEFAULT NULL COMMENT '最近完整年度能源总费用(万元)',
  `completeness_pct` INT NOT NULL DEFAULT 0 COMMENT '调研收资完备率(0-100)',
  `filled_item_count` INT NOT NULL DEFAULT 0 COMMENT '已填条目数',
  `total_item_count` INT NOT NULL DEFAULT 0 COMMENT '总条目数',
  `survey_json` LONGTEXT NOT NULL COMMENT '结构化调研收资完整JSON',
  `remark` VARCHAR(1000) DEFAULT '' COMMENT '踏勘总结备注',
  `survey_date` VARCHAR(32) DEFAULT '' COMMENT '踏勘日期',
  `surveyor_name` VARCHAR(64) DEFAULT '' COMMENT '踏勘人',
  `update_by` VARCHAR(64) DEFAULT 'admin' COMMENT '更新人',
  `create_time` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志(0正常 2删除)',
  `del_token` BIGINT NOT NULL DEFAULT 0 COMMENT '逻辑删除防冲突令牌',
  PRIMARY KEY (`survey_id`),
  UNIQUE KEY `uk_survey_proj` (`project_id`, `del_token`),
  KEY `idx_survey_type_status` (`template_type`, `survey_status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目前期能源费用托管调研收资表';

-- ----------------------------
-- 16. 项目前期收资附件与现场照片表 (load_project_survey_file)
-- ----------------------------
DROP TABLE IF EXISTS `load_project_survey_file`;
CREATE TABLE `load_project_survey_file` (
  `file_id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '附件主键ID',
  `project_id` BIGINT NOT NULL COMMENT '所属项目ID',
  `survey_id` BIGINT DEFAULT NULL COMMENT '关联收资表ID',
  `section_code` VARCHAR(64) NOT NULL DEFAULT 'OTHER' COMMENT '所属调研分类编码',
  `item_label` VARCHAR(128) DEFAULT '' COMMENT '对应调研条目名称',
  `original_name` VARCHAR(255) NOT NULL COMMENT '原始文件名',
  `storage_path` VARCHAR(512) NOT NULL COMMENT '服务端存储相对路径',
  `content_type` VARCHAR(128) DEFAULT 'application/octet-stream' COMMENT 'MIME类型',
  `file_size` BIGINT NOT NULL DEFAULT 0 COMMENT '文件字节数',
  `is_image` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否图片(1是 0否)',
  `upload_by` VARCHAR(64) DEFAULT 'admin' COMMENT '上传人',
  `create_time` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '上传时间',
  `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志(0正常 2删除)',
  PRIMARY KEY (`file_id`),
  KEY `idx_survey_file_proj_sec` (`project_id`, `section_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目前期收资现场照片与附件表';

-- ----------------------------
-- 17. 项目收资表免登录分享链接表 (load_project_survey_share)
-- ----------------------------
DROP TABLE IF EXISTS `load_project_survey_share`;
CREATE TABLE `load_project_survey_share` (
  `share_id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '分享主键ID',
  `project_id` BIGINT NOT NULL COMMENT '所属项目ID',
  `share_token` VARCHAR(64) NOT NULL COMMENT '免登录分享访问令牌',
  `enabled` INT NOT NULL DEFAULT 1 COMMENT '是否启用(1启用 0停用)',
  `expire_time` DATETIME DEFAULT NULL COMMENT '过期时间(NULL表示长期有效)',
  `allow_upload` INT NOT NULL DEFAULT 1 COMMENT '是否允许业主上传现场照片/附件(1允许 0禁止)',
  `remark` VARCHAR(500) DEFAULT '' COMMENT '给业主的填写提示/说明',
  `create_by` VARCHAR(64) DEFAULT 'admin' COMMENT '创建人',
  `create_time` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by` VARCHAR(64) DEFAULT 'admin' COMMENT '更新人',
  `update_time` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `last_access_time` DATETIME DEFAULT NULL COMMENT '最近访问时间',
  `last_save_time` DATETIME DEFAULT NULL COMMENT '业主最近自动保存时间',
  `last_filler_name` VARCHAR(64) DEFAULT '' COMMENT '最近填报业主姓名',
  `save_count` INT NOT NULL DEFAULT 0 COMMENT '业主累计保存次数',
  `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志(0正常 2删除)',
  `del_token` BIGINT NOT NULL DEFAULT 0 COMMENT '逻辑删除防冲突令牌',
  PRIMARY KEY (`share_id`),
  UNIQUE KEY `uk_survey_share_proj` (`project_id`, `del_token`),
  UNIQUE KEY `uk_survey_share_token` (`share_token`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目收资表免登录分享链接表';

-- ----------------------------
-- 18. 路灯配电控制柜普查与资产表 (sl_cabinet)
-- ----------------------------
DROP TABLE IF EXISTS `sl_cabinet`;
CREATE TABLE `sl_cabinet` (
  `cabinet_id`            BIGINT NOT NULL AUTO_INCREMENT COMMENT '配电箱主键ID',
  `project_id`            BIGINT NOT NULL COMMENT '所属项目ID(load_project.project_id)',
  `client_uuid`           VARCHAR(36) NOT NULL COMMENT '前端离线幂等UUID',
  `lifecycle_stage`       VARCHAR(24) NOT NULL DEFAULT 'SURVEY' COMMENT '生命周期: SURVEY/DESIGN/CONSTRUCTING/ACTIVE/RETIRED',
  `temp_code`             VARCHAR(64) NOT NULL COMMENT '临时编号(如 CAB-001)',
  `existing_code`         VARCHAR(64) DEFAULT '' COMMENT '市政/电力既有编号',
  `asset_code`            VARCHAR(64) DEFAULT '' COMMENT '二期转正正式资产编码',
  `district`              VARCHAR(64) NOT NULL DEFAULT '' COMMENT '所属片区/街道',
  `road_name`             VARCHAR(128) NOT NULL COMMENT '所在道路/路口',
  `cabinet_ownership`     VARCHAR(32) NOT NULL DEFAULT 'UNKNOWN' COMMENT '产权形态: DEDICATED_BOX/BOX_TRANSFORMER/SHARED_PUBLIC/PROPERTY_SHARED/UNKNOWN',
  `phase_type`            VARCHAR(16) NOT NULL DEFAULT 'UNKNOWN' COMMENT '相数: 3P/1P/UNKNOWN',
  `main_breaker_amp`      INT DEFAULT NULL COMMENT '总空开额定电流(A)',
  `ct_ratio`              VARCHAR(32) NOT NULL DEFAULT 'UNKNOWN' COMMENT '互感器变比或DIRECT/UNKNOWN',
  `loop_count`            INT DEFAULT NULL COMMENT '照明出线回路数',
  `contactor_spec`        VARCHAR(64) DEFAULT '' COMMENT '交流接触器规格与线圈电压',
  `control_mode`          VARCHAR(32) NOT NULL DEFAULT 'UNKNOWN' COMMENT '控制方式: TIMER/LIGHT/ASTRO/MANUAL/OLD_SMART/UNKNOWN',
  `current_schedule`      VARCHAR(32) NOT NULL DEFAULT 'UNKNOWN' COMMENT '现状亮灯策略: ALL_NIGHT/HALF_NIGHT_SPLIT/TIMED_OFF/UNKNOWN',
  `meter_account_no`      VARCHAR(64) DEFAULT '' COMMENT '供电局电表户号',
  `meter_asset_no`        VARCHAR(64) DEFAULT '' COMMENT '电表资产号',
  `meter_reading`         DECIMAL(12, 2) DEFAULT NULL COMMENT '现场表底(kWh)',
  `has_rcd`               TINYINT(1) DEFAULT NULL COMMENT '有无漏保(1有 0无 NULL未知)',
  `space_status`          VARCHAR(24) NOT NULL DEFAULT 'ENOUGH' COMMENT '柜内空间: ENOUGH/TIGHT/NEED_EXT/REPLACE_CAB',
  `signal_level`          INT DEFAULT NULL COMMENT '箱内信号(1差 2中 3好)',
  `has_mixed_load`        TINYINT(1) DEFAULT NULL COMMENT '是否混接非路灯负载(1是 0否 NULL未知)',
  `mixed_load_types_json` VARCHAR(512) NOT NULL DEFAULT '[]' COMMENT '混接类型多选JSON',
  `est_lamp_count`        INT DEFAULT NULL COMMENT '预估带灯头数',
  `longitude`             DECIMAL(10, 6) NOT NULL COMMENT 'WGS-84 经度',
  `latitude`              DECIMAL(10, 6) NOT NULL COMMENT 'WGS-84 纬度',
  `gps_accuracy`          DECIMAL(6, 1) DEFAULT NULL COMMENT '定位精度(m)',
  `is_coord_adjusted`     TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否手动拖点纠偏',
  `need_map_fix`          TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否无网盲采待补纠偏',
  `iot_device_uid`        VARCHAR(64) DEFAULT '' COMMENT '二期预留：集中器网关UID',
  `comm_protocol`         VARCHAR(24) DEFAULT '' COMMENT '二期预留：通信协议',
  `audit_status`          VARCHAR(16) NOT NULL DEFAULT 'SUBMITTED' COMMENT '审核状态: DRAFT/SUBMITTED/APPROVED/REJECTED',
  `audit_remark`          VARCHAR(500) DEFAULT '' COMMENT '审核意见',
  `remark`                VARCHAR(1000) DEFAULT '' COMMENT '现场备注',
  `surveyor_name`         VARCHAR(64) NOT NULL DEFAULT '' COMMENT '调研员姓名',
  `create_device_id`      VARCHAR(64) DEFAULT '' COMMENT '免登录采集端设备指纹(防他人误删)',
  `share_id`              BIGINT DEFAULT NULL COMMENT '来源分享二维码ID(内部采集为NULL)',
  `create_by`             VARCHAR(64) DEFAULT 'share' COMMENT '创建账号',
  `update_by`             VARCHAR(64) DEFAULT 'share' COMMENT '更新账号',
  `create_time`           DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time`           DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `del_flag`              CHAR(1) NOT NULL DEFAULT '0',
  `del_token`             BIGINT NOT NULL DEFAULT 0,
  PRIMARY KEY (`cabinet_id`),
  UNIQUE KEY `uk_sl_cab_uuid` (`client_uuid`, `del_token`),
  UNIQUE KEY `uk_sl_cab_proj_code` (`project_id`, `temp_code`, `del_token`),
  KEY `idx_sl_cab_proj_stage` (`project_id`, `lifecycle_stage`, `audit_status`),
  KEY `idx_sl_cab_geo` (`project_id`, `longitude`, `latitude`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='路灯配电控制柜普查与资产表';

-- ----------------------------
-- 19. 路灯路段模板与施工光学基线表 (sl_road)
-- ----------------------------
DROP TABLE IF EXISTS `sl_road`;
CREATE TABLE `sl_road` (
  `road_id`               BIGINT NOT NULL AUTO_INCREMENT,
  `project_id`            BIGINT NOT NULL,
  `client_uuid`           VARCHAR(36) NOT NULL,
  `lifecycle_stage`       VARCHAR(24) NOT NULL DEFAULT 'SURVEY',
  `road_code`             VARCHAR(64) NOT NULL COMMENT '路段编码(如 RD-001)',
  `district`              VARCHAR(64) NOT NULL DEFAULT '',
  `road_name`             VARCHAR(128) NOT NULL COMMENT '道路名称(建议含起止段)',
  `road_grade`            VARCHAR(24) NOT NULL DEFAULT 'SECONDARY' COMMENT 'EXPRESS/MAIN/SECONDARY/BRANCH/PARK_WALK',
  `default_cabinet_uuid`  VARCHAR(36) DEFAULT NULL COMMENT '默认配电箱client_uuid',
  `survey_granularity`    VARCHAR(16) NOT NULL DEFAULT 'FULL' COMMENT '默认FULL(逐杆)/可切SAMPLE(抽样)',
  `est_pole_count`        INT DEFAULT NULL COMMENT '目测/测距预估杆数',
  `road_width`            DECIMAL(5, 1) DEFAULT NULL COMMENT '估算车行道宽(m)',
  `pole_spacing`          DECIMAL(5, 1) DEFAULT NULL COMMENT '典型杆距(m)',
  `layout_type`           VARCHAR(24) NOT NULL DEFAULT 'DOUBLE_SYM',
  `typical_fixture_style` VARCHAR(24) NOT NULL DEFAULT 'STANDARD_ARM' COMMENT 'STANDARD_ARM/HIGH_MAST/MAGNOLIA_CHINA/GARDEN/TUNNEL_BRIDGE',
  `arm_diameter_mm`       INT DEFAULT NULL COMMENT '支臂口径(48/60/76/0)',
  `mount_type`            VARCHAR(16) NOT NULL DEFAULT 'SIDE',
  `led_dimming_cap`       VARCHAR(24) NOT NULL DEFAULT 'UNKNOWN',
  `ballast_type`          VARCHAR(24) NOT NULL DEFAULT 'UNKNOWN',
  `lift_truck_access`     VARCHAR(24) NOT NULL DEFAULT 'EASY',
  `planned_strategy`      VARCHAR(32) NOT NULL DEFAULT 'TBD',
  `remark`                VARCHAR(1000) DEFAULT '',
  `surveyor_name`         VARCHAR(64) NOT NULL DEFAULT '',
  `create_device_id`      VARCHAR(64) DEFAULT '',
  `share_id`              BIGINT DEFAULT NULL,
  `create_by`             VARCHAR(64) DEFAULT 'share',
  `update_by`             VARCHAR(64) DEFAULT 'share',
  `create_time`           DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time`           DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `del_flag`              CHAR(1) NOT NULL DEFAULT '0',
  `del_token`             BIGINT NOT NULL DEFAULT 0,
  PRIMARY KEY (`road_id`),
  UNIQUE KEY `uk_sl_road_uuid` (`client_uuid`, `del_token`),
  UNIQUE KEY `uk_sl_road_proj_code` (`project_id`, `road_code`, `del_token`),
  KEY `idx_sl_road_cab` (`project_id`, `default_cabinet_uuid`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='路灯路段模板与施工光学基线表';

-- ----------------------------
-- 20. 路灯灯杆与灯具普查及资产表 (sl_pole)
-- ----------------------------
DROP TABLE IF EXISTS `sl_pole`;
CREATE TABLE `sl_pole` (
  `pole_id`            BIGINT NOT NULL AUTO_INCREMENT,
  `project_id`         BIGINT NOT NULL,
  `client_uuid`        VARCHAR(36) NOT NULL,
  `lifecycle_stage`    VARCHAR(24) NOT NULL DEFAULT 'SURVEY',
  `road_uuid`          VARCHAR(36) DEFAULT NULL,
  `cabinet_uuid`       VARCHAR(36) DEFAULT NULL,
  `district`           VARCHAR(64) NOT NULL DEFAULT '',
  `road_name`          VARCHAR(128) NOT NULL,
  `pole_no`            VARCHAR(64) DEFAULT '' COMMENT '临时杆号(末位数字自动+1)',
  `existing_code`      VARCHAR(64) DEFAULT '' COMMENT '杆身既有资产牌/二维码号',
  `asset_code`         VARCHAR(64) DEFAULT '' COMMENT '二期转正正式资产编码',
  `point_role`         VARCHAR(24) NOT NULL DEFAULT 'SINGLE' COMMENT 'SINGLE(逐杆)/TYPICAL(典型)/BOUNDARY(边界)/SPECIAL_FAULT(故障补记)',
  `rep_pole_count`     INT NOT NULL DEFAULT 1 COMMENT '代表同类杆数(SINGLE=1,TYPICAL=N,BOUNDARY=0,SPECIAL_FAULT=0/1)',
  `fixture_style`      VARCHAR(24) NOT NULL DEFAULT 'STANDARD_ARM',
  `lamp_type`          VARCHAR(24) NOT NULL COMMENT 'HPS/LED/METAL_HALIDE/SOLAR/OTHER',
  `main_head_count`    INT NOT NULL DEFAULT 1,
  `main_power_w`       INT NOT NULL DEFAULT 0,
  `sub_head_count`     INT NOT NULL DEFAULT 0 COMMENT '副灯/人行道侧灯头数',
  `sub_power_w`        INT NOT NULL DEFAULT 0 COMMENT '单颗副灯功率(W)',
  `led_dimming_cap`    VARCHAR(24) NOT NULL DEFAULT 'UNKNOWN',
  `retrofit_power_w`   INT DEFAULT NULL COMMENT '二期预留：改造后目标总功率(W)',
  `power_mode`         VARCHAR(16) NOT NULL DEFAULT 'UNKNOWN' COMMENT 'NIGHT_ONLY/ALWAYS_ON/UNKNOWN',
  `socket_type`        VARCHAR(16) NOT NULL DEFAULT 'NONE' COMMENT 'NONE/NEMA/ZHAGA/UNKNOWN',
  `pole_material`      VARCHAR(16) NOT NULL DEFAULT 'STEEL' COMMENT 'STEEL/ALUMINUM/CONCRETE/OTHER',
  `pole_height_band`   VARCHAR(16) NOT NULL DEFAULT '10M' COMMENT '<=6M/8M/10M/12M/15M+',
  `access_door_status` VARCHAR(24) NOT NULL DEFAULT 'GOOD' COMMENT 'GOOD/TIGHT/DAMAGED_SEALED/NONE',
  `has_pole_breaker`   TINYINT(1) DEFAULT NULL COMMENT '杆内有无独立空开(1有 0无 NULL未知)',
  `tree_occlusion`     VARCHAR(16) NOT NULL DEFAULT 'NONE' COMMENT 'NONE/MILD/SEVERE',
  `attachments_json`   VARCHAR(512) NOT NULL DEFAULT '[]' COMMENT '杆身附挂多选JSON',
  `lamp_status`        VARCHAR(24) NOT NULL DEFAULT 'UNKNOWN' COMMENT '白天默认UNKNOWN/OK/OFF/FLICKER/MISSING_HEAD',
  `pole_issues_json`   VARCHAR(512) NOT NULL DEFAULT '[]' COMMENT '杆体隐患多选JSON',
  `longitude`          DECIMAL(10, 6) NOT NULL COMMENT 'WGS-84 经度',
  `latitude`           DECIMAL(10, 6) NOT NULL COMMENT 'WGS-84 纬度',
  `gps_accuracy`       DECIMAL(6, 1) DEFAULT NULL,
  `is_coord_adjusted`  TINYINT(1) NOT NULL DEFAULT 0,
  `need_map_fix`       TINYINT(1) NOT NULL DEFAULT 0,
  `iot_device_uid`     VARCHAR(64) DEFAULT '' COMMENT '二期预留：单灯控制器IMEI/DevEUI/PLC地址',
  `comm_protocol`      VARCHAR(24) DEFAULT '' COMMENT '二期预留：单灯通信协议',
  `audit_status`       VARCHAR(16) NOT NULL DEFAULT 'SUBMITTED',
  `audit_remark`       VARCHAR(500) DEFAULT '',
  `remark`             VARCHAR(1000) DEFAULT '',
  `surveyor_name`      VARCHAR(64) NOT NULL DEFAULT '',
  `create_device_id`   VARCHAR(64) DEFAULT '',
  `share_id`           BIGINT DEFAULT NULL,
  `create_by`          VARCHAR(64) DEFAULT 'share',
  `update_by`          VARCHAR(64) DEFAULT 'share',
  `create_time`        DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time`        DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `del_flag`           CHAR(1) NOT NULL DEFAULT '0',
  `del_token`          BIGINT NOT NULL DEFAULT 0,
  PRIMARY KEY (`pole_id`),
  UNIQUE KEY `uk_sl_pole_uuid` (`client_uuid`, `del_token`),
  KEY `idx_sl_pole_proj_cab` (`project_id`, `cabinet_uuid`),
  KEY `idx_sl_pole_proj_road` (`project_id`, `road_uuid`),
  KEY `idx_sl_pole_role_type` (`project_id`, `point_role`, `lamp_type`),
  KEY `idx_sl_pole_geo` (`project_id`, `longitude`, `latitude`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='路灯灯杆与灯具普查及资产表';

-- ----------------------------
-- 21. 路灯现场普查分类照片表 (sl_survey_file)
-- ----------------------------
DROP TABLE IF EXISTS `sl_survey_file`;
CREATE TABLE `sl_survey_file` (
  `file_id`           BIGINT NOT NULL AUTO_INCREMENT,
  `project_id`        BIGINT NOT NULL,
  `file_uuid`         VARCHAR(36) NOT NULL,
  `target_type`       VARCHAR(16) NOT NULL COMMENT 'CABINET / POLE / ROAD',
  `target_uuid`       VARCHAR(36) NOT NULL,
  `photo_tag`         VARCHAR(32) NOT NULL DEFAULT 'general' COMMENT 'far/inside/meter/nameplate/pole_full/head_up/door_inside',
  `original_name`     VARCHAR(255) NOT NULL,
  `storage_path`      VARCHAR(512) NOT NULL,
  `content_type`      VARCHAR(128) NOT NULL DEFAULT 'image/jpeg',
  `file_size`         BIGINT NOT NULL DEFAULT 0,
  `taken_time`        DATETIME DEFAULT NULL,
  `surveyor_name`     VARCHAR(64) DEFAULT '',
  `create_device_id`  VARCHAR(64) DEFAULT '',
  `upload_by`         VARCHAR(64) DEFAULT 'share',
  `create_time`       DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `del_flag`          CHAR(1) NOT NULL DEFAULT '0',
  `del_token`         BIGINT NOT NULL DEFAULT 0,
  PRIMARY KEY (`file_id`),
  UNIQUE KEY `uk_sl_file_uuid` (`file_uuid`, `del_token`),
  KEY `idx_sl_file_target` (`project_id`, `target_type`, `target_uuid`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='路灯现场普查分类照片表';

-- ----------------------------
-- 22. 路灯微信扫码免登录采集二维码表 (sl_survey_share)
-- ----------------------------
DROP TABLE IF EXISTS `sl_survey_share`;
CREATE TABLE `sl_survey_share` (
  `share_id`          BIGINT NOT NULL AUTO_INCREMENT,
  `project_id`        BIGINT NOT NULL,
  `share_name`        VARCHAR(128) NOT NULL DEFAULT '默认普查二维码' COMMENT '二维码名称(如 城东一队普查码)',
  `share_token`       VARCHAR(64) NOT NULL COMMENT '高熵随机访问令牌',
  `enabled`           TINYINT(1) NOT NULL DEFAULT 1,
  `expire_time`       DATETIME DEFAULT NULL,
  `allow_upload`      TINYINT(1) NOT NULL DEFAULT 1,
  `default_district`  VARCHAR(64) DEFAULT '' COMMENT '默认片区自动带入',
  `remark`            VARCHAR(500) DEFAULT '',
  `create_by`         VARCHAR(64) DEFAULT 'admin',
  `create_time`       DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_by`         VARCHAR(64) DEFAULT 'admin',
  `update_time`       DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `last_access_time`  DATETIME DEFAULT NULL,
  `sync_count`        INT NOT NULL DEFAULT 0,
  `last_sync_time`    DATETIME DEFAULT NULL,
  `del_flag`          CHAR(1) NOT NULL DEFAULT '0',
  `del_token`         BIGINT NOT NULL DEFAULT 0,
  PRIMARY KEY (`share_id`),
  UNIQUE KEY `uk_sl_share_token` (`share_token`),
  KEY `idx_sl_share_proj` (`project_id`, `enabled`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='路灯微信扫码免登录采集二维码表';

-- ----------------------------
-- 23. 路灯大体积照片包异步打包任务表 (sl_export_task)
-- ----------------------------
DROP TABLE IF EXISTS `sl_export_task`;
CREATE TABLE `sl_export_task` (
  `task_id`        BIGINT NOT NULL AUTO_INCREMENT,
  `project_id`     BIGINT NOT NULL,
  `export_type`    VARCHAR(32) NOT NULL DEFAULT 'PHOTO_ZIP',
  `scope_filter`   VARCHAR(256) DEFAULT '' COMMENT '片区或路段筛选条件',
  `task_status`    VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/RUNNING/DONE/FAILED',
  `progress_pct`   INT NOT NULL DEFAULT 0,
  `file_path`      VARCHAR(512) DEFAULT '',
  `file_size`      BIGINT NOT NULL DEFAULT 0,
  `error_msg`      VARCHAR(500) DEFAULT '',
  `create_by`      VARCHAR(64) DEFAULT 'admin',
  `create_time`    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `finish_time`    DATETIME DEFAULT NULL,
  PRIMARY KEY (`task_id`),
  KEY `idx_sl_export_proj` (`project_id`, `create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='路灯大体积照片包异步打包任务表';

SET FOREIGN_KEY_CHECKS = 1;

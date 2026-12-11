-- ============================================================================
-- 2026-12 增量升级脚本：路灯前期普查建档与二期智慧照明资产底座（6表 + 菜单权限）
-- 说明：幂等执行，可在已有 MySQL 8.0+ 数据库上安全重复运行
-- 兼容：严格遵循 del_flag + del_token 逻辑删除防冲突规范
-- ============================================================================
USE `ry_loadsim`;

-- 1. 路灯配电控制柜表（Phase 1 普查建档 -> Phase 2 审核转正为集中器/配电箱资产）
CREATE TABLE IF NOT EXISTS `sl_cabinet` (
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

-- 2. 路灯路段模板表（1条路建1次，承载默认配电归属与选填光学/施工基线）
CREATE TABLE IF NOT EXISTS `sl_road` (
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

-- 3. 灯杆与灯具点位表（默认逐杆建档 + 兼容抽样代表杆 -> 二期转正为单灯资产表）
CREATE TABLE IF NOT EXISTS `sl_pole` (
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

-- 4. 路灯现场分类照片表（复用 LOADSIM_UPLOAD_DIR 安全鉴权下载）
CREATE TABLE IF NOT EXISTS `sl_survey_file` (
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

-- 5. 微信扫码免登录外链分享表（支持同一项目按片区/队伍建多条独立二维码）
CREATE TABLE IF NOT EXISTS `sl_survey_share` (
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
  `last_sync_time`    DATETIME DEFAULT NULL,
  `sync_count`        INT NOT NULL DEFAULT 0,
  `del_flag`          CHAR(1) NOT NULL DEFAULT '0',
  `del_token`         BIGINT NOT NULL DEFAULT 0,
  PRIMARY KEY (`share_id`),
  UNIQUE KEY `uk_sl_share_token` (`share_token`),
  KEY `idx_sl_share_proj` (`project_id`, `enabled`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='路灯微信扫码免登录采集二维码表';

-- 6. 照片包异步 ZIP 导出任务表（Spring @Async 执行，24h 自动清理）
CREATE TABLE IF NOT EXISTS `sl_export_task` (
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

-- 7. 菜单与权限初始化（挂在 7000 专项改造计算下，保留既有 7002 照明改造计算不变）
INSERT INTO `sys_menu` (`menu_id`, `menu_name`, `parent_id`, `order_num`, `path`, `component`, `menu_type`, `visible`, `status`, `perms`, `icon`, `remark`, `del_flag`) VALUES
(7100, '路灯普查与智慧照明', 7000, 6, '/streetlight-center', NULL, 'M', '0', '0', '', 'Sunny', '市政路灯前期普查建档与二期智慧照明运维', '0'),
(7101, '路灯普查与地图台账', 7100, 1, '/streetlight/survey-manage', 'loadsim/streetlight/StreetlightSurveyManageView', 'C', '0', '0', 'loadsim:streetlight:view', 'MapLocation', '配电箱/路段/灯杆台账、地图批量纠偏、审核与微信扫码发码', '0'),
(71011, '路灯数据编辑纠偏', 7101, 1, '', '', 'F', '0', '0', 'loadsim:streetlight:edit', '#', '', '0'),
(71012, '路灯数据审核转正', 7101, 2, '', '', 'F', '0', '0', 'loadsim:streetlight:audit', '#', '', '0'),
(71013, '路灯数据删除', 7101, 3, '', '', 'F', '0', '0', 'loadsim:streetlight:remove', '#', '', '0'),
(71014, '台账与照片包导出', 7101, 4, '', '', 'F', '0', '0', 'loadsim:streetlight:export', '#', '', '0'),
(71015, '扫码二维码管理', 7101, 5, '', '', 'F', '0', '0', 'loadsim:streetlight:share', '#', '', '0'),
(7102, '路灯普查统计与功率看板', 7100, 2, '/streetlight/dashboard', 'loadsim/streetlight/StreetlightDashboardView', 'C', '0', '0', 'loadsim:streetlight:view', 'DataBoard', '单项目及分组汇总统计、真实功率、故障清单与对账预警', '0')
ON DUPLICATE KEY UPDATE
  `menu_name` = VALUES(`menu_name`),
  `parent_id` = VALUES(`parent_id`),
  `order_num` = VALUES(`order_num`),
  `path` = VALUES(`path`),
  `component` = VALUES(`component`),
  `perms` = VALUES(`perms`),
  `del_flag` = '0';

INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT r.`role_id`, m.`mid`
FROM `sys_role` r
JOIN (
  SELECT 7100 AS mid UNION ALL SELECT 7101 UNION ALL SELECT 71011 UNION ALL SELECT 71014 UNION ALL SELECT 71015 UNION ALL SELECT 7102
) m
WHERE r.`del_flag` = '0' AND r.`role_key` = 'operator';

INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT r.`role_id`, m.`mid`
FROM `sys_role` r
JOIN (SELECT 7100 AS mid UNION ALL SELECT 7101 UNION ALL SELECT 71014 UNION ALL SELECT 7102) m
WHERE r.`del_flag` = '0' AND r.`role_key` = 'viewer';

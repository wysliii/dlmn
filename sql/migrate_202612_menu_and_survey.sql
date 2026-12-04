-- ============================================================================
-- 2026-12 增量升级脚本：Plan A 菜单架构整合正名 + 三类能源费用托管项目调研收资表
-- 说明：幂等执行，可在已有 MySQL 8.0+ 数据库上安全重复运行
-- ============================================================================
USE `ry_loadsim`;

CREATE TABLE IF NOT EXISTS `load_project_survey` (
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

CREATE TABLE IF NOT EXISTS `load_project_survey_file` (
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

-- 1. 新增目录与新页面菜单
INSERT INTO `sys_menu` (`menu_id`, `menu_name`, `parent_id`, `order_num`, `path`, `component`, `menu_type`, `visible`, `status`, `perms`, `icon`, `remark`, `del_flag`) VALUES
(1001, '项目收资情况表', 1000, 2, '/project/survey', 'loadsim/ProjectSurveyView', 'C', '0', '0', 'loadsim:survey:view', 'DocumentChecked', '学校/医院/机关能源费用托管项目调研收资表', '0'),
(10011, '收资表编辑保存', 1001, 1, '', '', 'F', '0', '0', 'loadsim:survey:edit', '#', '', '0'),
(10012, '收资表导入导出', 1001, 2, '', '', 'F', '0', '0', 'loadsim:survey:export', '#', '', '0'),
(10013, '收资附件删除', 1001, 3, '', '', 'F', '0', '0', 'loadsim:survey:remove', '#', '', '0'),
(7000, '专项改造计算', 0, 3, '/retrofit-center', NULL, 'M', '0', '0', '', 'Operation', '热泵、光伏、节水、照明与其他专项改造计算', '0'),
(5003, '热泵选型与改造计算', 5000, 1, '/retrofit/heatpump-calc', 'loadsim/RetrofitWorkspaceView', 'C', '0', '0', 'loadsim:retrofit:view', 'Cpu', '热泵负荷初判、主机选型与节能经济性对比', '0'),
(50031, '热泵选型保存', 5003, 1, '', '', 'F', '0', '0', 'loadsim:retrofit:edit', '#', '', '0'),
(7001, '节水改造计算', 7000, 3, '/retrofit/water', 'loadsim/RetrofitWorkspaceView', 'C', '0', '0', 'loadsim:retrofit:view', 'Pouring', '节水器具、管网漏损与中水回用改造计算', '0'),
(70011, '节水方案保存', 7001, 1, '', '', 'F', '0', '0', 'loadsim:retrofit:edit', '#', '', '0'),
(7002, '照明改造计算', 7000, 4, '/retrofit/lighting', 'loadsim/RetrofitWorkspaceView', 'C', '0', '0', 'loadsim:retrofit:view', 'Opportunity', '分区域老旧灯具替换与智能照明节电计算', '0'),
(70021, '照明方案保存', 7002, 1, '', '', 'F', '0', '0', 'loadsim:retrofit:edit', '#', '', '0'),
(7003, '其他改造计算', 7000, 5, '/retrofit/other', 'loadsim/RetrofitWorkspaceView', 'C', '0', '0', 'loadsim:retrofit:view', 'MagicStick', '空调群控、围护保温、分项计量等其他改造计算', '0'),
(70031, '其他改造保存', 7003, 1, '', '', 'F', '0', '0', 'loadsim:retrofit:edit', '#', '', '0'),
(8000, '综合仿真与汇总', 0, 4, '/comprehensive-center', NULL, 'M', '0', '0', '', 'DataAnalysis', '源网荷储联合测算与项目综合汇总总表', '0')
ON DUPLICATE KEY UPDATE
  `menu_name` = VALUES(`menu_name`),
  `parent_id` = VALUES(`parent_id`),
  `order_num` = VALUES(`order_num`),
  `path` = VALUES(`path`),
  `component` = VALUES(`component`),
  `menu_type` = VALUES(`menu_type`),
  `visible` = VALUES(`visible`),
  `status` = VALUES(`status`),
  `perms` = VALUES(`perms`),
  `icon` = VALUES(`icon`),
  `remark` = VALUES(`remark`),
  `del_flag` = '0';

-- 2. 重排并正名既有菜单
UPDATE `sys_menu` SET `menu_name` = '项目与前期管理', `order_num` = 1 WHERE `menu_id` = 1000;
UPDATE `sys_menu` SET `parent_id` = 1000, `order_num` = 1, `menu_name` = '项目树形管理' WHERE `menu_id` = 2001;
UPDATE `sys_menu` SET `parent_id` = 1000, `order_num` = 3 WHERE `menu_id` = 2005;

UPDATE `sys_menu` SET `menu_name` = '电力负荷分析', `order_num` = 2 WHERE `menu_id` = 2000;
UPDATE `sys_menu` SET `parent_id` = 2000, `order_num` = 1, `menu_name` = '电力负荷数据管理' WHERE `menu_id` = 2002;
UPDATE `sys_menu` SET `parent_id` = 2000, `order_num` = 2 WHERE `menu_id` = 2003;
UPDATE `sys_menu` SET `parent_id` = 2000, `order_num` = 3 WHERE `menu_id` = 2006;
UPDATE `sys_menu` SET `parent_id` = 2000, `order_num` = 4 WHERE `menu_id` = 2004;
UPDATE `sys_menu` SET `parent_id` = 2000, `order_num` = 5, `menu_name` = '通用基准曲线配置' WHERE `menu_id` = 4002;

UPDATE `sys_menu` SET `parent_id` = 7000, `order_num` = 1, `menu_name` = '热泵改造' WHERE `menu_id` = 5000;
UPDATE `sys_menu` SET `parent_id` = 5000, `order_num` = 2 WHERE `menu_id` = 5001;
UPDATE `sys_menu` SET `parent_id` = 5000, `order_num` = 3 WHERE `menu_id` = 5002;

UPDATE `sys_menu` SET `parent_id` = 7000, `order_num` = 2, `menu_name` = '光伏改造' WHERE `menu_id` = 4000;
UPDATE `sys_menu` SET `parent_id` = 4000, `order_num` = 1, `menu_name` = '屋面光伏排布评估' WHERE `menu_id` = 2008;
UPDATE `sys_menu` SET `parent_id` = 4000, `order_num` = 2, `menu_name` = '光伏发电量计算' WHERE `menu_id` = 4003;
UPDATE `sys_menu` SET `parent_id` = 4000, `order_num` = 3 WHERE `menu_id` = 4001;

UPDATE `sys_menu` SET `parent_id` = 8000, `order_num` = 1, `menu_name` = '源网荷储联合测算' WHERE `menu_id` = 2007;
UPDATE `sys_menu` SET `parent_id` = 8000, `order_num` = 2, `menu_name` = '项目综合汇总与总表' WHERE `menu_id` = 2009;

UPDATE `sys_menu` SET `order_num` = 5 WHERE `menu_id` = 3000;
UPDATE `sys_menu` SET `order_num` = 6 WHERE `menu_id` = 6000;
UPDATE `sys_menu` SET `order_num` = 7 WHERE `menu_id` = 100;

-- 3. 为已有非超管默认角色补充 Plan A 新增菜单与按钮权限
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT r.`role_id`, m.`mid`
FROM `sys_role` r
JOIN (
  SELECT 1000 AS mid UNION ALL SELECT 1001 UNION ALL SELECT 10011 UNION ALL SELECT 10012
  UNION ALL SELECT 7000 UNION ALL SELECT 5000 UNION ALL SELECT 5003 UNION ALL SELECT 50031
  UNION ALL SELECT 4000 UNION ALL SELECT 7001 UNION ALL SELECT 70011
  UNION ALL SELECT 7002 UNION ALL SELECT 70021 UNION ALL SELECT 7003 UNION ALL SELECT 70031
  UNION ALL SELECT 8000
) m
WHERE r.`del_flag` = '0' AND r.`role_key` = 'operator';

INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT r.`role_id`, m.`mid`
FROM `sys_role` r
JOIN (
  SELECT 1000 AS mid UNION ALL SELECT 1001 UNION ALL SELECT 10012
  UNION ALL SELECT 7000 UNION ALL SELECT 5000 UNION ALL SELECT 5003
  UNION ALL SELECT 4000 UNION ALL SELECT 7001 UNION ALL SELECT 7002 UNION ALL SELECT 7003
  UNION ALL SELECT 8000
) m
WHERE r.`del_flag` = '0' AND r.`role_key` = 'viewer';

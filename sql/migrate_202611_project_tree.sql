-- ============================================================================
-- 增量升级脚本：建立项目树级结构（乌拉特后旗根节点归集）与树级统计导出菜单权限
-- 说明：幂等执行，可在已有 MySQL 8.0+ 数据库上安全重复运行
-- ============================================================================
USE ry_loadsim;

SET @db = DATABASE();

DROP PROCEDURE IF EXISTS `sp_upgrade_project_tree`;
DELIMITER $$
CREATE PROCEDURE `sp_upgrade_project_tree`()
BEGIN
  DECLARE v_cnt INT DEFAULT 0;
  DECLARE v_need_init_tree INT DEFAULT 0;
  DECLARE v_group_cnt INT DEFAULT 0;
  DECLARE v_child_cnt INT DEFAULT 0;
  DECLARE v_root_id BIGINT DEFAULT NULL;

  -- 1. 幂等扩展 load_project 树级字段
  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'load_project' AND COLUMN_NAME = 'parent_id';
  IF v_cnt = 0 THEN
    ALTER TABLE `load_project` ADD COLUMN `parent_id` BIGINT NOT NULL DEFAULT 0 COMMENT '父节点项目ID(0代表顶级根节点)' AFTER `project_id`;
    SET v_need_init_tree = 1;
  END IF;

  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'load_project' AND COLUMN_NAME = 'ancestors';
  IF v_cnt = 0 THEN
    ALTER TABLE `load_project` ADD COLUMN `ancestors` VARCHAR(500) NOT NULL DEFAULT '0' COMMENT '祖级列表(如 0,1,5)' AFTER `parent_id`;
  END IF;

  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'load_project' AND COLUMN_NAME = 'node_type';
  IF v_cnt = 0 THEN
    ALTER TABLE `load_project` ADD COLUMN `node_type` VARCHAR(16) NOT NULL DEFAULT 'PROJECT' COMMENT '节点类型: GROUP-区域/分组目录, PROJECT-独立测算项目' AFTER `ancestors`;
  END IF;

  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'load_project' AND COLUMN_NAME = 'order_num';
  IF v_cnt = 0 THEN
    ALTER TABLE `load_project` ADD COLUMN `order_num` INT NOT NULL DEFAULT 0 COMMENT '同级显示排序' AFTER `node_type`;
  END IF;

  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.STATISTICS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'load_project' AND INDEX_NAME = 'idx_proj_parent';
  IF v_cnt = 0 THEN
    ALTER TABLE `load_project` ADD INDEX `idx_proj_parent` (`parent_id`, `order_num`);
  END IF;

  -- 2. 若尚无任何树级分组结构，则自动建立「乌拉特后旗」根节点并将现有顶级项目归集到其下
  SELECT COUNT(*) INTO v_group_cnt FROM `load_project` WHERE `del_flag` = '0' AND `node_type` = 'GROUP';
  SELECT COUNT(*) INTO v_child_cnt FROM `load_project` WHERE `del_flag` = '0' AND `parent_id` > 0;
  SELECT COUNT(*) INTO v_cnt FROM `load_project` WHERE `del_flag` = '0';

  IF v_cnt > 0 AND (v_need_init_tree = 1 OR (v_group_cnt = 0 AND v_child_cnt = 0)) THEN
    SELECT `project_id` INTO v_root_id FROM `load_project`
    WHERE `del_flag` = '0' AND (`project_code` = 'AREA-WLTHQ' OR `project_name` = '乌拉特后旗')
    LIMIT 1;

    IF v_root_id IS NULL THEN
      INSERT INTO `load_project` (
        `parent_id`, `ancestors`, `node_type`, `order_num`,
        `project_code`, `project_name`, `region_name`, `voltage_level`, `default_year`,
        `scene_type`, `remark`, `create_by`, `create_time`, `del_flag`, `del_token`
      ) VALUES (
        0, '0', 'GROUP', 1,
        'AREA-WLTHQ', '乌拉特后旗', '乌拉特后旗', '全旗汇总', 2026,
        'GENERAL', '乌拉特后旗全域负荷与光伏测算项目汇总根节点', 'admin', NOW(), '0', 0
      );
      SET v_root_id = LAST_INSERT_ID();
    ELSE
      UPDATE `load_project`
      SET `node_type` = 'GROUP', `parent_id` = 0, `ancestors` = '0', `order_num` = 1
      WHERE `project_id` = v_root_id;
    END IF;

    UPDATE `load_project`
    SET `parent_id` = v_root_id,
        `ancestors` = CONCAT('0,', v_root_id),
        `order_num` = `project_id`
    WHERE `del_flag` = '0' AND `project_id` <> v_root_id AND `parent_id` = 0;
  END IF;
END$$
DELIMITER ;

CALL `sp_upgrade_project_tree`();
DROP PROCEDURE IF EXISTS `sp_upgrade_project_tree`;

-- 3. 幂等注册「项目树级统计与总表」菜单与导出按钮权限
INSERT INTO `sys_menu` (`menu_id`, `menu_name`, `parent_id`, `order_num`, `path`, `component`, `menu_type`, `visible`, `status`, `perms`, `icon`, `remark`) VALUES
(2009, '项目树级统计与总表', 2000, 2, '/loadsim/tree-summary', 'loadsim/ProjectTreeSummaryView', 'C', '0', '0', 'loadsim:project:summary', 'DataAnalysis', '树形项目节点光伏/屋面/负荷合并统计与总表导出'),
(20091, '导出树级统计总表', 2009, 1, '', '', 'F', '0', '0', 'loadsim:project:export', '#', '')
ON DUPLICATE KEY UPDATE
  `menu_name` = VALUES(`menu_name`),
  `parent_id` = VALUES(`parent_id`),
  `order_num` = VALUES(`order_num`),
  `path` = VALUES(`path`),
  `component` = VALUES(`component`),
  `menu_type` = VALUES(`menu_type`),
  `perms` = VALUES(`perms`),
  `icon` = VALUES(`icon`);

-- 4. 为已有具备项目管理或光伏测算权限的启用角色自动补充新菜单/导出按钮权限
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT DISTINCT rm.role_id, 2009
FROM `sys_role_menu` rm
INNER JOIN `sys_role` r ON r.role_id = rm.role_id
WHERE r.del_flag = '0' AND r.status = '0' AND r.role_key <> 'admin'
  AND rm.menu_id IN (2001, 2007);

INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT DISTINCT rm.role_id, 20091
FROM `sys_role_menu` rm
INNER JOIN `sys_role` r ON r.role_id = rm.role_id
WHERE r.del_flag = '0' AND r.status = '0' AND r.role_key <> 'admin'
  AND rm.menu_id IN (20042, 20072);

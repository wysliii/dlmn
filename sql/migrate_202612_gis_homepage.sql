-- ============================================================================
-- 2026-12 增量升级脚本：全域 GIS 地图首页菜单与 sys_map_config 扩展字段
-- 说明：幂等执行，可在已有 MySQL 8.0+ 数据库上安全重复运行
-- ============================================================================
USE `ry_loadsim`;

-- 1. 新增顶级页面菜单：全域地图首页 (menu_id = 900)
INSERT INTO `sys_menu` (`menu_id`, `menu_name`, `parent_id`, `order_num`, `path`, `component`, `menu_type`, `visible`, `status`, `perms`, `icon`, `remark`, `del_flag`)
VALUES (900, '全域地图首页', 0, 0, '/home', 'home/HomeView', 'C', '0', '0', 'loadsim:home:view', 'Compass', '基于 Three.js 的全域项目 GIS 地图首页', '0')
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

-- 2. 为非超管默认业务角色补充首页权限
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT r.`role_id`, 900
FROM `sys_role` r
WHERE r.`del_flag` = '0' AND r.`role_key` IN ('operator', 'viewer');

-- 3. 确保 sys_map_config.provider 注释与 config_json 字段更新（天地图密钥由运维在系统配置中自行填写，不预置个人密钥）
ALTER TABLE `sys_map_config`
  MODIFY COLUMN `provider` VARCHAR(32) NOT NULL DEFAULT 'AMAP' COMMENT '地图服务商标识(AMAP=高德地图 / TIANDITU=天地图 / GIS_HOME=GIS首页与大屏配置)';

SET @col_exists := (
  SELECT COUNT(*) FROM `INFORMATION_SCHEMA`.`COLUMNS`
  WHERE `TABLE_SCHEMA` = DATABASE() AND `TABLE_NAME` = 'sys_map_config' AND `COLUMN_NAME` = 'config_json'
);
SET @add_col_sql := IF(
  @col_exists = 0,
  'ALTER TABLE `sys_map_config` ADD COLUMN `config_json` TEXT COMMENT ''扩展配置JSON(如GIS_HOME大屏配置)'' AFTER `remark`',
  'SELECT 1'
);
PREPARE stmt_add_col FROM @add_col_sql;
EXECUTE stmt_add_col;
DEALLOCATE PREPARE stmt_add_col;

-- ============================================================================
-- 增量升级脚本：新增「运维管理 -> 地图管理」菜单与高德地图配置表 (sys_map_config)
-- 说明：幂等执行，可在已有 MySQL 8.0+ 数据库上安全重复运行
-- ============================================================================
USE `ry_loadsim`;

CREATE TABLE IF NOT EXISTS `sys_map_config` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `provider` VARCHAR(32) NOT NULL DEFAULT 'AMAP' COMMENT '地图服务商标识(AMAP=高德地图)',
  `enabled` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否启用(1启用 0停用)',
  `amap_key` VARCHAR(256) NOT NULL DEFAULT '' COMMENT '高德地图 Web 端 JS API Key',
  `amap_security_code` VARCHAR(256) NOT NULL DEFAULT '' COMMENT '高德地图安全密钥(securityJsCode)',
  `remark` VARCHAR(500) DEFAULT '' COMMENT '备注说明',
  `update_by` VARCHAR(64) DEFAULT '' COMMENT '最后更新人',
  `update_time` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后更新时间',
  `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `del_token` BIGINT NOT NULL DEFAULT 0 COMMENT '逻辑删除防冲突令牌(0=有效, >0=已删除主键ID)',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_map_provider` (`provider`, `del_token`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='运维管理-地图配置表';

INSERT INTO `sys_menu` (`menu_id`, `menu_name`, `parent_id`, `order_num`, `path`, `component`, `menu_type`, `visible`, `status`, `perms`, `icon`, `remark`, `del_flag`) VALUES
(6000, '运维管理', 0, 6, '/ops', NULL, 'M', '0', '0', '', 'Tools', '运维配置与基础能力管理', '0'),
(6001, '地图管理', 6000, 1, '/ops/map-manage', 'ops/MapManageView', 'C', '0', '0', 'ops:map:view', 'MapLocation', '高德地图 Key 与安全密钥配置化管理', '0'),
(60011, '地图配置修改', 6001, 1, '', '', 'F', '0', '0', 'ops:map:edit', '#', '保存、启用/停用或清空高德地图配置', '0')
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

UPDATE `sys_menu` SET `order_num` = 7 WHERE `menu_id` = 100;

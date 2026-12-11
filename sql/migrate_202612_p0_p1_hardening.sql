-- ============================================================================
-- 增量加固脚本 (2026-12 P0/P1):
--   1. 扩容 sys_role.permissions 为 VARCHAR(4000)，避免 50+ 菜单角色保存截断溢出
--   2. 补齐 load_categorized_dataset 表及高频查询二级索引
--   3. 幂等补齐全域地图首页(900)菜单及角色权限关联
-- ============================================================================
USE ry_loadsim;

ALTER TABLE `sys_role`
  MODIFY COLUMN `permissions` VARCHAR(4000) NOT NULL DEFAULT '' COMMENT '权限标识缓存';

CREATE TABLE IF NOT EXISTS `load_categorized_dataset` (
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

INSERT IGNORE INTO `sys_menu` (`menu_id`, `menu_name`, `parent_id`, `order_num`, `path`, `component`, `menu_type`, `visible`, `status`, `perms`, `icon`, `remark`, `del_flag`)
VALUES (900, '全域地图首页', 0, 0, '/home', 'home/HomeView', 'C', '0', '0', 'loadsim:home:view', 'Compass', '全域GIS能源态势与项目地图首页', '0');

INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT r.role_id, 900
FROM `sys_role` r
WHERE r.role_key IN ('operator', 'viewer') AND r.del_flag = '0';

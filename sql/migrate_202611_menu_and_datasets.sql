-- =====================================================================
-- 2026-11 菜单架构重构（项目管理中心 / 热泵管理中心 / 光伏测算中心数据管理）
-- 与多源上传数据分类持久化表 (load_categorized_dataset) 升级脚本
-- =====================================================================
USE ry_loadsim;

CREATE TABLE IF NOT EXISTS load_categorized_dataset (
  dataset_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY COMMENT '数据集主键ID',
  project_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属项目ID',
  category VARCHAR(32) NOT NULL COMMENT '数据分类: ELECTRIC_BASE / ELECTRIC_EXT / HEAT_PUMP_LOAD / PV_BASELINE',
  dataset_name VARCHAR(128) NOT NULL COMMENT '数据集名称',
  file_name VARCHAR(255) DEFAULT NULL COMMENT '原始文件名',
  unit VARCHAR(16) NOT NULL DEFAULT 'kW' COMMENT '功率单位: kW 或 W',
  scale_factor DECIMAL(12, 6) NOT NULL DEFAULT 1.000000 COMMENT '缩放系数',
  reference_cap_kw DECIMAL(12, 2) DEFAULT NULL COMMENT '光伏基准对应参考装机容量(kWp)',
  point_count INT NOT NULL DEFAULT 0 COMMENT '时序点数(24 / 样本日 / 8760)',
  series_mode VARCHAR(32) NOT NULL DEFAULT 'FULL_8760' COMMENT '序列模式: TYPICAL_24H / SAMPLE_DAYS / FULL_8760',
  total_energy_kwh DECIMAL(20, 4) DEFAULT 0 COMMENT '折算全年总电量(kWh)',
  peak_power_kw DECIMAL(16, 4) DEFAULT 0 COMMENT '峰值功率(kW)',
  timestamps_json LONGTEXT DEFAULT NULL COMMENT '时间戳列表JSON',
  series_json LONGTEXT NOT NULL COMMENT '数值序列JSON',
  is_default INT NOT NULL DEFAULT 1 COMMENT '是否当前项目该分类默认激活(1=默认, 0=备选)',
  remark VARCHAR(500) DEFAULT NULL COMMENT '备注说明',
  create_by VARCHAR(64) DEFAULT 'admin' COMMENT '创建人',
  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  del_flag CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志(0=正常, 2=已删除)',
  INDEX idx_cat_ds_proj_cat (project_id, category)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='分类保存时序负荷与出力数据集表';

-- 1. 新增【项目管理中心】一级菜单并将项目树管理、树级统计总表、工作日历迁入
INSERT IGNORE INTO sys_menu (menu_id, menu_name, parent_id, order_num, path, component, menu_type, visible, status, perms, icon, del_flag)
VALUES (1000, '项目管理中心', 0, 1, '/project-center', NULL, 'M', '0', '0', '', 'FolderOpened', '0');

UPDATE sys_menu SET parent_id = 1000, order_num = 1, menu_name = '项目树形管理' WHERE menu_id = 2001;
UPDATE sys_menu SET parent_id = 1000, order_num = 2 WHERE menu_id = 2009;
UPDATE sys_menu SET parent_id = 1000, order_num = 3 WHERE menu_id = 2005;

-- 2. 调整【电力负荷中心】排序与子菜单
UPDATE sys_menu SET order_num = 2, menu_name = '电力负荷中心' WHERE menu_id = 2000;
UPDATE sys_menu SET order_num = 1, menu_name = '电力负荷数据管理' WHERE menu_id = 2002;
UPDATE sys_menu SET order_num = 2 WHERE menu_id = 2003;
UPDATE sys_menu SET order_num = 3 WHERE menu_id = 2006;
UPDATE sys_menu SET order_num = 4 WHERE menu_id = 2004;

-- 3. 新增【热泵管理中心】一级菜单与【热泵负荷数据管理】【热泵策略与电费测算】二级菜单
INSERT IGNORE INTO sys_menu (menu_id, menu_name, parent_id, order_num, path, component, menu_type, visible, status, perms, icon, del_flag) VALUES
(5000, '热泵管理中心', 0, 3, '/heatpump-center', NULL, 'M', '0', '0', '', 'Odometer', '0'),
(5001, '热泵负荷数据管理', 5000, 1, '/heatpump/data-manage', 'loadsim/HeatPumpDataManageView', 'C', '0', '0', 'loadsim:heatpump:view', 'Upload', '0'),
(50011, '热泵数据导入与维护', 5001, 1, '', '', 'F', '0', '0', 'loadsim:heatpump:edit', '#', '0'),
(50012, '热泵数据删除', 5001, 2, '', '', 'F', '0', '0', 'loadsim:heatpump:remove', '#', '0'),
(5002, '热泵策略与电费测算', 5000, 2, '/heatpump/strategy-calc', 'loadsim/HeatPumpStrategyView', 'C', '0', '0', 'loadsim:heatpump:view', 'SetUp', '0'),
(50021, '热泵策略保存与测算', 5002, 1, '', '', 'F', '0', '0', 'loadsim:heatpump:edit', '#', '0');

-- 4. 调整【光伏测算中心】并新增【光伏出力数据管理】二级菜单
UPDATE sys_menu SET order_num = 4 WHERE menu_id = 4000;
INSERT IGNORE INTO sys_menu (menu_id, menu_name, parent_id, order_num, path, component, menu_type, visible, status, perms, icon, del_flag) VALUES
(4001, '光伏出力数据管理', 4000, 1, '/pv/baseline-data', 'loadsim/PvBaselineDataManageView', 'C', '0', '0', 'loadsim:pvdata:view', 'Upload', '0'),
(40011, '光伏数据导入与维护', 4001, 1, '', '', 'F', '0', '0', 'loadsim:pvdata:edit', '#', '0'),
(40012, '光伏数据删除', 4001, 2, '', '', 'F', '0', '0', 'loadsim:pvdata:remove', '#', '0');
UPDATE sys_menu SET parent_id = 4000, order_num = 2 WHERE menu_id = 2008;
UPDATE sys_menu SET parent_id = 4000, order_num = 3, menu_name = '光储荷情况测算' WHERE menu_id = 2007;

-- 5. 调整【组态画布中心】与【系统管理】排序
UPDATE sys_menu SET order_num = 5 WHERE menu_id = 3000;
UPDATE sys_menu SET order_num = 6 WHERE menu_id = 100;

-- 6. 补齐内置非管理员角色的 sys_role_menu 授权（幂等执行）
INSERT IGNORE INTO sys_role_menu (role_id, menu_id)
SELECT r.role_id, m.menu_id
FROM sys_role r
JOIN (
  SELECT 1000 AS menu_id UNION ALL SELECT 5000 UNION ALL SELECT 5001 UNION ALL SELECT 50011
  UNION ALL SELECT 5002 UNION ALL SELECT 50021 UNION ALL SELECT 4001 UNION ALL SELECT 40011
) m
WHERE r.role_key = 'operator' AND r.del_flag = '0';

INSERT IGNORE INTO sys_role_menu (role_id, menu_id)
SELECT r.role_id, m.menu_id
FROM sys_role r
JOIN (
  SELECT 1000 AS menu_id UNION ALL SELECT 5000 UNION ALL SELECT 5001 UNION ALL SELECT 5002 UNION ALL SELECT 4001
) m
WHERE r.role_key = 'viewer' AND r.del_flag = '0';

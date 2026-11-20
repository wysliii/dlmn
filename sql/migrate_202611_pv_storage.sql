-- 迁移脚本：新增一级菜单「光伏测算中心 (4000)」及二级菜单「光伏情况测算 (2007)」与角色权限
INSERT INTO `sys_menu` (`menu_id`, `menu_name`, `parent_id`, `order_num`, `path`, `component`, `menu_type`, `visible`, `status`, `perms`, `icon`, `remark`) VALUES
(4000, '光伏测算中心', 0, 2, '/pv-center', NULL, 'M', '0', '0', '', 'Sunny', '光伏与光储荷仿真测算一级目录'),
(2007, '光伏情况测算', 4000, 1, '/loadsim/pv-storage', 'loadsim/PvStorageCalculation', 'C', '0', '0', 'loadsim:pvstorage:view', 'Odometer', '光储荷8760小时仿真与全年节假日收益外推'),
(20071, '执行光储仿真测算', 2007, 1, '', '', 'F', '0', '0', 'loadsim:pvstorage:exec', '#', ''),
(20072, '导出光储8760报表', 2007, 2, '', '', 'F', '0', '0', 'loadsim:pvstorage:export', '#', ''),
(4002, '内置曲线参数管理', 4000, 4, '/pv/builtin-curves', 'loadsim/BuiltinCurveConfigView', 'C', '0', '0', 'loadsim:pvstorage:view', 'SetUp', '各分组内置8760曲线参数配置与年总电量等比例校准')
ON DUPLICATE KEY UPDATE
  `parent_id` = VALUES(`parent_id`),
  `order_num` = VALUES(`order_num`),
  `menu_name` = VALUES(`menu_name`);

INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT role_id, 4002 FROM `sys_role` WHERE role_key IN ('operator', 'viewer');

INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT role_id, 4000 FROM `sys_role` WHERE role_key IN ('operator', 'viewer');

INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT role_id, 2007 FROM `sys_role` WHERE role_key IN ('operator', 'viewer');

INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT role_id, 20071 FROM `sys_role` WHERE role_key = 'operator';

INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT role_id, 20072 FROM `sys_role` WHERE role_key IN ('operator', 'viewer');

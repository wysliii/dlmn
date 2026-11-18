-- 迁移脚本：在「光伏测算中心 (4000)」下新增二级菜单「混凝土屋面光伏评估 (2008)」并授予角色权限
INSERT INTO `sys_menu` (`menu_id`, `menu_name`, `parent_id`, `order_num`, `path`, `component`, `menu_type`, `visible`, `status`, `perms`, `icon`, `remark`) VALUES
(4000, '光伏测算中心', 0, 2, '/pv-center', NULL, 'M', '0', '0', '', 'Sunny', '光伏与光储荷仿真测算一级目录'),
(2008, '混凝土屋面光伏评估', 4000, 2, '/loadsim/rooftop-pv', 'loadsim/RooftopPvEvaluationView', 'C', '0', '0', 'loadsim:rooftop:view', 'Grid', '混凝土平屋面光伏组件排布与消纳约束评估')
ON DUPLICATE KEY UPDATE
  `parent_id` = VALUES(`parent_id`),
  `order_num` = VALUES(`order_num`),
  `menu_name` = VALUES(`menu_name`),
  `path` = VALUES(`path`),
  `component` = VALUES(`component`),
  `perms` = VALUES(`perms`),
  `icon` = VALUES(`icon`);

INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT role_id, 4000 FROM `sys_role` WHERE role_key IN ('operator', 'viewer');

INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT role_id, 2008 FROM `sys_role` WHERE role_key IN ('operator', 'viewer');

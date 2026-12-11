-- ============================================================================
-- 增量升级脚本：细粒度 RBAC 按钮权限补齐（角色/菜单删除与屋面/组态编辑删除权限）
-- 说明：幂等执行，可在已有 MySQL 8.0+ 数据库上安全重复运行
-- ============================================================================
USE ry_loadsim;

INSERT INTO `sys_menu` (`menu_id`, `menu_name`, `parent_id`, `order_num`, `path`, `component`, `menu_type`, `visible`, `status`, `perms`, `icon`, `remark`) VALUES
(1022, '角色删除', 102, 2, '', '', 'F', '0', '0', 'system:role:remove', '#', ''),
(1032, '菜单删除', 103, 2, '', '', 'F', '0', '0', 'system:menu:remove', '#', ''),
(20081, '屋面评估保存', 2008, 1, '', '', 'F', '0', '0', 'loadsim:rooftop:edit', '#', ''),
(3001, '组态画布编辑', 3000, 1, '', '', 'F', '0', '0', 'loadsim:scada:edit', '#', ''),
(3002, '组态画布删除', 3000, 2, '', '', 'F', '0', '0', 'loadsim:scada:remove', '#', '')
ON DUPLICATE KEY UPDATE
  `menu_name` = VALUES(`menu_name`),
  `parent_id` = VALUES(`parent_id`),
  `order_num` = VALUES(`order_num`),
  `menu_type` = VALUES(`menu_type`),
  `perms` = VALUES(`perms`);

-- 同步为负荷分析员(operator)补齐屋面评估保存与组态画布编辑菜单权限
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT r.role_id, m.menu_id
FROM `sys_role` r
JOIN (SELECT 20081 AS menu_id UNION ALL SELECT 3001) m
WHERE r.role_key = 'operator' AND r.del_flag = '0';

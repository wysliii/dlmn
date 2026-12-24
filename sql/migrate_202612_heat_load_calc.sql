-- ============================================================================
-- 供暖设计热负荷计算器（GB 50736-2012）菜单与权限幂等升级脚本
-- 变更内容：
--   1. 将二级目录 5000 更名为「供暖与热泵改造」
--   2. 在 5000 下新增首项页面 5004「供暖设计热负荷计算」(/heatpump/heat-load)
--      及按钮权限 50041 (loadsim:heatload:edit)、50042 (loadsim:heatload:export)
--   3. 原 5003/5001/5002 排序依次顺延为 2/3/4
--   4. 自动为拥有既有热泵菜单权限的存量角色补齐对应菜单与按钮授权
-- 注：方案持久化复用既有 load_project_module_config (module_key = 'HEAT_LOAD_CALC')，零新增业务表
-- ============================================================================

UPDATE `sys_menu`
   SET `menu_name` = '供暖与热泵改造',
       `remark`    = '供暖设计热负荷计算、热泵选型、负荷数据管理与策略测算'
 WHERE `menu_id` = 5000;

UPDATE `sys_menu` SET `order_num` = 2 WHERE `menu_id` = 5003 AND `parent_id` = 5000;
UPDATE `sys_menu` SET `order_num` = 3 WHERE `menu_id` = 5001 AND `parent_id` = 5000;
UPDATE `sys_menu` SET `order_num` = 4 WHERE `menu_id` = 5002 AND `parent_id` = 5000;

INSERT INTO `sys_menu` (`menu_id`, `menu_name`, `parent_id`, `order_num`, `path`, `component`, `menu_type`, `visible`, `status`, `perms`, `icon`, `remark`, `del_flag`) VALUES
(5004, '供暖设计热负荷计算', 5000, 1, '/heatpump/heat-load', 'loadsim/heatload/HeatLoadCalcView', 'C', '0', '0', 'loadsim:heatload:view', 'HotWater', 'GB 50736-2012 方案阶段峰值设计热负荷与热指标计算', '0'),
(50041, '热负荷导入与保存', 5004, 1, '', '', 'F', '0', '0', 'loadsim:heatload:edit', '#', '', '0'),
(50042, '热负荷报告导出', 5004, 2, '', '', 'F', '0', '0', 'loadsim:heatload:export', '#', '', '0')
ON DUPLICATE KEY UPDATE
  `menu_name` = VALUES(`menu_name`),
  `parent_id` = VALUES(`parent_id`),
  `order_num` = VALUES(`order_num`),
  `path` = VALUES(`path`),
  `component` = VALUES(`component`),
  `perms` = VALUES(`perms`),
  `icon` = VALUES(`icon`),
  `remark` = VALUES(`remark`),
  `del_flag` = '0';

-- 凡已拥有热泵查看权限 (5001/5002/5003) 的角色，自动授予 5004 查看与 50042 导出
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT DISTINCT rm.`role_id`, m.`mid`
FROM `sys_role_menu` rm
JOIN (SELECT 5004 AS mid UNION ALL SELECT 50042) m
WHERE rm.`menu_id` IN (5001, 5002, 5003);

-- 凡已拥有热泵编辑权限 (50011/50021/50031) 的角色，自动授予 50041 导入与保存
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT DISTINCT rm.`role_id`, 50041
FROM `sys_role_menu` rm
WHERE rm.`menu_id` IN (50011, 50021, 50031);

-- 同步刷新 sys_role.permissions 缓存字段
UPDATE `sys_role` r
SET r.`permissions` = TRIM(BOTH ',' FROM CONCAT_WS(',',
    NULLIF(r.`permissions`, ''),
    IF(FIND_IN_SET('loadsim:heatload:view', r.`permissions`) = 0 AND EXISTS (
        SELECT 1 FROM `sys_role_menu` rm WHERE rm.`role_id` = r.`role_id` AND rm.`menu_id` = 5004
    ), 'loadsim:heatload:view', NULL),
    IF(FIND_IN_SET('loadsim:heatload:edit', r.`permissions`) = 0 AND EXISTS (
        SELECT 1 FROM `sys_role_menu` rm WHERE rm.`role_id` = r.`role_id` AND rm.`menu_id` = 50041
    ), 'loadsim:heatload:edit', NULL),
    IF(FIND_IN_SET('loadsim:heatload:export', r.`permissions`) = 0 AND EXISTS (
        SELECT 1 FROM `sys_role_menu` rm WHERE rm.`role_id` = r.`role_id` AND rm.`menu_id` = 50042
    ), 'loadsim:heatload:export', NULL)
))
WHERE r.`del_flag` = '0' AND r.`role_key` <> 'admin';

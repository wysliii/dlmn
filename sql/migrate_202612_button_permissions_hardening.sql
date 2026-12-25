-- ============================================================================
-- 2026-12 按钮级细粒度权限补齐与角色增量授权迁移脚本（幂等可重复执行）
-- 适用库：MySQL 8.0+
-- 说明：补齐用户安全策略、收资外链分享、收资AI抽取、屋面CAD导出、光伏测算保存与导出、组态图纸导出按钮权限
-- ============================================================================

INSERT INTO `sys_menu` (`menu_id`, `menu_name`, `parent_id`, `order_num`, `path`, `component`, `menu_type`, `visible`, `status`, `perms`, `icon`, `remark`, `del_flag`)
VALUES
  (1014,  '安全策略配置',     101,  4, '', '', 'F', '0', '0', 'system:user:policy',        '#', '修改登录防爆破与密码安全策略', '0'),
  (10014, '收资外链分享',     1001, 4, '', '', 'F', '0', '0', 'loadsim:survey:share',      '#', '生成、管理或重置业主免登录收资填报链接', '0'),
  (10015, '收资AI智能抽取',   1001, 5, '', '', 'F', '0', '0', 'loadsim:survey:ai',         '#', '调用AI从现场文档/照片抽取收资数据与深度复核', '0'),
  (20082, '屋面CAD图纸导出',  2008, 2, '', '', 'F', '0', '0', 'loadsim:rooftop:export',    '#', '导出屋面光伏1:1 CAD排布SVG图纸', '0'),
  (40031, '光伏测算执行与保存', 4003, 1, '', '', 'F', '0', '0', 'loadsim:pvestimate:edit',   '#', '保存光伏发电量测算方案、同步基准库及跳过缓存重算', '0'),
  (40032, '光伏8760结果导出', 4003, 2, '', '', 'F', '0', '0', 'loadsim:pvestimate:export', '#', '导出8760小时光伏发电量CSV明细', '0'),
  (3003,  '组态图纸与模型导出', 3000, 3, '', '', 'F', '0', '0', 'loadsim:scada:export',      '#', '导出组态SVG/PNG/3D HTML/GLB及工程JSON', '0')
ON DUPLICATE KEY UPDATE
  `menu_name` = VALUES(`menu_name`),
  `parent_id` = VALUES(`parent_id`),
  `order_num` = VALUES(`order_num`),
  `menu_type` = VALUES(`menu_type`),
  `perms`     = VALUES(`perms`),
  `del_flag`  = '0';

-- 1. 已拥有用户修改权限(1012)的角色自动补充安全策略配置(1014)
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT rm.`role_id`, 1014 FROM `sys_role_menu` rm WHERE rm.`menu_id` = 1012;

-- 2. 已拥有收资编辑保存(10011)的角色自动补充收资外链分享(10014)与收资AI智能抽取(10015)
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT rm.`role_id`, 10014 FROM `sys_role_menu` rm WHERE rm.`menu_id` = 10011;

INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT rm.`role_id`, 10015 FROM `sys_role_menu` rm WHERE rm.`menu_id` = 10011;

-- 3. 已拥有屋面光伏排布评估(2008)的角色自动补充屋面CAD图纸导出(20082)
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT rm.`role_id`, 20082 FROM `sys_role_menu` rm WHERE rm.`menu_id` = 2008;

-- 4. 已拥有光伏发电量计算(4003)的非只读角色(同时具备 20071 或 20081 或 40011)自动补充光伏测算执行与保存(40031)
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT DISTINCT rm.`role_id`, 40031
FROM `sys_role_menu` rm
WHERE rm.`menu_id` = 4003
  AND EXISTS (
    SELECT 1 FROM `sys_role_menu` w
    WHERE w.`role_id` = rm.`role_id` AND w.`menu_id` IN (20071, 20081, 40011, 20012)
  );

-- 5. 已拥有光伏发电量计算(4003)的角色自动补充光伏8760结果导出(40032)
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT rm.`role_id`, 40032 FROM `sys_role_menu` rm WHERE rm.`menu_id` = 4003;

-- 6. 已拥有组态画布中心(3000)的角色自动补充组态图纸与模型导出(3003)
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT rm.`role_id`, 3003 FROM `sys_role_menu` rm WHERE rm.`menu_id` = 3000;

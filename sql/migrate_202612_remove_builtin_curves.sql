-- 下线已废弃的「通用基准曲线配置」菜单（menu_id = 4002, /pv/builtin-curves）
-- 电力负荷与光伏出力均已统一接入 8760 小时时序模拟，热泵亦预留 8760 模拟接入路径。
-- 本脚本可重复幂等执行，仅清理历史遗留的通用基准曲线配置菜单及角色关联。

DELETE FROM `sys_role_menu`
WHERE `menu_id` = 4002
  AND EXISTS (
    SELECT 1 FROM `sys_menu`
    WHERE `menu_id` = 4002
      AND (`path` = '/pv/builtin-curves' OR `component` = 'loadsim/BuiltinCurveConfigView')
  );

DELETE FROM `sys_menu`
WHERE `menu_id` = 4002
  AND (`path` = '/pv/builtin-curves' OR `component` = 'loadsim/BuiltinCurveConfigView');

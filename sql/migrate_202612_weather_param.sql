-- ============================================================================
-- 增量迁移脚本：GB 50736-2012 室外气象参数库表 (sys_weather_param) 与运维菜单
-- 适用环境：存量 MySQL 8.0+ 幂等执行（后端启动亦会自动初始化表结构、菜单及默认 14 城种子）
-- ============================================================================

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `sys_weather_param` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `city_key` VARCHAR(64) NOT NULL COMMENT '城市唯一编码(如 HOHHOT / BAYANNUR_LINHE)',
  `province_name` VARCHAR(64) NOT NULL DEFAULT '内蒙古自治区' COMMENT '省份/自治区',
  `league_city` VARCHAR(64) NOT NULL DEFAULT '' COMMENT '所属盟市/地级市',
  `city_name` VARCHAR(64) NOT NULL COMMENT '展示城市名(如 巴彦淖尔(临河))',
  `station_name` VARCHAR(64) NOT NULL DEFAULT '' COMMENT '气象台站名(如 临河)',
  `station_id` VARCHAR(32) NOT NULL DEFAULT '' COMMENT '国家气象台站编号(如 53513)',
  `is_estimated` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否概算参考(0=GB50736附录A台站, 1=无独立台站概算)',
  `source_desc` VARCHAR(128) NOT NULL DEFAULT '' COMMENT '规范出处说明',
  `statistics_years` VARCHAR(32) NOT NULL DEFAULT '1971-2000' COMMENT '规范统计年份',
  `latitude_dms` VARCHAR(32) DEFAULT '' COMMENT '北纬(度分)',
  `longitude_dms` VARCHAR(32) DEFAULT '' COMMENT '东经(度分)',
  `latitude` DECIMAL(10, 6) DEFAULT NULL COMMENT 'WGS-84 纬度',
  `longitude` DECIMAL(10, 6) DEFAULT NULL COMMENT 'WGS-84 经度',
  `elevation_m` DECIMAL(8, 2) DEFAULT NULL COMMENT '台站海拔(m)',
  `heating_outdoor_temp_c` DECIMAL(6, 2) NOT NULL COMMENT '供暖室外计算温度(℃)',
  `winter_ventilation_temp_c` DECIMAL(6, 2) DEFAULT NULL COMMENT '冬季通风室外计算温度(℃)',
  `winter_ac_temp_c` DECIMAL(6, 2) DEFAULT NULL COMMENT '冬季空调室外计算温度(℃)',
  `winter_ac_rh_pct` INT DEFAULT NULL COMMENT '冬季空调室外计算相对湿度(%)',
  `winter_avg_wind_speed` DECIMAL(6, 2) DEFAULT NULL COMMENT '冬季室外平均风速(m/s)',
  `winter_prevailing_dir` VARCHAR(32) DEFAULT '' COMMENT '冬季最多风向',
  `winter_pressure_hpa` DECIMAL(8, 2) DEFAULT NULL COMMENT '冬季大气压力(hPa)',
  `winter_sunshine_pct` INT DEFAULT NULL COMMENT '冬季日照率(%)',
  `max_frost_depth_cm` INT DEFAULT NULL COMMENT '最大冻土深度(cm)',
  `annual_mean_temp_c` DECIMAL(6, 2) DEFAULT NULL COMMENT '年平均温度(℃)',
  `summer_ac_dry_bulb_c` DECIMAL(6, 2) DEFAULT NULL COMMENT '夏季空调室外计算干球温度(℃)',
  `summer_ac_wet_bulb_c` DECIMAL(6, 2) DEFAULT NULL COMMENT '夏季空调室外计算湿球温度(℃)',
  `summer_ac_daily_mean_c` DECIMAL(6, 2) DEFAULT NULL COMMENT '夏季空调室外计算日平均温度(℃)',
  `summer_ventilation_temp_c` DECIMAL(6, 2) DEFAULT NULL COMMENT '夏季通风室外计算温度(℃)',
  `summer_ventilation_rh_pct` INT DEFAULT NULL COMMENT '夏季通风室外计算相对湿度(%)',
  `summer_avg_wind_speed` DECIMAL(6, 2) DEFAULT NULL COMMENT '夏季室外平均风速(m/s)',
  `summer_pressure_hpa` DECIMAL(8, 2) DEFAULT NULL COMMENT '夏季大气压力(hPa)',
  `days_le_5c` INT DEFAULT NULL COMMENT '日平均温度<=5℃天数(d)',
  `period_le_5c` VARCHAR(32) DEFAULT '' COMMENT '日平均温度<=5℃起止日期',
  `avg_temp_le_5c` DECIMAL(6, 2) DEFAULT NULL COMMENT '日平均温度<=5℃期间平均温度(℃)',
  `days_le_8c` INT DEFAULT NULL COMMENT '日平均温度<=8℃天数(d)',
  `period_le_8c` VARCHAR(32) DEFAULT '' COMMENT '日平均温度<=8℃起止日期',
  `avg_temp_le_8c` DECIMAL(6, 2) DEFAULT NULL COMMENT '日平均温度<=8℃期间平均温度(℃)',
  `extreme_max_temp_c` DECIMAL(6, 2) DEFAULT NULL COMMENT '极端最高气温(℃)',
  `extreme_min_temp_c` DECIMAL(6, 2) DEFAULT NULL COMMENT '极端最低气温(℃)',
  `aliases` VARCHAR(500) DEFAULT '' COMMENT '下辖旗县区匹配别名(逗号分隔)',
  `sort_order` INT NOT NULL DEFAULT 0 COMMENT '展示排序',
  `status` CHAR(1) NOT NULL DEFAULT '0' COMMENT '状态(0正常启用 1停用)',
  `remark` VARCHAR(500) DEFAULT '' COMMENT '备注说明',
  `create_by` VARCHAR(64) DEFAULT 'system' COMMENT '创建人',
  `create_time` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by` VARCHAR(64) DEFAULT 'system' COMMENT '最后更新人',
  `update_time` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后更新时间',
  `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志(0存在 2删除)',
  `del_token` BIGINT NOT NULL DEFAULT 0 COMMENT '逻辑删除唯一防冲突令牌(0=有效, >0=已删除ID)',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_weather_city_key` (`city_key`, `del_token`),
  KEY `idx_weather_prov_status` (`province_name`, `status`, `sort_order`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='运维管理-GB50736室外空气计算气象参数表';

-- 运维管理下注册「气象参数管理」菜单与按钮权限
INSERT INTO `sys_menu` (`menu_id`, `menu_name`, `parent_id`, `order_num`, `path`, `component`, `menu_type`, `visible`, `status`, `perms`, `icon`, `remark`)
SELECT 6002, '气象参数管理', 6000, 2, '/ops/weather-param', 'ops/WeatherParamManageView', 'C', '0', '0', 'ops:weather:view', 'PartlyCloudy', 'GB 50736-2012 室外空气计算参数与城市气象台站库管理'
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `menu_id` = 6002);

INSERT INTO `sys_menu` (`menu_id`, `menu_name`, `parent_id`, `order_num`, `path`, `component`, `menu_type`, `visible`, `status`, `perms`, `icon`, `remark`)
SELECT 60021, '气象参数维护', 6002, 1, '', '', 'F', '0', '0', 'ops:weather:edit', '#', '新增、修改、启停或恢复 GB 50736 规范气象参数'
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `menu_id` = 60021);

INSERT INTO `sys_menu` (`menu_id`, `menu_name`, `parent_id`, `order_num`, `path`, `component`, `menu_type`, `visible`, `status`, `perms`, `icon`, `remark`)
SELECT 60022, '气象参数删除', 6002, 2, '', '', 'F', '0', '0', 'ops:weather:remove', '#', '删除气象参数条目'
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `menu_id` = 60022);

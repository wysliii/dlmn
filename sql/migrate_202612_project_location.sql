-- ============================================================================
-- 2026-12 增量升级脚本：为 load_project 表新增标准地理位置（省市区、详细地址与 WGS-84 经纬度）
-- 说明：幂等执行，兼容 MySQL 8.0+，不依赖 ADD COLUMN IF NOT EXISTS
-- ============================================================================
USE `ry_loadsim`;

DROP PROCEDURE IF EXISTS `sp_loadsim_add_project_location_cols`;
DELIMITER $$
CREATE PROCEDURE `sp_loadsim_add_project_location_cols`()
BEGIN
  IF NOT EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'load_project' AND COLUMN_NAME = 'province_name') THEN
    ALTER TABLE `load_project` ADD COLUMN `province_name` VARCHAR(64) DEFAULT '' COMMENT '所在省份/自治区/直辖市' AFTER `region_name`;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'load_project' AND COLUMN_NAME = 'city_name') THEN
    ALTER TABLE `load_project` ADD COLUMN `city_name` VARCHAR(64) DEFAULT '' COMMENT '所在城市/盟市' AFTER `province_name`;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'load_project' AND COLUMN_NAME = 'district_name') THEN
    ALTER TABLE `load_project` ADD COLUMN `district_name` VARCHAR(64) DEFAULT '' COMMENT '所在区县/旗' AFTER `city_name`;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'load_project' AND COLUMN_NAME = 'location_address') THEN
    ALTER TABLE `load_project` ADD COLUMN `location_address` VARCHAR(255) DEFAULT '' COMMENT '详细地址/地标' AFTER `district_name`;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'load_project' AND COLUMN_NAME = 'longitude') THEN
    ALTER TABLE `load_project` ADD COLUMN `longitude` DECIMAL(10, 6) DEFAULT NULL COMMENT '标准WGS-84经度(°E)' AFTER `location_address`;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'load_project' AND COLUMN_NAME = 'latitude') THEN
    ALTER TABLE `load_project` ADD COLUMN `latitude` DECIMAL(10, 6) DEFAULT NULL COMMENT '标准WGS-84纬度(°N)' AFTER `longitude`;
  END IF;
END$$
DELIMITER ;

CALL `sp_loadsim_add_project_location_cols`();
DROP PROCEDURE IF EXISTS `sp_loadsim_add_project_location_cols`;

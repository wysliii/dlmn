-- ============================================================================
-- 增量升级脚本：支持项目场景画像 (scene_type) 与项目级独立日历隔离 (sys_load_calendar.project_id)
-- Date: 2026-11
-- ============================================================================
USE ry_loadsim;

SET @db = DATABASE();

-- 1. 为 load_project 增加 scene_type 字段
SET @sql = (SELECT IF(
  (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
   WHERE TABLE_SCHEMA=@db AND TABLE_NAME='load_project' AND COLUMN_NAME='scene_type') = 0,
  "ALTER TABLE load_project ADD COLUMN scene_type VARCHAR(32) NOT NULL DEFAULT 'GENERAL' COMMENT '场景画像: GENERAL / OFFICE / SCHOOL / HOSPITAL_24H / NORTH_HEATING' AFTER default_year",
  'SELECT 1'
));
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 2. 将 sys_load_calendar 升级为带自增主键 id 与 project_id (0=全局基准, >0=项目覆盖)
SET @sql = (SELECT IF(
  (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
   WHERE TABLE_SCHEMA=@db AND TABLE_NAME='sys_load_calendar' AND COLUMN_NAME='project_id') = 0,
  "ALTER TABLE sys_load_calendar DROP PRIMARY KEY, ADD COLUMN id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY FIRST, ADD COLUMN project_id BIGINT NOT NULL DEFAULT 0 COMMENT '0=全局基准, >0=项目覆盖' AFTER id, ADD UNIQUE KEY uk_cal_proj_date (project_id, cal_date), ADD INDEX idx_cal_proj_ym_type (project_id, cal_year, cal_month, day_type)",
  'SELECT 1'
));
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

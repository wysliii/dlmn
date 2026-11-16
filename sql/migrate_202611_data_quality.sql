USE ry_loadsim;

-- 1. Backup existing tables before migration
CREATE TABLE IF NOT EXISTS load_import_batch_bak_202611 AS SELECT * FROM load_import_batch;
CREATE TABLE IF NOT EXISTS load_raw_data_bak_202611 AS SELECT * FROM load_raw_data;

-- 2. Add new columns idempotently
SET @db = DATABASE();

SET @sql = (SELECT IF(
  (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='load_import_batch' AND COLUMN_NAME='meter_code') = 0,
  "ALTER TABLE load_import_batch ADD COLUMN meter_code VARCHAR(128) NOT NULL DEFAULT 'DEFAULT_METER' COMMENT '表计编码' AFTER file_name",
  'SELECT 1'
));
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (SELECT IF(
  (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='load_import_batch' AND COLUMN_NAME='granularity_min') = 0,
  "ALTER TABLE load_import_batch ADD COLUMN granularity_min INT NOT NULL DEFAULT 60 COMMENT '原始采样粒度(分钟)' AFTER meter_name",
  'SELECT 1'
));
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (SELECT IF(
  (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='load_raw_data' AND COLUMN_NAME='meter_code') = 0,
  "ALTER TABLE load_raw_data ADD COLUMN meter_code VARCHAR(128) NOT NULL DEFAULT 'DEFAULT_METER' COMMENT '表计编码' AFTER batch_id",
  'SELECT 1'
));
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (SELECT IF(
  (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='load_raw_data' AND COLUMN_NAME='sample_count') = 0,
  "ALTER TABLE load_raw_data ADD COLUMN sample_count INT NOT NULL DEFAULT 1 COMMENT '该小时归并采样点数' AFTER reactive_power",
  'SELECT 1'
));
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = (SELECT IF(
  (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='load_aggregated_data' AND COLUMN_NAME='quality_status') = 0,
  "ALTER TABLE load_aggregated_data ADD COLUMN quality_status VARCHAR(32) NOT NULL DEFAULT 'NORMAL' COMMENT '质量状态' AFTER is_complete_day",
  'SELECT 1'
));
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 3. Create load_quality_issue table
CREATE TABLE IF NOT EXISTS load_quality_issue (
  issue_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '异常记录ID',
  project_id BIGINT NOT NULL COMMENT '所属项目ID',
  data_date DATE DEFAULT NULL COMMENT '异常日期',
  rule_code VARCHAR(64) NOT NULL COMMENT '规则编码',
  severity VARCHAR(16) NOT NULL DEFAULT 'MEDIUM' COMMENT '严重程度',
  status VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT '处置状态',
  summary VARCHAR(1000) NOT NULL COMMENT '异常说明',
  day_avg_power DECIMAL(16, 6) DEFAULT NULL COMMENT '白天平均有功功率(W)',
  night_avg_power DECIMAL(16, 6) DEFAULT NULL COMMENT '夜间平均有功功率(W)',
  daily_energy DECIMAL(20, 6) DEFAULT NULL COMMENT '当日总电量(Wh)',
  handle_action VARCHAR(32) DEFAULT NULL COMMENT '处置动作',
  handle_by VARCHAR(64) DEFAULT NULL COMMENT '处置人',
  handle_time DATETIME DEFAULT NULL COMMENT '处置时间',
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '检出时间',
  PRIMARY KEY (issue_id),
  KEY idx_qual_proj_date (project_id, data_date),
  KEY idx_qual_proj_status (project_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='负荷数据质量异常记录表';

-- 4. Repair 96-point / sub-hour duplicate rows within the same batch by averaging instead of summing
CREATE TEMPORARY TABLE tmp_dedup_raw AS
SELECT
  MIN(id) AS keep_id,
  project_id,
  batch_id,
  COALESCE(NULLIF(meter_code, ''), 'DEFAULT_METER') AS meter_code,
  MIN(source_file) AS source_file,
  data_date,
  MIN(sample_mode) AS sample_mode,
  MIN(time_point) AS time_point,
  hour_index,
  AVG(active_power) AS avg_active_power,
  AVG(reactive_power) AS avg_reactive_power,
  SUM(sample_count) AS total_samples,
  MIN(create_time) AS create_time
FROM load_raw_data
GROUP BY project_id, batch_id, COALESCE(NULLIF(meter_code, ''), 'DEFAULT_METER'), data_date, hour_index;

TRUNCATE TABLE load_raw_data;

INSERT INTO load_raw_data (id, project_id, batch_id, meter_code, source_file, data_date, sample_mode, time_point, hour_index, active_power, reactive_power, sample_count, create_time)
SELECT keep_id, project_id, batch_id, meter_code, source_file, data_date, sample_mode, time_point, hour_index, avg_active_power, avg_reactive_power, total_samples, create_time
FROM tmp_dedup_raw;

DROP TEMPORARY TABLE tmp_dedup_raw;

-- Update batch granularity_min & record_count
UPDATE load_import_batch b
LEFT JOIN (
  SELECT batch_id, COUNT(*) AS cnt, MAX(sample_count) AS max_sc
  FROM load_raw_data
  GROUP BY batch_id
) r ON b.batch_id = r.batch_id
SET b.record_count = COALESCE(r.cnt, b.record_count),
    b.granularity_min = CASE
      WHEN COALESCE(r.max_sc, 1) >= 4 THEN 15
      WHEN COALESCE(r.max_sc, 1) = 2 THEN 30
      ELSE 60
    END;

-- 5. Seed menu 2006 / 20061 and role permissions
INSERT IGNORE INTO sys_menu (menu_id, menu_name, parent_id, order_num, path, component, menu_type, visible, status, perms, icon, remark)
VALUES
(2006, '数据质量检查', 2000, 4, '/loadsim/data-quality', 'loadsim/DataQualityView', 'C', '0', '0', 'loadsim:quality:list', 'WarnTriangleFilled', '负荷异常日检测、寒暑假识别与人工处置'),
(20061, '异常处理', 2006, 1, '', '', 'F', '0', '0', 'loadsim:quality:handle', '#', '');

UPDATE sys_menu SET order_num = 4 WHERE menu_id = 2006;
UPDATE sys_menu SET order_num = 5 WHERE menu_id = 2004;
UPDATE sys_menu SET order_num = 6 WHERE menu_id = 2005;

INSERT IGNORE INTO sys_role_menu (role_id, menu_id)
SELECT role_id, 2006 FROM sys_role WHERE role_key IN ('admin', 'operator', 'viewer');

INSERT IGNORE INTO sys_role_menu (role_id, menu_id)
SELECT role_id, 20061 FROM sys_role WHERE role_key IN ('admin', 'operator');

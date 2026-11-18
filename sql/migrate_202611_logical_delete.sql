-- ============================================================================
-- 增量升级脚本：全表逻辑删除支持 (del_flag + del_token)
-- 说明：幂等执行，可在已有 MySQL 8.0+ 数据库上安全重复运行
-- ============================================================================
USE ry_loadsim;

SET @db = DATABASE();

DROP PROCEDURE IF EXISTS `sp_add_logical_delete_cols`;
DELIMITER $$
CREATE PROCEDURE `sp_add_logical_delete_cols`()
BEGIN
  DECLARE v_cnt INT DEFAULT 0;

  -- 1. 为 13 张实体表幂等添加 del_flag
  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='load_project' AND COLUMN_NAME='del_flag';
  IF v_cnt = 0 THEN ALTER TABLE `load_project` ADD COLUMN `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）'; END IF;

  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='load_import_batch' AND COLUMN_NAME='del_flag';
  IF v_cnt = 0 THEN ALTER TABLE `load_import_batch` ADD COLUMN `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）'; END IF;

  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='load_raw_data' AND COLUMN_NAME='del_flag';
  IF v_cnt = 0 THEN ALTER TABLE `load_raw_data` ADD COLUMN `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）'; END IF;

  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='load_aggregated_data' AND COLUMN_NAME='del_flag';
  IF v_cnt = 0 THEN ALTER TABLE `load_aggregated_data` ADD COLUMN `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）'; END IF;

  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='load_sim_task' AND COLUMN_NAME='del_flag';
  IF v_cnt = 0 THEN ALTER TABLE `load_sim_task` ADD COLUMN `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）'; END IF;

  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='load_simulated_8760' AND COLUMN_NAME='del_flag';
  IF v_cnt = 0 THEN ALTER TABLE `load_simulated_8760` ADD COLUMN `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）'; END IF;

  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='sys_load_calendar' AND COLUMN_NAME='del_flag';
  IF v_cnt = 0 THEN ALTER TABLE `sys_load_calendar` ADD COLUMN `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）'; END IF;

  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='sys_menu' AND COLUMN_NAME='del_flag';
  IF v_cnt = 0 THEN ALTER TABLE `sys_menu` ADD COLUMN `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）'; END IF;

  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='load_quality_issue' AND COLUMN_NAME='del_flag';
  IF v_cnt = 0 THEN ALTER TABLE `load_quality_issue` ADD COLUMN `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）'; END IF;

  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='sys_user' AND COLUMN_NAME='del_flag';
  IF v_cnt = 0 THEN ALTER TABLE `sys_user` ADD COLUMN `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）'; END IF;

  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='sys_role' AND COLUMN_NAME='del_flag';
  IF v_cnt = 0 THEN ALTER TABLE `sys_role` ADD COLUMN `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）'; END IF;

  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='manual_day_data' AND COLUMN_NAME='del_flag';
  IF v_cnt = 0 THEN ALTER TABLE `manual_day_data` ADD COLUMN `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）'; END IF;

  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='load_project_module_config' AND COLUMN_NAME='del_flag';
  IF v_cnt = 0 THEN ALTER TABLE `load_project_module_config` ADD COLUMN `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）'; END IF;

  -- 2. 为含唯一业务约束的 7 张表幂等添加 del_token 并升级唯一索引
  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='load_project' AND COLUMN_NAME='del_token';
  IF v_cnt = 0 THEN ALTER TABLE `load_project` ADD COLUMN `del_token` BIGINT NOT NULL DEFAULT 0 COMMENT '逻辑删除防冲突令牌(0=有效, >0=已删除主键ID)'; END IF;
  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='load_project' AND INDEX_NAME='uk_project_code' AND COLUMN_NAME='del_token';
  IF v_cnt = 0 THEN
    SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='load_project' AND INDEX_NAME='uk_project_code';
    IF v_cnt > 0 THEN ALTER TABLE `load_project` DROP INDEX `uk_project_code`; END IF;
    ALTER TABLE `load_project` ADD UNIQUE KEY `uk_project_code` (`project_code`, `del_token`);
  END IF;

  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='load_aggregated_data' AND COLUMN_NAME='del_token';
  IF v_cnt = 0 THEN ALTER TABLE `load_aggregated_data` ADD COLUMN `del_token` BIGINT NOT NULL DEFAULT 0 COMMENT '逻辑删除防冲突令牌(0=有效, >0=已删除主键ID)'; END IF;
  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='load_aggregated_data' AND INDEX_NAME='uk_proj_date_hour' AND COLUMN_NAME='del_token';
  IF v_cnt = 0 THEN
    SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='load_aggregated_data' AND INDEX_NAME='uk_proj_date_hour';
    IF v_cnt > 0 THEN ALTER TABLE `load_aggregated_data` DROP INDEX `uk_proj_date_hour`; END IF;
    ALTER TABLE `load_aggregated_data` ADD UNIQUE KEY `uk_proj_date_hour` (`project_id`, `data_date`, `hour_index`, `del_token`);
  END IF;

  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='sys_load_calendar' AND COLUMN_NAME='del_token';
  IF v_cnt = 0 THEN ALTER TABLE `sys_load_calendar` ADD COLUMN `del_token` BIGINT NOT NULL DEFAULT 0 COMMENT '逻辑删除防冲突令牌(0=有效, >0=已删除主键ID)'; END IF;
  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='sys_load_calendar' AND INDEX_NAME='uk_cal_proj_date' AND COLUMN_NAME='del_token';
  IF v_cnt = 0 THEN
    SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='sys_load_calendar' AND INDEX_NAME='uk_cal_proj_date';
    IF v_cnt > 0 THEN ALTER TABLE `sys_load_calendar` DROP INDEX `uk_cal_proj_date`; END IF;
    ALTER TABLE `sys_load_calendar` ADD UNIQUE KEY `uk_cal_proj_date` (`project_id`, `cal_date`, `del_token`);
  END IF;

  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='sys_user' AND COLUMN_NAME='del_token';
  IF v_cnt = 0 THEN ALTER TABLE `sys_user` ADD COLUMN `del_token` BIGINT NOT NULL DEFAULT 0 COMMENT '逻辑删除防冲突令牌(0=有效, >0=已删除主键ID)'; END IF;
  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='sys_user' AND INDEX_NAME='uk_username' AND COLUMN_NAME='del_token';
  IF v_cnt = 0 THEN
    SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='sys_user' AND INDEX_NAME='uk_username';
    IF v_cnt > 0 THEN ALTER TABLE `sys_user` DROP INDEX `uk_username`; END IF;
    ALTER TABLE `sys_user` ADD UNIQUE KEY `uk_username` (`username`, `del_token`);
  END IF;

  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='sys_role' AND COLUMN_NAME='del_token';
  IF v_cnt = 0 THEN ALTER TABLE `sys_role` ADD COLUMN `del_token` BIGINT NOT NULL DEFAULT 0 COMMENT '逻辑删除防冲突令牌(0=有效, >0=已删除主键ID)'; END IF;
  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='sys_role' AND INDEX_NAME='uk_role_key' AND COLUMN_NAME='del_token';
  IF v_cnt = 0 THEN
    SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='sys_role' AND INDEX_NAME='uk_role_key';
    IF v_cnt > 0 THEN ALTER TABLE `sys_role` DROP INDEX `uk_role_key`; END IF;
    ALTER TABLE `sys_role` ADD UNIQUE KEY `uk_role_key` (`role_key`, `del_token`);
  END IF;

  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='manual_day_data' AND COLUMN_NAME='del_token';
  IF v_cnt = 0 THEN ALTER TABLE `manual_day_data` ADD COLUMN `del_token` BIGINT NOT NULL DEFAULT 0 COMMENT '逻辑删除防冲突令牌(0=有效, >0=已删除主键ID)'; END IF;
  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='manual_day_data' AND INDEX_NAME='uk_manual_proj_date' AND COLUMN_NAME='del_token';
  IF v_cnt = 0 THEN
    SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='manual_day_data' AND INDEX_NAME='uk_manual_proj_date';
    IF v_cnt > 0 THEN ALTER TABLE `manual_day_data` DROP INDEX `uk_manual_proj_date`; END IF;
    ALTER TABLE `manual_day_data` ADD UNIQUE KEY `uk_manual_proj_date` (`project_id`, `data_date`, `del_token`);
  END IF;

  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='load_project_module_config' AND COLUMN_NAME='del_token';
  IF v_cnt = 0 THEN ALTER TABLE `load_project_module_config` ADD COLUMN `del_token` BIGINT NOT NULL DEFAULT 0 COMMENT '逻辑删除防冲突令牌(0=有效, >0=已删除主键ID)'; END IF;
  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='load_project_module_config' AND INDEX_NAME='uk_proj_module_cfg' AND COLUMN_NAME='del_token';
  IF v_cnt = 0 THEN
    SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA=@db AND TABLE_NAME='load_project_module_config' AND INDEX_NAME='uk_proj_module_cfg';
    IF v_cnt > 0 THEN ALTER TABLE `load_project_module_config` DROP INDEX `uk_proj_module_cfg`; END IF;
    ALTER TABLE `load_project_module_config` ADD UNIQUE KEY `uk_proj_module_cfg` (`project_id`, `module_key`, `del_token`);
  END IF;
END$$
DELIMITER ;

CALL `sp_add_logical_delete_cols`();
DROP PROCEDURE IF EXISTS `sp_add_logical_delete_cols`;

-- ============================================================================
-- 增量升级脚本：细粒度(单子项目级)数据权限、审计日志完整性防篡改与上下级项目联动失效标记
-- 说明：幂等执行，可在已有 MySQL 8.0+ 数据库上安全重复运行
-- ============================================================================
USE ry_loadsim;

SET @db = DATABASE();

CREATE TABLE IF NOT EXISTS `sys_role_project` (
  `role_id` BIGINT NOT NULL COMMENT '角色ID',
  `project_id` BIGINT NOT NULL COMMENT '授权项目或分组ID',
  PRIMARY KEY (`role_id`, `project_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='角色与项目数据权限关联表';

CREATE TABLE IF NOT EXISTS `sys_user_project` (
  `user_id` BIGINT NOT NULL COMMENT '用户ID',
  `project_id` BIGINT NOT NULL COMMENT '授权项目或分组ID',
  PRIMARY KEY (`user_id`, `project_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户与单个子项目数据权限关联表';

DROP PROCEDURE IF EXISTS `sp_upgrade_security_audit_linkage`;
DELIMITER $$
CREATE PROCEDURE `sp_upgrade_security_audit_linkage`()
BEGIN
  DECLARE v_cnt INT DEFAULT 0;

  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'sys_role' AND COLUMN_NAME = 'data_scope';
  IF v_cnt = 0 THEN
    ALTER TABLE `sys_role` ADD COLUMN `data_scope` CHAR(1) NOT NULL DEFAULT '1'
      COMMENT '项目数据权限范围(1全部 2指定项目/子项目 3仅本人创建)' AFTER `status`;
  END IF;

  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'sys_user' AND COLUMN_NAME = 'data_scope';
  IF v_cnt = 0 THEN
    ALTER TABLE `sys_user` ADD COLUMN `data_scope` CHAR(1) NOT NULL DEFAULT '0'
      COMMENT '项目数据权限范围(0继承角色 1全部 2指定项目/子项目 3仅本人创建)' AFTER `status`;
  END IF;

  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'sys_user' AND COLUMN_NAME = 'pwd_ver';
  IF v_cnt = 0 THEN
    ALTER TABLE `sys_user` ADD COLUMN `pwd_ver` BIGINT NOT NULL DEFAULT 0
      COMMENT '密码安全版本号(修改或重置密码后自增，使旧Token立即失效)' AFTER `data_scope`;
  END IF;

  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'sys_oper_log' AND COLUMN_NAME = 'project_name';
  IF v_cnt = 0 THEN
    ALTER TABLE `sys_oper_log` ADD COLUMN `project_name` VARCHAR(128) DEFAULT NULL
      COMMENT '关联项目名称快照' AFTER `project_id`;
  END IF;

  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'sys_oper_log' AND COLUMN_NAME = 'record_hash';
  IF v_cnt = 0 THEN
    ALTER TABLE `sys_oper_log` ADD COLUMN `record_hash` VARCHAR(64) DEFAULT NULL
      COMMENT 'SHA-256防篡改完整性摘要' AFTER `cost_time`;
  END IF;

  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'load_project_module_config' AND COLUMN_NAME = 'stale_flag';
  IF v_cnt = 0 THEN
    ALTER TABLE `load_project_module_config` ADD COLUMN `stale_flag` INT NOT NULL DEFAULT 0
      COMMENT '过期失效标志(0最新有效 1上游变更待重算)' AFTER `result_json`;
  END IF;

  SELECT COUNT(*) INTO v_cnt FROM INFORMATION_SCHEMA.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'load_project_module_config' AND COLUMN_NAME = 'stale_reason';
  IF v_cnt = 0 THEN
    ALTER TABLE `load_project_module_config` ADD COLUMN `stale_reason` VARCHAR(255) DEFAULT NULL
      COMMENT '过期失效原因说明' AFTER `stale_flag`;
  END IF;
END$$
DELIMITER ;

CALL `sp_upgrade_security_audit_linkage`();
DROP PROCEDURE IF EXISTS `sp_upgrade_security_audit_linkage`;

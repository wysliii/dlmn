-- ============================================================================
-- 增量迁移脚本：登录失败锁定持久化策略 + 精细化用户管理档案与安全字段
-- 适用数据库：MySQL 8.0+ (系统启动时 DataSeedInitializer 亦会自动幂等执行)
-- ============================================================================

USE `ry_loadsim`;

CREATE TABLE IF NOT EXISTS `sys_security_policy` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `policy_key` VARCHAR(32) NOT NULL DEFAULT 'DEFAULT' COMMENT '策略标识(DEFAULT=系统全局策略)',
  `login_lock_enabled` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否开启登录失败锁定(1开启 0关闭)',
  `max_login_attempts` INT NOT NULL DEFAULT 5 COMMENT '最大连续登录失败次数(1~20)',
  `lock_mode` VARCHAR(16) NOT NULL DEFAULT 'TIMED' COMMENT '锁定方式: TIMED=定时自动解锁, PERMANENT=永久锁定需管理员手动解锁',
  `lock_duration_minutes` INT NOT NULL DEFAULT 10 COMMENT '定时锁定时长(分钟, 1~10080)',
  `ip_lock_enabled` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否开启来源IP防爆破保护(1开启 0关闭)',
  `ip_max_attempts` INT NOT NULL DEFAULT 30 COMMENT '来源IP最大连续失败次数(5~500)',
  `ip_lock_minutes` INT NOT NULL DEFAULT 5 COMMENT '来源IP锁定时长(分钟, 1~1440)',
  `pwd_min_length` INT NOT NULL DEFAULT 6 COMMENT '密码最小长度(6~32)',
  `pwd_require_uppercase` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '密码是否必须包含大写字母(1是 0否)',
  `pwd_require_lowercase` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '密码是否必须包含小写字母(1是 0否)',
  `pwd_require_digit` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '密码是否必须包含数字(1是 0否)',
  `pwd_require_special` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '密码是否必须包含特殊字符(1是 0否)',
  `force_pwd_change_on_reset` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '创建或重置密码时默认强制下次登录修改密码(1是 0否)',
  `remark` VARCHAR(500) DEFAULT '' COMMENT '策略备注说明',
  `update_by` VARCHAR(64) DEFAULT 'admin' COMMENT '最后更新人',
  `update_time` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后更新时间',
  `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `del_token` BIGINT NOT NULL DEFAULT 0 COMMENT '逻辑删除防冲突令牌(0=有效, >0=已删除主键ID)',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_sec_policy_key` (`policy_key`, `del_token`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统登录安全与密码策略配置表';

-- 以下 sys_user 新增列由存储过程幂等补齐（可安全重复执行）
DROP PROCEDURE IF EXISTS `proc_migrate_user_security_202611`;
DELIMITER $$
CREATE PROCEDURE `proc_migrate_user_security_202611`()
BEGIN
    IF NOT EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_user' AND COLUMN_NAME = 'department') THEN
        ALTER TABLE `sys_user` ADD COLUMN `department` VARCHAR(128) DEFAULT '' COMMENT '所属部门';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_user' AND COLUMN_NAME = 'post_name') THEN
        ALTER TABLE `sys_user` ADD COLUMN `post_name` VARCHAR(64) DEFAULT '' COMMENT '岗位/职务';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_user' AND COLUMN_NAME = 'phone') THEN
        ALTER TABLE `sys_user` ADD COLUMN `phone` VARCHAR(32) DEFAULT '' COMMENT '联系电话';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_user' AND COLUMN_NAME = 'email') THEN
        ALTER TABLE `sys_user` ADD COLUMN `email` VARCHAR(128) DEFAULT '' COMMENT '电子邮箱';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_user' AND COLUMN_NAME = 'login_fail_count') THEN
        ALTER TABLE `sys_user` ADD COLUMN `login_fail_count` INT NOT NULL DEFAULT 0 COMMENT '连续登录失败次数';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_user' AND COLUMN_NAME = 'locked_flag') THEN
        ALTER TABLE `sys_user` ADD COLUMN `locked_flag` INT NOT NULL DEFAULT 0 COMMENT '锁定状态(0未锁定 1定时锁定 2永久/手动锁定)';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_user' AND COLUMN_NAME = 'lock_until') THEN
        ALTER TABLE `sys_user` ADD COLUMN `lock_until` DATETIME DEFAULT NULL COMMENT '定时锁定截止时间';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_user' AND COLUMN_NAME = 'lock_reason') THEN
        ALTER TABLE `sys_user` ADD COLUMN `lock_reason` VARCHAR(255) DEFAULT '' COMMENT '账号锁定原因';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_user' AND COLUMN_NAME = 'last_login_time') THEN
        ALTER TABLE `sys_user` ADD COLUMN `last_login_time` DATETIME DEFAULT NULL COMMENT '最后登录时间';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_user' AND COLUMN_NAME = 'last_login_ip') THEN
        ALTER TABLE `sys_user` ADD COLUMN `last_login_ip` VARCHAR(128) DEFAULT '' COMMENT '最后登录IP';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_user' AND COLUMN_NAME = 'pwd_update_time') THEN
        ALTER TABLE `sys_user` ADD COLUMN `pwd_update_time` DATETIME DEFAULT NULL COMMENT '密码最后修改时间';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_user' AND COLUMN_NAME = 'must_change_pwd') THEN
        ALTER TABLE `sys_user` ADD COLUMN `must_change_pwd` INT NOT NULL DEFAULT 0 COMMENT '是否强制下次登录修改密码(0否 1是)';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_user' AND COLUMN_NAME = 'account_expire_time') THEN
        ALTER TABLE `sys_user` ADD COLUMN `account_expire_time` DATETIME DEFAULT NULL COMMENT '账号有效期截止时间(NULL为永久有效)';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_user' AND COLUMN_NAME = 'create_by') THEN
        ALTER TABLE `sys_user` ADD COLUMN `create_by` VARCHAR(64) DEFAULT 'admin' COMMENT '创建人';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_user' AND COLUMN_NAME = 'update_by') THEN
        ALTER TABLE `sys_user` ADD COLUMN `update_by` VARCHAR(64) DEFAULT '' COMMENT '更新人';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_user' AND COLUMN_NAME = 'update_time') THEN
        ALTER TABLE `sys_user` ADD COLUMN `update_time` DATETIME DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间';
    END IF;
END$$
DELIMITER ;

CALL `proc_migrate_user_security_202611`();
DROP PROCEDURE IF EXISTS `proc_migrate_user_security_202611`;

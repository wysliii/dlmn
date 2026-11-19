-- ============================================================================
-- 增量升级脚本：新增登录日志 (sys_logininfor) 与操作日志 (sys_oper_log) 审计管理
-- 说明：幂等执行，可在已有 MySQL 8.0+ 数据库上安全重复运行
-- ============================================================================
USE ry_loadsim;

CREATE TABLE IF NOT EXISTS `sys_logininfor` (
  `info_id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '访问ID',
  `user_name` VARCHAR(64) NOT NULL DEFAULT '' COMMENT '用户账号',
  `nick_name` VARCHAR(64) DEFAULT '' COMMENT '用户昵称',
  `role_key` VARCHAR(64) DEFAULT '' COMMENT '角色标识',
  `ipaddr` VARCHAR(128) DEFAULT '' COMMENT '登录IP地址',
  `login_location` VARCHAR(255) DEFAULT '' COMMENT '登录地点',
  `browser` VARCHAR(128) DEFAULT '' COMMENT '浏览器类型',
  `os` VARCHAR(128) DEFAULT '' COMMENT '操作系统',
  `user_agent` VARCHAR(512) DEFAULT '' COMMENT '原始User-Agent',
  `login_type` VARCHAR(32) NOT NULL DEFAULT 'LOGIN' COMMENT '事件类型(LOGIN登录/LOGOUT退出)',
  `status` CHAR(1) NOT NULL DEFAULT '0' COMMENT '登录状态(0成功 1失败)',
  `msg` VARCHAR(500) DEFAULT '' COMMENT '提示消息',
  `login_time` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '访问时间',
  `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  PRIMARY KEY (`info_id`),
  KEY `idx_login_user_time` (`user_name`, `login_time`),
  KEY `idx_login_status_time` (`status`, `login_time`),
  KEY `idx_login_time` (`login_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统访问(登录/退出)审计日志表';

CREATE TABLE IF NOT EXISTS `sys_oper_log` (
  `oper_id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '日志主键',
  `title` VARCHAR(64) NOT NULL DEFAULT '' COMMENT '模块标题',
  `business_type` INT NOT NULL DEFAULT 0 COMMENT '业务类型(0其它 1新增 2修改 3删除 4授权 5导出 6导入 7执行计算 8清空重置)',
  `method` VARCHAR(200) DEFAULT '' COMMENT '方法名称',
  `request_method` VARCHAR(16) DEFAULT '' COMMENT '请求方式',
  `operator_type` INT NOT NULL DEFAULT 1 COMMENT '操作类别(0其它 1后台用户 2手机端用户)',
  `oper_name` VARCHAR(64) DEFAULT '' COMMENT '操作人员账号',
  `oper_nick_name` VARCHAR(64) DEFAULT '' COMMENT '操作人员昵称',
  `role_key` VARCHAR(64) DEFAULT '' COMMENT '角色标识',
  `project_id` BIGINT DEFAULT NULL COMMENT '关联项目ID',
  `oper_url` VARCHAR(255) DEFAULT '' COMMENT '请求URL',
  `oper_ip` VARCHAR(128) DEFAULT '' COMMENT '主机地址',
  `oper_location` VARCHAR(255) DEFAULT '' COMMENT '操作地点',
  `browser` VARCHAR(128) DEFAULT '' COMMENT '浏览器类型',
  `os` VARCHAR(128) DEFAULT '' COMMENT '操作系统',
  `oper_param` LONGTEXT DEFAULT NULL COMMENT '请求参数',
  `json_result` LONGTEXT DEFAULT NULL COMMENT '返回结果',
  `status` INT NOT NULL DEFAULT 0 COMMENT '操作状态(0正常 1异常)',
  `error_msg` VARCHAR(2000) DEFAULT '' COMMENT '错误消息',
  `oper_time` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '操作时间',
  `cost_time` BIGINT NOT NULL DEFAULT 0 COMMENT '消耗时间(毫秒)',
  `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  PRIMARY KEY (`oper_id`),
  KEY `idx_oper_name_time` (`oper_name`, `oper_time`),
  KEY `idx_oper_proj_time` (`project_id`, `oper_time`),
  KEY `idx_oper_btype_time` (`business_type`, `oper_time`),
  KEY `idx_oper_time` (`oper_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统操作审计日志表';

INSERT INTO `sys_menu` (`menu_id`, `menu_name`, `parent_id`, `order_num`, `path`, `component`, `menu_type`, `visible`, `status`, `perms`, `icon`, `remark`) VALUES
(104, '登录日志', 100, 4, '/system/loginlog', 'system/LoginLogView', 'C', '0', '0', 'system:loginlog:list', 'Key', '系统登录/退出审计日志与防爆破解锁'),
(105, '操作日志', 100, 5, '/system/operlog', 'system/OperLogView', 'C', '0', '0', 'system:operlog:list', 'Tickets', '系统操作行为审计、参数溯源与异常追踪'),
(1041, '登录日志删除', 104, 1, '', '', 'F', '0', '0', 'system:loginlog:remove', '#', ''),
(1042, '登录日志导出', 104, 2, '', '', 'F', '0', '0', 'system:loginlog:export', '#', ''),
(1043, '账号安全解锁', 104, 3, '', '', 'F', '0', '0', 'system:loginlog:unlock', '#', ''),
(1051, '操作日志删除', 105, 1, '', '', 'F', '0', '0', 'system:operlog:remove', '#', ''),
(1052, '操作日志导出', 105, 2, '', '', 'F', '0', '0', 'system:operlog:export', '#', '')
ON DUPLICATE KEY UPDATE
  `parent_id` = VALUES(`parent_id`),
  `order_num` = VALUES(`order_num`),
  `menu_name` = VALUES(`menu_name`),
  `path` = VALUES(`path`),
  `component` = VALUES(`component`),
  `perms` = VALUES(`perms`),
  `icon` = VALUES(`icon`);

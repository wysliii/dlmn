-- ============================================================================
-- 2026-12 增量升级脚本：项目收资情况表免登录分享链接表
-- 说明：幂等执行，可在已有 MySQL 8.0+ 数据库上安全重复运行
-- ============================================================================
USE `ry_loadsim`;

CREATE TABLE IF NOT EXISTS `load_project_survey_share` (
  `share_id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '分享主键ID',
  `project_id` BIGINT NOT NULL COMMENT '所属项目ID',
  `share_token` VARCHAR(64) NOT NULL COMMENT '免登录分享访问令牌',
  `enabled` INT NOT NULL DEFAULT 1 COMMENT '是否启用(1启用 0停用)',
  `expire_time` DATETIME DEFAULT NULL COMMENT '过期时间(NULL表示长期有效)',
  `allow_upload` INT NOT NULL DEFAULT 1 COMMENT '是否允许业主上传现场照片/附件(1允许 0禁止)',
  `remark` VARCHAR(500) DEFAULT '' COMMENT '给业主的填写提示/说明',
  `create_by` VARCHAR(64) DEFAULT 'admin' COMMENT '创建人',
  `create_time` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by` VARCHAR(64) DEFAULT 'admin' COMMENT '更新人',
  `update_time` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `last_access_time` DATETIME DEFAULT NULL COMMENT '最近访问时间',
  `last_save_time` DATETIME DEFAULT NULL COMMENT '业主最近自动保存时间',
  `last_filler_name` VARCHAR(64) DEFAULT '' COMMENT '最近填报业主姓名',
  `save_count` INT NOT NULL DEFAULT 0 COMMENT '业主累计保存次数',
  `del_flag` CHAR(1) NOT NULL DEFAULT '0' COMMENT '删除标志(0正常 2删除)',
  `del_token` BIGINT NOT NULL DEFAULT 0 COMMENT '逻辑删除防冲突令牌',
  PRIMARY KEY (`share_id`),
  UNIQUE KEY `uk_survey_share_proj` (`project_id`, `del_token`),
  UNIQUE KEY `uk_survey_share_token` (`share_token`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目收资表免登录分享链接表';

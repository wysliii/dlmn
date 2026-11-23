-- ============================================================================
-- 增量升级脚本：新增中国区本地气象网格索引表 (weather_grid_index)
-- 说明：幂等执行，可在已有 MySQL 8.0+ 数据库上安全重复运行
-- 坐标系约束：lat / lon 统一采用 WGS-84
-- 时区与长度约束：file_path 指向的标准 CSV 必须为 UTC+8（北京时间）且严格 8760 行
-- ============================================================================
USE `ry_loadsim`;

CREATE TABLE IF NOT EXISTS `weather_grid_index` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `region_code` VARCHAR(16) NOT NULL COMMENT '中国行政区划代码(GB/T 2260 6位代码或自定义网格编码，如 310100)',
  `province` VARCHAR(64) NOT NULL COMMENT '省份/直辖市/自治区名称',
  `city` VARCHAR(64) NOT NULL COMMENT '地级市/区县名称',
  `lat` DECIMAL(9, 6) NOT NULL COMMENT '气象网格中心纬度(WGS-84)',
  `lon` DECIMAL(9, 6) NOT NULL COMMENT '气象网格中心经度(WGS-84)',
  `altitude` DECIMAL(8, 2) NOT NULL DEFAULT 0.00 COMMENT '网格点海拔高度(m)',
  `data_source` VARCHAR(32) NOT NULL COMMENT '数据源: NSRDB / PVGIS',
  `file_path` VARCHAR(512) NOT NULL COMMENT '本地/共享挂载卷标准8760小时CSV路径(如 /data/weather/310100_31.2304_121.4737.csv)',
  `row_count` INT NOT NULL DEFAULT 8760 COMMENT '标准气象记录行数(必须为8760)',
  `checksum_sha256` CHAR(64) DEFAULT NULL COMMENT 'CSV文件SHA-256校验和',
  `status` VARCHAR(16) NOT NULL DEFAULT 'READY' COMMENT '状态: READY-就绪 / FAILED-失败 / STALE-待刷新',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '首次入库时间',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_weather_region_code` (`region_code`),
  KEY `idx_weather_lat_lon` (`lat`, `lon`),
  KEY `idx_weather_province_city` (`province`, `city`),
  KEY `idx_weather_source_status` (`data_source`, `status`),
  CONSTRAINT `chk_weather_lat` CHECK (`lat` BETWEEN -90.000000 AND 90.000000),
  CONSTRAINT `chk_weather_lon` CHECK (`lon` BETWEEN -180.000000 AND 180.000000),
  CONSTRAINT `chk_weather_source` CHECK (`data_source` IN ('NSRDB', 'PVGIS'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='中国区本地典型气象年(TMY)网格索引表';

-- 在「光伏测算中心 (4000)」下注册二级菜单「光伏发电量测算 (4003)」并授予角色权限
INSERT INTO `sys_menu` (`menu_id`, `menu_name`, `parent_id`, `order_num`, `path`, `component`, `menu_type`, `visible`, `status`, `perms`, `icon`, `remark`) VALUES
(4003, '光伏发电量测算', 4000, 5, '/pv/generation-estimate', 'loadsim/PvGenerationEstimateView', 'C', '0', '0', 'loadsim:pvestimate:view', 'Sunny', '基于WGS-84选点与pvlib物理仿真的8760小时光伏发电量测算')
ON DUPLICATE KEY UPDATE
  `parent_id` = VALUES(`parent_id`),
  `order_num` = VALUES(`order_num`),
  `menu_name` = VALUES(`menu_name`),
  `path` = VALUES(`path`),
  `component` = VALUES(`component`),
  `perms` = VALUES(`perms`),
  `icon` = VALUES(`icon`);

INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT role_id, 4003 FROM `sys_role` WHERE role_key IN ('operator', 'viewer');

/*
===============================================================================
附录 A：PostgreSQL 14+ 等价建表 DDL（若业务库切换为 PostgreSQL 可直接使用）
===============================================================================
CREATE TABLE IF NOT EXISTS weather_grid_index (
  id              BIGSERIAL PRIMARY KEY,
  region_code     VARCHAR(16) NOT NULL,
  province        VARCHAR(64) NOT NULL,
  city            VARCHAR(64) NOT NULL,
  lat             NUMERIC(9, 6) NOT NULL CHECK (lat BETWEEN -90.000000 AND 90.000000),
  lon             NUMERIC(9, 6) NOT NULL CHECK (lon BETWEEN -180.000000 AND 180.000000),
  altitude        NUMERIC(8, 2) NOT NULL DEFAULT 0.00,
  data_source     VARCHAR(32) NOT NULL CHECK (data_source IN ('NSRDB', 'PVGIS')),
  file_path       VARCHAR(512) NOT NULL,
  row_count       INTEGER NOT NULL DEFAULT 8760,
  checksum_sha256 CHAR(64),
  status          VARCHAR(16) NOT NULL DEFAULT 'READY',
  created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  CONSTRAINT uk_weather_region_code UNIQUE (region_code)
);

CREATE INDEX IF NOT EXISTS idx_weather_lat_lon ON weather_grid_index (lat, lon);
CREATE INDEX IF NOT EXISTS idx_weather_province_city ON weather_grid_index (province, city);
CREATE INDEX IF NOT EXISTS idx_weather_source_status ON weather_grid_index (data_source, status);

===============================================================================
附录 B：Haversine 最近气象网格查询参考 SQL（含外接矩形索引预过滤）
===============================================================================
-- 假设输入 WGS-84 目标点 (:targetLat, :targetLon)，先按 ±2.0° 矩形利用 idx_weather_lat_lon 过滤，
-- 若稀疏区域无候选可回退全表扫描；最终按球面半正矢公式计算 distance_km 并取第 1 条：
SELECT
  id,
  region_code,
  province,
  city,
  lat,
  lon,
  altitude,
  data_source,
  file_path,
  (
    6371.0 * 2.0 * ASIN(
      SQRT(
        POWER(SIN(RADIANS(lat - :targetLat) / 2.0), 2)
        + COS(RADIANS(:targetLat)) * COS(RADIANS(lat))
        * POWER(SIN(RADIANS(lon - :targetLon) / 2.0), 2)
      )
    )
  ) AS distance_km
FROM weather_grid_index
WHERE status = 'READY'
  AND lat BETWEEN (:targetLat - 2.0) AND (:targetLat + 2.0)
  AND lon BETWEEN (:targetLon - 2.0) AND (:targetLon + 2.0)
ORDER BY distance_km ASC
LIMIT 1;
*/

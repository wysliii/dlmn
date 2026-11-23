package com.ruoyi.loadsim.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ruoyi.loadsim.domain.WeatherGridIndex;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 本地气象网格索引 Mapper（兼容 MySQL 8.0 与 H2）
 */
@Mapper
public interface WeatherGridIndexMapper extends BaseMapper<WeatherGridIndex> {

    @Select("SELECT id, region_code, province, city, lat, lon, altitude, data_source, file_path, "
            + "row_count, checksum_sha256, status, created_at, updated_at "
            + "FROM weather_grid_index "
            + "WHERE status = 'READY' "
            + "AND lat BETWEEN #{minLat} AND #{maxLat} "
            + "AND lon BETWEEN #{minLon} AND #{maxLon} "
            + "ORDER BY id ASC")
    List<WeatherGridIndex> selectReadyInBoundingBox(
            @Param("minLat") double minLat,
            @Param("maxLat") double maxLat,
            @Param("minLon") double minLon,
            @Param("maxLon") double maxLon);

    @Select("SELECT id, region_code, province, city, lat, lon, altitude, data_source, file_path, "
            + "row_count, checksum_sha256, status, created_at, updated_at "
            + "FROM weather_grid_index "
            + "WHERE status = 'READY' "
            + "ORDER BY id ASC")
    List<WeatherGridIndex> selectAllReady();
}

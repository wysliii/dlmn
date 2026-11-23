package com.ruoyi.loadsim.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 中国区本地典型气象年（TMY）网格索引实体
 * 对应数据库表：weather_grid_index
 */
@Data
@TableName("weather_grid_index")
public class WeatherGridIndex implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 中国行政区划代码（GB/T 2260 6位代码或自定义网格编码）
     */
    private String regionCode;

    /**
     * 省份/直辖市/自治区名称
     */
    private String province;

    /**
     * 地级市/区县名称
     */
    private String city;

    /**
     * 气象网格中心纬度（WGS-84）
     */
    private BigDecimal lat;

    /**
     * 气象网格中心经度（WGS-84）
     */
    private BigDecimal lon;

    /**
     * 网格点海拔高度（m）
     */
    private BigDecimal altitude;

    /**
     * 数据源：NSRDB / PVGIS
     */
    private String dataSource;

    /**
     * 本地或共享挂载卷标准 8760 小时 CSV 路径
     */
    private String filePath;

    /**
     * 标准气象记录行数（正常为 8760）
     */
    private Integer rowCount;

    /**
     * CSV 文件 SHA-256 校验和
     */
    private String checksumSha256;

    /**
     * 状态：READY / FAILED / STALE
     */
    private String status;

    /**
     * 首次入库时间
     */
    private LocalDateTime createdAt;

    /**
     * 最后更新时间
     */
    private LocalDateTime updatedAt;
}

package com.ruoyi.loadsim.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ruoyi.loadsim.domain.ManualDayData;
import org.apache.ibatis.annotations.Mapper;

/**
 * 手动录入单日负荷数据 Mapper 接口
 */
@Mapper
public interface ManualDayDataMapper extends BaseMapper<ManualDayData> {
}

package com.ruoyi.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ruoyi.loadsim.heatload.engine.HeatLoadEnums;
import com.ruoyi.loadsim.heatload.engine.HeatLoadParamRegistry;
import com.ruoyi.system.domain.SysWeatherParam;
import com.ruoyi.system.mapper.SysWeatherParamMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * 运维管理 - GB 50736-2012 室外空气计算气象参数库服务
 * 负责持久化维护内蒙古各盟市/台站气象参数，并在数据变更后原子同步至 HeatLoadParamRegistry 供计算引擎实时读取。
 */
@Service
public class SysWeatherParamService {

    private static final Logger log = LoggerFactory.getLogger(SysWeatherParamService.class);

    private final SysWeatherParamMapper weatherParamMapper;

    public SysWeatherParamService(SysWeatherParamMapper weatherParamMapper) {
        this.weatherParamMapper = weatherParamMapper;
    }

    /**
     * 若表为空则自动灌入 GB 50736-2012 内蒙古 14 城官方规范种子，并刷新内存注册表
     */
    @Transactional(rollbackFor = Exception.class)
    public void seedDefaultIfEmpty() {
        Long cnt = weatherParamMapper.selectCount(new LambdaQueryWrapper<>());
        if (cnt == null || cnt == 0L) {
            List<HeatLoadParamRegistry.CityParam> seeds = HeatLoadParamRegistry.getDefault().getDefaultSeedCities();
            Date now = new Date();
            for (HeatLoadParamRegistry.CityParam c : seeds) {
                SysWeatherParam entity = fromCityParam(c, "system", now);
                weatherParamMapper.insert(entity);
            }
            log.info("已自动初始化 GB 50736-2012 内蒙古气象参数库默认种子 {} 条", seeds.size());
        }
        refreshRegistryCache();
    }

    /**
     * 将数据库启用条目原子刷新至 HeatLoadParamRegistry，供供暖设计热负荷计算器等模块实时调用
     */
    public void refreshRegistryCache() {
        List<SysWeatherParam> enabled = weatherParamMapper.selectList(
                new LambdaQueryWrapper<SysWeatherParam>()
                        .eq(SysWeatherParam::getStatus, "0")
                        .orderByAsc(SysWeatherParam::getSortOrder)
                        .orderByAsc(SysWeatherParam::getId)
        );
        if (enabled != null && !enabled.isEmpty()) {
            List<HeatLoadParamRegistry.CityParam> list = new ArrayList<>(enabled.size());
            for (SysWeatherParam row : enabled) {
                list.add(toCityParam(row));
            }
            HeatLoadParamRegistry.getDefault().replaceCities(list);
        }
    }

    public List<SysWeatherParam> listAll(String keyword, String leagueCity, String status) {
        LambdaQueryWrapper<SysWeatherParam> qw = new LambdaQueryWrapper<>();
        if (leagueCity != null && !leagueCity.trim().isEmpty()) {
            qw.eq(SysWeatherParam::getLeagueCity, leagueCity.trim());
        }
        if (status != null && !status.trim().isEmpty()) {
            qw.eq(SysWeatherParam::getStatus, status.trim());
        }
        if (keyword != null && !keyword.trim().isEmpty()) {
            String kw = keyword.trim();
            qw.and(w -> w.like(SysWeatherParam::getCityName, kw)
                    .or().like(SysWeatherParam::getStationName, kw)
                    .or().like(SysWeatherParam::getStationId, kw)
                    .or().like(SysWeatherParam::getLeagueCity, kw)
                    .or().like(SysWeatherParam::getAliases, kw)
                    .or().like(SysWeatherParam::getCityKey, kw));
        }
        qw.orderByAsc(SysWeatherParam::getSortOrder).orderByAsc(SysWeatherParam::getId);
        return weatherParamMapper.selectList(qw);
    }

    public List<HeatLoadParamRegistry.CityParam> listActiveCityParams() {
        List<SysWeatherParam> enabled = weatherParamMapper.selectList(
                new LambdaQueryWrapper<SysWeatherParam>()
                        .eq(SysWeatherParam::getStatus, "0")
                        .orderByAsc(SysWeatherParam::getSortOrder)
                        .orderByAsc(SysWeatherParam::getId)
        );
        if (enabled == null || enabled.isEmpty()) {
            return HeatLoadParamRegistry.getDefault().getCities();
        }
        List<HeatLoadParamRegistry.CityParam> out = new ArrayList<>(enabled.size());
        for (SysWeatherParam e : enabled) {
            out.add(toCityParam(e));
        }
        return out;
    }

    public SysWeatherParam getById(Long id) {
        if (id == null) {
            throw new IllegalArgumentException("气象参数 ID 不能为空");
        }
        SysWeatherParam item = weatherParamMapper.selectById(id);
        if (item == null) {
            throw new IllegalArgumentException("未找到指定的气象参数记录 (ID=" + id + ")");
        }
        return item;
    }

    @Transactional(rollbackFor = Exception.class)
    public SysWeatherParam create(SysWeatherParam input, String operator) {
        validateAndNormalize(input, null);
        Date now = new Date();
        input.setId(null);
        input.setCreateBy(operator);
        input.setCreateTime(now);
        input.setUpdateBy(operator);
        input.setUpdateTime(now);
        weatherParamMapper.insert(input);
        refreshRegistryCache();
        return weatherParamMapper.selectById(input.getId());
    }

    @Transactional(rollbackFor = Exception.class)
    public SysWeatherParam update(Long id, SysWeatherParam input, String operator) {
        SysWeatherParam existing = getById(id);
        validateAndNormalize(input, id);

        existing.setCityKey(input.getCityKey());
        existing.setProvinceName(input.getProvinceName());
        existing.setLeagueCity(input.getLeagueCity());
        existing.setCityName(input.getCityName());
        existing.setStationName(input.getStationName());
        existing.setStationId(input.getStationId());
        existing.setIsEstimated(input.getIsEstimated());
        existing.setSourceDesc(input.getSourceDesc());
        existing.setStatisticsYears(input.getStatisticsYears());
        existing.setLatitudeDms(input.getLatitudeDms());
        existing.setLongitudeDms(input.getLongitudeDms());
        existing.setLatitude(input.getLatitude());
        existing.setLongitude(input.getLongitude());
        existing.setElevationM(input.getElevationM());
        existing.setHeatingOutdoorTempC(input.getHeatingOutdoorTempC());
        existing.setWinterVentilationTempC(input.getWinterVentilationTempC());
        existing.setWinterAcTempC(input.getWinterAcTempC());
        existing.setWinterAcRhPct(input.getWinterAcRhPct());
        existing.setWinterAvgWindSpeed(input.getWinterAvgWindSpeed());
        existing.setWinterPrevailingDir(input.getWinterPrevailingDir());
        existing.setWinterPressureHpa(input.getWinterPressureHpa());
        existing.setWinterSunshinePct(input.getWinterSunshinePct());
        existing.setMaxFrostDepthCm(input.getMaxFrostDepthCm());
        existing.setAnnualMeanTempC(input.getAnnualMeanTempC());
        existing.setSummerAcDryBulbC(input.getSummerAcDryBulbC());
        existing.setSummerAcWetBulbC(input.getSummerAcWetBulbC());
        existing.setSummerAcDailyMeanC(input.getSummerAcDailyMeanC());
        existing.setSummerVentilationTempC(input.getSummerVentilationTempC());
        existing.setSummerVentilationRhPct(input.getSummerVentilationRhPct());
        existing.setSummerAvgWindSpeed(input.getSummerAvgWindSpeed());
        existing.setSummerPressureHpa(input.getSummerPressureHpa());
        existing.setDaysLe5c(input.getDaysLe5c());
        existing.setPeriodLe5c(input.getPeriodLe5c());
        existing.setAvgTempLe5c(input.getAvgTempLe5c());
        existing.setDaysLe8c(input.getDaysLe8c());
        existing.setPeriodLe8c(input.getPeriodLe8c());
        existing.setAvgTempLe8c(input.getAvgTempLe8c());
        existing.setExtremeMaxTempC(input.getExtremeMaxTempC());
        existing.setExtremeMinTempC(input.getExtremeMinTempC());
        existing.setAliases(input.getAliases());
        existing.setSortOrder(input.getSortOrder());
        existing.setStatus(input.getStatus());
        existing.setRemark(input.getRemark());
        existing.setUpdateBy(operator);
        existing.setUpdateTime(new Date());

        weatherParamMapper.updateById(existing);
        refreshRegistryCache();
        return weatherParamMapper.selectById(id);
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        SysWeatherParam existing = getById(id);
        Long activeCount = weatherParamMapper.selectCount(
                new LambdaQueryWrapper<SysWeatherParam>().eq(SysWeatherParam::getStatus, "0"));
        if ("0".equals(existing.getStatus()) && activeCount != null && activeCount <= 1L) {
            throw new IllegalArgumentException("至少保留 1 条启用状态的城市气象参数记录");
        }
        weatherParamMapper.deleteById(id);
        refreshRegistryCache();
    }

    /**
     * 一键恢复 GB 50736-2012 内蒙古 14 城官方规范标准值（已存在的内置 key 覆写恢复，缺失则补回；用户额外新增的自定义城市保留）
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> resetBuiltinDefaults(String operator) {
        List<HeatLoadParamRegistry.CityParam> seeds = HeatLoadParamRegistry.getDefault().getDefaultSeedCities();
        Date now = new Date();
        int updated = 0;
        int inserted = 0;
        for (HeatLoadParamRegistry.CityParam seed : seeds) {
            SysWeatherParam existing = weatherParamMapper.selectOne(
                    new LambdaQueryWrapper<SysWeatherParam>()
                            .eq(SysWeatherParam::getCityKey, seed.getKey())
                            .last("LIMIT 1")
            );
            SysWeatherParam fresh = fromCityParam(seed, operator, now);
            if (existing != null) {
                fresh.setId(existing.getId());
                fresh.setCreateBy(existing.getCreateBy());
                fresh.setCreateTime(existing.getCreateTime());
                weatherParamMapper.updateById(fresh);
                updated++;
            } else {
                weatherParamMapper.insert(fresh);
                inserted++;
            }
        }
        refreshRegistryCache();
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("updated", updated);
        res.put("inserted", inserted);
        res.put("totalActive", listActiveCityParams().size());
        return res;
    }

    private void validateAndNormalize(SysWeatherParam p, Long excludeId) {
        if (p == null) {
            throw new IllegalArgumentException("请求参数不能为空");
        }
        String cityName = trim(p.getCityName());
        if (cityName.isEmpty()) {
            throw new IllegalArgumentException("城市/台站展示名称不能为空");
        }
        p.setCityName(cityName);

        String cityKey = trim(p.getCityKey()).toUpperCase(Locale.ROOT);
        if (cityKey.isEmpty()) {
            cityKey = "NM_CUSTOM_" + System.currentTimeMillis();
        }
        if (HeatLoadEnums.CUSTOM_CITY_KEY.equalsIgnoreCase(cityKey)) {
            throw new IllegalArgumentException("城市编码不能使用保留关键字 CUSTOM");
        }
        if (!cityKey.matches("^[A-Z0-9_\\-]{2,64}$")) {
            throw new IllegalArgumentException("城市编码仅支持 2~64 位大写字母、数字、下划线或短横线");
        }
        p.setCityKey(cityKey);

        LambdaQueryWrapper<SysWeatherParam> dupQ = new LambdaQueryWrapper<SysWeatherParam>()
                .eq(SysWeatherParam::getCityKey, cityKey);
        if (excludeId != null) {
            dupQ.ne(SysWeatherParam::getId, excludeId);
        }
        if (weatherParamMapper.selectCount(dupQ) > 0) {
            throw new IllegalArgumentException("城市编码 [" + cityKey + "] 已存在，请更换编码");
        }

        if (p.getHeatingOutdoorTempC() == null) {
            throw new IllegalArgumentException("供暖室外计算温度不能为空");
        }
        if (p.getHeatingOutdoorTempC() < -55.0 || p.getHeatingOutdoorTempC() > 15.0) {
            throw new IllegalArgumentException("供暖室外计算温度应在 -55.0 ~ 15.0 ℃ 之间");
        }

        p.setProvinceName(nonEmpty(p.getProvinceName(), "内蒙古自治区"));
        p.setLeagueCity(trim(p.getLeagueCity()));
        p.setStationName(nonEmpty(p.getStationName(), cityName));
        p.setStationId(trim(p.getStationId()));
        p.setIsEstimated(p.getIsEstimated() != null && p.getIsEstimated() == 1 ? 1 : 0);
        if (trim(p.getSourceDesc()).isEmpty()) {
            if (p.getIsEstimated() == 1) {
                p.setSourceDesc("概算参考(无独立台站)");
            } else if (!p.getStationId().isEmpty()) {
                p.setSourceDesc("GB50736附录A·台站" + p.getStationId());
            } else {
                p.setSourceDesc("GB 50736-2012 / 地方气象参数");
            }
        } else {
            p.setSourceDesc(trim(p.getSourceDesc()));
        }
        p.setStatisticsYears(trim(p.getStatisticsYears()));
        p.setLatitudeDms(trim(p.getLatitudeDms()));
        p.setLongitudeDms(trim(p.getLongitudeDms()));
        p.setWinterPrevailingDir(trim(p.getWinterPrevailingDir()));
        p.setPeriodLe5c(trim(p.getPeriodLe5c()));
        p.setPeriodLe8c(trim(p.getPeriodLe8c()));
        p.setAliases(normalizeAliases(p.getAliases()));
        p.setSortOrder(p.getSortOrder() != null ? p.getSortOrder() : 100);
        p.setStatus("1".equals(trim(p.getStatus())) ? "1" : "0");
        p.setRemark(trim(p.getRemark()));
    }

    public static HeatLoadParamRegistry.CityParam toCityParam(SysWeatherParam e) {
        HeatLoadParamRegistry.CityParam c = new HeatLoadParamRegistry.CityParam();
        c.setKey(e.getCityKey());
        c.setProvinceName(e.getProvinceName());
        c.setLeagueCity(e.getLeagueCity());
        c.setName(e.getCityName());
        c.setStationName(e.getStationName());
        c.setStationId(e.getStationId() != null ? e.getStationId() : "");
        c.setOutdoorTempC(e.getHeatingOutdoorTempC() != null ? e.getHeatingOutdoorTempC() : -15.3);
        c.setSource(e.getSourceDesc() != null ? e.getSourceDesc() : "");
        c.setEstimated(e.getIsEstimated() != null && e.getIsEstimated() == 1);
        c.setStatisticsYears(e.getStatisticsYears());
        c.setLatitudeDms(e.getLatitudeDms());
        c.setLongitudeDms(e.getLongitudeDms());
        c.setLat(e.getLatitude());
        c.setLon(e.getLongitude());
        c.setElevationM(e.getElevationM());
        c.setAnnualMeanTempC(e.getAnnualMeanTempC());
        c.setWinterVentilationTempC(e.getWinterVentilationTempC());
        c.setWinterAcTempC(e.getWinterAcTempC());
        c.setWinterAcRhPct(e.getWinterAcRhPct());
        c.setWinterAvgWindSpeed(e.getWinterAvgWindSpeed());
        c.setWinterPrevailingDir(e.getWinterPrevailingDir());
        c.setWinterPressureHpa(e.getWinterPressureHpa());
        c.setWinterSunshinePct(e.getWinterSunshinePct());
        c.setMaxFrostDepthCm(e.getMaxFrostDepthCm());
        c.setSummerAcDryBulbC(e.getSummerAcDryBulbC());
        c.setSummerAcWetBulbC(e.getSummerAcWetBulbC());
        c.setSummerAcDailyMeanC(e.getSummerAcDailyMeanC());
        c.setSummerVentilationTempC(e.getSummerVentilationTempC());
        c.setSummerVentilationRhPct(e.getSummerVentilationRhPct());
        c.setSummerAvgWindSpeed(e.getSummerAvgWindSpeed());
        c.setSummerPressureHpa(e.getSummerPressureHpa());
        c.setDaysLe5C(e.getDaysLe5c());
        c.setPeriodLe5C(e.getPeriodLe5c());
        c.setAvgTempLe5C(e.getAvgTempLe5c());
        c.setDaysLe8C(e.getDaysLe8c());
        c.setPeriodLe8C(e.getPeriodLe8c());
        c.setAvgTempLe8C(e.getAvgTempLe8c());
        c.setExtremeMaxTempC(e.getExtremeMaxTempC());
        c.setExtremeMinTempC(e.getExtremeMinTempC());
        c.setSortOrder(e.getSortOrder());
        c.setAliases(parseAliases(e.getAliases()));
        return c;
    }

    public static SysWeatherParam fromCityParam(HeatLoadParamRegistry.CityParam c, String operator, Date now) {
        SysWeatherParam e = new SysWeatherParam();
        e.setCityKey(c.getKey());
        e.setProvinceName(nonEmpty(c.getProvinceName(), "内蒙古自治区"));
        e.setLeagueCity(trim(c.getLeagueCity()));
        e.setCityName(c.getName());
        e.setStationName(nonEmpty(c.getStationName(), c.getName()));
        e.setStationId(trim(c.getStationId()));
        e.setIsEstimated(c.isEstimated() ? 1 : 0);
        e.setSourceDesc(trim(c.getSource()));
        e.setStatisticsYears(trim(c.getStatisticsYears()));
        e.setLatitudeDms(trim(c.getLatitudeDms()));
        e.setLongitudeDms(trim(c.getLongitudeDms()));
        e.setLatitude(c.getLat());
        e.setLongitude(c.getLon());
        e.setElevationM(c.getElevationM());
        e.setHeatingOutdoorTempC(c.getOutdoorTempC());
        e.setWinterVentilationTempC(c.getWinterVentilationTempC());
        e.setWinterAcTempC(c.getWinterAcTempC());
        e.setWinterAcRhPct(c.getWinterAcRhPct());
        e.setWinterAvgWindSpeed(c.getWinterAvgWindSpeed());
        e.setWinterPrevailingDir(trim(c.getWinterPrevailingDir()));
        e.setWinterPressureHpa(c.getWinterPressureHpa());
        e.setWinterSunshinePct(c.getWinterSunshinePct());
        e.setMaxFrostDepthCm(c.getMaxFrostDepthCm());
        e.setAnnualMeanTempC(c.getAnnualMeanTempC());
        e.setSummerAcDryBulbC(c.getSummerAcDryBulbC());
        e.setSummerAcWetBulbC(c.getSummerAcWetBulbC());
        e.setSummerAcDailyMeanC(c.getSummerAcDailyMeanC());
        e.setSummerVentilationTempC(c.getSummerVentilationTempC());
        e.setSummerVentilationRhPct(c.getSummerVentilationRhPct());
        e.setSummerAvgWindSpeed(c.getSummerAvgWindSpeed());
        e.setSummerPressureHpa(c.getSummerPressureHpa());
        e.setDaysLe5c(c.getDaysLe5C());
        e.setPeriodLe5c(trim(c.getPeriodLe5C()));
        e.setAvgTempLe5c(c.getAvgTempLe5C());
        e.setDaysLe8c(c.getDaysLe8C());
        e.setPeriodLe8c(trim(c.getPeriodLe8C()));
        e.setAvgTempLe8c(c.getAvgTempLe8C());
        e.setExtremeMaxTempC(c.getExtremeMaxTempC());
        e.setExtremeMinTempC(c.getExtremeMinTempC());
        e.setAliases(c.getAliases() != null ? String.join(",", c.getAliases()) : "");
        e.setSortOrder(c.getSortOrder() != null ? c.getSortOrder() : 0);
        e.setStatus("0");
        e.setRemark(c.isEstimated() ? "规范附录A无独立台站，按邻近台站概算，可按地方标准修订" : "GB 50736-2012 附录A标准台站");
        e.setCreateBy(operator);
        e.setCreateTime(now);
        e.setUpdateBy(operator);
        e.setUpdateTime(now);
        return e;
    }

    private static List<String> parseAliases(String csv) {
        if (csv == null || csv.trim().isEmpty()) {
            return new ArrayList<>();
        }
        String[] parts = csv.split("[,，、;；\\s]+");
        List<String> list = new ArrayList<>();
        for (String s : parts) {
            if (s != null && !s.trim().isEmpty()) {
                list.add(s.trim());
            }
        }
        return list;
    }

    private static String normalizeAliases(String raw) {
        List<String> list = parseAliases(raw);
        return String.join(",", new LinkedHashSet<>(list));
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    private static String nonEmpty(String s, String fallback) {
        return s != null && !s.trim().isEmpty() ? s.trim() : fallback;
    }
}

package com.ruoyi.loadsim.heatload.engine;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 供暖设计热负荷内置参数库（GB 50736-2012 内蒙古气象参数 + 表B~E）
 * 支持运行时由后台数据库气象参数表 (sys_weather_param) 原子刷新城市快照，零 Spring 依赖仍可独立单测。
 */
public class HeatLoadParamRegistry {

    public static final String DEFAULT_VERSION = "GB50736-2012/NM-2026.12";
    private static final String RESOURCE_PATH = "/heatload/params-NM-2026.12.json";

    private static volatile HeatLoadParamRegistry defaultInstance;

    private final ParamLibrary library;
    private final List<CityParam> defaultSeedCities;
    private volatile CitySnapshot citySnapshot;
    private final Map<String, Map<String, Double>> tierUByPart = new LinkedHashMap<>();

    public HeatLoadParamRegistry() {
        this.library = loadFromClasspath(RESOURCE_PATH);
        List<CityParam> seeds = this.library.getCities() != null
                ? Collections.unmodifiableList(new ArrayList<>(this.library.getCities()))
                : Collections.emptyList();
        this.defaultSeedCities = seeds;
        this.citySnapshot = buildSnapshot(seeds);

        if (this.library.getEnvelopeTiers() != null) {
            for (Map.Entry<String, List<TierUParam>> e : this.library.getEnvelopeTiers().entrySet()) {
                Map<String, Double> map = new LinkedHashMap<>();
                for (TierUParam item : e.getValue()) {
                    map.put(item.getTier(), item.getU());
                }
                tierUByPart.put(e.getKey(), map);
            }
        }
    }

    public static HeatLoadParamRegistry getDefault() {
        if (defaultInstance == null) {
            synchronized (HeatLoadParamRegistry.class) {
                if (defaultInstance == null) {
                    defaultInstance = new HeatLoadParamRegistry();
                }
            }
        }
        return defaultInstance;
    }

    private ParamLibrary loadFromClasspath(String path) {
        ObjectMapper mapper = new ObjectMapper();
        try (InputStream is = HeatLoadParamRegistry.class.getResourceAsStream(path)) {
            if (is == null) {
                throw new IllegalStateException("找不到内置热负荷参数库资源: " + path);
            }
            return mapper.readValue(is, ParamLibrary.class);
        } catch (IOException ex) {
            throw new IllegalStateException("读取内置热负荷参数库失败: " + path, ex);
        }
    }

    private static CitySnapshot buildSnapshot(List<CityParam> source) {
        List<CityParam> list = source != null
                ? Collections.unmodifiableList(new ArrayList<>(source))
                : Collections.emptyList();
        Map<String, CityParam> byKey = new LinkedHashMap<>();
        Map<String, CityParam> byName = new LinkedHashMap<>();
        Map<String, CityParam> byStationId = new LinkedHashMap<>();
        for (CityParam c : list) {
            if (c.getKey() != null && !c.getKey().trim().isEmpty()) {
                byKey.put(c.getKey().trim(), c);
            }
            if (c.getName() != null && !c.getName().trim().isEmpty()) {
                byName.put(c.getName().trim(), c);
            }
            if (c.getStationId() != null && !c.getStationId().trim().isEmpty()) {
                byStationId.put(c.getStationId().trim(), c);
            }
        }
        return new CitySnapshot(list, Collections.unmodifiableMap(byKey),
                Collections.unmodifiableMap(byName), Collections.unmodifiableMap(byStationId));
    }

    /**
     * 运行时以数据库 sys_weather_param 启用条目原子替换内存城市快照
     */
    public void replaceCities(List<CityParam> cities) {
        if (cities == null || cities.isEmpty()) {
            this.citySnapshot = buildSnapshot(this.defaultSeedCities);
        } else {
            this.citySnapshot = buildSnapshot(cities);
        }
    }

    /**
     * 获取内置 GB 50736-2012 出厂默认城市种子列表（不可变）
     */
    public List<CityParam> getDefaultSeedCities() {
        return defaultSeedCities;
    }

    public ParamLibrary getLibrary() {
        return library;
    }

    public String getVersion() {
        return library.getVersion() != null ? library.getVersion() : DEFAULT_VERSION;
    }

    public List<CityParam> getCities() {
        return citySnapshot.cities;
    }

    public CityParam findCityByKey(String key) {
        if (key == null) {
            return null;
        }
        return citySnapshot.byKey.get(key.trim());
    }

    public CityParam findCityByNameOrAlias(String text) {
        if (text == null || text.trim().isEmpty()) {
            return null;
        }
        String clean = text.trim();
        CitySnapshot snap = this.citySnapshot;
        if (snap.byName.containsKey(clean)) {
            return snap.byName.get(clean);
        }
        if (snap.byStationId.containsKey(clean)) {
            return snap.byStationId.get(clean);
        }
        // 第一轮：优先精确命中台站名或别名
        for (CityParam c : snap.cities) {
            if (c.getStationName() != null && !c.getStationName().isEmpty() && clean.equals(c.getStationName())) {
                return c;
            }
            if (c.getAliases() != null) {
                for (String alias : c.getAliases()) {
                    if (alias != null && !alias.isEmpty() && clean.equals(alias)) {
                        return c;
                    }
                }
            }
        }
        // 第二轮：包含匹配（城市名 / 台站名 / 下辖旗县别名）
        for (CityParam c : snap.cities) {
            if (c.getName() != null && !c.getName().isEmpty() && (clean.contains(c.getName()) || c.getName().contains(clean))) {
                return c;
            }
            if (c.getStationName() != null && !c.getStationName().isEmpty() && clean.contains(c.getStationName())) {
                return c;
            }
            if (c.getAliases() != null) {
                for (String alias : c.getAliases()) {
                    if (alias != null && !alias.isEmpty() && clean.contains(alias)) {
                        return c;
                    }
                }
            }
        }
        return null;
    }

    public CityParam findNearestCity(Double lat, Double lon, double maxDistanceKm) {
        if (lat == null || lon == null) {
            return null;
        }
        CityParam best = null;
        double bestDist = Double.MAX_VALUE;
        for (CityParam c : citySnapshot.cities) {
            if (c.getLat() == null || c.getLon() == null) {
                continue;
            }
            double dist = haversineKm(lat, lon, c.getLat(), c.getLon());
            if (dist < bestDist) {
                bestDist = dist;
                best = c;
            }
        }
        return bestDist <= maxDistanceKm ? best : null;
    }

    public String getDefaultTier(HeatLoadEnums.Era era, String part) {
        if (era == null || library.getEraDefaults() == null) {
            return null;
        }
        EraDefaultParam def = library.getEraDefaults().get(era.getCode());
        if (def == null) {
            return null;
        }
        switch (part) {
            case "wall": return def.getWall();
            case "win": return def.getWin();
            case "roof": return def.getRoof();
            case "floor": return def.getFloor();
            default: return null;
        }
    }

    public Double lookupU(String part, String tier) {
        if (part == null || tier == null) {
            return null;
        }
        Map<String, Double> map = tierUByPart.get(part);
        return map != null ? map.get(tier.trim()) : null;
    }

    public List<TierUParam> getTiersForPart(String part) {
        if (library.getEnvelopeTiers() == null) {
            return Collections.emptyList();
        }
        List<TierUParam> list = library.getEnvelopeTiers().get(part);
        return list != null ? list : Collections.emptyList();
    }

    public double lookupSolarWm2(HeatLoadEnums.Orientation orientation, HeatLoadEnums.SolarLevel solarLevel) {
        if (library.getSolarGainWm2() == null) {
            return 0.0;
        }
        String oKey = orientation != null ? orientation.getCode() : "S";
        String sKey = solarLevel != null ? solarLevel.getCode() : "SUNNY";
        Map<String, Double> row = library.getSolarGainWm2().get(oKey);
        if (row == null) {
            row = library.getSolarGainWm2().get("S");
        }
        if (row == null || !row.containsKey(sKey)) {
            return 0.0;
        }
        return row.get(sKey);
    }

    public static double haversineKm(double lat1, double lon1, double lat2, double lon2) {
        double r = 6371.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * r * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    private static final class CitySnapshot {
        final List<CityParam> cities;
        final Map<String, CityParam> byKey;
        final Map<String, CityParam> byName;
        final Map<String, CityParam> byStationId;

        CitySnapshot(List<CityParam> cities, Map<String, CityParam> byKey,
                     Map<String, CityParam> byName, Map<String, CityParam> byStationId) {
            this.cities = cities;
            this.byKey = byKey;
            this.byName = byName;
            this.byStationId = byStationId;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ParamLibrary {
        private String version;
        private String standardName;
        private List<CityParam> cities = new ArrayList<>();
        private Map<String, List<TierUParam>> envelopeTiers = new LinkedHashMap<>();
        private Map<String, EraDefaultParam> eraDefaults = new LinkedHashMap<>();
        private Map<String, Map<String, Double>> solarGainWm2 = new LinkedHashMap<>();
        private List<String> referenceNotes = new ArrayList<>();

        public String getVersion() { return version; }
        public void setVersion(String version) { this.version = version; }
        public String getStandardName() { return standardName; }
        public void setStandardName(String standardName) { this.standardName = standardName; }
        public List<CityParam> getCities() { return cities; }
        public void setCities(List<CityParam> cities) { this.cities = cities; }
        public Map<String, List<TierUParam>> getEnvelopeTiers() { return envelopeTiers; }
        public void setEnvelopeTiers(Map<String, List<TierUParam>> envelopeTiers) { this.envelopeTiers = envelopeTiers; }
        public Map<String, EraDefaultParam> getEraDefaults() { return eraDefaults; }
        public void setEraDefaults(Map<String, EraDefaultParam> eraDefaults) { this.eraDefaults = eraDefaults; }
        public Map<String, Map<String, Double>> getSolarGainWm2() { return solarGainWm2; }
        public void setSolarGainWm2(Map<String, Map<String, Double>> solarGainWm2) { this.solarGainWm2 = solarGainWm2; }
        public List<String> getReferenceNotes() { return referenceNotes; }
        public void setReferenceNotes(List<String> referenceNotes) { this.referenceNotes = referenceNotes; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class CityParam {
        private String key;
        private String provinceName = "内蒙古自治区";
        private String leagueCity = "";
        private String name;
        private String stationName = "";
        private double outdoorTempC;
        private String stationId = "";
        private String source = "";
        private boolean estimated;
        private String statisticsYears = "";
        private String latitudeDms = "";
        private String longitudeDms = "";
        private Double lat;
        private Double lon;
        private Double elevationM;
        private Double annualMeanTempC;
        private Double winterVentilationTempC;
        private Double winterAcTempC;
        private Integer winterAcRhPct;
        private Double winterAvgWindSpeed;
        private String winterPrevailingDir = "";
        private Double winterPressureHpa;
        private Integer winterSunshinePct;
        private Integer maxFrostDepthCm;
        private Double summerAcDryBulbC;
        private Double summerAcWetBulbC;
        private Double summerAcDailyMeanC;
        private Double summerVentilationTempC;
        private Integer summerVentilationRhPct;
        private Double summerAvgWindSpeed;
        private Double summerPressureHpa;
        private Integer daysLe5C;
        private String periodLe5C = "";
        private Double avgTempLe5C;
        private Integer daysLe8C;
        private String periodLe8C = "";
        private Double avgTempLe8C;
        private Double extremeMaxTempC;
        private Double extremeMinTempC;
        private Integer sortOrder = 0;
        private List<String> aliases = new ArrayList<>();

        public String getKey() { return key; }
        public void setKey(String key) { this.key = key; }
        public String getProvinceName() { return provinceName; }
        public void setProvinceName(String provinceName) { this.provinceName = provinceName; }
        public String getLeagueCity() { return leagueCity; }
        public void setLeagueCity(String leagueCity) { this.leagueCity = leagueCity; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getStationName() { return stationName; }
        public void setStationName(String stationName) { this.stationName = stationName; }
        public double getOutdoorTempC() { return outdoorTempC; }
        public void setOutdoorTempC(double outdoorTempC) { this.outdoorTempC = outdoorTempC; }
        public String getStationId() { return stationId; }
        public void setStationId(String stationId) { this.stationId = stationId; }
        public String getSource() { return source; }
        public void setSource(String source) { this.source = source; }
        public boolean isEstimated() { return estimated; }
        public void setEstimated(boolean estimated) { this.estimated = estimated; }
        public String getStatisticsYears() { return statisticsYears; }
        public void setStatisticsYears(String statisticsYears) { this.statisticsYears = statisticsYears; }
        public String getLatitudeDms() { return latitudeDms; }
        public void setLatitudeDms(String latitudeDms) { this.latitudeDms = latitudeDms; }
        public String getLongitudeDms() { return longitudeDms; }
        public void setLongitudeDms(String longitudeDms) { this.longitudeDms = longitudeDms; }
        public Double getLat() { return lat; }
        public void setLat(Double lat) { this.lat = lat; }
        public Double getLon() { return lon; }
        public void setLon(Double lon) { this.lon = lon; }
        public Double getElevationM() { return elevationM; }
        public void setElevationM(Double elevationM) { this.elevationM = elevationM; }
        public Double getAnnualMeanTempC() { return annualMeanTempC; }
        public void setAnnualMeanTempC(Double annualMeanTempC) { this.annualMeanTempC = annualMeanTempC; }
        public Double getWinterVentilationTempC() { return winterVentilationTempC; }
        public void setWinterVentilationTempC(Double winterVentilationTempC) { this.winterVentilationTempC = winterVentilationTempC; }
        public Double getWinterAcTempC() { return winterAcTempC; }
        public void setWinterAcTempC(Double winterAcTempC) { this.winterAcTempC = winterAcTempC; }
        public Integer getWinterAcRhPct() { return winterAcRhPct; }
        public void setWinterAcRhPct(Integer winterAcRhPct) { this.winterAcRhPct = winterAcRhPct; }
        public Double getWinterAvgWindSpeed() { return winterAvgWindSpeed; }
        public void setWinterAvgWindSpeed(Double winterAvgWindSpeed) { this.winterAvgWindSpeed = winterAvgWindSpeed; }
        public String getWinterPrevailingDir() { return winterPrevailingDir; }
        public void setWinterPrevailingDir(String winterPrevailingDir) { this.winterPrevailingDir = winterPrevailingDir; }
        public Double getWinterPressureHpa() { return winterPressureHpa; }
        public void setWinterPressureHpa(Double winterPressureHpa) { this.winterPressureHpa = winterPressureHpa; }
        public Integer getWinterSunshinePct() { return winterSunshinePct; }
        public void setWinterSunshinePct(Integer winterSunshinePct) { this.winterSunshinePct = winterSunshinePct; }
        public Integer getMaxFrostDepthCm() { return maxFrostDepthCm; }
        public void setMaxFrostDepthCm(Integer maxFrostDepthCm) { this.maxFrostDepthCm = maxFrostDepthCm; }
        public Double getSummerAcDryBulbC() { return summerAcDryBulbC; }
        public void setSummerAcDryBulbC(Double summerAcDryBulbC) { this.summerAcDryBulbC = summerAcDryBulbC; }
        public Double getSummerAcWetBulbC() { return summerAcWetBulbC; }
        public void setSummerAcWetBulbC(Double summerAcWetBulbC) { this.summerAcWetBulbC = summerAcWetBulbC; }
        public Double getSummerAcDailyMeanC() { return summerAcDailyMeanC; }
        public void setSummerAcDailyMeanC(Double summerAcDailyMeanC) { this.summerAcDailyMeanC = summerAcDailyMeanC; }
        public Double getSummerVentilationTempC() { return summerVentilationTempC; }
        public void setSummerVentilationTempC(Double summerVentilationTempC) { this.summerVentilationTempC = summerVentilationTempC; }
        public Integer getSummerVentilationRhPct() { return summerVentilationRhPct; }
        public void setSummerVentilationRhPct(Integer summerVentilationRhPct) { this.summerVentilationRhPct = summerVentilationRhPct; }
        public Double getSummerAvgWindSpeed() { return summerAvgWindSpeed; }
        public void setSummerAvgWindSpeed(Double summerAvgWindSpeed) { this.summerAvgWindSpeed = summerAvgWindSpeed; }
        public Double getSummerPressureHpa() { return summerPressureHpa; }
        public void setSummerPressureHpa(Double summerPressureHpa) { this.summerPressureHpa = summerPressureHpa; }
        public Integer getDaysLe5C() { return daysLe5C; }
        public void setDaysLe5C(Integer daysLe5C) { this.daysLe5C = daysLe5C; }
        public String getPeriodLe5C() { return periodLe5C; }
        public void setPeriodLe5C(String periodLe5C) { this.periodLe5C = periodLe5C; }
        public Double getAvgTempLe5C() { return avgTempLe5C; }
        public void setAvgTempLe5C(Double avgTempLe5C) { this.avgTempLe5C = avgTempLe5C; }
        public Integer getDaysLe8C() { return daysLe8C; }
        public void setDaysLe8C(Integer daysLe8C) { this.daysLe8C = daysLe8C; }
        public String getPeriodLe8C() { return periodLe8C; }
        public void setPeriodLe8C(String periodLe8C) { this.periodLe8C = periodLe8C; }
        public Double getAvgTempLe8C() { return avgTempLe8C; }
        public void setAvgTempLe8C(Double avgTempLe8C) { this.avgTempLe8C = avgTempLe8C; }
        public Double getExtremeMaxTempC() { return extremeMaxTempC; }
        public void setExtremeMaxTempC(Double extremeMaxTempC) { this.extremeMaxTempC = extremeMaxTempC; }
        public Double getExtremeMinTempC() { return extremeMinTempC; }
        public void setExtremeMinTempC(Double extremeMinTempC) { this.extremeMinTempC = extremeMinTempC; }
        public Integer getSortOrder() { return sortOrder; }
        public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }
        public List<String> getAliases() { return aliases; }
        public void setAliases(List<String> aliases) { this.aliases = aliases; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class TierUParam {
        private String tier;
        private double u;

        public String getTier() { return tier; }
        public void setTier(String tier) { this.tier = tier; }
        public double getU() { return u; }
        public void setU(double u) { this.u = u; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class EraDefaultParam {
        private String label;
        private String wall;
        private String win;
        private String roof;
        private String floor;

        public String getLabel() { return label; }
        public void setLabel(String label) { this.label = label; }
        public String getWall() { return wall; }
        public void setWall(String wall) { this.wall = wall; }
        public String getWin() { return win; }
        public void setWin(String win) { this.win = win; }
        public String getRoof() { return roof; }
        public void setRoof(String roof) { this.roof = roof; }
        public String getFloor() { return floor; }
        public void setFloor(String floor) { this.floor = floor; }
    }
}

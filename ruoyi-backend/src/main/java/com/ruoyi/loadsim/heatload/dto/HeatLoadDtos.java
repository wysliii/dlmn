package com.ruoyi.loadsim.heatload.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 供暖设计热负荷计算器前后端通用 DTO 契约
 */
public final class HeatLoadDtos {

    private HeatLoadDtos() {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class HeatLoadConfig {
        private int schemaVersion = 1;
        private String paramVersion = "GB50736-2012/NM-2026.12";
        private String activeScenario = "BASELINE";
        private boolean retrofitEnabled = false;
        private Map<String, ScenarioConfig> scenarios = new LinkedHashMap<>();
        private PrefillMeta prefill = new PrefillMeta();
        private ReportMeta reportMeta = new ReportMeta();

        public int getSchemaVersion() { return schemaVersion; }
        public void setSchemaVersion(int schemaVersion) { this.schemaVersion = schemaVersion; }
        public String getParamVersion() { return paramVersion; }
        public void setParamVersion(String paramVersion) { this.paramVersion = paramVersion; }
        public String getActiveScenario() { return activeScenario; }
        public void setActiveScenario(String activeScenario) { this.activeScenario = activeScenario; }
        public boolean isRetrofitEnabled() { return retrofitEnabled; }
        public void setRetrofitEnabled(boolean retrofitEnabled) { this.retrofitEnabled = retrofitEnabled; }
        public Map<String, ScenarioConfig> getScenarios() { return scenarios; }
        public void setScenarios(Map<String, ScenarioConfig> scenarios) { this.scenarios = scenarios; }
        public PrefillMeta getPrefill() { return prefill; }
        public void setPrefill(PrefillMeta prefill) { this.prefill = prefill; }
        public ReportMeta getReportMeta() { return reportMeta; }
        public void setReportMeta(ReportMeta reportMeta) { this.reportMeta = reportMeta; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ScenarioConfig {
        private String label = "现状基准工况";
        private GlobalParams global = new GlobalParams();
        private List<ZoneInput> zones = new ArrayList<>();

        public String getLabel() { return label; }
        public void setLabel(String label) { this.label = label; }
        public GlobalParams getGlobal() { return global; }
        public void setGlobal(GlobalParams global) { this.global = global; }
        public List<ZoneInput> getZones() { return zones; }
        public void setZones(List<ZoneInput> zones) { this.zones = zones; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class GlobalParams {
        private String cityKey = "BAYANNUR_LINHE";
        private String cityName = "巴彦淖尔(临河)";
        private boolean customCity = false;
        private Double outdoorTempC = -15.3;
        private String outdoorTempSource = "GB50736附录A·台站53513";
        private String cityMatchBy = "DEFAULT";
        private String buildingType = "公建";
        private Double totalAreaM2;
        private Integer totalPersons;
        private Double alpha = 0.30;
        private boolean includeGains = false;
        private String era = "Y2015_PLUS";
        private String terminal = "RADIATOR";
        private String solarLevel = "SUNNY";

        public String getCityKey() { return cityKey; }
        public void setCityKey(String cityKey) { this.cityKey = cityKey; }
        public String getCityName() { return cityName; }
        public void setCityName(String cityName) { this.cityName = cityName; }
        public boolean isCustomCity() { return customCity; }
        public void setCustomCity(boolean customCity) { this.customCity = customCity; }
        public Double getOutdoorTempC() { return outdoorTempC; }
        public void setOutdoorTempC(Double outdoorTempC) { this.outdoorTempC = outdoorTempC; }
        public String getOutdoorTempSource() { return outdoorTempSource; }
        public void setOutdoorTempSource(String outdoorTempSource) { this.outdoorTempSource = outdoorTempSource; }
        public String getCityMatchBy() { return cityMatchBy; }
        public void setCityMatchBy(String cityMatchBy) { this.cityMatchBy = cityMatchBy; }
        public String getBuildingType() { return buildingType; }
        public void setBuildingType(String buildingType) { this.buildingType = buildingType; }
        public Double getTotalAreaM2() { return totalAreaM2; }
        public void setTotalAreaM2(Double totalAreaM2) { this.totalAreaM2 = totalAreaM2; }
        public Integer getTotalPersons() { return totalPersons; }
        public void setTotalPersons(Integer totalPersons) { this.totalPersons = totalPersons; }
        public Double getAlpha() { return alpha; }
        public void setAlpha(Double alpha) { this.alpha = alpha; }
        public boolean isIncludeGains() { return includeGains; }
        public void setIncludeGains(boolean includeGains) { this.includeGains = includeGains; }
        public String getEra() { return era; }
        public void setEra(String era) { this.era = era; }
        public String getTerminal() { return terminal; }
        public void setTerminal(String terminal) { this.terminal = terminal; }
        public String getSolarLevel() { return solarLevel; }
        public void setSolarLevel(String solarLevel) { this.solarLevel = solarLevel; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ZoneInput {
        private String zoneId;
        private String name;
        private String funcType;
        private String surveyBuildingRef;
        private String eraOverride;
        private Double areaM2;
        private Integer persons;
        private Integer floors;
        private Double structHeightM;
        private Double netHeightM;
        private Double perimeterM;
        private Double wwr;
        private Double indoorTempC = 20.0;
        private String orientation = "S";
        private EnvelopeInput envelope = new EnvelopeInput();
        private InfiltrationInput infil = new InfiltrationInput();
        private GainsInput gains = new GainsInput();
        private Map<String, String> fieldSources = new LinkedHashMap<>();

        public String getZoneId() { return zoneId; }
        public void setZoneId(String zoneId) { this.zoneId = zoneId; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getFuncType() { return funcType; }
        public void setFuncType(String funcType) { this.funcType = funcType; }
        public String getSurveyBuildingRef() { return surveyBuildingRef; }
        public void setSurveyBuildingRef(String surveyBuildingRef) { this.surveyBuildingRef = surveyBuildingRef; }
        public String getEraOverride() { return eraOverride; }
        public void setEraOverride(String eraOverride) { this.eraOverride = eraOverride; }
        public Double getAreaM2() { return areaM2; }
        public void setAreaM2(Double areaM2) { this.areaM2 = areaM2; }
        public Integer getPersons() { return persons; }
        public void setPersons(Integer persons) { this.persons = persons; }
        public Integer getFloors() { return floors; }
        public void setFloors(Integer floors) { this.floors = floors; }
        public Double getStructHeightM() { return structHeightM; }
        public void setStructHeightM(Double structHeightM) { this.structHeightM = structHeightM; }
        public Double getNetHeightM() { return netHeightM; }
        public void setNetHeightM(Double netHeightM) { this.netHeightM = netHeightM; }
        public Double getPerimeterM() { return perimeterM; }
        public void setPerimeterM(Double perimeterM) { this.perimeterM = perimeterM; }
        public Double getWwr() { return wwr; }
        public void setWwr(Double wwr) { this.wwr = wwr; }
        public Double getIndoorTempC() { return indoorTempC; }
        public void setIndoorTempC(Double indoorTempC) { this.indoorTempC = indoorTempC; }
        public String getOrientation() { return orientation; }
        public void setOrientation(String orientation) { this.orientation = orientation; }
        public EnvelopeInput getEnvelope() { return envelope; }
        public void setEnvelope(EnvelopeInput envelope) { this.envelope = envelope; }
        public InfiltrationInput getInfil() { return infil; }
        public void setInfil(InfiltrationInput infil) { this.infil = infil; }
        public GainsInput getGains() { return gains; }
        public void setGains(GainsInput gains) { this.gains = gains; }
        public Map<String, String> getFieldSources() { return fieldSources; }
        public void setFieldSources(Map<String, String> fieldSources) { this.fieldSources = fieldSources; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class EnvelopeInput {
        private EnvelopePartInput wall = new EnvelopePartInput();
        private EnvelopePartInput win = new EnvelopePartInput();
        private EnvelopePartInput roof = new EnvelopePartInput();
        private EnvelopePartInput floor = new EnvelopePartInput();

        public EnvelopePartInput getWall() { return wall; }
        public void setWall(EnvelopePartInput wall) { this.wall = wall; }
        public EnvelopePartInput getWin() { return win; }
        public void setWin(EnvelopePartInput win) { this.win = win; }
        public EnvelopePartInput getRoof() { return roof; }
        public void setRoof(EnvelopePartInput roof) { this.roof = roof; }
        public EnvelopePartInput getFloor() { return floor; }
        public void setFloor(EnvelopePartInput floor) { this.floor = floor; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class EnvelopePartInput {
        private String tier;
        private Double u;
        private Double k = 1.0;
        private boolean tierOverridden = false;
        @JsonProperty("uOverridden")
        @JsonAlias("uoverridden")
        private boolean uOverridden = false;

        public String getTier() { return tier; }
        public void setTier(String tier) { this.tier = tier; }
        public Double getU() { return u; }
        public void setU(Double u) { this.u = u; }
        public Double getK() { return k; }
        public void setK(Double k) { this.k = k; }
        public boolean isTierOverridden() { return tierOverridden; }
        public void setTierOverridden(boolean tierOverridden) { this.tierOverridden = tierOverridden; }
        @JsonProperty("uOverridden")
        public boolean isUOverridden() { return uOverridden; }
        @JsonProperty("uOverridden")
        public void setUOverridden(boolean uOverridden) { this.uOverridden = uOverridden; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class InfiltrationInput {
        private Double n1 = 0.30;
        private Double openPerHour = 2.0;
        private Double openMinutes = 5.0;
        private Double n2 = 4.0;

        public Double getN1() { return n1; }
        public void setN1(Double n1) { this.n1 = n1; }
        public Double getOpenPerHour() { return openPerHour; }
        public void setOpenPerHour(Double openPerHour) { this.openPerHour = openPerHour; }
        public Double getOpenMinutes() { return openMinutes; }
        public void setOpenMinutes(Double openMinutes) { this.openMinutes = openMinutes; }
        public Double getN2() { return n2; }
        public void setN2(Double n2) { this.n2 = n2; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class GainsInput {
        private Double sensibleWPerPerson = 70.0;
        private Double lightingWPerM2 = 8.0;

        public Double getSensibleWPerPerson() { return sensibleWPerPerson; }
        public void setSensibleWPerPerson(Double sensibleWPerPerson) { this.sensibleWPerPerson = sensibleWPerPerson; }
        public Double getLightingWPerM2() { return lightingWPerM2; }
        public void setLightingWPerM2(Double lightingWPerM2) { this.lightingWPerM2 = lightingWPerM2; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PrefillMeta {
        private Long surveyId;
        private String prefillHash;
        private String syncedAt;
        private Double lightingDensityRefWm2;
        private List<String> sourceSummary = new ArrayList<>();

        public Long getSurveyId() { return surveyId; }
        public void setSurveyId(Long surveyId) { this.surveyId = surveyId; }
        public String getPrefillHash() { return prefillHash; }
        public void setPrefillHash(String prefillHash) { this.prefillHash = prefillHash; }
        public String getSyncedAt() { return syncedAt; }
        public void setSyncedAt(String syncedAt) { this.syncedAt = syncedAt; }
        public Double getLightingDensityRefWm2() { return lightingDensityRefWm2; }
        public void setLightingDensityRefWm2(Double lightingDensityRefWm2) { this.lightingDensityRefWm2 = lightingDensityRefWm2; }
        public List<String> getSourceSummary() { return sourceSummary; }
        public void setSourceSummary(List<String> sourceSummary) { this.sourceSummary = sourceSummary; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ReportMeta {
        private String projectTitle = "";
        private String builderUnit = "";
        private String calcStage = "方案设计";
        private String calculatorName = "";
        private String checkerName = "";
        private String reviewerName = "";
        private String designOrgName = "";

        public String getProjectTitle() { return projectTitle; }
        public void setProjectTitle(String projectTitle) { this.projectTitle = projectTitle; }
        public String getBuilderUnit() { return builderUnit; }
        public void setBuilderUnit(String builderUnit) { this.builderUnit = builderUnit; }
        public String getCalcStage() { return calcStage; }
        public void setCalcStage(String calcStage) { this.calcStage = calcStage; }
        public String getCalculatorName() { return calculatorName; }
        public void setCalculatorName(String calculatorName) { this.calculatorName = calculatorName; }
        public String getCheckerName() { return checkerName; }
        public void setCheckerName(String checkerName) { this.checkerName = checkerName; }
        public String getReviewerName() { return reviewerName; }
        public void setReviewerName(String reviewerName) { this.reviewerName = reviewerName; }
        public String getDesignOrgName() { return designOrgName; }
        public void setDesignOrgName(String designOrgName) { this.designOrgName = designOrgName; }
    }

    // ==================== 计算结果 DTO ====================

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class HeatLoadResult {
        private String calcTime;
        private String calcBy;
        private String paramVersion;
        private String activeScenario;
        private EffectiveSummary effectiveSummary;
        private Map<String, ScenarioResult> scenarios = new LinkedHashMap<>();
        private ScenarioComparison comparison;
        private List<FieldErrorItem> fieldErrors = new ArrayList<>();

        public String getCalcTime() { return calcTime; }
        public void setCalcTime(String calcTime) { this.calcTime = calcTime; }
        public String getCalcBy() { return calcBy; }
        public void setCalcBy(String calcBy) { this.calcBy = calcBy; }
        public String getParamVersion() { return paramVersion; }
        public void setParamVersion(String paramVersion) { this.paramVersion = paramVersion; }
        public String getActiveScenario() { return activeScenario; }
        public void setActiveScenario(String activeScenario) { this.activeScenario = activeScenario; }
        public EffectiveSummary getEffectiveSummary() { return effectiveSummary; }
        public void setEffectiveSummary(EffectiveSummary effectiveSummary) { this.effectiveSummary = effectiveSummary; }
        public Map<String, ScenarioResult> getScenarios() { return scenarios; }
        public void setScenarios(Map<String, ScenarioResult> scenarios) { this.scenarios = scenarios; }
        public ScenarioComparison getComparison() { return comparison; }
        public void setComparison(ScenarioComparison comparison) { this.comparison = comparison; }
        public List<FieldErrorItem> getFieldErrors() { return fieldErrors; }
        public void setFieldErrors(List<FieldErrorItem> fieldErrors) { this.fieldErrors = fieldErrors; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class EffectiveSummary {
        private String scenarioKey;
        private String scenarioLabel;
        private String cityName;
        private Double outdoorTempC;
        private String outdoorTempSource;
        private String terminal;
        private String terminalLabel;
        private double areaM2;
        private int persons;
        private double envelopeKw;
        private double infiltrationKw;
        private double designLoadKw;
        private Double heatIndexWm2;
        private Double weightedIndoorTempC;
        private Double infiltrationWm2;
        private boolean canSaveAndExport;

        public String getScenarioKey() { return scenarioKey; }
        public void setScenarioKey(String scenarioKey) { this.scenarioKey = scenarioKey; }
        public String getScenarioLabel() { return scenarioLabel; }
        public void setScenarioLabel(String scenarioLabel) { this.scenarioLabel = scenarioLabel; }
        public String getCityName() { return cityName; }
        public void setCityName(String cityName) { this.cityName = cityName; }
        public Double getOutdoorTempC() { return outdoorTempC; }
        public void setOutdoorTempC(Double outdoorTempC) { this.outdoorTempC = outdoorTempC; }
        public String getOutdoorTempSource() { return outdoorTempSource; }
        public void setOutdoorTempSource(String outdoorTempSource) { this.outdoorTempSource = outdoorTempSource; }
        public String getTerminal() { return terminal; }
        public void setTerminal(String terminal) { this.terminal = terminal; }
        public String getTerminalLabel() { return terminalLabel; }
        public void setTerminalLabel(String terminalLabel) { this.terminalLabel = terminalLabel; }
        public double getAreaM2() { return areaM2; }
        public void setAreaM2(double areaM2) { this.areaM2 = areaM2; }
        public int getPersons() { return persons; }
        public void setPersons(int persons) { this.persons = persons; }
        public double getEnvelopeKw() { return envelopeKw; }
        public void setEnvelopeKw(double envelopeKw) { this.envelopeKw = envelopeKw; }
        public double getInfiltrationKw() { return infiltrationKw; }
        public void setInfiltrationKw(double infiltrationKw) { this.infiltrationKw = infiltrationKw; }
        public double getDesignLoadKw() { return designLoadKw; }
        public void setDesignLoadKw(double designLoadKw) { this.designLoadKw = designLoadKw; }
        public Double getHeatIndexWm2() { return heatIndexWm2; }
        public void setHeatIndexWm2(Double heatIndexWm2) { this.heatIndexWm2 = heatIndexWm2; }
        public Double getWeightedIndoorTempC() { return weightedIndoorTempC; }
        public void setWeightedIndoorTempC(Double weightedIndoorTempC) { this.weightedIndoorTempC = weightedIndoorTempC; }
        public Double getInfiltrationWm2() { return infiltrationWm2; }
        public void setInfiltrationWm2(Double infiltrationWm2) { this.infiltrationWm2 = infiltrationWm2; }
        public boolean isCanSaveAndExport() { return canSaveAndExport; }
        public void setCanSaveAndExport(boolean canSaveAndExport) { this.canSaveAndExport = canSaveAndExport; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ScenarioResult {
        private ScenarioChecks checks = new ScenarioChecks();
        private List<WarningItem> warnings = new ArrayList<>();
        private List<FieldErrorItem> fieldErrors = new ArrayList<>();
        private List<ZoneResult> zones = new ArrayList<>();
        private TotalsResult totals = new TotalsResult();

        public ScenarioChecks getChecks() { return checks; }
        public void setChecks(ScenarioChecks checks) { this.checks = checks; }
        public List<WarningItem> getWarnings() { return warnings; }
        public void setWarnings(List<WarningItem> warnings) { this.warnings = warnings; }
        public List<FieldErrorItem> getFieldErrors() { return fieldErrors; }
        public void setFieldErrors(List<FieldErrorItem> fieldErrors) { this.fieldErrors = fieldErrors; }
        public List<ZoneResult> getZones() { return zones; }
        public void setZones(List<ZoneResult> zones) { this.zones = zones; }
        public TotalsResult getTotals() { return totals; }
        public void setTotals(TotalsResult totals) { this.totals = totals; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ScenarioChecks {
        private double areaSumM2;
        private double areaDiffM2;
        private boolean areaAligned;
        private int personsSum;
        private int personsDiff;
        private boolean personsAligned;
        private boolean personsCheckRequired;
        private int incompleteZoneCount;
        private int errorCount;
        private boolean canSaveAndExport;
        private List<String> blockReasons = new ArrayList<>();

        public double getAreaSumM2() { return areaSumM2; }
        public void setAreaSumM2(double areaSumM2) { this.areaSumM2 = areaSumM2; }
        public double getAreaDiffM2() { return areaDiffM2; }
        public void setAreaDiffM2(double areaDiffM2) { this.areaDiffM2 = areaDiffM2; }
        public boolean isAreaAligned() { return areaAligned; }
        public void setAreaAligned(boolean areaAligned) { this.areaAligned = areaAligned; }
        public int getPersonsSum() { return personsSum; }
        public void setPersonsSum(int personsSum) { this.personsSum = personsSum; }
        public int getPersonsDiff() { return personsDiff; }
        public void setPersonsDiff(int personsDiff) { this.personsDiff = personsDiff; }
        public boolean isPersonsAligned() { return personsAligned; }
        public void setPersonsAligned(boolean personsAligned) { this.personsAligned = personsAligned; }
        public boolean isPersonsCheckRequired() { return personsCheckRequired; }
        public void setPersonsCheckRequired(boolean personsCheckRequired) { this.personsCheckRequired = personsCheckRequired; }
        public int getIncompleteZoneCount() { return incompleteZoneCount; }
        public void setIncompleteZoneCount(int incompleteZoneCount) { this.incompleteZoneCount = incompleteZoneCount; }
        public int getErrorCount() { return errorCount; }
        public void setErrorCount(int errorCount) { this.errorCount = errorCount; }
        public boolean isCanSaveAndExport() { return canSaveAndExport; }
        public void setCanSaveAndExport(boolean canSaveAndExport) { this.canSaveAndExport = canSaveAndExport; }
        public List<String> getBlockReasons() { return blockReasons; }
        public void setBlockReasons(List<String> blockReasons) { this.blockReasons = blockReasons; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class WarningItem {
        private String code;
        private String zoneId;
        private String zoneName;
        private String message;

        public WarningItem() {}
        public WarningItem(String code, String zoneId, String zoneName, String message) {
            this.code = code;
            this.zoneId = zoneId;
            this.zoneName = zoneName;
            this.message = message;
        }

        public String getCode() { return code; }
        public void setCode(String code) { this.code = code; }
        public String getZoneId() { return zoneId; }
        public void setZoneId(String zoneId) { this.zoneId = zoneId; }
        public String getZoneName() { return zoneName; }
        public void setZoneName(String zoneName) { this.zoneName = zoneName; }
        public String getMessage() { return message; }
        public void setMessage(String message) { this.message = message; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class FieldErrorItem {
        private String scenario;
        private String path;
        private String message;

        public FieldErrorItem() {}
        public FieldErrorItem(String scenario, String path, String message) {
            this.scenario = scenario;
            this.path = path;
            this.message = message;
        }

        public String getScenario() { return scenario; }
        public void setScenario(String scenario) { this.scenario = scenario; }
        public String getPath() { return path; }
        public void setPath(String path) { this.path = path; }
        public String getMessage() { return message; }
        public void setMessage(String message) { this.message = message; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class FaceLossResult {
        private String part;
        private String partLabel;
        private String tier;
        private double u;
        private double areaM2;
        private double deltaT;
        private double k;
        private double heightAddRate;
        private double lossKw;

        public String getPart() { return part; }
        public void setPart(String part) { this.part = part; }
        public String getPartLabel() { return partLabel; }
        public void setPartLabel(String partLabel) { this.partLabel = partLabel; }
        public String getTier() { return tier; }
        public void setTier(String tier) { this.tier = tier; }
        public double getU() { return u; }
        public void setU(double u) { this.u = u; }
        public double getAreaM2() { return areaM2; }
        public void setAreaM2(double areaM2) { this.areaM2 = areaM2; }
        public double getDeltaT() { return deltaT; }
        public void setDeltaT(double deltaT) { this.deltaT = deltaT; }
        public double getK() { return k; }
        public void setK(double k) { this.k = k; }
        public double getHeightAddRate() { return heightAddRate; }
        public void setHeightAddRate(double heightAddRate) { this.heightAddRate = heightAddRate; }
        public double getLossKw() { return lossKw; }
        public void setLossKw(double lossKw) { this.lossKw = lossKw; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ZoneResult {
        private String zoneId;
        private String name;
        private double areaM2;
        private int persons;
        private boolean incomplete;
        private List<String> missingFields = new ArrayList<>();
        private String effectiveEra;
        private String effectiveEraLabel;
        private double deltaT;
        private double heightAddRate;
        private List<FaceLossResult> faces = new ArrayList<>();
        private double envelopeKw;
        private double n3;
        @JsonProperty("nTotal")
        @JsonAlias("ntotal")
        private double nTotal;
        private double volumeM3;
        private double infiltrationKw;
        private double designLoadKw;
        private Double heatIndexWm2;
        private double peopleKw;
        private double lightingKw;
        private double solarKw;
        private Double dayNetLoadKw;

        public String getZoneId() { return zoneId; }
        public void setZoneId(String zoneId) { this.zoneId = zoneId; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public double getAreaM2() { return areaM2; }
        public void setAreaM2(double areaM2) { this.areaM2 = areaM2; }
        public int getPersons() { return persons; }
        public void setPersons(int persons) { this.persons = persons; }
        public boolean isIncomplete() { return incomplete; }
        public void setIncomplete(boolean incomplete) { this.incomplete = incomplete; }
        public List<String> getMissingFields() { return missingFields; }
        public void setMissingFields(List<String> missingFields) { this.missingFields = missingFields; }
        public String getEffectiveEra() { return effectiveEra; }
        public void setEffectiveEra(String effectiveEra) { this.effectiveEra = effectiveEra; }
        public String getEffectiveEraLabel() { return effectiveEraLabel; }
        public void setEffectiveEraLabel(String effectiveEraLabel) { this.effectiveEraLabel = effectiveEraLabel; }
        public double getDeltaT() { return deltaT; }
        public void setDeltaT(double deltaT) { this.deltaT = deltaT; }
        public double getHeightAddRate() { return heightAddRate; }
        public void setHeightAddRate(double heightAddRate) { this.heightAddRate = heightAddRate; }
        public List<FaceLossResult> getFaces() { return faces; }
        public void setFaces(List<FaceLossResult> faces) { this.faces = faces; }
        public double getEnvelopeKw() { return envelopeKw; }
        public void setEnvelopeKw(double envelopeKw) { this.envelopeKw = envelopeKw; }
        public double getN3() { return n3; }
        public void setN3(double n3) { this.n3 = n3; }
        @JsonProperty("nTotal")
        public double getNTotal() { return nTotal; }
        @JsonProperty("nTotal")
        public void setNTotal(double nTotal) { this.nTotal = nTotal; }
        public double getVolumeM3() { return volumeM3; }
        public void setVolumeM3(double volumeM3) { this.volumeM3 = volumeM3; }
        public double getInfiltrationKw() { return infiltrationKw; }
        public void setInfiltrationKw(double infiltrationKw) { this.infiltrationKw = infiltrationKw; }
        public double getDesignLoadKw() { return designLoadKw; }
        public void setDesignLoadKw(double designLoadKw) { this.designLoadKw = designLoadKw; }
        public Double getHeatIndexWm2() { return heatIndexWm2; }
        public void setHeatIndexWm2(Double heatIndexWm2) { this.heatIndexWm2 = heatIndexWm2; }
        public double getPeopleKw() { return peopleKw; }
        public void setPeopleKw(double peopleKw) { this.peopleKw = peopleKw; }
        public double getLightingKw() { return lightingKw; }
        public void setLightingKw(double lightingKw) { this.lightingKw = lightingKw; }
        public double getSolarKw() { return solarKw; }
        public void setSolarKw(double solarKw) { this.solarKw = solarKw; }
        public Double getDayNetLoadKw() { return dayNetLoadKw; }
        public void setDayNetLoadKw(Double dayNetLoadKw) { this.dayNetLoadKw = dayNetLoadKw; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class TotalsResult {
        private double envelopeKw;
        private double infiltrationKw;
        private double designLoadKw;
        private Double heatIndexWm2;
        private double areaM2;
        private double calculatedAreaM2;
        private int persons;
        private Double weightedIndoorTempC;
        private Double infiltrationWm2;
        private Map<String, Double> byPart = new LinkedHashMap<>();

        public double getEnvelopeKw() { return envelopeKw; }
        public void setEnvelopeKw(double envelopeKw) { this.envelopeKw = envelopeKw; }
        public double getInfiltrationKw() { return infiltrationKw; }
        public void setInfiltrationKw(double infiltrationKw) { this.infiltrationKw = infiltrationKw; }
        public double getDesignLoadKw() { return designLoadKw; }
        public void setDesignLoadKw(double designLoadKw) { this.designLoadKw = designLoadKw; }
        public Double getHeatIndexWm2() { return heatIndexWm2; }
        public void setHeatIndexWm2(Double heatIndexWm2) { this.heatIndexWm2 = heatIndexWm2; }
        public double getAreaM2() { return areaM2; }
        public void setAreaM2(double areaM2) { this.areaM2 = areaM2; }
        public double getCalculatedAreaM2() { return calculatedAreaM2; }
        public void setCalculatedAreaM2(double calculatedAreaM2) { this.calculatedAreaM2 = calculatedAreaM2; }
        public int getPersons() { return persons; }
        public void setPersons(int persons) { this.persons = persons; }
        public Double getWeightedIndoorTempC() { return weightedIndoorTempC; }
        public void setWeightedIndoorTempC(Double weightedIndoorTempC) { this.weightedIndoorTempC = weightedIndoorTempC; }
        public Double getInfiltrationWm2() { return infiltrationWm2; }
        public void setInfiltrationWm2(Double infiltrationWm2) { this.infiltrationWm2 = infiltrationWm2; }
        public Map<String, Double> getByPart() { return byPart; }
        public void setByPart(Map<String, Double> byPart) { this.byPart = byPart; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ScenarioComparison {
        private double baselineLoadKw;
        private double retrofitLoadKw;
        private double savedLoadKw;
        private double savedLoadPct;
        private Double baselineHeatIndexWm2;
        private Double retrofitHeatIndexWm2;
        private Double savedHeatIndexWm2;
        private double baselineEnvelopeKw;
        private double retrofitEnvelopeKw;
        private double savedEnvelopeKw;
        private double baselineInfiltrationKw;
        private double retrofitInfiltrationKw;
        private double savedInfiltrationKw;
        private List<ZoneComparisonItem> zoneDiffs = new ArrayList<>();

        public double getBaselineLoadKw() { return baselineLoadKw; }
        public void setBaselineLoadKw(double baselineLoadKw) { this.baselineLoadKw = baselineLoadKw; }
        public double getRetrofitLoadKw() { return retrofitLoadKw; }
        public void setRetrofitLoadKw(double retrofitLoadKw) { this.retrofitLoadKw = retrofitLoadKw; }
        public double getSavedLoadKw() { return savedLoadKw; }
        public void setSavedLoadKw(double savedLoadKw) { this.savedLoadKw = savedLoadKw; }
        public double getSavedLoadPct() { return savedLoadPct; }
        public void setSavedLoadPct(double savedLoadPct) { this.savedLoadPct = savedLoadPct; }
        public Double getBaselineHeatIndexWm2() { return baselineHeatIndexWm2; }
        public void setBaselineHeatIndexWm2(Double baselineHeatIndexWm2) { this.baselineHeatIndexWm2 = baselineHeatIndexWm2; }
        public Double getRetrofitHeatIndexWm2() { return retrofitHeatIndexWm2; }
        public void setRetrofitHeatIndexWm2(Double retrofitHeatIndexWm2) { this.retrofitHeatIndexWm2 = retrofitHeatIndexWm2; }
        public Double getSavedHeatIndexWm2() { return savedHeatIndexWm2; }
        public void setSavedHeatIndexWm2(Double savedHeatIndexWm2) { this.savedHeatIndexWm2 = savedHeatIndexWm2; }
        public double getBaselineEnvelopeKw() { return baselineEnvelopeKw; }
        public void setBaselineEnvelopeKw(double baselineEnvelopeKw) { this.baselineEnvelopeKw = baselineEnvelopeKw; }
        public double getRetrofitEnvelopeKw() { return retrofitEnvelopeKw; }
        public void setRetrofitEnvelopeKw(double retrofitEnvelopeKw) { this.retrofitEnvelopeKw = retrofitEnvelopeKw; }
        public double getSavedEnvelopeKw() { return savedEnvelopeKw; }
        public void setSavedEnvelopeKw(double savedEnvelopeKw) { this.savedEnvelopeKw = savedEnvelopeKw; }
        public double getBaselineInfiltrationKw() { return baselineInfiltrationKw; }
        public void setBaselineInfiltrationKw(double baselineInfiltrationKw) { this.baselineInfiltrationKw = baselineInfiltrationKw; }
        public double getRetrofitInfiltrationKw() { return retrofitInfiltrationKw; }
        public void setRetrofitInfiltrationKw(double retrofitInfiltrationKw) { this.retrofitInfiltrationKw = retrofitInfiltrationKw; }
        public double getSavedInfiltrationKw() { return savedInfiltrationKw; }
        public void setSavedInfiltrationKw(double savedInfiltrationKw) { this.savedInfiltrationKw = savedInfiltrationKw; }
        public List<ZoneComparisonItem> getZoneDiffs() { return zoneDiffs; }
        public void setZoneDiffs(List<ZoneComparisonItem> zoneDiffs) { this.zoneDiffs = zoneDiffs; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ZoneComparisonItem {
        private String zoneName;
        private double areaM2;
        private double baselineLoadKw;
        private double retrofitLoadKw;
        private double savedLoadKw;
        private double savedLoadPct;
        private Double baselineHeatIndexWm2;
        private Double retrofitHeatIndexWm2;

        public String getZoneName() { return zoneName; }
        public void setZoneName(String zoneName) { this.zoneName = zoneName; }
        public double getAreaM2() { return areaM2; }
        public void setAreaM2(double areaM2) { this.areaM2 = areaM2; }
        public double getBaselineLoadKw() { return baselineLoadKw; }
        public void setBaselineLoadKw(double baselineLoadKw) { this.baselineLoadKw = baselineLoadKw; }
        public double getRetrofitLoadKw() { return retrofitLoadKw; }
        public void setRetrofitLoadKw(double retrofitLoadKw) { this.retrofitLoadKw = retrofitLoadKw; }
        public double getSavedLoadKw() { return savedLoadKw; }
        public void setSavedLoadKw(double savedLoadKw) { this.savedLoadKw = savedLoadKw; }
        public double getSavedLoadPct() { return savedLoadPct; }
        public void setSavedLoadPct(double savedLoadPct) { this.savedLoadPct = savedLoadPct; }
        public Double getBaselineHeatIndexWm2() { return baselineHeatIndexWm2; }
        public void setBaselineHeatIndexWm2(Double baselineHeatIndexWm2) { this.baselineHeatIndexWm2 = baselineHeatIndexWm2; }
        public Double getRetrofitHeatIndexWm2() { return retrofitHeatIndexWm2; }
        public void setRetrofitHeatIndexWm2(Double retrofitHeatIndexWm2) { this.retrofitHeatIndexWm2 = retrofitHeatIndexWm2; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PrefillDiffItem {
        private String id;
        private String scope; // GLOBAL or ZONE
        private String zoneName;
        private String field;
        private String fieldLabel;
        private Object currentValue;
        private Object incomingValue;
        private String currentSource;
        private String incomingSource;
        private boolean defaultChecked;
        private String action; // UPDATE / ADD_ZONE / REMOVE_HINT
        private ZoneInput incomingZone;

        public String getId() { return id; }
        public void setId(String id) { this.id = id; }
        public String getScope() { return scope; }
        public void setScope(String scope) { this.scope = scope; }
        public String getZoneName() { return zoneName; }
        public void setZoneName(String zoneName) { this.zoneName = zoneName; }
        public String getField() { return field; }
        public void setField(String field) { this.field = field; }
        public String getFieldLabel() { return fieldLabel; }
        public void setFieldLabel(String fieldLabel) { this.fieldLabel = fieldLabel; }
        public Object getCurrentValue() { return currentValue; }
        public void setCurrentValue(Object currentValue) { this.currentValue = currentValue; }
        public Object getIncomingValue() { return incomingValue; }
        public void setIncomingValue(Object incomingValue) { this.incomingValue = incomingValue; }
        public String getCurrentSource() { return currentSource; }
        public void setCurrentSource(String currentSource) { this.currentSource = currentSource; }
        public String getIncomingSource() { return incomingSource; }
        public void setIncomingSource(String incomingSource) { this.incomingSource = incomingSource; }
        public boolean isDefaultChecked() { return defaultChecked; }
        public void setDefaultChecked(boolean defaultChecked) { this.defaultChecked = defaultChecked; }
        public String getAction() { return action; }
        public void setAction(String action) { this.action = action; }
        public ZoneInput getIncomingZone() { return incomingZone; }
        public void setIncomingZone(ZoneInput incomingZone) { this.incomingZone = incomingZone; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class SaveRequest {
        private Long projectId;
        private HeatLoadConfig config;

        public Long getProjectId() { return projectId; }
        public void setProjectId(Long projectId) { this.projectId = projectId; }
        public HeatLoadConfig getConfig() { return config; }
        public void setConfig(HeatLoadConfig config) { this.config = config; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ExportPdfRequest {
        private Long projectId;
        private String scenarioKey;
        private boolean includeParamAppendix = false;
        private boolean includeComparison = false;
        private ReportMeta reportMeta;
        private HeatLoadConfig config;

        public Long getProjectId() { return projectId; }
        public void setProjectId(Long projectId) { this.projectId = projectId; }
        public String getScenarioKey() { return scenarioKey; }
        public void setScenarioKey(String scenarioKey) { this.scenarioKey = scenarioKey; }
        public boolean isIncludeParamAppendix() { return includeParamAppendix; }
        public void setIncludeParamAppendix(boolean includeParamAppendix) { this.includeParamAppendix = includeParamAppendix; }
        public boolean isIncludeComparison() { return includeComparison; }
        public void setIncludeComparison(boolean includeComparison) { this.includeComparison = includeComparison; }
        public ReportMeta getReportMeta() { return reportMeta; }
        public void setReportMeta(ReportMeta reportMeta) { this.reportMeta = reportMeta; }
        public HeatLoadConfig getConfig() { return config; }
        public void setConfig(HeatLoadConfig config) { this.config = config; }
    }
}

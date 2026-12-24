package com.ruoyi.loadsim.heatload.engine;

/**
 * 供暖设计热负荷计算核心枚举与口径常量（GB 50736-2012）
 */
public final class HeatLoadEnums {

    public static final String MODULE_KEY = "HEAT_LOAD_CALC";
    public static final String SCENARIO_BASELINE = "BASELINE";
    public static final String SCENARIO_RETROFIT = "RETROFIT";
    public static final String CUSTOM_CITY_KEY = "CUSTOM";
    public static final String CUSTOM_TIER = "自定义";
    public static final int MAX_ZONES = 50;
    public static final double AIR_HEAT_FACTOR = 0.335; // 1.2 kg/m3 * 1.005 kJ/(kg*K) / 3.6

    private HeatLoadEnums() {
    }

    public enum Era {
        PRE_1980("PRE_1980", "1980年前(无保温)"),
        Y1980_2005("Y1980_2005", "1980-2005"),
        Y2005_2015("Y2005_2015", "2005-2015(节能50%)"),
        Y2015_PLUS("Y2015_PLUS", "2015年后(节能65%)"),
        RETROFITTED("RETROFITTED", "节能改造后");

        private final String code;
        private final String label;

        Era(String code, String label) {
            this.code = code;
            this.label = label;
        }

        public String getCode() {
            return code;
        }

        public String getLabel() {
            return label;
        }

        public static Era fromCodeOrLabel(String raw) {
            if (raw == null) {
                return null;
            }
            String s = raw.trim();
            if (s.isEmpty()) {
                return null;
            }
            if ("2015_PLUS".equalsIgnoreCase(s)) {
                return Y2015_PLUS;
            }
            for (Era e : values()) {
                if (e.code.equalsIgnoreCase(s) || e.label.equals(s)) {
                    return e;
                }
            }
            if (s.contains("1980年前")) {
                return PRE_1980;
            }
            if (s.contains("1980-2005")) {
                return Y1980_2005;
            }
            if (s.contains("2005-2015") || s.contains("节能50")) {
                return Y2005_2015;
            }
            if (s.contains("2015年后") || s.contains("节能65")) {
                return Y2015_PLUS;
            }
            if (s.contains("节能改造")) {
                return RETROFITTED;
            }
            return null;
        }
    }

    public enum Terminal {
        RADIATOR("RADIATOR", "散热器", 0.02, 0.15),
        FLOOR_RADIANT("FLOOR_RADIANT", "地暖(地面辐射)", 0.01, 0.08),
        FAN_COIL("FAN_COIL", "风机盘管", 0.02, 0.15);

        private final String code;
        private final String label;
        private final double heightRatePerM;
        private final double heightCap;

        Terminal(String code, String label, double heightRatePerM, double heightCap) {
            this.code = code;
            this.label = label;
            this.heightRatePerM = heightRatePerM;
            this.heightCap = heightCap;
        }

        public String getCode() {
            return code;
        }

        public String getLabel() {
            return label;
        }

        public double getHeightRatePerM() {
            return heightRatePerM;
        }

        public double getHeightCap() {
            return heightCap;
        }

        public double computeHeightAddRate(double netHeightM) {
            if (netHeightM <= 4.0) {
                return 0.0;
            }
            return Math.min((netHeightM - 4.0) * heightRatePerM, heightCap);
        }

        public static Terminal fromCodeOrLabel(String raw) {
            if (raw == null || raw.trim().isEmpty()) {
                return RADIATOR;
            }
            String s = raw.trim();
            for (Terminal t : values()) {
                if (t.code.equalsIgnoreCase(s) || t.label.equals(s)) {
                    return t;
                }
            }
            if (s.contains("地暖") || s.contains("辐射")) {
                return FLOOR_RADIANT;
            }
            if (s.contains("风盘") || s.contains("风机盘管") || s.contains("空调")) {
                return FAN_COIL;
            }
            return RADIATOR;
        }
    }

    public enum SolarLevel {
        SUNNY("SUNNY", "晴天"),
        CLOUDY("CLOUDY", "多云"),
        OVERCAST("OVERCAST", "阴天");

        private final String code;
        private final String label;

        SolarLevel(String code, String label) {
            this.code = code;
            this.label = label;
        }

        public String getCode() {
            return code;
        }

        public String getLabel() {
            return label;
        }

        public static SolarLevel fromCodeOrLabel(String raw) {
            if (raw == null || raw.trim().isEmpty()) {
                return SUNNY;
            }
            String s = raw.trim();
            for (SolarLevel l : values()) {
                if (l.code.equalsIgnoreCase(s) || l.label.equals(s)) {
                    return l;
                }
            }
            if (s.contains("多云")) {
                return CLOUDY;
            }
            if (s.contains("阴")) {
                return OVERCAST;
            }
            return SUNNY;
        }
    }

    public enum Orientation {
        S("S", "南"),
        SE("SE", "东南"),
        SW("SW", "西南"),
        E("E", "东"),
        W("W", "西"),
        N("N", "北"),
        ALL("ALL", "全向");

        private final String code;
        private final String label;

        Orientation(String code, String label) {
            this.code = code;
            this.label = label;
        }

        public String getCode() {
            return code;
        }

        public String getLabel() {
            return label;
        }

        public static Orientation fromCodeOrLabel(String raw) {
            if (raw == null || raw.trim().isEmpty()) {
                return S;
            }
            String s = raw.trim();
            for (Orientation o : values()) {
                if (o.code.equalsIgnoreCase(s) || o.label.equals(s)) {
                    return o;
                }
            }
            if (s.contains("东南") || s.contains("南偏东")) {
                return SE;
            }
            if (s.contains("西南") || s.contains("南偏西")) {
                return SW;
            }
            if (s.contains("全向") || s.contains("多朝向") || s.contains("围合")) {
                return ALL;
            }
            if (s.contains("东西") || s.equals("东")) {
                return E;
            }
            if (s.equals("西")) {
                return W;
            }
            if (s.equals("北")) {
                return N;
            }
            return S;
        }
    }

    public static final class FieldSource {
        public static final String SURVEY = "SURVEY";
        public static final String ROOFTOP = "ROOFTOP";
        public static final String EXCEL_IMPORT = "EXCEL_IMPORT";
        public static final String PENDING_MANUAL = "PENDING_MANUAL";
        public static final String MANUAL = "MANUAL";

        private FieldSource() {
        }
    }
}

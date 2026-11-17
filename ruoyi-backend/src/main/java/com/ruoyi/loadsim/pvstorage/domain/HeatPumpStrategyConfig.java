package com.ruoyi.loadsim.pvstorage.domain;

import java.io.Serializable;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 热泵内置 12 时段分季节运行策略可配置模型
 * 公式：N == 0 ? 0 : (pumpBasePower + unitPower * N)
 */
public class HeatPumpStrategyConfig implements Serializable {
    private static final long serialVersionUID = 1L;

    /** 水泵基础功率 (kW)，默认 54 */
    private double pumpBasePower = 54.0;

    /** 单台热泵功率 (kW)，默认 50 */
    private double unitPower = 50.0;

    /** 12 个日期区间运行策略 */
    private List<SeasonPeriodRule> periods = buildDefaultPeriods();

    public static HeatPumpStrategyConfig createDefault() {
        return new HeatPumpStrategyConfig();
    }

    public double calcPower(int units) {
        if (units <= 0) {
            return 0.0;
        }
        return pumpBasePower + unitPower * units;
    }

    public SeasonPeriodRule matchPeriod(LocalDate date) {
        if (periods == null || date == null) {
            return null;
        }
        int mmdd = date.getMonthValue() * 100 + date.getDayOfMonth();
        for (SeasonPeriodRule rule : periods) {
            int start = parseMmDd(rule.getStartMmDd());
            int end = parseMmDd(rule.getEndMmDd());
            if (mmdd >= start && mmdd <= end) {
                return rule;
            }
        }
        return null;
    }

    public double getHourlyPower(LocalDate date, boolean isWorkday, int hourIndex) {
        SeasonPeriodRule rule = matchPeriod(date);
        if (rule == null) {
            return 0.0;
        }
        int h = Math.max(0, Math.min(23, hourIndex));
        int[] arr = isWorkday ? rule.getWorkdayUnits() : rule.getNonWorkdayUnits();
        int units = (arr != null && arr.length > h) ? arr[h] : 0;
        return calcPower(units);
    }

    private static int parseMmDd(String mmddStr) {
        if (mmddStr == null) {
            return 0;
        }
        String[] parts = mmddStr.trim().split("-");
        if (parts.length != 2) {
            return 0;
        }
        return Integer.parseInt(parts[0]) * 100 + Integer.parseInt(parts[1]);
    }

    private static List<SeasonPeriodRule> buildDefaultPeriods() {
        List<SeasonPeriodRule> list = new ArrayList<>(12);
        list.add(new SeasonPeriodRule(1, "01-01", "02-28", "严寒供暖期",
                units(5,5,5,5, 4,4,4,4, 5,5,5, 6,6,6,6,6, 4,4, 3,3,3,3,3,3),
                units(4,4,4,4, 3,3,3,3,3,3,3, 4,4,4,4,4, 3,3,3,3,3,3,3,3)));
        list.add(new SeasonPeriodRule(2, "03-01", "03-15", "初春供暖期",
                units(4,4,4,4, 3,3, 2,2, 3,3,3, 5,5,5,5,5, 3,3, 2,2,2,2,2,2),
                units(3,3,3,3, 2,2,2,2,2,2,2, 3,3,3,3,3, 2,2,2,2,2,2,2,2)));
        list.add(new SeasonPeriodRule(3, "03-16", "03-31", "仲春供暖期",
                units(3,3,3,3, 2,2,2,2,2,2,2, 4,4,4,4,4, 2,2,2,2,2,2, 1,1),
                units(2,2,2,2, 1,1,1,1,1,1,1, 2,2,2,2,2, 1,1,1,1,1,1,1,1)));
        list.add(new SeasonPeriodRule(4, "04-01", "04-15", "末春供暖期",
                units(2,2,2,2, 1,1,1,1,1,1,1, 3,3,3,3,3, 1,1, 0,0,0,0,0,0),
                units(1,1,1,1, 0,0,0,0,0,0,0, 2,2,2,2,2, 0,0,0,0,0,0,0,0)));
        list.add(new SeasonPeriodRule(5, "04-16", "05-31", "春季过渡停机",
                new int[24], new int[24]));
        list.add(new SeasonPeriodRule(6, "06-01", "06-30", "初夏制冷期",
                units(0,0,0,0,0,0,0,0, 2,2,2, 3,3,3,3,3, 2, 0,0,0,0,0,0,0),
                new int[24]));
        list.add(new SeasonPeriodRule(7, "07-01", "08-31", "盛夏制冷期",
                units(0,0,0,0,0,0,0,0, 3,3,3, 4,4, 5,5, 4, 3, 0,0,0,0,0,0,0),
                new int[24]));
        list.add(new SeasonPeriodRule(8, "09-01", "09-15", "末夏制冷期",
                units(0,0,0,0,0,0,0,0, 2,2,2, 3,3,3,3,3, 2, 0,0,0,0,0,0,0),
                new int[24]));
        list.add(new SeasonPeriodRule(9, "09-16", "10-14", "秋季过渡停机",
                new int[24], new int[24]));
        list.add(new SeasonPeriodRule(10, "10-15", "10-31", "初秋供暖期",
                units(2,2,2,2, 1,1,1,1,1,1,1, 3,3,3,3,3, 1,1, 0,0,0,0,0,0),
                units(1,1,1,1, 0,0,0,0,0,0,0, 2,2,2,2,2, 0,0,0,0,0,0,0,0)));
        list.add(new SeasonPeriodRule(11, "11-01", "11-30", "深秋供暖期",
                units(3,3,3,3, 2,2,2,2,2,2,2, 4,4,4,4,4, 2,2,2,2,2,2,2,2),
                units(2,2,2,2, 1,1,1,1,1,1,1, 2,2,2,2,2, 1,1,1,1,1,1,1,1)));
        list.add(new SeasonPeriodRule(12, "12-01", "12-31", "初冬供暖期",
                units(5,5,5,5, 4,4, 3,3, 4,4,4, 6,6,6,6,6, 4,4, 3,3,3,3,3,3),
                units(4,4,4,4, 3,3,3,3,3,3,3, 4,4,4,4,4, 3,3,3,3,3,3,3,3)));
        return list;
    }

    private static int[] units(int... vals) {
        return vals;
    }

    public double getPumpBasePower() { return pumpBasePower; }
    public void setPumpBasePower(double pumpBasePower) { this.pumpBasePower = pumpBasePower; }
    public double getUnitPower() { return unitPower; }
    public void setUnitPower(double unitPower) { this.unitPower = unitPower; }
    public List<SeasonPeriodRule> getPeriods() { return periods; }
    public void setPeriods(List<SeasonPeriodRule> periods) { this.periods = periods; }

    public static class SeasonPeriodRule implements Serializable {
        private static final long serialVersionUID = 1L;
        private int seq;
        private String startMmDd;
        private String endMmDd;
        private String conditionName;
        private int[] workdayUnits;
        private int[] nonWorkdayUnits;

        public SeasonPeriodRule() {}

        public SeasonPeriodRule(int seq, String startMmDd, String endMmDd, String conditionName,
                                int[] workdayUnits, int[] nonWorkdayUnits) {
            this.seq = seq;
            this.startMmDd = startMmDd;
            this.endMmDd = endMmDd;
            this.conditionName = conditionName;
            this.workdayUnits = workdayUnits;
            this.nonWorkdayUnits = nonWorkdayUnits;
        }

        public int getSeq() { return seq; }
        public void setSeq(int seq) { this.seq = seq; }
        public String getStartMmDd() { return startMmDd; }
        public void setStartMmDd(String startMmDd) { this.startMmDd = startMmDd; }
        public String getEndMmDd() { return endMmDd; }
        public void setEndMmDd(String endMmDd) { this.endMmDd = endMmDd; }
        public String getConditionName() { return conditionName; }
        public void setConditionName(String conditionName) { this.conditionName = conditionName; }
        public int[] getWorkdayUnits() { return workdayUnits; }
        public void setWorkdayUnits(int[] workdayUnits) { this.workdayUnits = workdayUnits; }
        public int[] getNonWorkdayUnits() { return nonWorkdayUnits; }
        public void setNonWorkdayUnits(int[] nonWorkdayUnits) { this.nonWorkdayUnits = nonWorkdayUnits; }
    }
}

package com.ruoyi.loadsim.pvstorage.domain;

import java.io.Serializable;
import java.util.*;

/**
 * 电价可配置规则：
 * - TOU：分时电价（默认内置单一 10kV 电价：大风季/小风季 24 小时时段标志 + 1~12 月分时电价表）
 * - FIXED：固定电价（适用于学校等不执行分时电价的场景，全天统一固定电价，不触发峰谷套利充放电）
 */
public class TouTariffConfig implements Serializable {
    private static final long serialVersionUID = 1L;

    private static final List<Integer> DEFAULT_LOW_WIND_MONTHS =
            Collections.unmodifiableList(Arrays.asList(6, 7, 8));

    private static final int[] DEFAULT_HIGH_WIND_HOUR_FLAGS = new int[]{
            -1, -1, -1, -1, 0, 0, 1, 1, 0, 0, 0, -1,
            -1, -1, -1, -1, 0, 0, 1, 1, 1, 1, 0, 0
    };

    private static final int[] DEFAULT_LOW_WIND_HOUR_FLAGS = new int[]{
            0, 0, 0, 0, 0, 0, 1, 1, 0, 0, 0, -1,
            -1, -2, -2, -1, 0, 0, 1, 2, 2, 1, 0, 0
    };

    private static final List<MonthTariffItem> DEFAULT_MONTHLY_PRICES =
            Collections.unmodifiableList(buildDefaultMonthlyPrices());

    /** 电价计费模式：TOU（分时电价） / FIXED（固定电价） */
    private String pricingMode = "TOU";

    /** 固定电价 (元/kWh)，当 pricingMode = FIXED 时生效（默认 0.55 元/kWh，可配置） */
    private Double fixedPrice = 0.55;

    /** 所属小风季月份列表（默认 6, 7, 8 月） */
    private List<Integer> lowWindMonths = new ArrayList<>(DEFAULT_LOW_WIND_MONTHS);

    /** 大风季 24 小时时段标志：2=尖峰, 1=峰, 0=平, -1=谷, -2=深谷 */
    private int[] highWindHourFlags = DEFAULT_HIGH_WIND_HOUR_FLAGS.clone();

    /** 小风季 24 小时时段标志 */
    private int[] lowWindHourFlags = DEFAULT_LOW_WIND_HOUR_FLAGS.clone();

    /** 1~12 月分时电价表（key: 月份 1..12） */
    private List<MonthTariffItem> monthlyPrices = buildDefaultMonthlyPrices();

    public static TouTariffConfig createDefault() {
        return new TouTariffConfig();
    }

    public boolean isLowWindMonth(int month) {
        List<Integer> months = (lowWindMonths != null && !lowWindMonths.isEmpty())
                ? lowWindMonths
                : DEFAULT_LOW_WIND_MONTHS;
        return months.contains(month);
    }

    public boolean isFixedMode() {
        return "FIXED".equalsIgnoreCase(pricingMode);
    }

    public int getPeakFlag(int month, int hourIndex) {
        if (isFixedMode()) {
            return 0;
        }
        int h = Math.max(0, Math.min(23, hourIndex));
        boolean lowWind = isLowWindMonth(month);
        int[] flags = lowWind ? lowWindHourFlags : highWindHourFlags;
        if (flags == null || flags.length < 24) {
            flags = lowWind ? DEFAULT_LOW_WIND_HOUR_FLAGS : DEFAULT_HIGH_WIND_HOUR_FLAGS;
        }
        return flags[h];
    }

    public String getPeriodLabel(int peakFlag) {
        if (isFixedMode()) {
            return "固定";
        }
        return getPeriodName(peakFlag);
    }

    public static String getPeriodName(int peakFlag) {
        switch (peakFlag) {
            case 2:
                return "尖峰";
            case 1:
                return "峰";
            case 0:
                return "平";
            case -1:
                return "谷";
            case -2:
                return "深谷";
            default:
                return "平";
        }
    }

    public double getTariff(int month, int peakFlag) {
        if (isFixedMode()) {
            return fixedPrice != null ? fixedPrice : 0.55;
        }
        MonthTariffItem item = findMonthItem(month);
        if (item == null) {
            return 0.5;
        }
        Double price = item.getPriceByFlag(peakFlag);
        if (price != null) {
            return price;
        }
        // 若该月无尖峰/深谷配置则回退至峰/谷/平
        if (peakFlag == 2 && item.getPeakPrice() != null) {
            return item.getPeakPrice();
        }
        if (peakFlag == -2 && item.getValleyPrice() != null) {
            return item.getValleyPrice();
        }
        return item.getFlatPrice() != null ? item.getFlatPrice() : 0.5;
    }

    private MonthTariffItem findMonthItem(int month) {
        if (monthlyPrices != null && !monthlyPrices.isEmpty()) {
            for (MonthTariffItem item : monthlyPrices) {
                if (item != null && item.getMonth() == month) {
                    return item;
                }
            }
        }
        for (MonthTariffItem item : DEFAULT_MONTHLY_PRICES) {
            if (item.getMonth() == month) {
                return item;
            }
        }
        return null;
    }

    private static List<MonthTariffItem> buildDefaultMonthlyPrices() {
        List<MonthTariffItem> list = new ArrayList<>(12);
        list.add(new MonthTariffItem(1, "大风季", null, 0.738361, 0.520625, 0.354121, null));
        list.add(new MonthTariffItem(2, "大风季", null, 0.749101, 0.527625, 0.358261, null));
        list.add(new MonthTariffItem(3, "大风季", null, 0.714529, 0.501825, 0.339169, null));
        list.add(new MonthTariffItem(4, "大风季", null, 0.753281, 0.534525, 0.367241, null));
        list.add(new MonthTariffItem(5, "大风季", null, 0.749117, 0.525125, 0.353837, null));
        list.add(new MonthTariffItem(6, "小风季", 0.810654, 0.709599, 0.532425, 0.348689, 0.319816));
        list.add(new MonthTariffItem(7, "小风季", 0.783184, 0.686041, 0.515725, 0.339101, 0.311346));
        list.add(new MonthTariffItem(8, "小风季", 0.791168, 0.691561, 0.516925, 0.335821, 0.307362));
        list.add(new MonthTariffItem(9, "大风季", null, 0.722953, 0.503925, 0.336433, null));
        list.add(new MonthTariffItem(10, "大风季", null, 0.734773, 0.511325, 0.340453, null));
        list.add(new MonthTariffItem(11, "大风季", null, 0.709357, 0.495225, 0.331477, null));
        list.add(new MonthTariffItem(12, "大风季", null, 0.663609, 0.462125, 0.308049, null));
        return list;
    }

    public String getPricingMode() { return pricingMode; }
    public void setPricingMode(String pricingMode) { this.pricingMode = pricingMode; }
    public Double getFixedPrice() { return fixedPrice; }
    public void setFixedPrice(Double fixedPrice) { this.fixedPrice = fixedPrice; }
    public List<Integer> getLowWindMonths() { return lowWindMonths; }
    public void setLowWindMonths(List<Integer> lowWindMonths) { this.lowWindMonths = lowWindMonths; }
    public int[] getHighWindHourFlags() { return highWindHourFlags; }
    public void setHighWindHourFlags(int[] highWindHourFlags) { this.highWindHourFlags = highWindHourFlags; }
    public int[] getLowWindHourFlags() { return lowWindHourFlags; }
    public void setLowWindHourFlags(int[] lowWindHourFlags) { this.lowWindHourFlags = lowWindHourFlags; }
    public List<MonthTariffItem> getMonthlyPrices() { return monthlyPrices; }
    public void setMonthlyPrices(List<MonthTariffItem> monthlyPrices) { this.monthlyPrices = monthlyPrices; }

    public static class MonthTariffItem implements Serializable {
        private static final long serialVersionUID = 1L;
        private int month;
        private String seasonName;
        private Double sharpPrice;
        private Double peakPrice;
        private Double flatPrice;
        private Double valleyPrice;
        private Double deepValleyPrice;

        public MonthTariffItem() {}

        public MonthTariffItem(int month, String seasonName, Double sharpPrice, Double peakPrice,
                               Double flatPrice, Double valleyPrice, Double deepValleyPrice) {
            this.month = month;
            this.seasonName = seasonName;
            this.sharpPrice = sharpPrice;
            this.peakPrice = peakPrice;
            this.flatPrice = flatPrice;
            this.valleyPrice = valleyPrice;
            this.deepValleyPrice = deepValleyPrice;
        }

        public Double getPriceByFlag(int flag) {
            switch (flag) {
                case 2: return sharpPrice;
                case 1: return peakPrice;
                case 0: return flatPrice;
                case -1: return valleyPrice;
                case -2: return deepValleyPrice;
                default: return flatPrice;
            }
        }

        public int getMonth() { return month; }
        public void setMonth(int month) { this.month = month; }
        public String getSeasonName() { return seasonName; }
        public void setSeasonName(String seasonName) { this.seasonName = seasonName; }
        public Double getSharpPrice() { return sharpPrice; }
        public void setSharpPrice(Double sharpPrice) { this.sharpPrice = sharpPrice; }
        public Double getPeakPrice() { return peakPrice; }
        public void setPeakPrice(Double peakPrice) { this.peakPrice = peakPrice; }
        public Double getFlatPrice() { return flatPrice; }
        public void setFlatPrice(Double flatPrice) { this.flatPrice = flatPrice; }
        public Double getValleyPrice() { return valleyPrice; }
        public void setValleyPrice(Double valleyPrice) { this.valleyPrice = valleyPrice; }
        public Double getDeepValleyPrice() { return deepValleyPrice; }
        public void setDeepValleyPrice(Double deepValleyPrice) { this.deepValleyPrice = deepValleyPrice; }
    }
}

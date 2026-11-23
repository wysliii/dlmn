package com.ruoyi.loadsim.pvestimate.service;

/**
 * WGS-84 球面距离与外接矩形计算工具（Haversine 半正矢公式）
 */
public final class HaversineUtils {

    /**
     * 地球平均半径（km）
     */
    public static final double EARTH_RADIUS_KM = 6371.0088;

    private HaversineUtils() {
    }

    /**
     * 计算两点 WGS-84 经纬度之间的球面大圆距离（单位：km）
     */
    public static double distanceKm(double lat1Deg, double lon1Deg, double lat2Deg, double lon2Deg) {
        double dLat = Math.toRadians(lat2Deg - lat1Deg);
        double dLon = Math.toRadians(lon2Deg - lon1Deg);
        double lat1 = Math.toRadians(lat1Deg);
        double lat2 = Math.toRadians(lat2Deg);

        double sinHalfLat = Math.sin(dLat / 2.0);
        double sinHalfLon = Math.sin(dLon / 2.0);
        double a = sinHalfLat * sinHalfLat
                + Math.cos(lat1) * Math.cos(lat2) * sinHalfLon * sinHalfLon;
        double clampedA = Math.min(1.0, Math.max(0.0, a));
        double c = 2.0 * Math.asin(Math.sqrt(clampedA));
        return EARTH_RADIUS_KM * c;
    }

    /**
     * 根据目标纬度估算与给定纬度跨度等距的经度外接矩形半宽（度）
     */
    public static double lonDeltaForBox(double latDeg, double latDeltaDeg) {
        double cosLat = Math.max(0.2, Math.abs(Math.cos(Math.toRadians(latDeg))));
        return latDeltaDeg / cosLat;
    }
}

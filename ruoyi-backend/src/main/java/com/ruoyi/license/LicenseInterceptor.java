package com.ruoyi.license;

import com.ruoyi.core.api.CoreRuntime;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.servlet.HandlerInterceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 商业模块路由授权拦截器（按精确前缀映射落实整体拦截，显式放行 /api/license/**、/api/auth/** 与 /api/public/survey-share/**）。
 */
@Component
public class LicenseInterceptor implements HandlerInterceptor {

    private static final AntPathMatcher MATCHER = new AntPathMatcher();
    private static final Map<String, String> ROUTE_FEATURE_RULES = new LinkedHashMap<>();

    static {
        ROUTE_FEATURE_RULES.put("/api/loadsim/simulate/**", "loadsim");
        ROUTE_FEATURE_RULES.put("/api/pv-storage/**", "pvstorage");
        ROUTE_FEATURE_RULES.put("/api/loadsim/dataset/heatpump-strategy/**", "pvstorage");
        ROUTE_FEATURE_RULES.put("/api/loadsim/project/tree-summary/**", "pvstorage");
        ROUTE_FEATURE_RULES.put("/api/pv/rooftop-capacity/**", "rooftop");
        ROUTE_FEATURE_RULES.put("/api/pv/estimate/**", "pvestimate");
        ROUTE_FEATURE_RULES.put("/api/pv/weather-grids/**", "pvestimate");
        ROUTE_FEATURE_RULES.put("/api/loadsim/heat-load/**", "retrofit");
        ROUTE_FEATURE_RULES.put("/api/loadsim/streetlight/**", "retrofit");
        ROUTE_FEATURE_RULES.put("/api/public/streetlight-share/**", "retrofit");
        ROUTE_FEATURE_RULES.put("/api/ai/**", "ai");
        ROUTE_FEATURE_RULES.put("/api/loadsim/survey/ai/**", "ai");
    }

    private final CoreRuntime coreRuntime;

    public LicenseInterceptor(CoreRuntime coreRuntime) {
        this.coreRuntime = coreRuntime;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String uri = request.getRequestURI();
        if (uri == null || "OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        if (MATCHER.match("/api/license/**", uri)
                || MATCHER.match("/api/auth/**", uri)
                || MATCHER.match("/api/public/survey-share/**", uri)) {
            return true;
        }
        for (Map.Entry<String, String> entry : ROUTE_FEATURE_RULES.entrySet()) {
            if (MATCHER.match(entry.getKey(), uri)) {
                coreRuntime.requireFeature(entry.getValue());
                break;
            }
        }
        return true;
    }
}

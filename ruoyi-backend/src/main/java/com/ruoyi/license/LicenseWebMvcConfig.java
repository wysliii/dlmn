package com.ruoyi.license;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 注册商业模块 License 拦截器到 /api/**。
 */
@Configuration
public class LicenseWebMvcConfig implements WebMvcConfigurer {

    private final LicenseInterceptor licenseInterceptor;

    public LicenseWebMvcConfig(LicenseInterceptor licenseInterceptor) {
        this.licenseInterceptor = licenseInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(licenseInterceptor)
                .addPathPatterns("/api/**")
                .excludePathPatterns("/api/license/**", "/api/auth/**", "/api/public/survey-share/**", "/api/public/streetlight-share/**");
    }
}

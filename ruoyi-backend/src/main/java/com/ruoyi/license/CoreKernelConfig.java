package com.ruoyi.license;

import com.ruoyi.core.api.CoreRuntime;
import com.ruoyi.core.api.LoadSimCore;
import com.ruoyi.core.api.kernel.PvEssKernel;
import com.ruoyi.core.api.kernel.RooftopKernel;
import com.ruoyi.core.api.kernel.TimeSeriesKernel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 授权启动闸门与核心算法内核装配配置（在 Tomcat 开放端口前完成校验）。
 */
@Configuration
public class CoreKernelConfig {

    private static final Logger log = LoggerFactory.getLogger(CoreKernelConfig.class);

    @Bean
    public CoreRuntime coreRuntime(
            @Value("${loadsim.license.path:/etc/loadsim/license.lic}") String licensePath,
            @Value("${loadsim.license.state-path:/var/lib/loadsim/license.state}") String statePath) {
        Path lic = Paths.get(licensePath);
        Path state = (statePath != null && !statePath.trim().isEmpty()) ? Paths.get(statePath) : null;
        CoreRuntime runtime = LoadSimCore.bootstrap(lic, state);
        log.info("License 校验通过: customer={}, licenseId={}, deliveryId={}, expireAt={}, inGrace={}, features={}",
                runtime.status().getCustomer(),
                runtime.status().getLicenseId(),
                runtime.status().getDeliveryId(),
                runtime.status().getExpireAt(),
                runtime.status().isInGrace(),
                runtime.status().getFeatures());
        return runtime;
    }

    @Bean
    public TimeSeriesKernel timeSeriesKernel(CoreRuntime coreRuntime) {
        return coreRuntime.timeSeriesKernel();
    }

    @Bean
    public PvEssKernel pvEssKernel(CoreRuntime coreRuntime) {
        return coreRuntime.pvEssKernel();
    }

    @Bean
    public RooftopKernel rooftopKernel(CoreRuntime coreRuntime) {
        return coreRuntime.rooftopKernel();
    }
}

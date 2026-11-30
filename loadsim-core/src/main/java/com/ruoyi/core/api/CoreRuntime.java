package com.ruoyi.core.api;

import com.ruoyi.core.api.kernel.PvEssKernel;
import com.ruoyi.core.api.kernel.RooftopKernel;
import com.ruoyi.core.api.kernel.TimeSeriesKernel;

/**
 * 持牌运行期核心入口契约（仅通过 LoadSimCore.bootstrap 获取）。
 */
public interface CoreRuntime {

    LicenseStatus status();

    boolean hasFeature(String feature);

    void requireFeature(String feature);

    TimeSeriesKernel timeSeriesKernel();

    PvEssKernel pvEssKernel();

    RooftopKernel rooftopKernel();
}

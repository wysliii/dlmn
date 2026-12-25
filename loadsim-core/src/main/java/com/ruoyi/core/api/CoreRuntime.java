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

    /**
     * 使用新授权字节流完成全量预检、原子落盘与运行态零重启热切换。
     */
    LicenseStatus reloadFromBytes(byte[] rawLicenseBytes);

    /**
     * 检测当前授权文件及其所在目录是否具备在线写回权限（如 Docker :ro 只读挂载将返回 false）。
     */
    boolean isLicenseFileWritable();
}

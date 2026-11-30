package com.ruoyi.license;

import com.ruoyi.core.api.CoreRuntime;
import com.ruoyi.core.api.DeliveryManifest;
import com.ruoyi.core.api.LicenseStatus;
import com.ruoyi.core.api.LoadSimCore;
import org.apache.poi.ooxml.POIXMLProperties;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 导出 Excel OOXML 自定义属性溯源水印工具。
 */
public final class ExcelWatermarkHelper {

    private static final Logger log = LoggerFactory.getLogger(ExcelWatermarkHelper.class);

    private ExcelWatermarkHelper() {
    }

    public static void apply(SXSSFWorkbook wb, CoreRuntime runtime) {
        if (wb == null) {
            return;
        }
        try {
            CoreRuntime effective = runtime != null ? runtime : LoadSimCore.currentRuntime();
            LicenseStatus st = effective.status();
            XSSFWorkbook xwb = wb.getXSSFWorkbook();
            POIXMLProperties.CustomProperties custom = xwb.getProperties().getCustomProperties();
            putIfAbsent(custom, "LoadSim-LicensedTo", st.getCustomer());
            putIfAbsent(custom, "LoadSim-LicenseId", st.getLicenseId());
            putIfAbsent(custom, "LoadSim-DeliveryId",
                    st.getDeliveryId() != null && !st.getDeliveryId().isEmpty()
                            ? st.getDeliveryId()
                            : DeliveryManifest.DELIVERY_ID);
        } catch (Exception ex) {
            log.debug("写入 Excel OOXML 授权水印跳过: {}", ex.getMessage());
        }
    }

    private static void putIfAbsent(POIXMLProperties.CustomProperties custom, String key, String value) {
        if (key == null || value == null) {
            return;
        }
        if (!custom.contains(key)) {
            custom.addProperty(key, value);
        }
    }
}

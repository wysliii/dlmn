package com.ruoyi.license;

import com.ruoyi.core.api.CoreRuntime;
import com.ruoyi.core.api.DeliveryManifest;
import com.ruoyi.core.api.LicenseStatus;
import com.ruoyi.core.api.LoadSimCore;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.poi.ooxml.POIXMLProperties;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 导出 Excel OOXML 自定义属性及 PDF 文档元数据溯源水印工具。
 */
public final class ExcelWatermarkHelper {

    private static final Logger log = LoggerFactory.getLogger(ExcelWatermarkHelper.class);

    private static final String KEY_LICENSED_TO = "LoadSim-LicensedTo";
    private static final String KEY_LICENSE_ID = "LoadSim-LicenseId";
    private static final String KEY_DELIVERY_ID = "LoadSim-DeliveryId";
    private static final String KEY_CUSTOMER_CODE = "LoadSim-CustomerCode";

    private ExcelWatermarkHelper() {
    }

    public static void apply(SXSSFWorkbook wb, CoreRuntime runtime) {
        if (wb == null) {
            return;
        }
        try {
            apply(wb.getXSSFWorkbook(), runtime);
        } catch (Exception ex) {
            log.debug("写入 Excel OOXML 授权水印跳过: {}", ex.getMessage());
        }
    }

    public static void apply(XSSFWorkbook wb, CoreRuntime runtime) {
        if (wb == null) {
            return;
        }
        try {
            LicenseStatus st = resolveStatus(runtime);
            if (st == null) {
                return;
            }
            POIXMLProperties.CustomProperties custom = wb.getProperties().getCustomProperties();
            putIfAbsent(custom, KEY_LICENSED_TO, st.getCustomer());
            putIfAbsent(custom, KEY_LICENSE_ID, st.getLicenseId());
            putIfAbsent(custom, KEY_DELIVERY_ID, resolveDeliveryId(st));
            putIfAbsent(custom, KEY_CUSTOMER_CODE, st.getCustomerCode());
        } catch (Exception ex) {
            log.debug("写入 Excel OOXML 授权水印跳过: {}", ex.getMessage());
        }
    }

    public static void apply(Workbook wb, CoreRuntime runtime) {
        if (wb == null) {
            return;
        }
        if (wb instanceof SXSSFWorkbook sxssf) {
            apply(sxssf, runtime);
        } else if (wb instanceof XSSFWorkbook xssf) {
            apply(xssf, runtime);
        }
    }

    public static void applyPdf(PDDocument doc, CoreRuntime runtime) {
        if (doc == null) {
            return;
        }
        try {
            PDDocumentInformation info = doc.getDocumentInformation();
            if (info == null) {
                return;
            }
            LicenseStatus st = resolveStatus(runtime);
            if (st == null) {
                return;
            }
            putPdfIfAbsent(info, KEY_LICENSED_TO, st.getCustomer());
            putPdfIfAbsent(info, KEY_LICENSE_ID, st.getLicenseId());
            putPdfIfAbsent(info, KEY_DELIVERY_ID, resolveDeliveryId(st));
            putPdfIfAbsent(info, KEY_CUSTOMER_CODE, st.getCustomerCode());
        } catch (Exception ex) {
            log.debug("写入 PDF 授权元数据水印跳过: {}", ex.getMessage());
        }
    }

    private static LicenseStatus resolveStatus(CoreRuntime runtime) {
        CoreRuntime effective = runtime != null ? runtime : LoadSimCore.currentRuntime();
        return effective.status();
    }

    private static String resolveDeliveryId(LicenseStatus st) {
        return st.getDeliveryId() != null && !st.getDeliveryId().isEmpty()
                ? st.getDeliveryId()
                : DeliveryManifest.DELIVERY_ID;
    }

    private static void putIfAbsent(POIXMLProperties.CustomProperties custom, String key, String value) {
        if (key == null || value == null) {
            return;
        }
        if (!custom.contains(key)) {
            custom.addProperty(key, value);
        }
    }

    private static void putPdfIfAbsent(PDDocumentInformation info, String key, String value) {
        if (key == null || value == null) {
            return;
        }
        if (info.getCustomMetadataValue(key) == null) {
            info.setCustomMetadataValue(key, value);
        }
    }
}

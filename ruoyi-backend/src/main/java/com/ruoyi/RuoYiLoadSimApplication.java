package com.ruoyi;

import com.ruoyi.core.api.LicenseException;
import com.ruoyi.core.api.LoadSimCore;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.util.Map;

/**
 * 若依 (RuoYi-Vue) 电力负荷聚合与 8760 小时高级时序模拟系统启动程序
 */
@SpringBootApplication
@MapperScan({
    "com.ruoyi.loadsim.mapper",
    "com.ruoyi.loadsim.survey.mapper",
    "com.ruoyi.loadsim.streetlight.mapper",
    "com.ruoyi.system.mapper"
})
public class RuoYiLoadSimApplication {
    public static void main(String[] args) {
        if (hasPrintFingerprintArg(args)) {
            Map<String, String> fps = LoadSimCore.collectFingerprints();
            System.out.println("{");
            System.out.println("  \"fp1\": \"" + fps.getOrDefault("fp1", "") + "\",");
            System.out.println("  \"fp2\": \"" + fps.getOrDefault("fp2", "") + "\"");
            System.out.println("}");
            System.exit(0);
            return;
        }
        try {
            SpringApplication.run(RuoYiLoadSimApplication.class, args);
            System.out.println("=========================================================================");
            System.out.println("  RuoYi-LoadSim 电力负荷汇聚与 8760 小时高级时序模拟系统启动成功!  ");
            System.out.println("=========================================================================");
        } catch (Throwable ex) {
            LicenseException licEx = findLicenseException(ex);
            if (licEx != null) {
                System.err.println("=========================================================================");
                System.err.println("  [授权启动拦截] 错误码: " + licEx.getCode());
                System.err.println("  原因: " + licEx.getMessage());
                if (!licEx.getFingerprints().isEmpty()) {
                    System.err.println("  本机硬件指纹 (申请正式授权时请提供给厂商):");
                    System.err.println("    fp1: " + licEx.getFingerprints().getOrDefault("fp1", ""));
                    System.err.println("    fp2: " + licEx.getFingerprints().getOrDefault("fp2", ""));
                }
                System.err.println("=========================================================================");
                System.exit(78);
                return;
            }
            if (ex instanceof RuntimeException) {
                throw (RuntimeException) ex;
            }
            throw new RuntimeException(ex);
        }
    }

    private static boolean hasPrintFingerprintArg(String[] args) {
        if (args == null) {
            return false;
        }
        for (String a : args) {
            if ("--loadsim.print-fingerprint".equals(a) || "--print-fingerprint".equals(a)) {
                return true;
            }
        }
        return false;
    }

    private static LicenseException findLicenseException(Throwable ex) {
        Throwable cur = ex;
        int depth = 0;
        while (cur != null && depth < 32) {
            if (cur instanceof LicenseException) {
                return (LicenseException) cur;
            }
            cur = cur.getCause();
            depth++;
        }
        return null;
    }
}

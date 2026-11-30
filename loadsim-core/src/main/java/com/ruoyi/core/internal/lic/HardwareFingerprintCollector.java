package com.ruoyi.core.internal.lic;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 宿主机 / 容器跨平台硬件指纹采集器（fp1: product_uuid, fp2: machine-id / MachineGuid）。
 */
public final class HardwareFingerprintCollector {

    private HardwareFingerprintCollector() {
    }

    public static Map<String, String> collect() {
        Map<String, String> map = new LinkedHashMap<>();
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String rawFp1;
        String rawFp2;
        if (os.contains("win")) {
            rawFp1 = readWindowsProductUuid();
            rawFp2 = readWindowsMachineGuid();
        } else {
            rawFp1 = readFirstLine(Paths.get(ObfStr.dmiUuidPath()));
            rawFp2 = readFirstLine(Paths.get(ObfStr.machineIdPath()));
            if (rawFp2.isEmpty()) {
                rawFp2 = readFirstLine(Paths.get("/var/lib/dbus/machine-id"));
            }
        }
        map.put("fp1", rawFp1.isEmpty() ? "" : sha256Tag("FP1:" + rawFp1));
        map.put("fp2", rawFp2.isEmpty() ? "" : sha256Tag("FP2:" + rawFp2));
        return Collections.unmodifiableMap(map);
    }

    private static String readFirstLine(Path p) {
        try {
            if (!Files.isReadable(p)) {
                return "";
            }
            byte[] bytes = Files.readAllBytes(p);
            String s = new String(bytes, StandardCharsets.UTF_8).trim();
            int nl = s.indexOf('\n');
            if (nl >= 0) {
                s = s.substring(0, nl).trim();
            }
            return s.toLowerCase(Locale.ROOT);
        } catch (Exception ignored) {
            return "";
        }
    }

    private static String readWindowsProductUuid() {
        String out = execShort("wmic", "csproduct", "get", "uuid");
        for (String line : out.split("\\r?\\n")) {
            String t = line.trim();
            if (!t.isEmpty() && !"UUID".equalsIgnoreCase(t)) {
                return t.toLowerCase(Locale.ROOT);
            }
        }
        return "";
    }

    private static String readWindowsMachineGuid() {
        String out = execShort("reg", "query", "HKLM\\SOFTWARE\\Microsoft\\Cryptography", "/v", "MachineGuid");
        for (String line : out.split("\\r?\\n")) {
            if (line.contains("MachineGuid")) {
                String[] tokens = line.trim().split("\\s+");
                if (tokens.length >= 3) {
                    return tokens[tokens.length - 1].trim().toLowerCase(Locale.ROOT);
                }
            }
        }
        return "";
    }

    private static String execShort(String... cmd) {
        Process proc = null;
        try {
            proc = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line).append('\n');
                }
            }
            proc.waitFor(3, TimeUnit.SECONDS);
            return sb.toString();
        } catch (Exception ignored) {
            return "";
        } finally {
            if (proc != null) {
                proc.destroyForcibly();
            }
        }
    }

    private static String sha256Tag(String input) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder("sha256:");
            for (byte b : digest) {
                hex.append(String.format("%02x", b & 0xFF));
            }
            return hex.toString();
        } catch (Exception e) {
            return "";
        }
    }
}

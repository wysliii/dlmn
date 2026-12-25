package com.ruoyi.licensetool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.*;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * RuoYi-LoadSim 厂商私有 License 工具链 CLI：
 * - keygen         : 生成 RSA-3072 PKCS#8 私钥与 X.509 公钥
 * - gen-pub-holder : 生成 Java 分片异或公钥类与 Python RSA 公钥参数文件
 * - issue          : 签发 4 段式 LOADSIM-LIC-1.<kid>.<payload>.<sig> License 文件
 * - verify         : 使用公钥验签指定 License 文件
 * - inspect        : 解码查看 License 内容
 */
public class LicenseToolCli {

    private static final String PREFIX = "LOADSIM-LIC-1";
    private static final ZoneId ZONE_SH = ZoneId.of("Asia/Shanghai");
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT);

    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            printUsage();
            System.exit(1);
        }
        String cmd = args[0].trim().toLowerCase(Locale.ROOT);
        Map<String, String> opts = parseOptions(Arrays.copyOfRange(args, 1, args.length));

        switch (cmd) {
            case "keygen":
                cmdKeygen(opts);
                break;
            case "gen-pub-holder":
                cmdGenPubHolder(opts);
                break;
            case "issue":
                cmdIssue(opts);
                break;
            case "verify":
                cmdVerify(opts);
                break;
            case "inspect":
                cmdInspect(opts);
                break;
            default:
                System.err.println("未知子命令: " + cmd);
                printUsage();
                System.exit(1);
        }
    }

    private static void cmdKeygen(Map<String, String> opts) throws Exception {
        String kid = requireOpt(opts, "kid");
        Path outDir = Paths.get(opts.getOrDefault("out-dir", "keys"));
        Files.createDirectories(outDir);

        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(3072, new SecureRandom());
        KeyPair kp = kpg.generateKeyPair();

        Path privPath = outDir.resolve(kid + "_private.pem");
        Path pubPath = outDir.resolve(kid + "_public.pem");

        writePem(privPath, "PRIVATE KEY", kp.getPrivate().getEncoded());
        writePem(pubPath, "PUBLIC KEY", kp.getPublic().getEncoded());

        System.out.println("已生成 RSA-3072 密钥对 (kid=" + kid + "):");
        System.out.println("  私钥 (严禁入库/交付): " + privPath.toAbsolutePath());
        System.out.println("  公钥: " + pubPath.toAbsolutePath());
    }

    private static void cmdGenPubHolder(Map<String, String> opts) throws Exception {
        String kid = requireOpt(opts, "kid");
        Path pubPath = Paths.get(requireOpt(opts, "pub"));
        PublicKey pubKey = loadPublicKey(pubPath);
        if (!(pubKey instanceof RSAPublicKey)) {
            throw new IllegalArgumentException("仅支持 RSA 公钥");
        }
        RSAPublicKey rsaPub = (RSAPublicKey) pubKey;
        byte[] der = rsaPub.getEncoded();
        byte[] sha = MessageDigest.getInstance("SHA-256").digest(der);

        String javaOut = opts.get("java-out");
        if (javaOut != null && !javaOut.trim().isEmpty()) {
            Path p = Paths.get(javaOut);
            if (p.getParent() != null) {
                Files.createDirectories(p.getParent());
            }
            String javaSrc = renderJavaPublicKeyRing(kid, der, sha);
            Files.write(p, javaSrc.getBytes(StandardCharsets.UTF_8));
            System.out.println("已生成 Java 分片异或公钥类: " + p.toAbsolutePath());
        }

        String pyOut = opts.get("py-out");
        if (pyOut != null && !pyOut.trim().isEmpty()) {
            Path p = Paths.get(pyOut);
            if (p.getParent() != null) {
                Files.createDirectories(p.getParent());
            }
            String pySrc = renderPythonKeys(kid, rsaPub.getModulus(), rsaPub.getPublicExponent(), sha);
            Files.write(p, pySrc.getBytes(StandardCharsets.UTF_8));
            System.out.println("已生成 Python 公钥参数模块: " + p.toAbsolutePath());
        }
    }

    private static void cmdIssue(Map<String, String> opts) throws Exception {
        String kid = opts.getOrDefault("kid", "K2026A");
        String customer = requireOpt(opts, "customer");
        String customerCode = opts.getOrDefault("customer-code", "CUST-001");
        String deliveryId = opts.getOrDefault("delivery-id", "DLV-" + LocalDate.now(ZONE_SH).format(DateTimeFormatter.BASIC_ISO_DATE) + "-01");
        String licenseId = opts.getOrDefault("license-id", "LIC-" + LocalDate.now(ZONE_SH).format(DateTimeFormatter.BASIC_ISO_DATE) + "-" + String.format("%04d", new SecureRandom().nextInt(10000)));
        String featuresCsv = opts.getOrDefault("features", "loadsim,pvstorage,rooftop,pvestimate,retrofit,ai");
        String issuedAt = opts.getOrDefault("issued-at", LocalDate.now(ZONE_SH).toString());
        String notBefore = opts.getOrDefault("not-before", issuedAt);
        String expireAt = requireOpt(opts, "expire");
        int graceDays = Integer.parseInt(opts.getOrDefault("grace", "15"));
        String bindMode = opts.getOrDefault("bind", "HOST").toUpperCase(Locale.ROOT);
        String fp1 = opts.getOrDefault("fp1", "");
        String fp2 = opts.getOrDefault("fp2", "");
        int coreMajor = Integer.parseInt(opts.getOrDefault("core-major", "1"));
        Path privPath = Paths.get(requireOpt(opts, "key"));
        Path outPath = Paths.get(opts.getOrDefault("out", "license.lic"));

        // 校核日期合法性
        LocalDate.parse(issuedAt);
        LocalDate.parse(notBefore);
        LocalDate.parse(expireAt);
        if ("HOST".equals(bindMode) && fp1.trim().isEmpty() && fp2.trim().isEmpty()) {
            throw new IllegalArgumentException("bind=HOST 时必须至少提供 --fp1 或 --fp2");
        }

        ObjectNode root = MAPPER.createObjectNode();
        root.put("v", 1);
        root.put("kid", kid);
        root.put("licenseId", licenseId);
        root.put("deliveryId", deliveryId);
        root.put("customer", customer);
        root.put("customerCode", customerCode);

        ArrayNode featArr = root.putArray("features");
        for (String f : featuresCsv.split(",")) {
            String trimmed = f.trim();
            if (!trimmed.isEmpty()) {
                featArr.add(trimmed);
            }
        }
        root.put("issuedAt", issuedAt);
        root.put("notBefore", notBefore);
        root.put("expireAt", expireAt);
        root.put("graceDays", graceDays);

        ObjectNode bindNode = root.putObject("bind");
        bindNode.put("mode", bindMode);
        bindNode.put("fp1", fp1.trim());
        bindNode.put("fp2", fp2.trim());
        root.put("coreMajor", coreMajor);

        byte[] payloadBytes = new ObjectMapper().writeValueAsBytes(root);
        String payloadB64 = Base64.getUrlEncoder().withoutPadding().encodeToString(payloadBytes);
        String signingInput = PREFIX + "." + kid + "." + payloadB64;

        PrivateKey privKey = loadPrivateKey(privPath);
        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initSign(privKey);
        sig.update(signingInput.getBytes(StandardCharsets.UTF_8));
        String sigB64 = Base64.getUrlEncoder().withoutPadding().encodeToString(sig.sign());

        String finalToken = signingInput + "." + sigB64 + "\n";
        if (outPath.getParent() != null) {
            Files.createDirectories(outPath.getParent());
        }
        Files.write(outPath, finalToken.getBytes(StandardCharsets.UTF_8));
        System.out.println("License 签发成功:");
        System.out.println("  文件: " + outPath.toAbsolutePath());
        System.out.println("  licenseId: " + licenseId + " | deliveryId: " + deliveryId);
        System.out.println("  客户: " + customer + " (" + customerCode + ")");
        System.out.println("  有效期: " + notBefore + " ~ " + expireAt + " (宽限 " + graceDays + " 天)");
        System.out.println("  模块: " + featuresCsv + " | 绑定模式: " + bindMode);
    }

    private static void cmdVerify(Map<String, String> opts) throws Exception {
        Path licPath = Paths.get(requireOpt(opts, "in"));
        Path pubPath = Paths.get(requireOpt(opts, "pub"));
        String raw = new String(Files.readAllBytes(licPath), StandardCharsets.UTF_8).trim();
        String[] parts = raw.split("\\.");
        if (parts.length != 4 || !PREFIX.equals(parts[0])) {
            throw new IllegalArgumentException("License 格式非法，期望 4 段式 " + PREFIX + ".<kid>.<payload>.<sig>");
        }
        String kid = parts[1];
        String payloadB64 = parts[2];
        String sigB64 = parts[3];

        String signingInput = parts[0] + "." + kid + "." + payloadB64;
        PublicKey pubKey = loadPublicKey(pubPath);
        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initVerify(pubKey);
        sig.update(signingInput.getBytes(StandardCharsets.UTF_8));
        boolean ok = sig.verify(Base64.getUrlDecoder().decode(sigB64));
        if (!ok) {
            System.err.println("验签失败: 签名与内容不匹配或公钥不对 (kid=" + kid + ")");
            System.exit(2);
        }
        byte[] payloadBytes = Base64.getUrlDecoder().decode(payloadB64);
        JsonNode node = MAPPER.readTree(payloadBytes);
        String innerKid = node.path("kid").asText("");
        if (!kid.equals(innerKid)) {
            System.err.println("验签失败: 外层 kid (" + kid + ") 与载荷内 kid (" + innerKid + ") 不一致");
            System.exit(2);
        }
        System.out.println("验签通过 (kid=" + kid + ")! 载荷如下:");
        System.out.println(MAPPER.writeValueAsString(node));
    }

    private static void cmdInspect(Map<String, String> opts) throws Exception {
        Path licPath = Paths.get(requireOpt(opts, "in"));
        String raw = new String(Files.readAllBytes(licPath), StandardCharsets.UTF_8).trim();
        String[] parts = raw.split("\\.");
        if (parts.length != 4 || !PREFIX.equals(parts[0])) {
            throw new IllegalArgumentException("License 格式非法");
        }
        byte[] payloadBytes = Base64.getUrlDecoder().decode(parts[2]);
        JsonNode node = MAPPER.readTree(payloadBytes);
        System.out.println("外层格式: " + parts[0] + " | kid=" + parts[1]);
        System.out.println(MAPPER.writeValueAsString(node));
    }

    private static String renderJavaPublicKeyRing(String kid, byte[] der, byte[] sha) {
        int n = der.length;
        int q = n / 4;
        byte[][] chunks = new byte[][]{
                Arrays.copyOfRange(der, 0, q),
                Arrays.copyOfRange(der, q, q * 2),
                Arrays.copyOfRange(der, q * 2, q * 3),
                Arrays.copyOfRange(der, q * 3, n)
        };
        int[] masks = new int[]{0x5A, 0xA7, 0x3C, 0x91};
        int[] steps = new int[]{13, 29, 7, 19};

        StringBuilder sb = new StringBuilder();
        sb.append("package com.ruoyi.core.internal.lic;\n\n");
        sb.append("import java.security.KeyFactory;\n");
        sb.append("import java.security.MessageDigest;\n");
        sb.append("import java.security.PublicKey;\n");
        sb.append("import java.security.spec.X509EncodedKeySpec;\n");
        sb.append("import java.util.Arrays;\n\n");
        sb.append("/**\n * Built-in split XOR-encoded RSA-3072 public key ring (auto-generated).\n */\n");
        sb.append("public final class PublicKeyRing {\n\n");
        sb.append("    private static final String ACTIVE_KID = \"").append(kid).append("\";\n\n");
        sb.append("    private static final int[] EXPECTED_SHA = ");
        appendXorIntArray(sb, sha, 0x6D, 11);
        sb.append(";\n\n");
        for (int s = 0; s < 4; s++) {
            sb.append("    private static final int[] SEG_").append(s).append(" = ");
            appendXorIntArray(sb, chunks[s], masks[s], steps[s]);
            sb.append(";\n");
        }
        sb.append("\n    private PublicKeyRing() {}\n\n");
        sb.append("    public static PublicKey resolve(String kid) throws Exception {\n");
        sb.append("        if (!ACTIVE_KID.equals(kid)) {\n");
        sb.append("            return null;\n");
        sb.append("        }\n");
        sb.append("        byte[] b0 = dec(SEG_0, 0x5A, 13);\n");
        sb.append("        byte[] b1 = dec(SEG_1, 0xA7, 29);\n");
        sb.append("        byte[] b2 = dec(SEG_2, 0x3C, 7);\n");
        sb.append("        byte[] b3 = dec(SEG_3, 0x91, 19);\n");
        sb.append("        byte[] der = new byte[b0.length + b1.length + b2.length + b3.length];\n");
        sb.append("        int pos = 0;\n");
        sb.append("        System.arraycopy(b0, 0, der, pos, b0.length); pos += b0.length;\n");
        sb.append("        System.arraycopy(b1, 0, der, pos, b1.length); pos += b1.length;\n");
        sb.append("        System.arraycopy(b2, 0, der, pos, b2.length); pos += b2.length;\n");
        sb.append("        System.arraycopy(b3, 0, der, pos, b3.length);\n");
        sb.append("        byte[] actualSha = MessageDigest.getInstance(\"SHA-256\").digest(der);\n");
        sb.append("        byte[] expectedSha = dec(EXPECTED_SHA, 0x6D, 11);\n");
        sb.append("        if (!Arrays.equals(actualSha, expectedSha)) {\n");
        sb.append("            throw new SecurityException(\"Key integrity mismatch\");\n");
        sb.append("        }\n");
        sb.append("        return KeyFactory.getInstance(\"RSA\").generatePublic(new X509EncodedKeySpec(der));\n");
        sb.append("    }\n\n");
        sb.append("    private static byte[] dec(int[] enc, int mask, int step) {\n");
        sb.append("        byte[] out = new byte[enc.length];\n");
        sb.append("        for (int i = 0; i < enc.length; i++) {\n");
        sb.append("            int key = (mask + i * step) & 0xFF;\n");
        sb.append("            out[i] = (byte) ((enc[i] ^ key) & 0xFF);\n");
        sb.append("        }\n");
        sb.append("        return out;\n");
        sb.append("    }\n");
        sb.append("}\n");
        return sb.toString();
    }

    private static void appendXorIntArray(StringBuilder sb, byte[] raw, int mask, int step) {
        sb.append("{");
        for (int i = 0; i < raw.length; i++) {
            if (i > 0) sb.append(",");
            int key = (mask + i * step) & 0xFF;
            int enc = (raw[i] & 0xFF) ^ key;
            sb.append(enc);
        }
        sb.append("}");
    }

    private static String renderPythonKeys(String kid, BigInteger modulus, BigInteger exponent, byte[] sha) {
        StringBuilder hex = new StringBuilder();
        for (byte b : sha) {
            hex.append(String.format("%02x", b & 0xFF));
        }
        return "\"\"\"Built-in RSA-3072 public key ring for pv-calc-service (auto-generated).\"\"\"\n\n"
                + "from __future__ import annotations\n\n"
                + "RSA_PUBLIC_KEYS: dict[str, dict[str, int | str]] = {\n"
                + "    \"" + kid + "\": {\n"
                + "        \"n\": " + modulus.toString() + ",\n"
                + "        \"e\": " + exponent.toString() + ",\n"
                + "        \"der_sha256\": \"" + hex + "\",\n"
                + "    }\n"
                + "}\n";
    }

    private static void writePem(Path path, String type, byte[] encoded) throws IOException {
        String b64 = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.UTF_8)).encodeToString(encoded);
        String pem = "-----BEGIN " + type + "-----\n" + b64 + "\n-----END " + type + "-----\n";
        Files.write(path, pem.getBytes(StandardCharsets.UTF_8));
    }

    private static PrivateKey loadPrivateKey(Path path) throws Exception {
        byte[] der = readPemDer(path, "PRIVATE KEY");
        return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
    }

    private static PublicKey loadPublicKey(Path path) throws Exception {
        byte[] der = readPemDer(path, "PUBLIC KEY");
        return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
    }

    private static byte[] readPemDer(Path path, String type) throws IOException {
        String pem = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
        String clean = pem
                .replace("-----BEGIN " + type + "-----", "")
                .replace("-----END " + type + "-----", "")
                .replaceAll("\\s+", "");
        return Base64.getDecoder().decode(clean);
    }

    private static Map<String, String> parseOptions(String[] args) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            if (a.startsWith("--")) {
                String k = a.substring(2);
                if (i + 1 < args.length && !args[i + 1].startsWith("--")) {
                    map.put(k, args[++i]);
                } else {
                    map.put(k, "true");
                }
            }
        }
        return map;
    }

    private static String requireOpt(Map<String, String> opts, String name) {
        String v = opts.get(name);
        if (v == null || v.trim().isEmpty()) {
            throw new IllegalArgumentException("缺少必填参数 --" + name);
        }
        return v.trim();
    }

    private static void printUsage() {
        System.out.println("用法: java -jar license-tool.jar <keygen|gen-pub-holder|issue|verify|inspect> [参数]");
        System.out.println("issue 默认 --features: loadsim,pvstorage,rooftop,pvestimate,retrofit,ai");
        System.out.println("示例: issue --kid K2026A --customer \"客户名称\" --customer-code \"CUST-001\" --features \"loadsim,pvstorage,rooftop,pvestimate,retrofit,ai\" --expire \"2027-12-31\" --bind HOST --fp1 <fp1> --fp2 <fp2> --key keys/K2026A_private.pem --out license.lic");
    }
}

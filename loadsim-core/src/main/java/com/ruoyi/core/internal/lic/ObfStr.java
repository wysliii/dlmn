package com.ruoyi.core.internal.lic;

import java.nio.charset.StandardCharsets;

/**
 * 内部敏感字符串轻量解码器（避免常量池直接暴露明文路标）。
 */
final class ObfStr {

    private static final int[] PREFIX = {123, 113, 4, 8, 0, 19, 44, 69, 35, 63, 62, 169, 186};
    private static final int[] SIG_ALG = {8, 42, 40, 66, 66, 72, 242, 229, 231, 242, 243, 251, 238};
    private static final int[] HMAC_ALG = {6, 56, 61, 0, 57, 57, 57, 77, 179, 187};
    private static final int[] MACHINE_ID = {78, 13, 27, 21, 82, 233, 234, 241, 241, 201, 201, 203, 152, 213, 167};
    private static final int[] DMI_UUID = {92, 9, 248, 251, 160, 245, 241, 197, 216, 193, 150, 164, 170, 167, 250, 181, 135, 197, 129, 138, 144, 98, 120, 119, 111, 125, 92, 69, 94, 90};
    private static final int[] ZONE_ID = {108, 71, 82, 35, 102, 3, 63, 63, 11, 11, 27, 27, 232};

    private ObfStr() {
    }

    static String prefix() { return dec(PREFIX, 0x37); }
    static String sigAlg() { return dec(SIG_ALG, 0x5B); }
    static String hmacAlg() { return dec(HMAC_ALG, 0x4E); }
    static String machineIdPath() { return dec(MACHINE_ID, 0x61); }
    static String dmiUuidPath() { return dec(DMI_UUID, 0x73); }
    static String zoneId() { return dec(ZONE_ID, 0x2D); }

    private static String dec(int[] enc, int mask) {
        byte[] out = new byte[enc.length];
        for (int i = 0; i < enc.length; i++) {
            out[i] = (byte) ((enc[i] ^ ((mask + i * 7) & 0xFF)) & 0xFF);
        }
        return new String(out, StandardCharsets.UTF_8);
    }
}

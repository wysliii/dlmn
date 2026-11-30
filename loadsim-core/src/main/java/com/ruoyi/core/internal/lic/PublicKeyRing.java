package com.ruoyi.core.internal.lic;

import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;

/**
 * Built-in split XOR-encoded RSA-3072 public key ring (auto-generated).
 */
public final class PublicKeyRing {

    private static final String ACTIVE_KID = "K2026A";

    private static final int[] EXPECTED_SHA = {190,227,238,34,60,250,24,110,78,191,220,216,146,115,215,70,228,95,131,234,100,78,127,231,21,196,167,122,158,238,239,163};

    private static final int[] SEG_0 = {106,229,117,35,190,150,174,188,232,73,148,111,1,14,17,28,43,50,68,82,220,106,247,133,162,29,173,51,196,81,225,108,250,151,62,73,61,17,111,155,230,196,100,189,126,111,128,230,141,230,139,1,97,255,235,139,226,168,238,199,219,229,245,233,114,146,4,183,244,39,124,26,164,100,66,91,7,111,36,50,201,42,97,243,49,136,30,249,134,189,81,197,124,33,0,174,212,21,198,199,195,240,158,18,176};
    private static final int[] SEG_1 = {226,83,63,54,1,144,235,176,7,142,94,217,233,205,142,220,60,147,231,180,51,86,75,215,255,36,89,134,119,185,240,245,8,207,160,148,76,66,55,128,28,235,146,131,54,49,145,60,88,103,128,235,8,147,208,215,4,4,63,128,70,71,114,10,15,215,250,91,92,238,26,187,222,224,76,239,161,54,172,66,28,242,126,222,44,207,91,242,242,86,251,160,177,188,27,61,105,66,103,18,7,41,118,99,161};
    private static final int[] SEG_2 = {17,170,13,37,146,209,144,251,101,36,27,167,69,230,30,76,76,109,82,37,47,236,201,20,205,27,202,205,12,240,196,70,189,112,200,162,12,116,230,119,160,233,92,104,92,31,110,104,15,47,25,198,171,229,35,121,220,253,30,238,92,37,179,59,63,69,223,141,51,12,73,156,224,27,197,202,71,200,4,180,212,50,162,166,98,124,255,225,85,51,160,121,192,183,201,151,197,121,208,161,72,148,35,74,128};
    private static final int[] SEG_3 = {113,40,162,159,24,254,135,161,54,62,193,205,216,145,142,40,33,251,214,63,176,180,178,155,156,45,237,183,19,219,82,124,226,2,159,126,150,39,96,201,119,33,235,146,34,41,145,36,120,171,93,78,106,240,163,180,118,10,141,216,135,47,212,205,226,32,23,190,109,67,75,55,238,42,72,37,67,13,11,85,237,65,174,141,79,11,249,165,154,196,175,72,2,196,34,210,188,99,216,33,79,153,33,53,72,92,110};

    private PublicKeyRing() {}

    public static PublicKey resolve(String kid) throws Exception {
        if (!ACTIVE_KID.equals(kid)) {
            return null;
        }
        byte[] b0 = dec(SEG_0, 0x5A, 13);
        byte[] b1 = dec(SEG_1, 0xA7, 29);
        byte[] b2 = dec(SEG_2, 0x3C, 7);
        byte[] b3 = dec(SEG_3, 0x91, 19);
        byte[] der = new byte[b0.length + b1.length + b2.length + b3.length];
        int pos = 0;
        System.arraycopy(b0, 0, der, pos, b0.length); pos += b0.length;
        System.arraycopy(b1, 0, der, pos, b1.length); pos += b1.length;
        System.arraycopy(b2, 0, der, pos, b2.length); pos += b2.length;
        System.arraycopy(b3, 0, der, pos, b3.length);
        byte[] actualSha = MessageDigest.getInstance("SHA-256").digest(der);
        byte[] expectedSha = dec(EXPECTED_SHA, 0x6D, 11);
        if (!Arrays.equals(actualSha, expectedSha)) {
            throw new SecurityException("Key integrity mismatch");
        }
        return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
    }

    private static byte[] dec(int[] enc, int mask, int step) {
        byte[] out = new byte[enc.length];
        for (int i = 0; i < enc.length; i++) {
            int key = (mask + i * step) & 0xFF;
            out[i] = (byte) ((enc[i] ^ key) & 0xFF);
        }
        return out;
    }
}

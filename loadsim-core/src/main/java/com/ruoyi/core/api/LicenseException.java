package com.ruoyi.core.api;

import java.util.Collections;
import java.util.Map;

/**
 * 授权校验统一异常（携带明确错误码 L001~L006 与可选本机指纹）。
 */
public class LicenseException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String code;
    private final Map<String, String> fingerprints;

    public LicenseException(String code, String message) {
        this(code, message, Collections.<String, String>emptyMap(), null);
    }

    public LicenseException(String code, String message, Throwable cause) {
        this(code, message, Collections.<String, String>emptyMap(), cause);
    }

    public LicenseException(String code, String message, Map<String, String> fingerprints) {
        this(code, message, fingerprints, null);
    }

    public LicenseException(String code, String message, Map<String, String> fingerprints, Throwable cause) {
        super(message, cause);
        this.code = code;
        this.fingerprints = fingerprints == null
                ? Collections.<String, String>emptyMap()
                : Collections.unmodifiableMap(fingerprints);
    }

    public String getCode() {
        return code;
    }

    public Map<String, String> getFingerprints() {
        return fingerprints;
    }
}

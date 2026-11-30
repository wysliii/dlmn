package com.ruoyi.core.api;

import java.io.Serializable;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 已验签的授权状态只读快照（用于前端横幅展示、审计与 OOXML 水印）。
 */
public final class LicenseStatus implements Serializable {

    private static final long serialVersionUID = 1L;

    private final String licenseId;
    private final String deliveryId;
    private final String customer;
    private final String customerCode;
    private final String kid;
    private final Set<String> features;
    private final String issuedAt;
    private final String notBefore;
    private final String expireAt;
    private final int graceDays;
    private final long remainingDays;
    private final boolean inGrace;
    private final long graceRemainingDays;
    private final String bindMode;
    private final int coreMajor;

    public LicenseStatus(
            String licenseId,
            String deliveryId,
            String customer,
            String customerCode,
            String kid,
            Set<String> features,
            String issuedAt,
            String notBefore,
            String expireAt,
            int graceDays,
            long remainingDays,
            boolean inGrace,
            long graceRemainingDays,
            String bindMode,
            int coreMajor) {
        this.licenseId = licenseId;
        this.deliveryId = deliveryId;
        this.customer = customer;
        this.customerCode = customerCode;
        this.kid = kid;
        this.features = features == null
                ? Collections.<String>emptySet()
                : Collections.unmodifiableSet(new LinkedHashSet<>(features));
        this.issuedAt = issuedAt;
        this.notBefore = notBefore;
        this.expireAt = expireAt;
        this.graceDays = graceDays;
        this.remainingDays = remainingDays;
        this.inGrace = inGrace;
        this.graceRemainingDays = graceRemainingDays;
        this.bindMode = bindMode;
        this.coreMajor = coreMajor;
    }

    public String getLicenseId() { return licenseId; }
    public String getDeliveryId() { return deliveryId; }
    public String getCustomer() { return customer; }
    public String getCustomerCode() { return customerCode; }
    public String getKid() { return kid; }
    public Set<String> getFeatures() { return features; }
    public String getIssuedAt() { return issuedAt; }
    public String getNotBefore() { return notBefore; }
    public String getExpireAt() { return expireAt; }
    public int getGraceDays() { return graceDays; }
    public long getRemainingDays() { return remainingDays; }
    public boolean isInGrace() { return inGrace; }
    public long getGraceRemainingDays() { return graceRemainingDays; }
    public String getBindMode() { return bindMode; }
    public int getCoreMajor() { return coreMajor; }
}

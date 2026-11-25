package com.ruoyi.system.domain;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.io.Serializable;
import java.util.Date;

/**
 * 系统登录安全与密码策略配置实体 sys_security_policy
 */
@TableName("sys_security_policy")
public class SysSecurityPolicy implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final String POLICY_KEY_DEFAULT = "DEFAULT";
    public static final String LOCK_MODE_TIMED = "TIMED";
    public static final String LOCK_MODE_PERMANENT = "PERMANENT";

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private String policyKey = POLICY_KEY_DEFAULT;

    /** 是否开启登录失败锁定 (1开启 0关闭) */
    private Integer loginLockEnabled = 1;

    /** 最大连续登录失败次数 (1~20) */
    private Integer maxLoginAttempts = 5;

    /** 锁定方式: TIMED-定时自动解锁, PERMANENT-永久锁定需管理员手动解锁 */
    private String lockMode = LOCK_MODE_TIMED;

    /** 定时锁定时长（分钟，1~10080） */
    private Integer lockDurationMinutes = 10;

    /** 是否开启来源IP防爆破保护 (1开启 0关闭) */
    private Integer ipLockEnabled = 1;

    /** 来源IP最大连续失败次数 (5~500) */
    private Integer ipMaxAttempts = 30;

    /** 来源IP锁定时长（分钟，1~1440） */
    private Integer ipLockMinutes = 5;

    /** 密码最小长度 (6~32) */
    private Integer pwdMinLength = 6;

    /** 密码必须包含大写字母 (1是 0否) */
    private Integer pwdRequireUppercase = 0;

    /** 密码必须包含小写字母 (1是 0否) */
    private Integer pwdRequireLowercase = 0;

    /** 密码必须包含数字 (1是 0否) */
    private Integer pwdRequireDigit = 0;

    /** 密码必须包含特殊字符 (1是 0否) */
    private Integer pwdRequireSpecial = 0;

    /** 创建或重置密码时默认强制下次登录修改密码 (1是 0否) */
    private Integer forcePwdChangeOnReset = 0;

    private String remark = "";

    private String updateBy = "admin";

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date updateTime;

    @TableLogic(value = "0", delval = "2")
    @TableField(updateStrategy = FieldStrategy.NEVER)
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private String delFlag = "0";

    @TableField(updateStrategy = FieldStrategy.NEVER)
    @JsonIgnore
    private Long delToken = 0L;

    public boolean isLoginLockEnabledFlag() {
        return loginLockEnabled == null || loginLockEnabled != 0;
    }

    public boolean isIpLockEnabledFlag() {
        return ipLockEnabled == null || ipLockEnabled != 0;
    }

    public boolean isPermanentLockMode() {
        return LOCK_MODE_PERMANENT.equalsIgnoreCase(lockMode);
    }

    public boolean isPwdRequireUppercaseFlag() {
        return Integer.valueOf(1).equals(pwdRequireUppercase);
    }

    public boolean isPwdRequireLowercaseFlag() {
        return Integer.valueOf(1).equals(pwdRequireLowercase);
    }

    public boolean isPwdRequireDigitFlag() {
        return Integer.valueOf(1).equals(pwdRequireDigit);
    }

    public boolean isPwdRequireSpecialFlag() {
        return Integer.valueOf(1).equals(pwdRequireSpecial);
    }

    public boolean isForcePwdChangeOnResetFlag() {
        return Integer.valueOf(1).equals(forcePwdChangeOnReset);
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getPolicyKey() { return policyKey; }
    public void setPolicyKey(String policyKey) { this.policyKey = policyKey; }
    public Integer getLoginLockEnabled() { return loginLockEnabled; }
    public void setLoginLockEnabled(Integer loginLockEnabled) { this.loginLockEnabled = loginLockEnabled; }
    public Integer getMaxLoginAttempts() { return maxLoginAttempts; }
    public void setMaxLoginAttempts(Integer maxLoginAttempts) { this.maxLoginAttempts = maxLoginAttempts; }
    public String getLockMode() { return lockMode; }
    public void setLockMode(String lockMode) { this.lockMode = lockMode; }
    public Integer getLockDurationMinutes() { return lockDurationMinutes; }
    public void setLockDurationMinutes(Integer lockDurationMinutes) { this.lockDurationMinutes = lockDurationMinutes; }
    public Integer getIpLockEnabled() { return ipLockEnabled; }
    public void setIpLockEnabled(Integer ipLockEnabled) { this.ipLockEnabled = ipLockEnabled; }
    public Integer getIpMaxAttempts() { return ipMaxAttempts; }
    public void setIpMaxAttempts(Integer ipMaxAttempts) { this.ipMaxAttempts = ipMaxAttempts; }
    public Integer getIpLockMinutes() { return ipLockMinutes; }
    public void setIpLockMinutes(Integer ipLockMinutes) { this.ipLockMinutes = ipLockMinutes; }
    public Integer getPwdMinLength() { return pwdMinLength; }
    public void setPwdMinLength(Integer pwdMinLength) { this.pwdMinLength = pwdMinLength; }
    public Integer getPwdRequireUppercase() { return pwdRequireUppercase; }
    public void setPwdRequireUppercase(Integer pwdRequireUppercase) { this.pwdRequireUppercase = pwdRequireUppercase; }
    public Integer getPwdRequireLowercase() { return pwdRequireLowercase; }
    public void setPwdRequireLowercase(Integer pwdRequireLowercase) { this.pwdRequireLowercase = pwdRequireLowercase; }
    public Integer getPwdRequireDigit() { return pwdRequireDigit; }
    public void setPwdRequireDigit(Integer pwdRequireDigit) { this.pwdRequireDigit = pwdRequireDigit; }
    public Integer getPwdRequireSpecial() { return pwdRequireSpecial; }
    public void setPwdRequireSpecial(Integer pwdRequireSpecial) { this.pwdRequireSpecial = pwdRequireSpecial; }
    public Integer getForcePwdChangeOnReset() { return forcePwdChangeOnReset; }
    public void setForcePwdChangeOnReset(Integer forcePwdChangeOnReset) { this.forcePwdChangeOnReset = forcePwdChangeOnReset; }
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
    public String getUpdateBy() { return updateBy; }
    public void setUpdateBy(String updateBy) { this.updateBy = updateBy; }
    public Date getUpdateTime() { return updateTime; }
    public void setUpdateTime(Date updateTime) { this.updateTime = updateTime; }
    public String getDelFlag() { return delFlag; }
    public void setDelFlag(String delFlag) { this.delFlag = delFlag; }
    public Long getDelToken() { return delToken; }
    public void setDelToken(Long delToken) { this.delToken = delToken; }
}

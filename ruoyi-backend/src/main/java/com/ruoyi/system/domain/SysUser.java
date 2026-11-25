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
import java.util.List;

/**
 * 若依系统用户实体 sys_user
 */
@TableName("sys_user")
public class SysUser implements Serializable {
    private static final long serialVersionUID = 1L;

    @TableId(value = "user_id", type = IdType.AUTO)
    private Long userId;
    private String username;
    private String nickName;

    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private String password;
    private String status;
    /** 项目数据权限范围: 0=继承角色, 1=全部, 2=用户级指定项目/子项目, 3=仅本人创建 */
    private String dataScope = "0";

    @JsonIgnore
    private Long pwdVer = 0L;

    private String department = "";
    private String postName = "";
    private String phone = "";
    private String email = "";

    private Integer loginFailCount = 0;
    /** 锁定状态: 0=未锁定, 1=定时锁定, 2=永久/手动锁定 */
    private Integer lockedFlag = 0;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date lockUntil;

    private String lockReason = "";

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date lastLoginTime;

    private String lastLoginIp = "";

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date pwdUpdateTime;

    /** 是否强制下次登录修改密码: 0=否, 1=是 */
    private Integer mustChangePwd = 0;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date accountExpireTime;

    private String createBy = "admin";
    private String updateBy = "";

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date updateTime;

    private String remark;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date createTime;

    /** 删除标志（0代表存在 2代表删除） */
    @TableLogic(value = "0", delval = "2")
    @TableField(updateStrategy = FieldStrategy.NEVER)
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private String delFlag = "0";

    /** 逻辑删除唯一防冲突令牌（0=有效，>0=已删除主键ID） */
    @TableField(updateStrategy = FieldStrategy.NEVER)
    @JsonIgnore
    private Long delToken = 0L;

    @TableField(exist = false)
    private String roleKey;
    @TableField(exist = false)
    private String roleName;
    @TableField(exist = false)
    private List<String> permissions;
    @TableField(exist = false)
    private List<Long> projectIds;
    @TableField(exist = false)
    private Boolean locked;
    @TableField(exist = false)
    private Boolean permanentLocked;
    @TableField(exist = false)
    private Long lockRemainSeconds;
    @TableField(exist = false)
    private Boolean expired;

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getNickName() { return nickName; }
    public void setNickName(String nickName) { this.nickName = nickName; }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getDataScope() { return dataScope; }
    public void setDataScope(String dataScope) { this.dataScope = dataScope; }
    public Long getPwdVer() { return pwdVer; }
    public void setPwdVer(Long pwdVer) { this.pwdVer = pwdVer; }
    public String getDepartment() { return department; }
    public void setDepartment(String department) { this.department = department; }
    public String getPostName() { return postName; }
    public void setPostName(String postName) { this.postName = postName; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public Integer getLoginFailCount() { return loginFailCount; }
    public void setLoginFailCount(Integer loginFailCount) { this.loginFailCount = loginFailCount; }
    public Integer getLockedFlag() { return lockedFlag; }
    public void setLockedFlag(Integer lockedFlag) { this.lockedFlag = lockedFlag; }
    public Date getLockUntil() { return lockUntil; }
    public void setLockUntil(Date lockUntil) { this.lockUntil = lockUntil; }
    public String getLockReason() { return lockReason; }
    public void setLockReason(String lockReason) { this.lockReason = lockReason; }
    public Date getLastLoginTime() { return lastLoginTime; }
    public void setLastLoginTime(Date lastLoginTime) { this.lastLoginTime = lastLoginTime; }
    public String getLastLoginIp() { return lastLoginIp; }
    public void setLastLoginIp(String lastLoginIp) { this.lastLoginIp = lastLoginIp; }
    public Date getPwdUpdateTime() { return pwdUpdateTime; }
    public void setPwdUpdateTime(Date pwdUpdateTime) { this.pwdUpdateTime = pwdUpdateTime; }
    public Integer getMustChangePwd() { return mustChangePwd; }
    public void setMustChangePwd(Integer mustChangePwd) { this.mustChangePwd = mustChangePwd; }
    public Date getAccountExpireTime() { return accountExpireTime; }
    public void setAccountExpireTime(Date accountExpireTime) { this.accountExpireTime = accountExpireTime; }
    public String getCreateBy() { return createBy; }
    public void setCreateBy(String createBy) { this.createBy = createBy; }
    public String getUpdateBy() { return updateBy; }
    public void setUpdateBy(String updateBy) { this.updateBy = updateBy; }
    public Date getUpdateTime() { return updateTime; }
    public void setUpdateTime(Date updateTime) { this.updateTime = updateTime; }
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
    public Date getCreateTime() { return createTime; }
    public void setCreateTime(Date createTime) { this.createTime = createTime; }
    public String getDelFlag() { return delFlag; }
    public void setDelFlag(String delFlag) { this.delFlag = delFlag; }
    public Long getDelToken() { return delToken; }
    public void setDelToken(Long delToken) { this.delToken = delToken; }
    public String getRoleKey() { return roleKey; }
    public void setRoleKey(String roleKey) { this.roleKey = roleKey; }
    public String getRoleName() { return roleName; }
    public void setRoleName(String roleName) { this.roleName = roleName; }
    public List<String> getPermissions() { return permissions; }
    public void setPermissions(List<String> permissions) { this.permissions = permissions; }
    public List<Long> getProjectIds() { return projectIds; }
    public void setProjectIds(List<Long> projectIds) { this.projectIds = projectIds; }
    public Boolean getLocked() { return locked; }
    public void setLocked(Boolean locked) { this.locked = locked; }
    public Boolean getPermanentLocked() { return permanentLocked; }
    public void setPermanentLocked(Boolean permanentLocked) { this.permanentLocked = permanentLocked; }
    public Long getLockRemainSeconds() { return lockRemainSeconds; }
    public void setLockRemainSeconds(Long lockRemainSeconds) { this.lockRemainSeconds = lockRemainSeconds; }
    public Boolean getExpired() { return expired; }
    public void setExpired(Boolean expired) { this.expired = expired; }
}

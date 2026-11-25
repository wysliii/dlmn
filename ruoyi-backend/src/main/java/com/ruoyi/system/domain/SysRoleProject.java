package com.ruoyi.system.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;

/**
 * 角色与项目/子项目数据权限关联表 sys_role_project
 */
@TableName("sys_role_project")
public class SysRoleProject implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long roleId;
    private Long projectId;

    public SysRoleProject() {}

    public SysRoleProject(Long roleId, Long projectId) {
        this.roleId = roleId;
        this.projectId = projectId;
    }

    public Long getRoleId() { return roleId; }
    public void setRoleId(Long roleId) { this.roleId = roleId; }
    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }
}

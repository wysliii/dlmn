package com.ruoyi.system.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;

/**
 * 用户与单个子项目/分组数据权限关联表 sys_user_project
 */
@TableName("sys_user_project")
public class SysUserProject implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long userId;
    private Long projectId;

    public SysUserProject() {}

    public SysUserProject(Long userId, Long projectId) {
        this.userId = userId;
        this.projectId = projectId;
    }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }
}

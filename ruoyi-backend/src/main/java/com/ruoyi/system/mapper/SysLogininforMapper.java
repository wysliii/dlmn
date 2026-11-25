package com.ruoyi.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ruoyi.system.domain.SysLogininfor;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Date;
import java.util.List;
import java.util.Map;

@Mapper
public interface SysLogininforMapper extends BaseMapper<SysLogininfor> {

    @Select("SELECT COUNT(*) AS totalCount, " +
            "COALESCE(SUM(CASE WHEN status = '0' THEN 1 ELSE 0 END), 0) AS successCount, " +
            "COALESCE(SUM(CASE WHEN status = '1' THEN 1 ELSE 0 END), 0) AS failCount, " +
            "COALESCE(SUM(CASE WHEN login_time >= #{todayStart} THEN 1 ELSE 0 END), 0) AS todayCount " +
            "FROM sys_logininfor WHERE del_flag = '0'")
    Map<String, Object> selectLoginStatsSummary(@Param("todayStart") Date todayStart);

    @Select("<script>" +
            "SELECT COUNT(*) FROM sys_logininfor WHERE 1=1 " +
            "<if test='!includeArchived'> AND del_flag = '0' </if>" +
            "<if test='userName != null and userName != \"\"'> AND (user_name LIKE CONCAT('%', #{userName}, '%') OR nick_name LIKE CONCAT('%', #{userName}, '%')) </if>" +
            "<if test='ipaddr != null and ipaddr != \"\"'> AND ipaddr LIKE CONCAT('%', #{ipaddr}, '%') </if>" +
            "<if test='status != null and status != \"\"'> AND status = #{status} </if>" +
            "<if test='loginType != null and loginType != \"\"'> AND login_type = #{loginType} </if>" +
            "<if test='beginTime != null'> AND login_time &gt;= #{beginTime} </if>" +
            "<if test='endTime != null'> AND login_time &lt;= #{endTime} </if>" +
            "</script>")
    long countLoginLogsCustom(
            @Param("userName") String userName,
            @Param("ipaddr") String ipaddr,
            @Param("status") String status,
            @Param("loginType") String loginType,
            @Param("beginTime") Date beginTime,
            @Param("endTime") Date endTime,
            @Param("includeArchived") boolean includeArchived);

    @Select("<script>" +
            "SELECT * FROM sys_logininfor WHERE 1=1 " +
            "<if test='!includeArchived'> AND del_flag = '0' </if>" +
            "<if test='userName != null and userName != \"\"'> AND (user_name LIKE CONCAT('%', #{userName}, '%') OR nick_name LIKE CONCAT('%', #{userName}, '%')) </if>" +
            "<if test='ipaddr != null and ipaddr != \"\"'> AND ipaddr LIKE CONCAT('%', #{ipaddr}, '%') </if>" +
            "<if test='status != null and status != \"\"'> AND status = #{status} </if>" +
            "<if test='loginType != null and loginType != \"\"'> AND login_type = #{loginType} </if>" +
            "<if test='beginTime != null'> AND login_time &gt;= #{beginTime} </if>" +
            "<if test='endTime != null'> AND login_time &lt;= #{endTime} </if>" +
            "ORDER BY info_id DESC LIMIT #{limit} OFFSET #{offset}" +
            "</script>")
    List<SysLogininfor> selectLoginLogsCustom(
            @Param("userName") String userName,
            @Param("ipaddr") String ipaddr,
            @Param("status") String status,
            @Param("loginType") String loginType,
            @Param("beginTime") Date beginTime,
            @Param("endTime") Date endTime,
            @Param("includeArchived") boolean includeArchived,
            @Param("limit") int limit,
            @Param("offset") int offset);
}

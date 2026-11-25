package com.ruoyi.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ruoyi.system.domain.SysOperLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Date;
import java.util.List;
import java.util.Map;

@Mapper
public interface SysOperLogMapper extends BaseMapper<SysOperLog> {

    @Select("SELECT project_name FROM load_project WHERE project_id = #{projectId} LIMIT 1")
    String selectProjectNameRaw(@Param("projectId") Long projectId);

    @Select("SELECT COUNT(*) AS totalCount, " +
            "COALESCE(SUM(CASE WHEN status = 0 THEN 1 ELSE 0 END), 0) AS successCount, " +
            "COALESCE(SUM(CASE WHEN status = 1 THEN 1 ELSE 0 END), 0) AS failCount, " +
            "COALESCE(SUM(CASE WHEN oper_time >= #{todayStart} THEN 1 ELSE 0 END), 0) AS todayCount, " +
            "COALESCE(AVG(cost_time), 0) AS avgCost " +
            "FROM sys_oper_log WHERE del_flag = '0'")
    Map<String, Object> selectOperStatsSummary(@Param("todayStart") Date todayStart);

    @Select("SELECT * FROM sys_oper_log WHERE oper_id = #{operId} LIMIT 1")
    SysOperLog selectByIdIncludeArchived(@Param("operId") Long operId);

    @Select("<script>" +
            "SELECT COUNT(*) FROM sys_oper_log WHERE 1=1 " +
            "<if test='!includeArchived'> AND del_flag = '0' </if>" +
            "<if test='title != null and title != \"\"'> AND title LIKE CONCAT('%', #{title}, '%') </if>" +
            "<if test='operName != null and operName != \"\"'> AND (oper_name LIKE CONCAT('%', #{operName}, '%') OR oper_nick_name LIKE CONCAT('%', #{operName}, '%')) </if>" +
            "<if test='businessType != null'> AND business_type = #{businessType} </if>" +
            "<if test='status != null'> AND status = #{status} </if>" +
            "<if test='projectIds != null and projectIds.size() > 0'> AND project_id IN " +
            "  <foreach collection='projectIds' item='pid' open='(' separator=',' close=')'>#{pid}</foreach> " +
            "</if>" +
            "<if test='emptyProjectScope'> AND 1 = 0 </if>" +
            "<if test='keyword != null and keyword != \"\"'> AND (oper_url LIKE CONCAT('%', #{keyword}, '%') OR method LIKE CONCAT('%', #{keyword}, '%') OR oper_param LIKE CONCAT('%', #{keyword}, '%') OR error_msg LIKE CONCAT('%', #{keyword}, '%')) </if>" +
            "<if test='beginTime != null'> AND oper_time &gt;= #{beginTime} </if>" +
            "<if test='endTime != null'> AND oper_time &lt;= #{endTime} </if>" +
            "</script>")
    long countOperLogsCustom(
            @Param("title") String title,
            @Param("operName") String operName,
            @Param("businessType") Integer businessType,
            @Param("status") Integer status,
            @Param("projectIds") List<Long> projectIds,
            @Param("emptyProjectScope") boolean emptyProjectScope,
            @Param("keyword") String keyword,
            @Param("beginTime") Date beginTime,
            @Param("endTime") Date endTime,
            @Param("includeArchived") boolean includeArchived);

    @Select("<script>" +
            "SELECT * FROM sys_oper_log WHERE 1=1 " +
            "<if test='!includeArchived'> AND del_flag = '0' </if>" +
            "<if test='title != null and title != \"\"'> AND title LIKE CONCAT('%', #{title}, '%') </if>" +
            "<if test='operName != null and operName != \"\"'> AND (oper_name LIKE CONCAT('%', #{operName}, '%') OR oper_nick_name LIKE CONCAT('%', #{operName}, '%')) </if>" +
            "<if test='businessType != null'> AND business_type = #{businessType} </if>" +
            "<if test='status != null'> AND status = #{status} </if>" +
            "<if test='projectIds != null and projectIds.size() > 0'> AND project_id IN " +
            "  <foreach collection='projectIds' item='pid' open='(' separator=',' close=')'>#{pid}</foreach> " +
            "</if>" +
            "<if test='emptyProjectScope'> AND 1 = 0 </if>" +
            "<if test='keyword != null and keyword != \"\"'> AND (oper_url LIKE CONCAT('%', #{keyword}, '%') OR method LIKE CONCAT('%', #{keyword}, '%') OR oper_param LIKE CONCAT('%', #{keyword}, '%') OR error_msg LIKE CONCAT('%', #{keyword}, '%')) </if>" +
            "<if test='beginTime != null'> AND oper_time &gt;= #{beginTime} </if>" +
            "<if test='endTime != null'> AND oper_time &lt;= #{endTime} </if>" +
            "ORDER BY oper_id DESC LIMIT #{limit} OFFSET #{offset}" +
            "</script>")
    List<SysOperLog> selectOperLogsCustom(
            @Param("title") String title,
            @Param("operName") String operName,
            @Param("businessType") Integer businessType,
            @Param("status") Integer status,
            @Param("projectIds") List<Long> projectIds,
            @Param("emptyProjectScope") boolean emptyProjectScope,
            @Param("keyword") String keyword,
            @Param("beginTime") Date beginTime,
            @Param("endTime") Date endTime,
            @Param("includeArchived") boolean includeArchived,
            @Param("limit") int limit,
            @Param("offset") int offset);
}

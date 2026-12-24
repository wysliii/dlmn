package com.ruoyi.ai.spi;

import com.ruoyi.ai.api.AiExecutionContext;

import java.util.Map;

/**
 * 业务工具插件 SPI（依赖倒置扩展口）：
 * 未来负荷、光伏、热负荷、收资、路灯等业务模块只需在自身包内实现本接口并注册为 Spring Bean，
 * 即可被未来业务智能助手自动发现与调用，保持 com.ruoyi.ai 对 com.ruoyi.loadsim 零反向依赖。
 *
 * 安全规范：
 * 1. 所有工具实现必须在 execute() 内部使用 ProjectAccessService 校验当前用户数据权限；
 * 2. 涉及写库的操作只允许使用 PROPOSE_WRITE，返回结构化提案由前端展示 diff 并经用户确认后执行。
 */
public interface AiTool {

    enum AccessMode {
        READ_ONLY,
        PROPOSE_WRITE
    }

    /** 工具唯一英文标识，如 get_project_8760_summary */
    String getName();

    /** 面向大模型与调测台展示的功能说明 */
    String getDescription();

    /** OpenAI function parameters 标准 JSON Schema 字符串 */
    String getParametersSchemaJson();

    /** 读写性质（默认只读） */
    default AccessMode getAccessMode() {
        return AccessMode.READ_ONLY;
    }

    /** 可选 RBAC 权限标识（为空表示仅需已登录且由工具内部校验数据范围） */
    default String getRequiredPermission() {
        return "";
    }

    /** 所属业务领域标识（如 loadsim / pvstorage / survey / streetlight） */
    default String getDomain() {
        return "general";
    }

    /** 执行工具并返回可序列化的结构化结果（或提案对象） */
    Object execute(Map<String, Object> arguments, AiExecutionContext context);
}

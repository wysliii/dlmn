package com.ruoyi.ai.spi;

import com.ruoyi.ai.api.AiExecutionContext;

/**
 * 业务上下文注入 SPI（依赖倒置扩展口）：
 * 未来业务模块可实现本接口，在用户从具体项目/页面唤起业务智能助手时，
 * 自动按当前登录用户权限装配只读项目概况摘要喂给助手，无需 AI 模块耦合业务 Service。
 */
public interface AiContextProvider {

    String getCode();

    String getName();

    default int getOrder() {
        return 100;
    }

    boolean supports(AiExecutionContext context);

    /** 返回精简只读上下文摘要文本（无权或无数据时返回空串） */
    String provideSummary(AiExecutionContext context);
}

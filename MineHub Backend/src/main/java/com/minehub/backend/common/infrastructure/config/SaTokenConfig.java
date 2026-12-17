package com.minehub.backend.common.infrastructure.config;

import cn.dev33.satoken.fun.strategy.SaCorsHandleFunction;
import cn.dev33.satoken.router.SaHttpMethod;
import cn.dev33.satoken.router.SaRouter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Sa-Token 配置
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Configuration
public class SaTokenConfig {

    /**
     * 配置接口跨域处理策略
     *
     * @return 跨域处理函数
     */
    @Bean
    public SaCorsHandleFunction corsHandle() {
        return (request, response, storage) -> {
            response.setHeader("Access-Control-Allow-Origin", "http://localhost:5173");
            response.setHeader("Access-Control-Allow-Methods", "GET, POST, PUT, DELETE, OPTIONS");
            response.setHeader("Access-Control-Allow-Headers", "Content-Type, Authorization");
            response.setHeader("Access-Control-Max-Age", "3600");
            SaRouter.match(SaHttpMethod.OPTIONS).free(req -> {}).back();
        };
    }
}

package com.minehub.backend.common.infrastructure.config;

import cn.dev33.satoken.fun.strategy.SaCorsHandleFunction;
import cn.dev33.satoken.interceptor.SaInterceptor;
import cn.dev33.satoken.router.SaHttpMethod;
import cn.dev33.satoken.router.SaRouter;
import cn.dev33.satoken.stp.StpUtil;
import com.minehub.backend.common.infrastructure.properties.CorsProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Sa-Token 配置
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Configuration
public class SaTokenConfig implements WebMvcConfigurer {

    /**
     * 配置接口跨域处理策略
     *
     * @param properties 跨域配置
     */
    @Bean
    public SaCorsHandleFunction corsHandle(CorsProperties properties) {
        return (request, response, storage) -> {
            response.setHeader("Access-Control-Allow-Origin", properties.allowedOrigin());
            response.setHeader("Access-Control-Allow-Methods", "GET, POST, PUT, PATCH, DELETE, OPTIONS");
            response.setHeader("Access-Control-Allow-Headers", "Content-Type, Authorization");
            response.setHeader("Access-Control-Max-Age", "3600");
            SaRouter.match(SaHttpMethod.OPTIONS).free(req -> {}).back();
        };
    }

    /**
     * 注册登录校验拦截器
     *
     * @param registry 拦截器注册器
     */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new SaInterceptor(handle -> SaRouter.match("/**")
                .notMatch("/auth/login")
                .notMatch("/setup/status")
                .notMatch("/setup")
                .notMatch("/ws")
                .check(request -> StpUtil.checkLogin()))
        );
    }
}

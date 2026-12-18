package com.minehub.backend.common.infrastructure.config;

import com.minehub.backend.common.infrastructure.properties.HttpClientProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * 外部 HTTP 请求客户端
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Configuration
public class HttpClientConfig {

    /**
     * 创建通用 HTTP 客户端
     *
     * @param properties 外部请求配置
     */
    @Bean
    public RestClient restClient(HttpClientProperties properties) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();

        requestFactory.setConnectTimeout(properties.connectTimeout());
        requestFactory.setReadTimeout(properties.readTimeout());

        // 构建 HTTP 客户端
        return RestClient.builder()
                .requestFactory(requestFactory)
                .defaultHeader("User-Agent", properties.userAgent())
                .build();
    }
}

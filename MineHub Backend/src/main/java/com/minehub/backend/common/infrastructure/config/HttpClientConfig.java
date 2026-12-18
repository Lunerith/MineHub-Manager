package com.minehub.backend.common.infrastructure.config;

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
     * @return HTTP 客户端
     */
    @Bean
    public RestClient restClient() {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();

        // 设置连接超时和读取超时, 单位为毫秒
        requestFactory.setConnectTimeout(5000);
        requestFactory.setReadTimeout(30000);

        // 构建 HTTP 客户端
        return RestClient.builder()
                .requestFactory(requestFactory)
                .defaultHeader("User-Agent", "MineHub-Manager/1.0.0 (https://github.com/Lunerith/MineHub-Manager)")
                .build();
    }
}

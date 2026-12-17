package com.minehub.backend;

import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * MineHub Backend 应用启动类
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@SpringBootApplication
@ConfigurationPropertiesScan
public class MineHubBackendApplication {

    /**
     * 启动 MineHub Backend 应用
     *
     * @param args 应用启动参数
     */
    public static void main(String[] args) {
        SpringApplication application = new SpringApplication(MineHubBackendApplication.class);
        application.setBannerMode(Banner.Mode.OFF);
        application.run(args);
    }

}

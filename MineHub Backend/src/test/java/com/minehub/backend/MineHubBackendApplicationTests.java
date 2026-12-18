package com.minehub.backend;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.info.BuildProperties;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * 验证应用上下文和构建信息
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@SpringBootTest(properties = "spring.datasource.url=jdbc:sqlite:file:context-test?mode=memory&cache=shared")
class MineHubBackendApplicationTests {

    @Autowired
    private BuildProperties buildProperties;

    /** 验证构建时写入的版本号 */
    @Test
    void contextLoads() {
        assertNotNull(buildProperties.getVersion());
        assertFalse(buildProperties.getVersion().isBlank());
    }

}

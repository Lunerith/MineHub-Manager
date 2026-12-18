package com.minehub.backend.java.interfaces.vo;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 定义 Adoptium Java 版本信息
 *
 * @param major          Java 大版本
 * @param openjdkVersion OpenJDK 完整版本
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@JsonIgnoreProperties(ignoreUnknown = true)
public record AdoptiumVersionVO(Integer major, @JsonProperty("openjdk_version") String openjdkVersion) {}
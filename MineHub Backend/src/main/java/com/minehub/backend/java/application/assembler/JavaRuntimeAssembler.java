package com.minehub.backend.java.application.assembler;

import com.minehub.backend.java.infrastructure.persistence.entity.JavaRuntimeEntity;
import com.minehub.backend.java.interfaces.vo.AdoptiumAssetVO;
import com.minehub.backend.java.interfaces.vo.AdoptiumBinaryVO;
import com.minehub.backend.java.interfaces.vo.JavaRuntimeVO;
import lombok.experimental.UtilityClass;

/**
 * 负责 Java 运行环境对象之间的转换
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@UtilityClass
public class JavaRuntimeAssembler {

    /**
     * 将构建信息和安装路径转换为运行环境记录
     *
     * @param asset    构建信息
     * @param javaPath 数据目录下的相对路径
     */
    public JavaRuntimeEntity toEntity(AdoptiumAssetVO asset, String javaPath) {
        AdoptiumBinaryVO binary = asset.binary();
        return JavaRuntimeEntity.builder()
                .vendor("TEMURIN")
                .majorVersion(asset.version().major())
                .version(asset.version().openjdkVersion())
                .os(binary.os())
                .architecture(binary.architecture())
                .imageType(binary.imageType())
                .jvmImpl(binary.jvmImpl())
                .javaPath(javaPath)
                .build();
    }

    /**
     * 将 Java 运行环境实体转换为响应数据
     *
     * @param entity Java 运行环境实体
     * @return       Java 运行环境响应数据
     */
    public JavaRuntimeVO toVO(JavaRuntimeEntity entity) {
        return JavaRuntimeVO.builder()
                .id(entity.getId())
                .vendor(entity.getVendor())
                .majorVersion(entity.getMajorVersion())
                .version(entity.getVersion())
                .os(entity.getOs())
                .architecture(entity.getArchitecture())
                .imageType(entity.getImageType())
                .jvmImpl(entity.getJvmImpl())
                .javaPath(entity.getJavaPath())
                .remark(entity.getRemark())
                .createTime(entity.getCreateTime())
                .build();
    }
}

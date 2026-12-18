package com.minehub.backend.instance.infrastructure.constants;

import lombok.experimental.UtilityClass;

/**
 * 实例目录和字段约束
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@UtilityClass
public class InstanceConstants {

    public static final String DIRECTORY = "instances";   // 数据目录下的实例根目录
    public static final String EULA_FILE = "eula.txt";    // 实例目录下的 EULA 文件
    public static final String PROPERTIES_FILE = "server.properties";  // 实例目录下的服务端配置文件
    public static final String SERVER_PORT_KEY = "server-port";        // 服务端口配置键
    public static final String MOTD_KEY = "motd";                      // 服务端描述配置键
    public static final int NAME_MAX_LENGTH = 64;         // 实例名称的最大长度
    public static final int REMARK_MAX_LENGTH = 500;      // 实例备注的最大长度
    public static final int MIN_PORT = 1;                 // 服务端口的最小值
    public static final int MAX_PORT = 65535;             // 服务端口的最大值
    public static final int LOG_HISTORY_LIMIT = 500;      // 内存中保留的实例日志行数
    public static final int COMMAND_MAX_LENGTH = 256;     // 发送到实例进程的命令最大长度
}

package com.minehub.agent.protocol;

/**
 * 定义 Agent 与后端之间的通信和运行文件约定
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */
public final class AgentProtocol {

    public static final int MAX_FRAME = 8192;       // 单帧最大字节数
    public static final int AUTHENTICATED = 1;     // 认证成功响应
    public static final int HEARTBEAT = 0;         // 后端心跳
    public static final int COMMAND = 1;           // 后端命令
    public static final int OUTPUT = 2;            // Agent 输出
    public static final int OUTPUT_LOST = 3;       // 输出丢失提示
    public static final int HEARTBEAT_ACK = 4;     // 心跳响应
    public static final String PROCESS_OUTPUT = "process-output";  // 私有输出文件
    public static final String LOG_GENERATION = "log-generation";   // 日志来源文件
    public static final String LOG_CURRENT = "current";            // 已确认本次日志
    public static final String LOG_UNCERTAIN = "current-uncertain";  // 本次日志连续性不确定
    public static final String LOG_UNKNOWN = "unknown";            // 日志来源未知
    public static final String READY_MARK = "Done (";               // 服务端就绪标记

    private AgentProtocol() { }
}

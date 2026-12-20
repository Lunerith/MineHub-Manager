package com.minehub.backend.instance.application.port;

/**
 * 接收实例文件日志与连续性提示
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */
public interface InstanceLogSink {

    /**
     * 追加日志行
     *
     * @param instanceId 实例 ID
     * @param line       日志行
     */
    void append(Long instanceId, String line);

    /**
     * 设置日志提示
     *
     * @param instanceId 实例 ID
     * @param notice     提示内容
     */
    void setNotice(Long instanceId, String notice);

    /**
     * 设置等待提示
     *
     * @param instanceId 实例 ID
     * @param notice     提示内容
     */
    void setWaiting(Long instanceId, String notice);

    /**
     * 清除匹配的等待提示
     *
     * @param instanceId 实例 ID
     * @param notice     预期提示
     */
    void clearWaiting(Long instanceId, String notice);
}

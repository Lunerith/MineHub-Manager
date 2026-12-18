package com.minehub.backend.instance.infrastructure.utils;

import com.minehub.backend.common.infrastructure.utils.PathUtils;
import com.minehub.backend.instance.infrastructure.constants.InstanceConstants;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.UUID;

/**
 * 读写实例目录下的 eula.txt 和 server.properties
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Component
public class InstanceConfigFiles {

    /**
     * 创建并校验实例目录
     *
     * @param root 数据根目录
     * @param id   实例 ID
     * @return     实例目录
     * @throws IOException 目录创建失败或超出允许范围
     */
    public synchronized Path resolveDirectory(Path root, Long id) throws IOException {
        return PathUtils.createDirectories(root, root.resolve(InstanceConstants.DIRECTORY).resolve(Long.toString(id)));
    }

    /**
     * 缺少配置文件时写入默认内容, 已存在的文件保持不变
     *
     * @param directory 实例目录
     * @param name      实例名称
     * @param port      服务端口
     * @throws IOException 文件写入失败
     */
    public synchronized void initializeIfAbsent(Path directory, String name, int port) throws IOException {
        if (!Files.isRegularFile(directory.resolve(InstanceConstants.EULA_FILE), LinkOption.NOFOLLOW_LINKS)) {
            writeEula(directory, true);
        }
        if (!Files.isRegularFile(propertiesFile(directory), LinkOption.NOFOLLOW_LINKS)) {
            Map<String, String> defaults = new TreeMap<>();
            defaults.put(InstanceConstants.SERVER_PORT_KEY, Integer.toString(port));
            defaults.put(InstanceConstants.MOTD_KEY, name);
            writeProperties(directory, defaults);
        }
    }

    /**
     * 读取 EULA 同意状态
     *
     * @param directory 实例目录
     * @throws IOException 文件读取失败
     */
    public boolean readEula(Path directory) throws IOException {
        Path file = directory.resolve(InstanceConstants.EULA_FILE);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return false;

        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            String value = line.trim();
            if (value.isEmpty() || value.startsWith("#")) continue;
            int separator = value.indexOf('=');
            if (separator > 0 && value.substring(0, separator).trim().equals("eula")) {
                return Boolean.parseBoolean(value.substring(separator + 1).trim());
            }
        }
        return false;
    }

    /**
     * 写入 EULA 同意状态
     *
     * @param directory 实例目录
     * @param eula      是否同意
     * @throws IOException 文件写入失败
     */
    public synchronized void writeEula(Path directory, boolean eula) throws IOException {
        Path temporary = temporaryFile(directory, InstanceConstants.EULA_FILE);
        Files.writeString(temporary, "eula=" + eula + "\n", StandardCharsets.UTF_8);
        Files.move(temporary, directory.resolve(InstanceConstants.EULA_FILE), StandardCopyOption.REPLACE_EXISTING);
    }

    /**
     * 读取服务端配置
     *
     * @param directory 实例目录
     * @return          配置键值, 按字母顺序排列
     * @throws IOException 文件读取失败
     */
    public Map<String, String> readProperties(Path directory) throws IOException {
        Path file = propertiesFile(directory);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return new TreeMap<>();

        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            properties.load(reader);
        }

        Map<String, String> values = new TreeMap<>();
        for (String key : properties.stringPropertyNames()) values.put(key, properties.getProperty(key));
        return values;
    }

    /**
     * 写入服务端配置
     *
     * @param directory 实例目录
     * @param values    配置键值
     * @throws IOException 文件写入失败
     */
    public synchronized void writeProperties(Path directory, Map<String, String> values) throws IOException {
        Properties properties = new Properties();
        values.forEach(properties::setProperty);

        Path temporary = temporaryFile(directory, InstanceConstants.PROPERTIES_FILE);
        try (Writer writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
            properties.store(writer, null);
        }
        Files.move(temporary, propertiesFile(directory), StandardCopyOption.REPLACE_EXISTING);
    }

    /**
     * 记录当前配置文件内容, 用于数据库失败时恢复
     *
     * @param directory 实例目录
     * @return          文件内容, 文件不存在时返回 null
     * @throws IOException 文件读取失败
     */
    public byte[] readPropertiesBytes(Path directory) throws IOException {
        Path file = propertiesFile(directory);
        return Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) ? Files.readAllBytes(file) : null;
    }

    /**
     * 将实例端口写入已有的服务端配置
     *
     * @param directory 实例目录
     * @param port      服务端口
     * @throws IOException 文件读写失败
     */
    public synchronized void updatePort(Path directory, int port) throws IOException {
        if (!Files.isRegularFile(propertiesFile(directory), LinkOption.NOFOLLOW_LINKS)) return;

        Map<String, String> values = readProperties(directory);
        values.put(InstanceConstants.SERVER_PORT_KEY, Integer.toString(port));
        writeProperties(directory, values);
    }

    /**
     * 数据库操作失败时恢复配置文件
     *
     * @param directory 实例目录
     * @param content   原始内容, 为 null 时删除文件
     * @param cause     原始异常
     */
    public synchronized void restoreProperties(Path directory, byte[] content, Exception cause) {
        try {
            Path file = propertiesFile(directory);
            if (content == null) Files.deleteIfExists(file);
            else Files.write(file, content);
        } catch (IOException | RuntimeException exception) {
            cause.addSuppressed(exception);
        }
    }

    /**
     * 生成同目录下的临时文件名
     *
     * @param directory 实例目录
     * @param name      目标文件名
     */
    private Path temporaryFile(Path directory, String name) {
        return directory.resolve("." + name + "-" + UUID.randomUUID() + ".tmp");
    }

    /**
     * 获取服务端配置文件路径
     *
     * @param directory 实例目录
     */
    private Path propertiesFile(Path directory) { return directory.resolve(InstanceConstants.PROPERTIES_FILE); }
}

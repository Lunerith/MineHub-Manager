package com.minehub.backend;

import com.minehub.backend.common.application.service.MessageService;
import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import com.minehub.backend.instance.application.service.InstanceStateService;
import com.minehub.backend.instance.infrastructure.process.AgentProcessLauncher;
import com.minehub.backend.instance.infrastructure.process.AgentSessionService;
import com.minehub.backend.instance.infrastructure.process.InstanceRunFiles;
import com.minehub.backend.instance.infrastructure.process.InstanceRunInspector;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.support.ExecutorSubscribableChannel;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 为后端强制退出测试启动隔离实例
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

public class AgentBackendFixture {

    /**
     * 启动测试游戏进程并等待外部结束本进程
     *
     * @param args 测试数据目录和服务端源码路径
     */
    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        Path source = Path.of(args[1]);
        InstanceRunFiles files = new InstanceRunFiles();
        InstanceStateService states = new InstanceStateService(new MessageService(new SimpMessagingTemplate(new ExecutorSubscribableChannel())));
        AgentSessionService sessions = new AgentSessionService(new MineHubProperties(root), new AgentProcessLauncher(files),
                files, new InstanceRunInspector(files), states);
        CountDownLatch ready = new CountDownLatch(1);
        states.markStarting(1L);
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        boolean paper = args.length > 2 && args[2].equals("paper");
        boolean forge = args.length > 2 && args[2].equals("forge");
        boolean vanilla = args.length > 2 && (args[2].equals("vanilla") || args[2].equals("fabric"));
        List<String> command;
        if (paper) command = List.of(java, "-Xms256M", "-Xmx1024M", "-jar", source.toString(), "--nojline", "nogui");
        else if (forge) command = List.of(java, "-Xms256M", "-Xmx1024M", "@" + root.resolve("instances/1/user_jvm_args.txt"),
                "-Dterminal.jline=false", "@" + source, "nogui");
        else if (vanilla) command = List.of(java, "-Xms256M", "-Xmx1024M", "-jar", source.toString(), "nogui");
        else command = List.of(java, source.toString());
        boolean alreadyReady = sessions.start(1L, root.resolve("instances/1"), command,
                line -> { if (line.contains("Done (")) ready.countDown(); }, notice -> { }, code -> { });
        if (!alreadyReady && !ready.await(paper || forge || vanilla ? 180 : 15, TimeUnit.SECONDS)) throw new IllegalStateException("测试服务端未就绪");
        Files.writeString(root.resolve("backend-ready"), "ready");
        new CountDownLatch(1).await();
    }
}

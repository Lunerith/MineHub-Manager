package com.minehub.agent;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Duration;
import java.util.EnumSet;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 使用隔离子进程验证 Agent 认证, 命令和重连
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */
class MineHubAgentTests {

    @TempDir
    Path directory;

    /** 验证后端不在线时限制私有输出并继续追加 */
    @Test
    void limitsProcessOutputWithoutBackend() throws Exception {
        makePrivate(directory, true);
        Files.writeString(directory.resolve("credential"), "01234567890123456789012345678901");
        Files.writeString(directory.resolve("run-id"), "test-run");
        makePrivate(directory.resolve("credential"), false);
        makePrivate(directory.resolve("run-id"), false);
        Path source = directory.resolve("OutputServer.java");
        Files.writeString(source, """
                class OutputServer {
                    public static void main(String[] args) throws Exception {
                        byte[] bytes = new byte[8192];
                        java.util.Arrays.fill(bytes, (byte) 'x');
                        for (int i = 0; i < 2304; i++) System.out.write(bytes);
                        System.out.flush();
                        Thread.sleep(3000);
                        System.out.println("after-limit");
                        Thread.sleep(30000);
                    }
                }
                """);
        Path output = directory.resolve("process-output");
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        Process process = new ProcessBuilder(java, "-javaagent:" + createAgentJar() + "=" + directory, source.toString())
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(output.toFile())).start();
        try {
            assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
                while (process.isAlive() && (!Files.exists(output) || !Files.readString(output).contains("after-limit"))) Thread.sleep(100);
            });
            assertTrue(process.isAlive());
            assertTrue(Files.size(output) < 16L * 1024 * 1024);
            assertTrue(Files.readString(output).contains("after-limit"));
        } finally {
            if (process.isAlive()) process.destroyForcibly();
            process.waitFor(10, TimeUnit.SECONDS);
        }
    }

    /** 验证错误凭据无法发送命令, 正确凭据可以重连和停止进程 */
    @Test
    void authenticatesAndReconnects() throws Exception {
        makePrivate(directory, true);
        byte[] secret = "01234567890123456789012345678901".getBytes(StandardCharsets.UTF_8);
        Files.write(directory.resolve("credential"), secret);
        Files.writeString(directory.resolve("run-id"), "test-run");
        makePrivate(directory.resolve("credential"), false);
        makePrivate(directory.resolve("run-id"), false);
        Path source = directory.resolve("Server.java");
        Files.writeString(source, """
                import java.util.Scanner;
                class Server {
                    public static void main(String[] args) {
                        System.out.println("early-output");
                        Scanner input = new Scanner(System.in);
                        while (input.hasNextLine()) {
                            String line = input.nextLine();
                            System.out.println("received:" + line);
                            if (line.equals("stop")) return;
                        }
                    }
                }
                """);
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        Process process = new ProcessBuilder(java, "-javaagent:" + createAgentJar() + "=" + directory, source.toString())
                .redirectErrorStream(true).redirectOutput(directory.resolve("process-output").toFile()).start();
        try {
            Path endpoint = directory.resolve("endpoint");
            assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
                while (!Files.exists(endpoint) && process.isAlive()) Thread.sleep(20);
            });
            assertTrue(Files.exists(endpoint), Files.readString(directory.resolve("process-output")));
            assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
                while (!Files.readString(directory.resolve("process-output")).contains("early-output")) Thread.sleep(20);
            });
            Properties info = new Properties();
            try (InputStream input = Files.newInputStream(endpoint)) { info.load(input); }
            int port = Integer.parseInt(info.getProperty("port"));
            try (Socket denied = connect(port)) {
                DataOutputStream out = new DataOutputStream(denied.getOutputStream());
                out.writeShort(secret.length);
                out.write(new byte[secret.length]);
                out.flush();
                assertEquals(-1, denied.getInputStream().read());
            }
            try (Socket first = connect(port)) {
                DataInputStream input = authenticate(first, secret, process.pid());
                assertTrue(readOutput(input, "early-output"));
                try (Socket competing = connect(port)) {
                    DataOutputStream attempt = new DataOutputStream(competing.getOutputStream());
                    attempt.writeShort(secret.length);
                    attempt.write(secret);
                    attempt.flush();
                    assertEquals(-1, competing.getInputStream().read());
                }
                DataOutputStream out = new DataOutputStream(first.getOutputStream());
                out.writeByte(0);
                out.flush();
                assertEquals(4, input.readUnsignedByte());
                assertEquals(0, input.readInt());
                sendCommand(out, "hello");
                assertTrue(readOutput(input, "received:hello"));
            }
            Thread.sleep(1500);
            assertTrue(process.isAlive());
            try (Socket second = retryConnect(port, secret, process.pid())) {
                DataInputStream input = new DataInputStream(second.getInputStream());
                sendCommand(new DataOutputStream(second.getOutputStream()), "stop");
                assertTrue(readOutput(input, "received:stop"));
            }
            assertTrue(process.waitFor(10, TimeUnit.SECONDS));
            assertEquals(0, process.exitValue());
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                process.waitFor(10, TimeUnit.SECONDS);
            }
        }
    }

    /** 验证运行目录权限过宽时游戏入口不会执行 */
    @Test
    void rejectsInsecureDirectory() throws Exception {
        AclFileAttributeView originalView = Files.getFileAttributeView(directory, AclFileAttributeView.class);
        java.nio.file.attribute.UserPrincipal owner = originalView == null ? null : originalView.getOwner();
        java.nio.file.attribute.UserPrincipal other = originalView == null ? null : originalView.getAcl().stream()
                .map(AclEntry::principal).filter(principal -> !principal.equals(owner)).findFirst().orElseThrow();
        makePrivate(directory, true);
        Files.writeString(directory.resolve("credential"), "01234567890123456789012345678901");
        Files.writeString(directory.resolve("run-id"), "test-run");
        makePrivate(directory.resolve("credential"), false);
        makePrivate(directory.resolve("run-id"), false);
        if (Files.getFileStore(directory).supportsFileAttributeView("posix")) {
            Files.setPosixFilePermissions(directory, Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE,
                    PosixFilePermission.OWNER_EXECUTE, PosixFilePermission.OTHERS_READ));
        } else {
            AclFileAttributeView view = Files.getFileAttributeView(directory, AclFileAttributeView.class);
            var entries = new java.util.ArrayList<>(view.getAcl());
            entries.add(AclEntry.newBuilder().setType(AclEntryType.ALLOW)
                    .setPrincipal(other)
                    .setPermissions(AclEntryPermission.READ_DATA).build());
            view.setAcl(entries);
        }
        Path source = directory.resolve("Server.java");
        Files.writeString(source, "class Server { public static void main(String[] args) { } }");
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        Process process = new ProcessBuilder(java, "-javaagent:" + createAgentJar() + "=" + directory, source.toString())
                .redirectErrorStream(true).redirectOutput(directory.resolve("process-output").toFile()).start();
        try {
            assertTrue(process.waitFor(15, TimeUnit.SECONDS));
            assertNotEquals(0, process.exitValue());
            assertFalse(Files.exists(directory.resolve("endpoint")));
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                process.waitFor(10, TimeUnit.SECONDS);
            }
        }
    }

    /** 验证首次输出队列溢出时仍可认证并处理命令 */
    @Test
    void preservesControlWhenStartupOutputOverflows() throws Exception {
        makePrivate(directory, true);
        byte[] secret = "01234567890123456789012345678901".getBytes(StandardCharsets.UTF_8);
        Files.write(directory.resolve("credential"), secret);
        Files.writeString(directory.resolve("run-id"), "test-run");
        makePrivate(directory.resolve("credential"), false);
        makePrivate(directory.resolve("run-id"), false);
        Path source = directory.resolve("Server.java");
        Files.writeString(source, """
                import java.util.Scanner;
                class Server {
                    public static void main(String[] args) {
                        for (int i = 0; i < 5000; i++) System.out.write('x');
                        System.out.flush();
                        new Scanner(System.in).nextLine();
                    }
                }
                """);
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        Process process = new ProcessBuilder(java, "-javaagent:" + createAgentJar() + "=" + directory, source.toString())
                .redirectErrorStream(true).redirectOutput(directory.resolve("process-output").toFile()).start();
        try {
            Path endpoint = directory.resolve("endpoint");
            assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
                while ((!Files.exists(endpoint) || Files.size(directory.resolve("process-output")) < 5000) && process.isAlive()) Thread.sleep(20);
            });
            assertTrue(process.isAlive());
            Properties info = new Properties();
            try (InputStream input = Files.newInputStream(endpoint)) { info.load(input); }
            try (Socket socket = connect(Integer.parseInt(info.getProperty("port")))) {
                DataInputStream input = authenticate(socket, secret, process.pid());
                DataOutputStream output = new DataOutputStream(socket.getOutputStream());
                output.writeByte(0);
                output.flush();
                assertEquals(3, input.readUnsignedByte());
                assertEquals(0, input.readInt());
                sendCommand(output, "stop");
                assertTrue(process.waitFor(10, TimeUnit.SECONDS));
                assertEquals(0, process.exitValue());
            }
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                process.waitFor(10, TimeUnit.SECONDS);
            }
        }
    }

    private Socket connect(int port) throws Exception {
        Socket socket = new Socket(InetAddress.getByName("127.0.0.1"), port);
        socket.setSoTimeout(5000);
        return socket;
    }

    private void makePrivate(Path path, boolean isDirectory) throws Exception {
        if (Files.getFileStore(path).supportsFileAttributeView("posix")) {
            Files.setPosixFilePermissions(path, isDirectory
                    ? Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE)
                    : Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
        } else {
            AclFileAttributeView view = Files.getFileAttributeView(path, AclFileAttributeView.class);
            AclEntry.Builder entry = AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(view.getOwner())
                    .setPermissions(EnumSet.allOf(AclEntryPermission.class));
            if (isDirectory) entry.setFlags(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT);
            view.setAcl(java.util.List.of(entry.build()));
        }
    }

    private DataInputStream authenticate(Socket socket, byte[] secret, long pid) throws Exception {
        DataOutputStream output = new DataOutputStream(socket.getOutputStream());
        output.writeShort(secret.length);
        output.write(secret);
        output.flush();
        DataInputStream input = new DataInputStream(socket.getInputStream());
        assertEquals(1, input.readUnsignedByte());
        assertEquals(pid, input.readLong());
        assertFalse(input.readUTF().isBlank());
        assertEquals("test-run", input.readUTF());
        assertFalse(input.readBoolean());
        return input;
    }

    private Socket retryConnect(int port, byte[] secret, long pid) throws Exception {
        for (int attempt = 0; attempt < 50; attempt++) {
            Socket socket = connect(port);
            try {
                authenticate(socket, secret, pid);
                return socket;
            } catch (java.io.EOFException exception) {
                socket.close();
                Thread.sleep(20);
            }
        }
        throw new IllegalStateException("重连超时");
    }

    private void sendCommand(DataOutputStream output, String command) throws Exception {
        byte[] bytes = command.getBytes(StandardCharsets.UTF_8);
        output.writeByte(1);
        output.writeShort(bytes.length);
        output.write(bytes);
        output.flush();
    }

    private boolean readOutput(DataInputStream input, String expected) throws Exception {
        StringBuilder text = new StringBuilder();
        while (text.length() < 10000) {
            int type = input.readUnsignedByte();
            int length = input.readInt();
            if (type == 2) text.append(new String(input.readNBytes(length), StandardCharsets.UTF_8));
            if (text.toString().contains(expected)) return true;
        }
        return false;
    }

    private Path createAgentJar() throws Exception {
        Path jar = directory.resolve("agent.jar");
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().putValue("Premain-Class", MineHubAgent.class.getName());
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(jar), manifest)) {
            String protocol = "com/minehub/agent/protocol/AgentProtocol.class";
            output.putNextEntry(new JarEntry(protocol));
            try (InputStream input = MineHubAgent.class.getClassLoader().getResourceAsStream(protocol)) {
                assertNotNull(input);
                input.transferTo(output);
            }
            output.closeEntry();
            for (String name : new String[]{"MineHubAgent", "AgentServer", "AgentServer$Client", "MineHubAgent$Output", "MineHubAgent$OutputHub", "LogGeneration", "AgentOutputLimit", "AgentRunFiles", "MineHubAgent$Frame"}) {
                String path = "com/minehub/agent/" + name + ".class";
                output.putNextEntry(new JarEntry(path));
                try (InputStream input = MineHubAgent.class.getClassLoader().getResourceAsStream(path)) {
                    assertNotNull(input);
                    input.transferTo(output);
                }
                output.closeEntry();
            }
        }
        return jar;
    }
}

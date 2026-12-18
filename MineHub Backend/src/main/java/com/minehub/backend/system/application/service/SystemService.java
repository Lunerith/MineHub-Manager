package com.minehub.backend.system.application.service;

import com.minehub.backend.common.infrastructure.enums.CpuArchitecture;
import com.minehub.backend.common.infrastructure.enums.OperatingPlatform;
import com.minehub.backend.common.infrastructure.properties.MineHubProperties;
import com.minehub.backend.system.interfaces.vo.ApplicationInfoVO;
import com.minehub.backend.system.interfaces.vo.HardwareInfoVO;
import com.minehub.backend.system.interfaces.vo.NetworkInterfaceVO;
import com.minehub.backend.system.interfaces.vo.OsInfoVO;
import com.minehub.backend.system.interfaces.vo.SystemVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.stereotype.Service;
import oshi.SystemInfo;
import oshi.hardware.CentralProcessor;
import oshi.software.os.OperatingSystem;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 提供系统基础信息
 *
 * @author Lunerith
 * @since 1.0.0-SNAPSHOT
 */

@Slf4j
@Service
@RequiredArgsConstructor
public class SystemService {

    private final MineHubProperties mineHubProperties;               // 项目配置
    private final ObjectProvider<BuildProperties> buildProperties;    // 构建信息

    /** 获取系统基础信息 */
    public SystemVO getSystemInfo() {
        SystemInfo systemInfo = new SystemInfo();

        return new SystemVO(
                getOsInfo(systemInfo),
                getHardwareInfo(systemInfo),
                getNetworkInterfaces(),
                getApplicationInfo()
        );
    }

    /**
     * 获取操作系统信息
     *
     * @param systemInfo OSHI 系统信息
     * @return           操作系统信息
     */
    private OsInfoVO getOsInfo(SystemInfo systemInfo) {
        String osName = System.getProperty("os.name");
        String osVersion = System.getProperty("os.version");
        String osArch = System.getProperty("os.arch");

        OperatingPlatform platform = OperatingPlatform.fromName(osName);
        CpuArchitecture architecture = CpuArchitecture.fromName(osArch);

        String distribution = null;
        String distributionVersion = null;

        // Linux 环境下读取发行版信息
        if (platform == OperatingPlatform.LINUX) {
            OperatingSystem operatingSystem = systemInfo.getOperatingSystem();
            distribution = operatingSystem.getFamily();
            distributionVersion = operatingSystem.getVersionInfo().getVersion();
        }

        return new OsInfoVO(
                getHostname(),
                osName,
                osVersion,
                distribution,
                distributionVersion,
                osArch,
                platform == null ? null : platform.getCode(),
                architecture == null ? null : architecture.getCode()
        );
    }

    /** 获取主机名 */
    private String getHostname() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (UnknownHostException exception) {
            log.warn("获取主机名失败, 异常消息: {}", exception.getMessage());
            return null;
        }
    }

    /**
     * 获取硬件基础信息
     *
     * @param systemInfo OSHI 系统信息
     * @return           硬件信息
     */
    private HardwareInfoVO getHardwareInfo(SystemInfo systemInfo) {
        CentralProcessor processor = systemInfo.getHardware().getProcessor();

        String cpuModel = processor.getProcessorIdentifier().getName();
        int physicalCores = processor.getPhysicalProcessorCount();
        int logicalProcessors = processor.getLogicalProcessorCount();
        long totalMemory = systemInfo.getHardware().getMemory().getTotal();

        return new HardwareInfoVO(
                cpuModel == null || cpuModel.isBlank() ? null : cpuModel,
                physicalCores > 0 ? physicalCores : null,
                logicalProcessors > 0 ? logicalProcessors : null,
                totalMemory > 0 ? totalMemory : null
        );
    }

    /** 获取网卡信息列表 */
    private List<NetworkInterfaceVO> getNetworkInterfaces() {
        List<NetworkInterfaceVO> result = new ArrayList<>();

        try {
            var interfaces = NetworkInterface.getNetworkInterfaces();
            for (NetworkInterface item : Collections.list(interfaces)) {
                List<String> ipv4Addresses = new ArrayList<>();
                List<String> ipv6Addresses = new ArrayList<>();

                for (InetAddress address : Collections.list(item.getInetAddresses())) {
                    if (address instanceof Inet4Address) ipv4Addresses.add(address.getHostAddress());
                    else if (address instanceof Inet6Address) ipv6Addresses.add(address.getHostAddress());
                }

                result.add(new NetworkInterfaceVO(
                        item.getName(),
                        item.getDisplayName(),
                        ipv4Addresses,
                        ipv6Addresses,
                        item.isLoopback(),
                        item.isVirtual()
                ));
            }
        } catch (SocketException exception) { log.warn("获取网卡信息失败, 异常消息: {}", exception.getMessage()); }
        return result;
    }

    /** 获取 MineHub 运行信息 */
    private ApplicationInfoVO getApplicationInfo() {
        BuildProperties properties = buildProperties.getIfAvailable();
        String version = properties == null ? null : properties.getVersion();

        return new ApplicationInfoVO(
                version,
                mineHubProperties.getDataDirectory().toString(),
                System.getProperty("java.version"),
                System.getProperty("java.vendor"),
                System.getProperty("java.home")
        );
    }
}

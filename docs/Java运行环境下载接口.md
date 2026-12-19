# Java运行环境下载接口

**作者**: Lunerith | **更新时间**: 2026-12-18

> 说明 MineHub 管理 Java 运行环境的接口, 以及下载 Eclipse Temurin 所用的 Adoptium API.

**文档状态**: 已实现下载, 列表, 详情, 备注更新和删除接口.

**阅读导航**: [MineHub 接口](#minehub-接口) | [基本信息](#基本信息) | [查询可用版本](#查询可用版本) | [查询运行环境信息](#查询运行环境信息) | [获取下载文件](#获取下载文件) | [接入流程](#接入流程) | [验证记录](#验证记录)

---

## MineHub 接口

以下路径使用默认上下文 `/api`. 所有请求均需在 `Authorization` 请求头中传入登录令牌. 有请求体时使用 `application/json`.

| 操作 | 方法 | 路径 | 请求体示例 |
| --- | --- | --- | --- |
| 下载并安装 | POST | `/api/java/downloads` | `{"majorVersion": 21}` |
| 查询列表 | GET | `/api/java` | 无 |
| 查看详情 | GET | `/api/java/{id}` | 无 |
| 更新备注 | PATCH | `/api/java/{id}` | `{"remark": "主服"}` |
| 删除环境 | DELETE | `/api/java/{id}` | 无 |

下载时填写 8 到 99 之间的整数大版本号. 实际可用版本由上游构建决定. 每次成功安装都会生成独立目录和记录. 后续请求使用返回的 `data.id`.

列表返回全部已安装环境, 按创建时间倒序. 列表项字段与详情一致.

下载, 详情和更新成功时, `data` 包含 `id`, `vendor`, `majorVersion`, `version`, `os`, `architecture`, `imageType`, `jvmImpl`, `javaPath`, `remark` 和 `createTime`. `javaPath` 为相对数据根目录的路径.

**更新仅修改备注**. 请求体必须包含 `remark`, 最多 500 个字符. 传入 `null`, 空字符串或纯空白字符串均可清空. 更新不会替换安装文件或修改 Java 版本.

**删除会移除记录及其独立安装目录**. 已被实例引用的运行环境不能删除, 接口返回业务码 `409`. 服务先校验已登记的安装路径和可执行文件, 再暂存目录. 数据库删除失败时恢复目录. 删除成功时仅返回业务码和消息.

响应中的 `code` 为业务码. 成功为 `200`, 参数或路径无效为 `400`, 未登录为 `401`, 找不到记录或可用环境为 `404`, 记录变更冲突为 `409`. 下载所需的上游构建查询失败时返回 `503`.

---

## 基本信息

Adoptium API 提供 Eclipse Temurin Java 构建信息和下载入口. 本文以 Minecraft 服务端使用的 Java 运行环境为目标, 记录常用查询和下载方式.

| 项目 | 内容 |
| --- | --- |
| API 基础地址 | `https://api.adoptium.net/v3` |
| 接口文档 | [Adoptium API 文档](https://api.adoptium.net/swagger-ui/) |
| 官方示例 | [Adoptium API Cookbook](https://github.com/adoptium/api.adoptium.net/blob/main/docs/cookbook.adoc) |
| Java 发行版 | Eclipse Temurin |

下文的响应和版本是实测时的样本, 实际可用版本及下载信息会变化. `latest` 表示对应查询条件下的最新构建, 同一个地址将来可能返回不同版本.

---

## 查询可用版本

查询 Adoptium 提供的 Java 大版本及 LTS 信息.

```http
GET https://api.adoptium.net/v3/info/available_releases
```

该接口不需要路径参数或请求体. 实测响应:

```json
{
  "available_lts_releases": [8, 11, 17, 21, 25],
  "available_releases": [8, 11, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27],
  "most_recent_feature_release": 27,
  "most_recent_feature_version": 28,
  "most_recent_lts": 25,
  "tip_version": 29
}
```

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `available_lts_releases` | Integer 数组 | 可用的 LTS 大版本 |
| `available_releases` | Integer 数组 | 可用的大版本 |
| `most_recent_feature_release` | Integer | 最近的特性发行版 |
| `most_recent_feature_version` | Integer | API 返回的最新特性版本编号 |
| `most_recent_lts` | Integer | 最近的 LTS 大版本 |
| `tip_version` | Integer | API 返回的开发主线版本编号 |

**版本列表不代表每个版本都提供所有系统, 架构和 JRE 组合.** 还需要根据目标环境查询具体构建.

---

## 查询运行环境信息

查询某个 Java 大版本的最新构建信息, 获取文件名, 大小, SHA-256 和下载地址.

```http
GET https://api.adoptium.net/v3/assets/latest/{feature_version}/{jvm_impl}
```

本次实测请求:

```http
GET https://api.adoptium.net/v3/assets/latest/21/hotspot?architecture=x64&image_type=jre&os=linux&vendor=eclipse
```

| 参数 | 位置 | 实测值 | 说明 |
| --- | --- | --- | --- |
| `feature_version` | 路径 | `21` | Java 大版本 |
| `jvm_impl` | 路径 | `hotspot` | JVM 实现 |
| `architecture` | 查询参数 | `x64` | CPU 架构, 例如 `x64` 或 `aarch64` |
| `image_type` | 查询参数 | `jre` | 运行环境类型; 可按需要查询 `jdk` |
| `os` | 查询参数 | `linux` | 目标系统; 官方也提供 `windows` 等选项 |
| `vendor` | 查询参数 | `eclipse` | Temurin 发行方标识 |

查询响应为数组. 以下保留实测结果中下载所需的主要字段, 省略统计和其他链接:

```json
[
  {
    "binary": {
      "architecture": "x64",
      "heap_size": "normal",
      "image_type": "jre",
      "jvm_impl": "hotspot",
      "os": "linux",
      "package": {
        "checksum": "18f44fab9065217f3ba61d0eef8a7b5f3c3713aa7293001b0d4ac10ede3850f0",
        "checksum_link": "https://github.com/adoptium/temurin21-binaries/releases/download/jdk-21.0.13.1%2B2/OpenJDK21U-jre_x64_linux_hotspot_21.0.13.1_2.tar.gz.sha256.txt",
        "link": "https://github.com/adoptium/temurin21-binaries/releases/download/jdk-21.0.13.1%2B2/OpenJDK21U-jre_x64_linux_hotspot_21.0.13.1_2.tar.gz",
        "name": "OpenJDK21U-jre_x64_linux_hotspot_21.0.13.1_2.tar.gz",
        "size": 52190567
      },
      "project": "jdk",
      "updated_at": "2026-11-18T21:07:48Z"
    },
    "release_name": "jdk-21.0.13.1+2",
    "vendor": "eclipse",
    "version": {
      "build": 2,
      "major": 21,
      "minor": 0,
      "openjdk_version": "21.0.13.1+2-LTS",
      "optional": "LTS",
      "patch": 1,
      "security": 13,
      "semver": "21.0.13+100000002.0.LTS"
    }
  }
]
```

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `binary.architecture` | String | CPU 架构 |
| `binary.os` | String | 操作系统 |
| `binary.image_type` | String | 构建类型, 例如 `jre` |
| `binary.jvm_impl` | String | JVM 实现 |
| `binary.package.name` | String | 压缩包文件名 |
| `binary.package.link` | String | 压缩包下载地址 |
| `binary.package.size` | Number | 压缩包大小, 单位为字节 |
| `binary.package.checksum` | String | 压缩包 SHA-256 |
| `binary.package.checksum_link` | String | 校验值文件地址 |
| `release_name` | String | 构建发布名称 |
| `version.major` | Integer | Java 大版本 |
| `version.openjdk_version` | String | 完整 OpenJDK 版本 |

调用方应检查响应是否为空, 并根据目标系统, 架构和类型确认返回构建适用. 查询不到对应构建时不要假定下载地址存在.

---

## 获取下载文件

推荐使用查询结果中的 `binary.package.link` 下载压缩包, 使用 `binary.package.checksum` 校验下载结果. 这样下载地址和校验值来自同一条构建记录.

Adoptium 也提供下载最新构建的重定向入口:

```http
GET https://api.adoptium.net/v3/binary/latest/{feature_version}/{release_type}/{os}/{architecture}/{image_type}/{jvm_impl}/{heap_size}/{vendor}
```

实测示例:

```text
https://api.adoptium.net/v3/binary/latest/21/ga/linux/x64/jre/hotspot/normal/eclipse
```

| 参数 | 实测值 | 说明 |
| --- | --- | --- |
| `feature_version` | `21` | Java 大版本 |
| `release_type` | `ga` | 正式发布构建 |
| `os` | `linux` | 目标系统 |
| `architecture` | `x64` | CPU 架构 |
| `image_type` | `jre` | 运行环境类型 |
| `jvm_impl` | `hotspot` | JVM 实现 |
| `heap_size` | `normal` | 堆配置类型 |
| `vendor` | `eclipse` | 发行方标识 |

本次对示例地址发送 `HEAD` 请求, 收到 `307` 重定向, `Location` 指向对应的 GitHub Release 文件. 使用重定向入口仍需从同一构建的元数据取得 SHA-256; 两次独立查询期间如果最新构建发生变化, 下载文件和校验值可能不匹配, 因此优先使用元数据中的具体 `link`.

---

## 接入流程

```mermaid
sequenceDiagram
    participant U as 用户
    participant M as MineHub
    participant A as Adoptium
    U->>M: 选择 Java 大版本
    M->>A: 查询目标系统和架构的构建
    A-->>M: 返回文件地址, 版本和 SHA-256
    M->>A: 下载所选构建
    M->>M: 校验压缩包 SHA-256
    M->>M: 解压并验证 Java 可执行文件
    M-->>U: 返回运行环境信息
```

系统和架构应与实际运行 Minecraft 服务端的机器一致. JRE 是否足以运行具体核心或插件需结合其要求验证; 找不到合适 JRE 时, 可以按产品规则考虑 JDK.

当前服务按本机系统和架构查询 Temurin HotSpot JRE. 下载使用上游已编码的完整地址, 在写入临时文件时校验 SHA-256. 压缩包条目和链接目标须位于解压目录内, 拒绝硬链接及不支持的特殊条目.

在数据目录的 `runtimes/` 下解压并执行 `java -version`. 验证通过后移动到独立安装目录, 保存可执行文件相对路径. 失败时清理临时目录, 保存记录失败时回滚本次安装.

---

## 验证记录

2026-12-18 实际调用了可用版本接口和 Linux x64 Java 21 JRE 构建信息接口, 均成功返回 JSON. 使用 `HEAD` 请求下载入口时观察到 `307` 重定向及文件地址.

该次接口调研未下载或解压真实 Java 压缩包, 未验证哈希. 不同系统和架构的实际可用性尚未逐一验证.

2026-12-18 在 Windows 11 和 JDK 21 下使用本地 HTTP 服务验证下载链接编码与 SHA-256 校验, 使用 ZIP 样本验证解压, 安装目录移动和保存失败回滚. 该轮进程验证单独使用本机 JDK 执行 `java -version`, 未运行 ZIP 样本.

2026-12-18 在 Windows 11 x64 下启用 `java.live` 运行 Java 模块测试. 通过登录后的接口下载并安装 Temurin 21 JRE, 完成 SHA-256 校验, 可执行文件验证, 详情查询, 备注修改和清空, 删除冲突回滚及最终删除. 测试使用临时目录和 SQLite 内存数据库.

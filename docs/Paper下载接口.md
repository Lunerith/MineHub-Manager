# Paper下载接口

**作者**: Lunerith | **更新时间**: 2026-12-18

> 记录 PaperMC 下载服务中查询 Paper 版本和获取下载信息所需的接口及实测结果.

**文档状态**: 已接入版本查询和稳定构建下载, 下方验证记录保留原始接口调研范围.

**阅读导航**: [基本信息](#基本信息) | [查询版本](#查询版本) | [查询构建和下载信息](#查询构建和下载信息) | [接入流程](#接入流程) | [验证记录](#验证记录)

---

## 基本信息

PaperMC 下载服务使用 HTTP 接口返回 JSON 数据. 本文涉及的两个接口均使用 `GET` 方法, 不需要请求体.

| 项目 | 内容 |
| --- | --- |
| API 基础地址 | `https://fill.papermc.io/v3` |
| Paper 项目标识 | `paper` |
| 接口文档 | [Downloads Service API](https://fill.papermc.io/swagger-ui/index.html) |
| 官方说明 | [Downloads Service](https://docs.papermc.io/misc/downloads-service/) |

所有请求都需要携带有效的 `User-Agent`, 其中应包含软件名称和联系地址. 项目可以使用以下格式:

```http
User-Agent: MineHub-Manager/1.0.0 (https://github.com/Lunerith/MineHub-Manager)
Accept: application/json
```

---

## 查询版本

查询 Paper 项目及其支持的版本, 用于提供给用户选择.

```http
GET https://fill.papermc.io/v3/projects/paper
```

| 参数 | 位置 | 类型 | 说明 |
| --- | --- | --- | --- |
| `paper` | 路径 | String | Paper 项目标识 |

响应示例截取自实测结果, 版本组和列表均有删减:

```json
{
  "project": {
    "id": "paper",
    "name": "Paper"
  },
  "versions": {
    "1.21": [
      "1.21.11",
      "1.21.11-rc3",
      "1.21.11-rc2"
    ]
  }
}
```

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `project.id` | String | 项目标识 |
| `project.name` | String | 项目名称 |
| `versions` | Object | 按版本组组织的版本列表 |
| `versions` 的键 | String | 版本组, 例如 `1.21` |
| `versions` 的值 | String 数组 | 该组包含的具体版本 |

下一步请求使用数组中的**具体版本**, 例如 `1.21.4`. 列表可能包含 `rc` 或 `pre` 等预发布版本, 是否展示由产品需求决定.

---

## 查询构建和下载信息

使用选定的版本查询构建列表, 从目标构建中读取文件下载信息.

```http
GET https://fill.papermc.io/v3/projects/paper/versions/{version}/builds
```

| 参数 | 位置 | 类型 | 说明 |
| --- | --- | --- | --- |
| `paper` | 路径 | String | Paper 项目标识 |
| `version` | 路径 | String | 具体版本, 例如 `1.21.4` |

实测请求:

```http
GET https://fill.papermc.io/v3/projects/paper/versions/1.21.4/builds
```

响应是构建对象数组. 以下为其中一个对象, 提交信息的 `message` 为便于阅读作了截取:

```json
[
  {
    "id": 232,
    "time": "2025-06-09T10:18:55.778Z",
    "channel": "STABLE",
    "commits": [
      {
        "sha": "12d8fe0beb21c1a1d9b093fb411884367cce9e7e",
        "time": "2025-06-09T09:57:21Z",
        "message": "Fix infinite loop in RegionFile IO"
      }
    ],
    "downloads": {
      "server:default": {
        "name": "paper-1.21.4-232.jar",
        "checksums": {
          "sha256": "5ee4f542f628a14c644410b08c94ea42e772ef4d29fe92973636b6813d4eaffc"
        },
        "size": 51437498,
        "url": "https://fill-data.papermc.io/v1/objects/5ee4f542f628a14c644410b08c94ea42e772ef4d29fe92973636b6813d4eaffc/paper-1.21.4-232.jar"
      }
    }
  }
]
```

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | Integer | 构建编号 |
| `time` | String | 构建时间, 实测为 UTC 时间 |
| `channel` | String | 构建渠道, 例如 `STABLE` |
| `commits` | Array | 构建关联的提交信息 |
| `downloads` | Object | 构建文件集合 |
| `downloads["server:default"].name` | String | 文件名 |
| `downloads["server:default"].size` | Number | 文件大小, 单位为字节 |
| `downloads["server:default"].checksums.sha256` | String | 文件 SHA-256 |
| `downloads["server:default"].url` | String | 文件下载地址 |

下载时使用接口返回的完整 `url`, 不根据文件名自行拼接地址. 官方示例使用 `STABLE` 筛选稳定构建; 无稳定构建或缺少下载信息时需要向用户反馈.

---

## 接入流程

```mermaid
sequenceDiagram
    participant U as 用户
    participant M as MineHub
    participant P as PaperMC
    U->>M: 查询可用版本
    M->>P: GET /v3/projects/paper
    P-->>M: 按版本组返回版本列表
    M-->>U: 展示可选择的具体版本
    U->>M: 选择版本并请求下载
    M->>P: GET /v3/projects/paper/versions/{version}/builds
    P-->>M: 返回构建与下载信息
    M->>P: 使用目标构建的 URL 下载文件
    M->>M: 校验文件 SHA-256
    M-->>U: 返回下载结果
```

MineHub 的 `GET /core/paper/versions` 返回上游版本分组. `POST /core/paper/downloads` 选择该版本编号最大的 `STABLE` 构建. 路径均相对于服务上下文.

下载时同步计算 SHA-256, 校验成功后保存到数据目录的 `cores/paper/` 下. 同一构建改名后再次下载仍返回业务码 `409`. 保存记录失败时清理本次下载的文件. 核心已被实例引用时, 不允许改名或删除, 接口返回业务码 `409`; 备注仍可修改.

---

## 验证记录

2026-12-18 使用上文所示 `User-Agent` 实际请求了 Paper 项目接口和 `1.21.4` 构建列表接口, 两者均成功返回 JSON. 实测构建列表中包含编号为 `232` 的 `STABLE` 构建及上文所示下载信息.

版本列表和构建信息由 PaperMC 维护, 示例仅反映当时的响应. 该次接口调研未下载 JAR 或校验文件.

2026-12-18 在 Windows 11 和 JDK 21 下启用 `paper.live` 运行项目测试, 已验证版本查询, 登录后下载 `1.21.4` 稳定构建, SHA-256 校验及重复下载处理. 另用本地文件和 SQLite 内存数据库验证了核心改名后的重复下载冲突.

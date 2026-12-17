<div align="center">

<img src="docs/icon.png" alt="Acabei 应用图标" width="140" height="140">

# Acabei

**你的智能体已经完成。你已经知道了。**

一条本地通知通道，连接你在 Linux 上的智能体和你的 Android 手机——在家或
在外都能用。任务完成时发出安静的提醒；智能体需要你时发出打断式警报。无需
账号、无需云服务、无需订阅，中间没有任何第三方。

[🇺🇸 English](README.md) · [🇧🇷 Português](README.pt-BR.md) · [🇪🇸 Español](README.es.md) · **🇨🇳 中文**

[![Android CI](https://github.com/micsxnn/acabei/actions/workflows/android.yml/badge.svg)](https://github.com/micsxnn/acabei/actions/workflows/android.yml)
[![Hub CI](https://github.com/micsxnn/acabei/actions/workflows/hub.yml/badge.svg)](https://github.com/micsxnn/acabei/actions/workflows/hub.yml)
[![最新版本](https://img.shields.io/github/v/release/micsxnn/acabei?label=release&color=FF5A1F)](https://github.com/micsxnn/acabei/releases)
![Node.js](https://img.shields.io/badge/Node.js-%E2%89%A520-339933?logo=node.js&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)
![Android](https://img.shields.io/badge/Android-API%2026%2B-3DDC84?logo=android&logoColor=white)

<img src="docs/screenshots/dashboard-desktop.png" alt="Linux 上的 Acabei 面板" width="820">

</div>

## 目录

- [为什么用 Acabei](#为什么用-acabei)
- [工作原理](#工作原理)
- [快速开始](#快速开始)
- [CLI 参考](#cli-参考)
- [在智能体中使用](#在智能体中使用)
- [安全](#安全)
- [仓库结构](#仓库结构)
- [开发](#开发)
- [已知限制](#已知限制)
- [常见问题](#常见问题)

## 为什么用 Acabei

长时间运行的智能体总在你离开键盘时完成任务——或者中途停下来提出一个没人
看到的问题。Acabei 用一条永不离开你自己网络的通道填补了这个空白：

| | |
| --- | --- |
| **两种通知** | 任务完成时的安静提醒，以及智能体需要你做决定时通过 `--attention` 发出的打断式警报。 |
| **提问并等待回答** | 智能体从手机向你提问并等待：点一下通知里的按钮（或直接输入回复）它就继续自己干活——1.3 新增。 |
| **完全本地** | Hub、面板和历史记录都位于你的 Linux 机器上。没有中继、没有账号、没有外部服务。 |
| **离家也能用** | 直接通过**全局 IPv6**连接，不需要互联网服务器、中继或第三方：二维码已包含地址，手机在移动数据或任何网络都能连上。没有 IPv6 时，hub 仍会请求**你自己的路由器**（UPnP）开启端口并自行发现公网 IP。 |
| **一行 CLI** | 任何智能体或脚本都可以用一条命令通知你：`acabei "完成了"`。 |
| **原生 Android 应用** | Kotlin 与 Jetpack Compose、Material 3、浅色/深色主题、手机端历史记录，以及保持连接活跃的前台服务——依次尝试局域网、公网地址和 IPv6。 |
| **实时面板** | 由 hub 提供的网页版面板，还可通过 `notify-send` 发送桌面通知。 |
| **二维码配对** | 将手机摄像头对准面板上的二维码，应用打开时即已完成配置，包括离家访问地址。 |

Acabei 由三部分组成，其中只有一部分是核心：

- **Hub**（Node.js），运行在 Linux 上——接收通知、保存历史记录、提供实时
  网页版面板、发送桌面通知，并与路由器协商外部访问路径。
- **CLI**——任何智能体或脚本只需一行命令。
- **Android 应用**——通过 WebSocket 接收所有通知，并保存自己的历史记录。

## 工作原理

```
智能体 / CLI ──HTTP──► Hub（局域网 :4747）──WebSocket──► Android 应用（在家）
                         │
                         ├── 实时网页版面板
                         ├── 桌面端 notify-send
                         ├── ~/.config/acabei/ 中的历史记录
                         └── UPnP：路由器开启端口，让应用从任何网络
                             （移动数据等）都能连接
```

智能体通过你局域网中的 HTTP 与 hub 通信。Hub 保存通知，通过经过身份验证的
WebSocket 将其推送到手机，在面板中显示，并发出桌面通知。没有任何内容会
发往第三方服务器。

当手机不在家里时，hub 已经通过 UPnP 与你的路由器协商好了到 hub 的 TCP
端口映射，并发现了公网 IP——这两个步骤都发生在你的 Linux 和你的路由器
之间，不经过任何外部服务。应用会按顺序尝试：**局域网**（最快）、路由器的
**公网地址**，以及 Linux 的**全局 IPv6**。哪个路径可用，哪个就成为首选；
公网 IP 变化时，hub 会通知应用。

## 快速开始

### 系统要求

- 装有 **Node.js 20 或更新版本**的 Linux 机器（用于 hub 和 CLI）
- 装有 **Android 8.0（API 26）或更新版本**的 Android 手机
- 若要在**离家时**接收通知：你的网络有全局 IPv6（直接连接，无需配置
  路由器），或路由器**启用 UPnP**并有公网 IP

### 1. 在 Linux 上运行 hub

```bash
git clone https://github.com/micsxnn/acabei.git
cd acabei/hub
npm install
npm start
```

首次运行时，hub 会创建带有随机令牌的 `~/.config/acabei/hub.json`，为 CLI
写入 `~/.config/acabei/client.json`，并打印面板 URL（令牌位于片段中）。面板
通过 `http://<局域网 IP>:4747` 提供服务。

若要让 hub 作为用户服务持续运行，并将 CLI 安装到你的 `PATH` 中：

```bash
./hub/install.sh
```

### 2. 安装 Android 应用

APK **仅在 GitHub Actions 中构建**——开发机器上无需 Gradle 或 Android SDK：

1. 从[最新版本](https://github.com/micsxnn/acabei/releases)下载 APK，或者打开
   [Actions → Android CI](https://github.com/micsxnn/acabei/actions/workflows/android.yml)，
   选择最新一次运行，并从 **Artifacts** 下载 `Acabei_v_<版本>-debug.apk`（artifact `acabei-debug-apk`）。
2. 在手机上安装 APK（允许安装来自未知来源的应用）。
3. 在 hub 面板中打开**配对你的手机**，将 Android 摄像头对准二维码。
   `acabei://pair?...` 链接会打开已完成配置的应用。你也可以在
   **设置 / 首次使用**中手动输入地址和令牌。
4. 授予通知权限，并可根据需要将应用排除在电池优化之外。应用与 hub 保持
   连接期间，会保留一条常驻连接通知。

<div align="center">
<img src="docs/screenshots/dashboard-mobile.png" alt="移动设备上的 Acabei 面板" width="320">
</div>

### 3. 发送你的第一条通知

```bash
acabei "任务完成"
acabei --attention "我需要你做个决定"
```

无需安装 CLI，也可以直接从仓库运行：`node hub/bin/acabei "完成了"`。

## CLI 参考

```bash
acabei "任务完成"                                        # 安静提醒
acabei --attention "我需要你做个决定"                    # 打断式警报
acabei --title "Build" --project acabei --source opencode "全部通过"
acabei test          # 发送一条测试通知
acabei status        # 查看 hub 健康状态
acabei pair          # 打印 acabei:// 配对链接
acabei dashboard     # 在浏览器中打开面板
acabei read-all      # 将全部标记为已读
acabei ask "问题？" --options "可以,不要" --timeout 15m
                     # 智能体：提问并等待回答（超时退出码 2）
acabei questions     # 最近的提问和回答
```

| 选项 | 作用 |
| --- | --- |
| `--attention` | 发送打断式警报，而不是安静提醒。 |
| `--title <文本>` | 设置通知标题。 |
| `--project <名称>` | 为通知标记项目名称。 |
| `--source <名称>` | 为通知标记发送它的智能体或工具。 |
| `--options "A,B"` | 最多 2 个选项，在 `ask` 通知里显示为按钮。 |
| `--timeout <时间>` | `ask` 的期限：`90s`、`15m`、`1h` 或秒数（默认 `15m`）。 |

## 提问并等待回答（1.3）

智能体可以**提问并等待**你的决定：

```bash
acabei ask "要删除旧分支吗？" --options "删除,保留" --timeout 15m
```

问题会以交互式通知到达手机：最多 **2 个选项按钮**和一个**直接输入回复**的输入框，无需打开应用。你的回答会立即返回给智能体，它继续自动执行；超时无人回答时问题过期，智能体走安全路径。在“对话”页面，问题和回答会与消息交错显示。MCP 和 OpenCode 提供同样的 `acabei_ask`。

## 在智能体中使用

让你的智能体在完成时调用 CLI。指令示例：

```text
当你完成一项长任务时，运行：
  acabei --project my-project --source opencode "完成了：<摘要>"

如果你需要我做决定，运行：
  acabei --attention --title "我需要你" "<问题>"
```

本仓库中的 [`AGENTS.md`](AGENTS.md) 已经为在此工作的智能体包含了该指令：
结束时发送一条通知、摘要简短具体，且消息中绝不包含任何秘密。

## 安全

- **随机 32 字节令牌**，在首次运行时生成；配置文件以 `600` 权限写入。
- Hub 同时监听局域网**和**路由器开启的外部路径，并要求每条数据路由都提供
  `Authorization: Bearer`；WebSocket 会在发送任何内容之前验证令牌。
- **防暴力破解锁定**：10 分钟内令牌错 10 次后，该 IP 会被封锁 10 分钟
  （HTTP 和 WebSocket 一并生效）。
- **MVP 中没有 TLS。**从外部连接时，令牌和消息会以明文形式通过互联网
  传输——路径上的观察者（运营商、公共 Wi-Fi）可以读取它们。不要通过该
  通道发送秘密（`AGENTS.md` 已对智能体提出此要求）；如果需要端到端加密，
  请将 hub 置于你自己的 HTTPS 代理之后；应用接受 `https://` 地址，并会
  自动使用 `wss://`。
- 面板会将令牌保存在本地来源的 `localStorage` 中。绝不要分享你的配对
  链接——其中包含令牌，包括离家访问的令牌。

## 仓库结构

```
hub/       Node.js 服务器、CLI、网页版面板、测试（node:test）
android/   Kotlin/Jetpack Compose 应用（在 CI 中构建）
docs/      规格说明、计划、应用图标和截图
licenses/  字体许可证（Outfit、Instrument Sans）
.github/   CI 工作流（Android 和 hub）
```

## 开发

Hub 和 CLI 测试可在任何装有 Node.js 20+ 的环境中运行：

```bash
cd hub && npm test
```

Android 应用的目标 API 为 35（最低 API 26），并在 CI 中使用 JDK 21 和
Android SDK 35 构建。本地等效命令如下：

```bash
cd android
gradle :app:testDebugUnitTest :app:assembleDebug
```

推送以 `v` 开头的标签会将 APK 发布为
[GitHub 版本](https://github.com/micsxnn/acabei/releases)。

## 已知限制

- 在极端省电模式下，Android 可能会终止该服务；应用会引导你将其排除在
  电池优化之外。
- 重启手机后，打开一次 Acabei 以重新启动前台服务。
- **无第三方的外部访问取决于你的网络**：IPv6 直连需要 Linux 和手机所在
  网络（移动数据/其他 Wi-Fi）都有全局 IPv6，且防火墙未屏蔽 4747 端口。
  没有 IPv6 时，IPv4 路径依赖路由器（UPnP 或手动端口转发）；在没有 IPv6
  的 CGNAT 后无法从外部访问。面板会如实说明原因。
- 如果公网 IP 在你外出期间发生变化**且** Linux 没有 IPv6，应用只有回到
  家庭网络后才能从外部重连（在本地网络中会立即刷新地址；通过 IPv6 时，
  hub 通知后也会刷新地址）。
- 没有内置 TLS（见[安全](#安全)）。
- 历史记录保存在本地：hub 最多保存 500 条通知，手机最多保存 200 条。

## 常见问题

**我需要账号或互联网服务器吗？**
不需要。Hub 运行在你的 Linux 机器上，手机直接与它通信。离家访问时，手机
直接通过你网络的**全局 IPv6**连接（无需中继、服务器或第三方），或者
在可用时通过**你自己的路由器**的 UPnP 连接——路径上没有任何第三方服务。

**它能在家庭网络之外工作吗？**
能。Hub 同时监听 IPv4 和 IPv6，即使 UPnP 不可用，配对二维码也会包含
IPv6 地址；应用会保存这个路径，并按顺序尝试局域网、公网地址和 IPv6，
记住上次可用的路径。使用 IPv6 时，外部网络（移动数据或其他 Wi-Fi）也
需要 IPv6，且路由器防火墙不能屏蔽 4747 端口。如果没有 IPv6 且 UPnP 被
禁用（或处于 CGNAT 后），外部访问将不可用——面板会解释原因。

**哪些智能体可以使用它？**
任何能够运行 shell 命令的智能体或脚本。如果它能执行 `acabei "完成了"`，
它就能通知你。

**为什么手机上有一条常驻通知？**
Android 要求保持与 hub 的 WebSocket 连接活跃的前台服务显示一条可见通知，
这样通知才能立即到达，而不是等系统想起来时才送达。

---

<div align="center">

为家庭网络和外面的世界而生，带有 Android 15 的外观，中间没有任何第三方。

第三方组件和字体已在 [`THIRD_PARTY.md`](THIRD_PARTY.md) 中致谢。

</div>
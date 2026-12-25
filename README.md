<p align="center">
  <h1 align="center">EdgeSSH for Android</h1>
  <p align="center">直连你自己的 SSH 服务器 —— 原生 Android 的 SSH 终端、SFTP 与主机管理客户端。</p>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Kotlin-2.4.10-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin">
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?logo=android&logoColor=white" alt="Android">
  <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white" alt="Jetpack Compose">
  <img src="https://img.shields.io/badge/License-Apache--2.0-blue" alt="License">
</p>

---

## 📖 简介

EdgeSSH 是一款**纯原生**的 Android SSH 客户端，用 Kotlin + Jetpack Compose 编写，**不是 WebView 套壳**。它让你在手机上直连自己的 SSH 服务器，完成终端操作与 SFTP 文件管理，流量**不经过任何第三方中转**。终端仿真基于 Termux 的 `terminal-view`，SSH/SFTP 基于 `sshj`。

## ✨ 功能特性

- **主机管理**：按分组筛选，按名称、地址、用户名或端口搜索。支持 IPv4、IPv6 和域名，编辑主机时可沿用或更换凭据。
- **SSH 终端**：支持密码、密码型 `keyboard-interactive`、私钥（含口令）登录；`xterm-256color` PTY、双指缩放和快捷键栏。旋转屏幕或打开文件页时保留终端会话。
- **SFTP 文件管理**：浏览目录、系统文件选择器上传、下载并打开、新建目录、重命名及递归删除。传输显示字节数，可取消；上传同名文件需确认，服务器不支持原子替换时保留原文件。
- **命令片段**：搜索、编辑、创建副本。终端中点按片段只填入单行文本，点播放按钮预览并确认执行；粘贴多行文本前也会提示。
- **本机存储**：主机、凭据、指纹和命令片段均使用 Android Keystore 保护的加密存储。支持浅色和深色模式。

### 从 1.0 升级

使用相同签名覆盖安装即可保留原数据。首次打开命令片段时会将旧版片段迁移至加密存储，写入成功后再清理旧副本。旧指纹只有与本次公钥严格匹配时才转换为 OpenSSH 格式；若密钥发生变化，终端和文件管理均会展示新旧指纹，请通过服务器管理面板等独立渠道核对后再替换。

> GitHub Actions 的 Debug APK 使用临时调试签名，不同构建可能无法直接覆盖安装。卸载会清空本机数据，升级前请先确认签名和原始凭据可用。

## 🧱 技术栈 / 架构

- **语言 / UI**：Kotlin，Jetpack Compose（Material 3）、Navigation Compose、Lifecycle、Kotlin Coroutines。
- **SSH / SFTP**：sshj（Apache-2.0），负责认证、交互式 Shell 与 SFTP。
- **终端仿真**：Termux `terminal-view` / `terminal-emulator`（Apache-2.0），经 `SshTermBridge` 接入 SSH 通道。
- **安全存储**：`androidx.security:security-crypto` 的 `EncryptedSharedPreferences`（主密钥由 Android Keystore 持有）。
- **构建**：Gradle（Kotlin DSL）+ 版本目录 `gradle/libs.versions.toml`；`minSdk 26`，`compileSdk 37.2`，`targetSdk 36`。

## 🚀 快速开始 / 构建

**环境要求**：JDK 17、Android SDK（`platforms;android-37.2`，`build-tools;36.0.0`）。

```bash
# 1. 克隆
git clone https://github.com/lyrnoxfan/EdgeSSH-Android.git
cd EdgeSSH-Android

# 2. 指定 Android SDK（二选一）
#    设置环境变量 ANDROID_HOME；或在仓库根目录 local.properties 写入 sdk.dir=/path/to/Android/sdk

# 3. 运行测试并构建 Debug APK
./gradlew :app:testDebugUnitTest :app:assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

单元测试包含本机回环互操作测试：仅在 `127.0.0.1` 的临时端口启动测试服务器，使用临时文件目录，验证主机密钥核对、认证和 SFTP 二进制往返。测试服务端仅为测试依赖，不打包到 APK。

也可直接使用 CI 构建产物：进入 [Actions → Android APK](https://github.com/lyrnoxfan/EdgeSSH-Android/actions/workflows/android.yml)，打开最新一次成功运行，下载 Artifact `edgessh-android-debug`。

**安装**：将 `app-debug.apk` 传到手机，允许「安装未知应用」后点击安装；打开 App 添加服务器（地址、端口、用户名、密码或私钥），首次连接核对主机密钥指纹后即可使用。

## 📂 目录结构

```
EdgeSSH-Android/
├── app/src/main/java/com/lyrnox/edgessh/
│   ├── data/         # 主机、命令片段、Keystore 加密存储
│   ├── ssh/          # SshConnection、SftpManager（sshj）
│   ├── terminal/     # SSH 终端控制器
│   └── ui/           # Compose 界面：主机 / 编辑 / 终端 / 文件 / 片段
├── app/src/main/java/com/termux/terminal/SshTermBridge.kt
├── gradle/libs.versions.toml       # 依赖与版本目录
├── .github/workflows/android.yml   # CI：构建 Debug APK
├── build.gradle.kts / settings.gradle.kts
└── gradlew
```

## 🔒 安全说明

- App 直连你的服务器，SSH 流量不经过任何第三方。
- 密码 / 私钥仅保存在本机加密存储中，卸载 App 后一并清除。
- 仓库与代码中不含任何密钥、Token。

## 📄 许可 / 致谢

本项目基于 **Apache License 2.0** 发布，详见 [LICENSE](LICENSE)。

第三方库（均为 Apache-2.0）：
- [sshj](https://github.com/hierynomus/sshj) —— SSH / SFTP
- [Termux terminal-emulator / terminal-view](https://github.com/termux/termux-app) —— 终端仿真与视图
- Jetpack Compose / AndroidX

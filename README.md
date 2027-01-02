# 音笺 · 兼容版（Tunelab MusicTag Legacy）

[音笺](https://github.com/SMGDHHYF/Tunelab-MusicTag) 的**向下兼容分支**：同样的音乐标签编辑与歌词制作能力，用纯 Android Framework（Java + View）实现，**不依赖 AndroidX / Compose / 任何第三方 UI 库**，因此可以一直跑到 Android 5.0 的老机器上。

包名 `com.tunelab.musictag` · minSdk 21（Android 5.0）· compileSdk 35 / targetSdk 37

当前版本 **1.1.8_270219**（versionCode 51）

> 本仓库为开源版本，不含任何第三方音乐平台接口。需要在线补标签 / 歌词 / 封面时，装一个[插件](https://github.com/SMGDHHYF/Tunelab-MusicTag-Plugins)；不装插件时除「检测更新」外不发起任何网络请求。

## 下载

| 分支 | 适用设备 | 下载 |
| --- | --- | --- |
| **兼容版（本仓库）** | Android 5.0 及以上（minSdk 21） | [Releases](https://github.com/SMGDHHYF/Tunelab-MusicTag-Legacy/releases) |
| 主线（Compose + COUI-Kit） | Android 12 及以上（minSdk 31） | [Tunelab-MusicTag Releases](https://github.com/SMGDHHYF/Tunelab-MusicTag/releases) |

安卓 12 及以上建议直接装主线；12 以下只能装本仓库的兼容版。两个分支同一个 `applicationId`，不要装在同一台设备上。

## 与主线的区别

| | 兼容版（本仓库） | 主线 [Tunelab-MusicTag](https://github.com/SMGDHHYF/Tunelab-MusicTag) |
|---|---|---|
| 界面 | 原生 View + 手写 drawable | Jetpack Compose + COUI-Kit |
| 依赖 | 仅 QuickJS（插件运行时） | Compose、COUI-Kit、coroutines、QuickJS |
| minSdk | 21（Android 5.0） | 31（Android 12） |
| 包体积 | 约 1.0 MB | 约 6.1 MB |
| 状态 | 长期维护，功能修复与主线同步 | 主线开发 |

两条线使用**同一个 applicationId**，但签名与版本号各自独立，不要装在同一个设备上互相覆盖。

## 功能

- **标签编辑**：读取 / 写入 MP3（ID3v2）、FLAC（Vorbis Comment）、M4A（iTunes）的标题、歌手、专辑、年份、音轨、封面、内嵌歌词。
- **歌词**：LRC 解析与生成、整句偏移校准、整理空行、简繁互转、导入 / 导出 `.lrc`。
- **逐句 / 逐字时间轴**：`±` 微调、`＋ / ▶` 连续打轴，完成后带回整段歌词。
- **格式转换**：M4A / MP4 / AAC → MP3 或 FLAC，不依赖 ffmpeg，标签与封面一起带过去。
- **音乐库**：默认进「音乐库」，按系统 MediaStore 列出全部歌曲；可点「选择目录」切到逐目录浏览，也可在设置里指定音乐库文件夹。
- **短音频过滤**：设置里可开关「不扫描 60 秒以下音频」，关掉后铃声、提示音也会列出来。
- **插件**：设置 → 插件，导入 ZIP 或粘贴 `catalog.json` 订阅链接；编辑器右上角的搜索图标进「在线匹配」，一键套用标题 / 歌手 / 专辑 / 封面 / 歌词；「搜封面」按钮直接进封面墙页面挑图。脚本跑在 QuickJS 沙箱，只允许 HTTPS，单次 30 秒硬超时。
- **检测更新**：设置 → 检测更新，读 GitHub Releases 的最新版本。
- **深色模式**：跟随系统 / 浅色 / 深色。

## 自己打包

### 用 Android Studio

1. `File → Open` 选择本仓库根目录（有 `settings.gradle` 的那一层）。
2. 首次同步会下载 Gradle 8.9 与 AGP 8.7.3。
3. SDK Manager 安装 **Android 15（API 35）** 平台（targetSdk 37 需要 Android 17 预览平台）。
4. 直接 `Run 'app'`。

### 命令行

```bash
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
```

### 配置你自己的签名

仓库**不包含任何签名文件**。在仓库根目录新建 `keystore.properties`（已在 `.gitignore` 中），格式见 `keystore.properties.example`：

```properties
storeFile=keystore.jks
storePassword=你的密码
keyAlias=你的别名
keyPassword=你的密码
```

没有该文件时构建照常进行，`assembleRelease` 只产出未签名包。

## 工程结构

```
音笺-兼容版/
├── app/
│   ├── build.gradle              编译配置（签名从 keystore.properties 读取）
│   ├── libs/quickjs.jar          插件运行时（QuickJS 的 Java 绑定）
│   ├── src/main/jniLibs/         libquickjs.so（arm64-v8a、armeabi-v7a）
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── res/layout              全部手写 View 布局
│       └── java/com/tunelab/musictag/
│           ├── MainActivity.java   主页：文件浏览 / 歌曲列表
│           ├── EditorActivity.java 标签编辑器
│           ├── LyricActivity.java  LRC 歌词编辑
│           ├── TimelineActivity.java 逐句 / 逐字时间轴
│           ├── Id3Tag / FlacTag / Mp4Tag / OggTag   各格式读写
│           ├── TagIo / TagWriter                     统一读写
│           ├── DeviceAudio / MusicLibrary / StorageBrowser  媒体库与目录扫描
│           ├── Mp4ToMp3 / Mp4ToFlac / FlacEncoder    格式转换
│           ├── LrcUtil / ZhConvert                   歌词解析与简繁转换
│           ├── PluginsActivity                       插件管理（导入 / 订阅 / 启停 / 卸载）
│           ├── plugin/                               插件核心：manifest、安装、QuickJS 执行、宿主 API、检测更新
│           └── Util.java                             主题与通用工具
├── keystore.properties.example
└── LICENSE
```

## 权限

| 权限 | 用途 |
|---|---|
| `INTERNET` | 插件请求与「检测更新」；不装插件就不会用到 |
| `READ_MEDIA_AUDIO` | Android 13+ 列出音乐文件 |
| `READ_EXTERNAL_STORAGE` | Android 12 及以下读取媒体库 |
| `MANAGE_EXTERNAL_STORAGE` | 全盘目录浏览与任意目录写入（可只用音乐库文件夹模式，此时不需要） |

本体不含任何平台接口；联网行为只来自你安装的插件与「检测更新」。

## 免责声明

- 只读写**你自己设备上的本地文件**，不提供任何音乐内容的分发、下载或破解能力。
- 写入标签与格式转换会修改文件，操作前请自行备份；因使用本软件造成的文件损坏、数据丢失，作者不承担责任。

## 许可证

以 **GNU General Public License v3.0** 发布，全文见 [LICENSE](LICENSE)。分发衍生版本时必须同样以 GPL-3.0 开源并保留版权声明。

## 反馈

- Issue：请附机型、Android 版本与复现步骤。
- QQ 群：1138480041

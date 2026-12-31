# 音笺 · 兼容版（Tunelab MusicTag Legacy）

[音笺](https://github.com/SMGDHHYF/Tunelab-MusicTag) 的**向下兼容分支**：同样的音乐标签编辑与歌词制作能力，用纯 Android Framework（Java + View）实现，**不依赖 AndroidX / Compose / 任何第三方 UI 库**，因此可以一直跑到 Android 5.0 的老机器上。

包名 `com.tunelab.musictag` · minSdk 21（Android 5.0）· compileSdk 35 / targetSdk 37

当前版本 **1.1.7_270129**（versionCode 41）

> 本仓库为开源版本，已移除联网匹配模块（不包含任何第三方音乐平台的接口调用）。所有功能完全离线。

## 与主线的区别

| | 兼容版（本仓库） | 主线 [Tunelab-MusicTag](https://github.com/SMGDHHYF/Tunelab-MusicTag) |
|---|---|---|
| 界面 | 原生 View + 手写 drawable | Jetpack Compose + COUI-Kit |
| 依赖 | 零第三方依赖 | Compose、COUI-Kit、coroutines |
| minSdk | 21（Android 5.0） | 31（Android 12） |
| 包体积 | 约 0.3 MB | 约 4.9 MB |
| 状态 | 长期维护，功能修复与主线同步 | 主线开发 |

两条线使用**同一个 applicationId**，但签名与版本号各自独立，不要装在同一个设备上互相覆盖。

## 功能

- **标签编辑**：读取 / 写入 MP3（ID3v2）、FLAC（Vorbis Comment）、M4A（iTunes）的标题、歌手、专辑、年份、音轨、封面、内嵌歌词。
- **歌词**：LRC 解析与生成、整句偏移校准、整理空行、简繁互转、导入 / 导出 `.lrc`。
- **逐句 / 逐字时间轴**：`±` 微调、`＋ / ▶` 连续打轴，完成后带回整段歌词。
- **格式转换**：M4A / MP4 / AAC → MP3 或 FLAC，不依赖 ffmpeg，标签与封面一起带过去。
- **本地音乐库**：系统 MediaStore 列歌、全盘目录浏览、限定音乐库文件夹。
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
│           └── Util.java                             主题与通用工具
├── keystore.properties.example
└── LICENSE
```

## 权限

| 权限 | 用途 |
|---|---|
| `READ_MEDIA_AUDIO` | Android 13+ 列出音乐文件 |
| `READ_EXTERNAL_STORAGE` | Android 12 及以下读取媒体库 |
| `MANAGE_EXTERNAL_STORAGE` | 全盘目录浏览与任意目录写入（可只用音乐库文件夹模式，此时不需要） |

本版本不发起任何网络请求。

## 免责声明

- 只读写**你自己设备上的本地文件**，不提供任何音乐内容的分发、下载或破解能力。
- 写入标签与格式转换会修改文件，操作前请自行备份；因使用本软件造成的文件损坏、数据丢失，作者不承担责任。

## 许可证

以 **GNU General Public License v3.0** 发布，全文见 [LICENSE](LICENSE)。分发衍生版本时必须同样以 GPL-3.0 开源并保留版权声明。

## 反馈

- Issue：请附机型、Android 版本与复现步骤。
- QQ 群：1138480041

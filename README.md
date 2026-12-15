# JdcrMediaPlayer

面向 Android 与 iOS 的 Kotlin Multiplatform 音视频播放器。Android 使用 Media3 1.10.1，iOS 使用 AVPlayer。可单独接入播放核心，或用 Compose Multiplatform 绑定画面。

| 需求 | 入口 |
| --- | --- |
| 播放、队列、进度、倍速、内嵌字幕、续播和输出交接 | [jdcrmediaplayer](jdcrmediaplayer/src/commonMain/kotlin/com/jdcr/jdcrmediaplayer/define/Playback.kt) |
| 共享画面、原生控制条和外挂字幕 | [player-compose](player-compose/src/commonMain/kotlin/com/jdcr/jdcrmediaplayer/ui/PlayerSurface.kt) |
| 列表、默认素材、定格、模拟交接和分片缓存示例 | [Android 示例](app/src/main/java/com/jdcr/jdcrmediaplayer/MainActivity.kt) |

- [架构设计与演进](docs/架构设计与演进.md) 记录旧库使用场景、决策依据、模块边界和资源归属。
- [使用指南](docs/使用指南.md) 包含依赖、示例、迁移差异和平台支持表。
- [维护与验证](docs/维护与验证.md) 包含自动测试、本地发布、排错和真机回归清单。

当前分支为跨平台改造版。旧 ExoPlayer 类型需要迁移并重新编译。两端支持实时音频分片、PCM16 和磁盘缓存。iOS 的网络单文件需要显式缓存，画面定格目前仅支持 Android。设备发现、投屏连接和协议由宿主负责。

[升级与行为变更](docs/升级与行为变更.md) · [自测与覆盖清单](docs/自测与覆盖清单.md)

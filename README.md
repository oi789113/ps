# 轻听 PureStream — 免登录省流后台听 YouTube

> **APK 直接下载**：[PureStream-v1.1.0-debug.apk](https://github.com/oi789113/ps/raw/main/release/PureStream-v1.1.0-debug.apk)

一款轻量、稳定、纯原生的 Android 音频播放应用：**无需登录任何账号**即可搜索 YouTube 视频、本地订阅常听频道、管理本地歌单，并通过实时解析纯音频直链（优先 `M4A`，其次 `WebM/Opus`）实现省电省流量的后台与锁屏听视频。

## 技术栈
- **语言与 UI**：Kotlin 2.0 + Jetpack Compose + Material 3
- **构建与最低系统**：Gradle Kotlin DSL (`build.gradle.kts`)，`minSdk = 26`，`targetSdk = 34`，`compileSdk = 35`
- **解析引擎**：`NewPipeExtractor` (`v0.27.1` via JitPack) + `OkHttp` 自定义 [`DownloaderImpl`](app/src/main/java/com/purestream/app/data/remote/DownloaderImpl.kt) + `desugar_jdk_libs_nio`
- **后台播放引擎**：AndroidX `Media3` (`ExoPlayer` + `MediaSessionService` + `OkHttpDataSource`)
- **本地存储**：AndroidX `Room` + `KSP`
- **图片加载**：`Coil` (`coil-compose`)
- **架构与异步**：MVVM + Kotlin Coroutines + `StateFlow`

## 核心特性
1. **搜索与链接直达二合一（Tab 1）**：
   - 自动识别 `youtube.com/watch?v=...`、`youtu.be/...`、`youtube.com/shorts/...` 直链并直接提取纯音频播放；输入普通关键词则执行搜索。
   - 支持按 **视频 / 频道** 过滤及滚动到底部自动分页加载。
   - 注册系统 `ACTION_SEND` (`text/plain`)，支持从官方 YouTube App 点击「分享」直接唤起本应用后台播放。
2. **免登录本地频道订阅（Tab 2）**：
   - 订阅列表完全保存在本地 Room 数据库。
   - 顶部横向展示已订阅频道头像（点击查看频道视频列表），下方通过 `ChannelExtractor` 受控并发（`Semaphore(3)` 防风控）聚合最新视频动态，支持下拉刷新。
3. **本地歌单与防直链过期队列（Tab 3）**：
   - 支持新建、重命名、删除歌单，添加/移除曲目以及「播放全部」顺序连播。
   - **防过期设计**：Room 数据库仅保存原始 YouTube 网页链接（`videoUrl`），绝不持久化直链音频 URL；每次播放或切歌均实时解析最新音频流，并在当前曲目结束前 25 秒自动内存预解析下一首。
4. **本地播放历史（Tab 4）**：
   - 每次成功解析播放自动去重并置顶，支持点击重播、单条删除与二次确认清空历史。
5. **原生锁屏与后台媒体控制**：
   - 完整支持音频焦点管理（来电/其他音源自动暂停）、耳机拔出自动暂停（`AudioBecomingNoisy`）、锁屏及通知栏播放/暂停、上一首/下一首、快退/快进 15 秒与进度条拖动。
   - 全屏播放器内置 **0.75x ~ 2.0x 倍速切换**、**15 / 30 / 60 分钟定时关闭**、一键订阅作者与收藏歌单。
6. **歌词式同步字幕（VTT / TTML）**：
   - 自动提取视频人工字幕与自动生成字幕轨道（清晰区分如 `English` 与 `English (自动生成)`），支持一键切换语言或关闭字幕。
   - 全屏播放器支持 **视频 / 音频 / 字幕** 三模式一键切换，250ms 实时高亮居中滚动、手动滑动暂停自动滚动 3 秒防误触，以及点击任意字幕行直接跳转进度播放。
7. **“可看可听”高清视频与后台无感省流**：
   - 支持 `1080p / 720p / 480p / 360p` 高清画质选择（默认优先 `720p`），通过 Media3 `MergingMediaSource` 将 `videoOnlyStream`（优先 MP4 H.264 / WebM VP9）与最佳纯音频流实时合并播放。
   - 支持 **横屏沉浸式全屏播放**、**视频底部同步叠字**；切回“纯音频”或锁屏/退后台时自动通过 `TrackSelectionParameters` 动态禁用视频轨，声音零中断且立即停止消耗视频流量。

## 编译构建
```bash
./gradlew assembleDebug
```
生成的 Debug APK 位于：`app/build/outputs/apk/debug/app-debug.apk`。

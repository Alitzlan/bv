# BV 播放稳定性盘查

基线为 Alitzlan/bv 的 `develop` 提交 `1a061745`。本轮覆盖电视与手机共用的点播播放链路、应用启动、日志以及 Android 安装包。下表记录了代码中可触发问题的路径。不同电视的解码驱动、线路质量和视频本身也会影响表现。

## 发现和处理

| 症状 | 触发路径 | 处理方式 |
| --- | --- | --- |
| 网络恢复后一直转圈 | ExoPlayer 进入错误或停止推进的状态，原播放器只对特定损坏码流重试 | `ExoMediaPlayer` 监听传输异常和进度，按音视频各自的地址轮换备用 CDN，必要时重新请求播放地址 |
| 恢复后从头播、自动取消暂停 | 播放准备完成时启动、切换轨道后沿用旧回调 | 应用分别保存用户播放意愿和实际播放状态。恢复沿用进度与倍速，暂停和退出页面不会被异步重试覆盖 |
| 连续切集后残留任务或播放错集 | 切集前未统一停止字幕、预览、弹幕、蒙版和恢复任务 | `VideoPlayerV3ViewModel` 统一管理任务，切集先取消旧任务并清空引用，主线程串行切轨，向播放器交付新流前校验当前数据 |
| 长视频占用持续上升 | 预览整图预下载并缓存、蒙版整集解压、弹幕 XML 构建整棵树 | 按拖动位置取单个图块，按时间段读取蒙版并按帧渲染，弹幕改用 SAX 流式解析。关闭功能或退出时取消任务、释放缓存 |
| 老电视切集时解码失败 | 厂商解码器和画面缓冲仍由上个视频占用 | 每次更换视频源释放前一实例并重新绑定画面，配置解码器回退。第一代 AFTMM 上 4K 或选择 AV1 时优先已有 HEVC 轨道 |
| 界面掉帧和弹幕错位 | 计时任务频繁唤醒、每次刷新扫描字幕、跳转后等待不会再来的播放回调 | 进度更新随界面取消，播放中间隔 200 ms，蒙版按当前帧时间调度。字幕排序后用二分查找，跳转后按播放器状态同步弹幕 |
| 启动网络探测偶发误判 | 最早失败的请求决定结果 | 两个探测取首个有效结果，均失败提示网络问题并每 5 秒重试。保留原地区限制 |
| 日志或问题发至原作 | Firebase 初始化、构建上传、反馈入口及局域网日志接口 | 移除 Crashlytics、Analytics、相关 Gradle 插件和工作流密钥注入，删除 Bug 模板与日志 HTTP 服务。最近日志只在本机查看，更新地址指向本 fork |

原作署名、开源协议、播放服务所需的网络访问和用户的播放历史设置保留。仓库中的 APK 检查脚本检查最终合并的清单、原生库和 DEX。该检查不能证明所有第三方库均无网络活动。

## 播放恢复边界

- 获取初始播放地址每次最多等待 20 秒，网络异常附加 3 次重试。可选资源在主流准备后异步加载。
- Media3 自身加载重试结束后，播放器层最多再尝试 6 次，延迟依次为 1、2、4、8、8、8 秒。设备没有可用网络或用户已暂停时等待，不循环发请求。401、403、404、410、416 触发地址刷新，其他可恢复故障在第 2、5 次也尝试刷新。刷新超时 15 秒，失败仍可使用现有备选地址。
- 有播放意愿且连续 25 秒没有进展时，区分缓冲停滞和播放时钟冻结。解码故障单独最多 2 次，回退 3 秒，第二次重建播放器。连续推进 15 秒才恢复重试额度，避免短暂就绪引发无限重试。
- 最终失败保留手动重试。电视端按播放键或确认键。切集、停止或释放会取消等待中的恢复。

## 内存和兼容性

| 项目 | 限制和取舍 |
| --- | --- |
| Media3 | 按应用最大堆的六分之一设置目标，普通设备 6–32 MiB，低内存设备上限 12 MiB。向前缓冲目标 8–25 秒，不保留回看缓冲。这是分配目标，进程总内存还包括解码器、图形和界面等 |
| 弹幕 | 缓存池按堆的十六分之一设为 4–12 MiB，最多保留 12,000 条，单条最多 512 字符，XML 文本累计上限 2,097,152 字符 |
| 蒙版 | 单集临时文件最多 64 MiB，按索引读取当前段，压缩段最多 2 MiB，展开最多 5 MiB。任务结束时删除，进程意外退出的残留文件在下次首次使用前清理 |
| 预览与字幕 | 预览索引最多 128 KiB，单张压缩图和字幕文件各最多 2 MiB。仅解码所需区域。超限或损坏时该项可能缺失，主视频可继续 |

兼容基线按[第一代 Fire TV Stick 4K 的设备规格](https://developer.amazon.com/docs/device-specs/device-specifications-fire-tv-streaming-media-player?v=ftvstick4k)选取，覆盖 Fire OS 6 对应的 API 25 和 32 位 ARM 应用。保持 `minSdk 23`、`compileSdk 36` 和 `targetSdk 36`，保留 `armeabi-v7a` 原生库和电视入口，支持从普通启动器进入电视界面。

依赖版本见 `gradle/*.versions.toml`。本轮更新包括 Media3 1.11.2、Compose 1.11.4、TV Material 1.1.0、Ktor 3.5.4、gRPC 1.86.0、Kotlin 2.3.21、AGP 8.13.2。Ktor 3.6.3 引入的 OkHttp 在本项目的 AAR 元数据检查中要求 compileSdk 37，因此暂留 3.5.4。没有强制跨代迁移 AGP、Coil 或提高系统最低版本。

## 复现和回归

使用 JDK 21、Android SDK 36 和已初始化的 `libs` 子模块。在仓库根目录下运行以下命令。Windows 可把 `./gradlew` 换成 `.\gradlew.bat`。打包检查需要 Android SDK Build Tools 中的 `aapt`，也可通过 `--aapt` 传入路径。

```sh
git submodule update --init --recursive
./gradlew :bili-api:test --tests '*PlaybackAssetsTest' :player:core:testDebugUnitTest
./gradlew :app:assembleDefaultDebug :app:assembleLiteDebug :player:core:assembleDebugAndroidTest
python3 scripts/verify_tv_apk.py app/build/outputs/apk/*/debug/*.apk
```

选择一台专用的测试机或模拟器，设置 `ANDROID_SERIAL` 指向该设备。以下测试通过回环 HTTP 服务播放自生成的 24 秒无声测试片段，无需登录。最后一条播放命令可调整换集次数和持续时间。

```sh
adb install -r -t player/core/build/outputs/apk/androidTest/debug/core-debug-androidTest.apk
adb shell am instrument -w dev.aaa1115910.bv.player.core.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -e class 'dev.aaa1115910.bv.player.impl.exo.PlaybackIntegrationTest#episodeChurnAndContinuousPlayback' -e episodes 30 -e soakSeconds 300 dev.aaa1115910.bv.player.core.test/androidx.test.runner.AndroidJUnitRunner
adb logcat -d -s BVPlaybackTest:I
```

## 本轮验证记录

调试包 `0.3.0.r929.d4bd847f.debug` 来自本地构建提交，源码树 `8467a4d54f03cf565d57f2d3ab7fe304c25b6726` 已与 GitHub 上的 [90620408](https://github.com/Alitzlan/bv/commit/906204089f56f7e5cfaeb0a84d70d0b16c909a5b) 比对一致。版本号包含本地 Git 历史计数，重新从 GitHub 构建时会变化。

安装包 SHA-256 为 `4cfa1f172532a3a7c32e5943ca44988628d7a36486a46313bf2dece19e1f23e1`。包名是 `dev.aaa1115910.bv.debug`，与正式版分开安装，使用调试签名。

- JVM 离线测试 12 项通过。6 项覆盖重试、模拟 12 小时反复中断、出错预算和缓冲策略，另 6 项使用项目自带蒙版样本、合成弹幕和本地 HTTP 服务检查解析、损坏输入及分块下载。
- Android TV 7.1 API 25、x86、配置内存 1,536 MiB、分辨率 1280×720。Media3 的 4 项设备测试通过。主地址返回 HTTP 503 后切换备用地址，响应体传输中途断开后再次请求，播放超过 14 秒并有输出帧。另覆盖 HTTP 403 后刷新、模拟网络异常时暂停并保持倍速、切集和释放时取消任务。
- 独立运行 30 次切源，然后继续循环解码 5 分钟。切源第 1 和第 30 次的 PSS 分别为 34,142 和 34,119 KiB。连续阶段 60 次采样均有新帧，末次读到 1,497 帧。PSS 范围 32.90–34.61 MiB，首分钟均值 33.36 MiB，末分钟均值 34.07 MiB。Java 已用堆范围 3.58–5.64 MiB。详见[逐次采样](playback-memory.csv)，episode 记录累计换源次数，frames 记录每 5 秒读到的输出帧计数。
- Default 和 Lite 两个调试包均通过 v1/v2 签名、电视入口、可选触摸屏、32 位 ARM ELF 文件和上报残留检查。当前项目两个变体未包含不同的 VLC 库，本次调试产物的 SHA-256 相同。
- 在加入最后一项电视详情页错误提示与重试按钮前，Default Release 已通过 R8 压缩、发布构建的 lintVital 和安装包检查。最终版改动使用 Debug 构建复验。
- 完整应用从 MAIN/LAUNCHER 正确进入 TV MainActivity 并加载首页推荐。未登录访问测试视频详情时，服务端返回 `request was banned`。应用显示中文说明和可聚焦按钮。遥控器按一次确认，日志中的详情查询由 1 次变为 2 次，没有发生崩溃。第二次仍被服务端拒绝，未验证这条线上视频的端到端播放。
- 手机端首集查询移到 ViewModel 生命周期内，查询失败可重复获取详情。未在实体手机上进行旋转测试。

### 还需在硬件上确认的项目

上述采样覆盖 Media3 播放器进程，使用 96×54 的合成视频和本地服务器，不包含完整首页、4K 硬件解码、音轨或弹幕叠加。模拟 12 小时的测试只推进重试策略的虚拟时间。短测不能排除数小时后才出现的泄漏或厂商驱动问题。

建议 Fire TV 真机复测时记录具体型号、Fire OS 版本、清晰度、编码和倍速。分别播放长时间的 1080p AVC 和 4K HEVC，开关弹幕与蒙版、反复拖动和换集，至少每 10 分钟采集一次 `adb shell dumpsys meminfo dev.aaa1115910.bv.debug`。断开 Wi-Fi 后在 10 秒和 90 秒两种间隔恢复，检查自动续播进度、暂停保持、音画同步和遥控器重试。退出播放后重复进入，比较稳定期的 PSS、原生堆及图形占用，有持续增长时保留时间点与本地日志。

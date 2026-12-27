# Fire TV 列表滚动、内存与弹幕

## 版本与设置

- 首次使用和没有保存过 API 选项的安装默认选择 App。电视与手机共用设置。已保存的 Web 和 App 选项仍然有效。App 推荐流只读取首页需要的数据，跳过广告、无标题和无效编号的卡片。
- 在推荐、热门、动态和分区中，四张卡片组成普通的一行，交给外层纵向列表回收。卡片焦点保留边框和轻微放大，标题无需逐帧移动。封面按显示密度选择 288、400 或 640 像素宽的资源。
- 推荐与热门只在对应标签页显示时加载。分页观察接近末尾的行数，离底部还有三行时预取。每个列表同时最多发起一个分页操作，取消、失败后也会解除加载状态。
- 搜索图标和封面共用 Coil。强引用缓存上限是应用最大堆的八分之一，范围 6–24 MiB。系统标记为低内存的设备上限 12 MiB。位图解码并发数分别为 2 和 1。进程的总内存还包括代码、界面、在屏图片及播放器等。

## 构建

使用 JDK 21 和 Android SDK 36。优化包使用 R8 和 release 依赖，关闭可调试标志，保留调试版的包名和本机调试证书。只要沿用相同的证书和合适的版本号，即可覆盖本机签名的调试包。GitHub Actions 的临时调试证书可能不同。正式签名版的包名和构建流程没有变化。

```sh
./gradlew :bili-api:test --tests '*FeedTest' --tests '*PlaybackAssetsTest' :player:core:testDebugUnitTest
./gradlew :app:assembleDefaultOptimized
python3 scripts/verify_tv_apk.py app/build/outputs/apk/default/optimized/*.apk
```

## 复测

在测试设备上启动 BV，等待首页推荐卡片出现，焦点放在顶部的“推荐”。保持显示模式、网络、按键和设备不变。运行期间不要在设备上做其他操作。将下面的 SERIAL 和 BUILD 换为设备的 ADB 序列号与版本标签。

```sh
python3 scripts/measure_tv_scroll.py SERIAL BUILD > scroll.csv
```

每轮向下 12 次再向上 12 次，两方向分别重置并采集 Android gfxinfo 计数。每次按键命令结束后额外等待 200 毫秒，每个方向最后一键结束后再等 900 毫秒，随后采集帧统计和进程内存。轮间等待约 3 秒。脚本只输出性能数字、方向和版本标签。

“卡顿帧比例”是同组各段 Janky frames 之和除以 Total frames rendered 之和。P95 是单段帧耗时的第 95 百分位。内存是每段结束后采样的进程 PSS，包含共享映射按比例分摊的内存，不是 Java 堆大小或播放时的峰值。

## Fire TV 实测结果

设备报告型号 AFTR，Android API 28，32 位 ARM，界面输出为 1920×1080。同一设备依次测量 r929 调试包、r931 和 r933 优化包。在未清除应用数据的情况下覆盖安装。完整的[分段数据](tv-scroll.csv)保留了每一轮和两个滚动方向的差异。

| 推荐页指标 | r929 | r931 | r933 |
| --- | ---: | ---: | ---: |
| 首次向下滚动 P95 | 150 ms | 57 ms | 38 ms |
| 首次向上滚动 P95 | 69 ms | 23 ms | 22 ms |
| 后两轮各段 P95 范围 | 53–57 ms | 15–21 ms | 14–20 ms |
| 三轮卡顿帧占比 | 352 / 1,787，19.70% | 423 / 2,238，18.90% | 458 / 2,259，20.27% |
| 第一轮卡顿帧占比 | 31.83% | 38.72% | 42.55% |
| 后两轮卡顿帧占比 | 15.15% | 9.54% | 9.31% |
| 直方图中标为超过 50 ms 的帧 | 138，约 7.72% | 20，约 0.89% | 8，约 0.35% |
| 6 次滚动后平均进程 PSS | 280.54 MiB | 150.85 MiB | 153.20 MiB |
| 代码映射均值 | 149.88 MiB | 22.26 MiB | 37.97 MiB |
| Java 堆均值 | 19.16 MiB | 12.38 MiB | 12.60 MiB |
| 原生堆均值 | 43.64 MiB | 38.75 MiB | 41.25 MiB |
| 图形内存均值 | 34.64 MiB | 42.01 MiB | 35.37 MiB |

r933 首轮往返仍有较多短卡顿，卡顿帧占比从 r929 的 31.83% 上升到 42.55%，三轮合计也略有上升。后两轮卡顿帧占比从 15.15% 降到 9.31%，两轮各段 P95 均在 20 毫秒以内。Android 的卡顿判定还会计入短帧，直方图区间按系统提供的毫秒标签统计。新版总帧数更多，需结合帧耗时和比例阅读。平均进程 PSS 相比 r929 降低约 45%，主要来自代码映射缩小。

本次是三个完整安装包的对照。推荐内容、网络与缓存状态可能不同，代码优化、构建类型和默认接口同时发生变化，无法分离各自贡献。上述数字只描述首页，不能外推到所有页面、其他设备或 4K 长时间播放。

## 电视弹幕与播放

r933 在 r931 的基础上改动了焦点请求和弹幕。长按确认键打开菜单时，焦点请求和失败后的重试都回到主线程，避免 Compose 同时从两个线程访问界面状态。

电视播放使用视频时钟直接绘制文字，手机仍使用 AkDanmaku。弹幕下载后在后台排序，按秒去重，每秒最多保留 5 条滚动、2 条顶部和 2 条底部弹幕，跳过超过 120 个 UTF-16 单元的文本和特殊脚本。按显示区域和字号分配最多 12 行，当所有行都被占用时跳过新来的弹幕。滚动时每次绘制后至少等待 30 毫秒再请求刷新，视频解码帧率不受这个刷新间隔限制。暂停、关闭或弹幕播完后停止定时刷新。跳转时用二分查找定位到最近 6 秒。选择防遮挡时，两次遮罩检查的间隔至少为 80 毫秒。

### Fire TV 上的独立播放测试

测试包在本地回环服务器提供两条合成媒体轨，视频为 852×480 H.264 每秒 25 帧，音频为双声道 AAC 静音。用 SurfaceView 播放，生成 12,000 条时间戳密集的输入，先测关闭弹幕，再绑定新版绘制组件。下表为相邻采样点的 Media3 解码器计数差，以及各段结束时的独立测试进程 PSS。

| 状态 | 播放进度 | 输出帧 | 丢帧 | 弹幕绘制 | PSS |
| --- | --- | ---: | ---: | ---: | ---: |
| 关闭 | 1.168–8.134 秒 | 175 | 0 | 0 | 170100 KiB |
| 开启 | 8.134–15.149 秒 | 175 | 0 | 182 | 173719 KiB |

开启后的样本高 3619 KiB，约 3.53 MiB。暂停后等待界面稳定，再观察 500 毫秒，弹幕绘制次数没有增加。该测试固定顺序、单次采样，输入列表事先已创建。PSS 会包含其他运行时分配，不能将差值全部归因于弹幕。测试覆盖新版开关对比，没有测旧引擎、真实 CDN、遮罩、4K 或长时间播放，解码器计数也不等于屏幕合成帧率。

在专用测试设备上可用下列命令复测。ANDROID_SERIAL 应指向测试设备。测试应用使用独立包名，属于可调试的 Android 测试程序，Android 9 可能显示 API 兼容性警告。先确认没有同名应用，最后一条命令只移除测试程序。

```sh
./gradlew :player:core:assembleDebugAndroidTest
adb install -t player/core/build/outputs/apk/androidTest/debug/core-debug-androidTest.apk
adb shell am instrument -w -e class 'dev.aaa1115910.bv.player.impl.exo.PlaybackIntegrationTest#surfacePlaybackWithAndWithoutDenseTvComments' dev.aaa1115910.bv.player.core.test/androidx.test.runner.AndroidJUnitRunner
adb logcat -d -s BVPlaybackTest:I
adb uninstall dev.aaa1115910.bv.player.core.test
```

### 兼容性提示

Fire TV 上运行独立调试测试包时曾看到 “Detected problems with API compatibility”。[Android 9 的 Activity 实现](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-9.0.0_r1/core/java/android/app/Activity.java) 在可调试应用使用非 SDK 接口时会显示该对话框。设备上没有开启强制显示警告的属性。警告消失后测试包启动时的日志已不完整，无法定位触发那次弹窗的具体调用。

r933 本体的启动日志另有 `android.view.RenderNode` 灰名单记录。核对打包的 Compose UI Graphics 1.11.4，`GraphicsLayerV23` 在旧系统上调用了这些方法，`AndroidGraphicsContext` 也提供 `GraphicsViewLayer` 回退路径。r933 未开启调试，实测冷启动打开推荐页，未发现兼容性对话框。测试未改动系统的非 SDK 接口限制。

### Android TV 模拟器

API 25 x86 模拟器上 6 项仪器测试通过。主机同时执行 R8 构建时，软件模拟器的开弹幕区间丢了 89 帧，关弹幕区间丢了 10 帧。构建完成后单独复测，两个区间都是 0 丢帧。主机负载对这组模拟器结果影响很大。r933 在模拟器上通过 App 接口播放公开视频，加载 570 条弹幕，约 45 秒后手动暂停。期间长按确认键打开了设置菜单，没有再出现焦点请求崩溃。较早版本曾在其他网络视频上发生缓冲停滞，由于视频源和网络条件不同，无法据此确认弹幕是唯一原因。

# 表冠入口回归与手表验收

## 自动回归

在项目根目录使用 JDK 17 和 Android SDK 34。普通单测不需要 Android 设备。后两条命令分别临时加载 Robolectric 4.12.2，首次运行需联网取得测试依赖与 Android 运行库。已有对应的预装运行库时可设置环境变量 `ROBOLECTRIC_SDK_DIR`。

```bash
bash gradlew :app:assembleDebug :app:testStandardDebugUnitTest
bash gradlew -I scripts/crown/entry.gradle :app:testStandardDebugUnitTest --tests '*CrownEntryTest*'
bash gradlew -I scripts/video-batch/entry.gradle :app:testStandardDebugUnitTest --tests '*BatchEntryTest*'
```

- `CrownMotionTest` 核对输入来源、升级读档、速度与倍率、静默清理、步进和震动节流。
- `CrownEntryTest` 在 API 19、27、30、34 的 Robolectric 环境向实际 Activity 或对话框分发合成的 `ACTION_SCROLL`，记录滚动回调、加载次数、视口位置、触感请求、设置存档和音量。各场景的版本见测试上的 `@Config`。播放器测试只挂载画面与卡片，短视频加载离线空卡片，不启动解码器。
- `OfflineCrownFeed` 只替换动态数据源。真实动态页先请求游标 0，滚到底后请求 42。第二页阻塞期间继续旋转，随后返回末页，再转到底。整个过程只能请求这两次。无须账号或网络。
- 失焦和锁屏用例在静默清理时间内恢复输入，检查半格不会累加。聚焦菜单通过实际行坐标验证居中与反向。歌词页检查持续翻看时重新计时、两秒后恢复、触边不打断跟行。
- `BatchEntryTest` 验证多选弹窗退出后继续操作原列表。表冠向导分别验证 180dp 严格 M3 圆屏和常规矩形布局，检查试滚读数、换输入源、重试、取消、应用和旧版缩放方向。布局和请求数据无法量出物理马达强度或表盘裁边。
- #943 和 #953 的回归用例区分 OWW211 内置轮、OWW251 不明滚轮、明确命名的内置表冠和外接鼠标。即使外设名带有表冠标记，已知外接的鼠标式输入仍交给系统。模拟的设备名与幅度用于验证分支，不代表实机每格上报的值。
- #958 在 API 34 模拟小米 `axolotlte`，从旧预设和已关闭的表冠视频缩放设置启动。先转冠检查画面不变，开启后验证缩放，关闭后通过实际播放器窗口送入双指手势，再检查表冠不会改动手动倍率。
- 方向基于 Android 的 [旋转输入](https://developer.android.com/training/wearables/compose/rotary-input) 与 [垂直滚动因子](https://developer.android.com/reference/android/view/ViewConfiguration#getScaledVerticalScrollFactor())。系统没有统一的每圈像素数，试滚显示目标实际移动的像素。应使用同一台表的系统列表校准。

本轮在 API 30 和 34 的 240dp、mdpi 环境模拟 OWW211 内置轮。对相同的 `SOURCE_MOUSE`（`0x2002`）和 `AXIS_VSCROLL=-1`，通用灵敏度 25% 与 100% 分别移动 11 px 与 45 px，外接鼠标进入系统处理一次。这里只比较同一环境下的位移比例，不能把像素数当成其他设备的固定标定值。

有 adb 测试设备时，可安装 Standard Debug 和测试包并运行以下离线用例。先唤醒并解锁设备，处理系统的首次全屏操作提示。若报告窗口失焦，使用 `adb shell dumpsys window` 核对 `mCurrentFocus`。测试只覆盖用到的设置，结束后恢复。

```bash
bash gradlew :app:installStandardDebug :app:installStandardDebugAndroidTest
adb shell am instrument -w -e class com.RobinNotBad.BiliClient.uitest.RotaryPagingDeviceTest,com.RobinNotBad.BiliClient.uitest.CommentRotaryReadingDeviceTest,com.RobinNotBad.BiliClient.uitest.ImageRotaryPivotDeviceTest com.RobinNotBad.BiliClient.test/androidx.test.runner.AndroidJUnitRunner
```

本轮在 Android 8.0 API 26 的 x86 模拟器（320 × 320，240 dpi）分次验证了两项分页、两项图片缩放和一项评论往复测试。Android Wear 镜像的系统服务无响应，未在该镜像完成测试。以上输入均为合成事件。

## 真机验收单

本轮实现以 `00b0a96a` 的 26.12.29 Standard Debug 包为准，设备测试请用同一分支最新测试包。记录提交号、表款、销售地区、系统版本、屏形与选用方案。提前准备一张本地图片和一段可播放的视频。动态和部分评论需要登录及网络。约 12 分钟，不必执行任何账号写操作。

| 编号 | 怎么做 | 应该看到 | 已知限制 | 时间与判据 |
| --- | --- | --- | --- | --- |
| 1 | 先转动系统设置列表，再打开「手表操作 → 表冠与输入」。选自动识别，试滚、慢转三次、快转、重试，最后应用 | 方向与系统一致，采样进度、重试和下一步可读。关闭未确认的试滚不会改方案 | 驱动可能合并刻度，像素数随设备变化 | 2 分钟，AI 半自动。比较状态和存档，人工判断手感 |
| 2 | 在 OWW211 的通用列表用同一方向慢转，分别设 25 和 100。再接蓝牙鼠标。海外 Wear OS 和其他品牌记录实际来源 | 内置表冠的滚动距离随倍率改变，鼠标保留原生行为 | API 29 以下无公开外接标识，设备身份不明时保留触摸和系统路径 | 2 分钟，AI 半自动。用 `adb shell dumpsys input` 核对设备来源，人工分辨外设 |
| 3 | 进入视频详情的长短混排评论，连续向下、立即向上、放手，切换标签并开关菜单 | 不反跳、不自己滚、焦点和阅读位置稳定，文字输入不被打断 | 网络刷新导致内容实际改变时位置可能变化 | 2 分钟，AI 半自动。窗口回归验证位移方向，人工判断跟手性 |
| 4 | 用品牌预设转到动态列表末尾，加载中继续转动。再到确实没有下一页的位置 | 正常接续一次，结束后不反复加载，触边反馈不会连震 | 网络失败和服务端无更多数据需分开判断 | 2 分钟，AI 半自动。核对加载状态，人工判断震感 |
| 5 | 在圆屏和方屏切换严格 M3、常规主题，检查聚焦菜单、校准窗和可滚弹窗。边转边触摸，再熄屏唤醒 | 一格一项，位置提示不重叠。弹窗不带动背景，控件不被切掉。唤醒后无残留动作 | 震动还受系统触感设置影响 | 2 分钟，AI 判不了。需要看实际表盘边缘和触感 |
| 6 | 对已平移图片、播放视频开启缩放与反向。打开卡片、锁定画面，切换短视频与详情 | 缩放方向可反转，锁定及卡片不会误缩放。切换只作用于当前页 | 视频还需打开播放器手势缩放 | 1 分钟，AI 半自动。核对倍率，人工判断画面中心与切换速度 |
| 7 | 低音量下进入听歌主屏、队列和歌词。再关调音与震动开关，尝试触摸操作 | 只有主屏调音，列表到头也不改音量。翻看歌词时暂停跟行，停止两秒后恢复。关闭后仍能点按与滑动 | 系统可能限制音量变化。请勿在高音量下戴耳机测试 | 1 分钟，AI 半自动。核对音量档，人工判断震动与歌词跟随 |

测试只针对 Android APK。没有标准编码器时先核对 [MotionEvent](https://developer.android.com/reference/android/view/MotionEvent) 的来源和轴，以及 [InputDevice.isExternal](https://developer.android.com/reference/android/view/InputDevice#isExternal())。记录输入设备名称、是否外接、单格幅度、与系统列表的方向对照，避免采集与测试无关的输入。不能从上述用例推断未验证的新型号映射、按键映射或非 Android 系统行为。

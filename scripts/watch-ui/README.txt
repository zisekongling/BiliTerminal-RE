手表 UI 测试第 1–2 批（仅测试，不修改产品界面）
基线：BiliTerminal-RE 公共 main b8d7219816a8a9cddb54ca29f4daeb8d5b761fd6。

1. Android 真实 View 测试
- 下载页：用长中文标题检查顶栏尺寸、裁切、标题与时钟重叠；如果页面当时有右侧操作，再检查它。
  检查同机同倍率开关适配时的时钟字号、字号倍率变化，以及真实下载多选操作栏。
- 缓存页：写入一个独立的离线测试缓存条目，使用真实列表/卡片/底栏。正常展开的底栏允许
  使用“更多”收纳次要项，不强行把所有按钮放一行。测量列表能否展示至少一张完整卡片、
  卡片是否被栏位覆盖、可见底栏按钮的点击中心与文字是否落在有效区域。
  测试不会播放或删除任何真实缓存。请用未登录、无个人缓存的 Debug 测试设备。
- 每组应用字号 0.5× / 1.0× / 2.0×；真实圆屏同机跑适配开、关，方屏跑关。
  圆屏关闭只对窗口矩形做几何断言，截图留作对照，不把未适配状态按圆屏合格认证。
- 矩阵：圆屏和方屏各安排 180dp、199/200dp、299/300dp。相同 dp 至少用两种 DPI，
  例如 233dp @160 与 @320；重点真机 466×466px @320dpi（名义约 233dp）。
  它的尺寸、系统密度以及资源宽度分别验证。不要把模拟器结果写成真机结果。
  另用系统默认字号和真实设备支持的系统大字各运行一轮，分目录保存；这批不更改系统设置。
  140/160dp 的恢复页面档位、首页/播放器、活跃下载的弧形进度、灵动岛不在这批覆盖。
- 需要测试设备先解锁且应用未配置自定义 DPI、顶部高度或自定义外观。硬件形状判断
  在 API 23+ 校验；老 Android 的设备形状需要外部核实。Android 4.4 仪器包未跑。

用法（标准 Debug，示例为 466×466/320dpi 的圆表，设备配置不会被脚本改动）：
  ./gradlew :app:installStandardDebug :app:installStandardDebugAndroidTest
  adb shell pm list instrumentation
  adb shell wm size
  adb shell wm density
  adb shell am instrument -w -r -e class com.RobinNotBad.BiliClient.uitest.WatchBarsTest     -e cleanTestDevice yes -e watchShape round -e watchWidthDp 233 -e watchDpi 320     -e watchWidthPx 466 com.RobinNotBad.BiliClient.test/androidx.test.runner.AndroidJUnitRunner
  adb logcat -d -s WatchBarsTest:I
  adb exec-out run-as com.RobinNotBad.BiliClient cat files/watch-ui/cache-expanded-round-233dp-320dpi-round-true-font-1.0.png > cache-round.png

可选 -e watchResourceWidthDp N：用在验证 w199/200/299/300 等资源切档时；
日志会报告实际 app resourceWidthDp，不要用面板 px 代替。
屏幕形状/尺寸错误、离线卡片没有加载、截图保存失败属于配置/运行错误，不算产品断言失败。
PNG 只是现场证据，不自动生成作为 golden 的参考答案。

2. 静态布局字号门禁（Python 3.10+）
  python scripts/watch-ui/font_gate.py --baseline-ref b8d7219816a8a9cddb54ca29f4daeb8d5b761fd6
  python -m unittest discover -s scripts/watch-ui -v

逐 XML 元素比较仓库可信基线，旧硬编码不会全量炸红；新增和替换为另一硬编码会失败。
覆盖 layout XML 的 textSize 与 autoSize 数值，不扫描 Kotlin/Java 和 styles.xml。
自动字号有真需求时迁到语义资源，不应删除测试或改基线让 PR 变绿。

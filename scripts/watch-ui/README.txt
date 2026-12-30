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
  adb shell am instrument -w -r -e class com.RobinNotBad.BiliClient.uitest.WatchBarsTest#downloadBars     -e cleanTestDevice yes -e watchShape round -e watchWidthDp 233 -e watchDpi 320     -e watchWidthPx 466 com.RobinNotBad.BiliClient.test/androidx.test.runner.AndroidJUnitRunner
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

3. 按机型统计挑选的矩阵（第 3 批）
- 真正的 JVM 单测 WatchDeviceInsetsTest 用矩阵调用现有 RoundInsets，验证不同屏宽/屏高的
  左右及上下留白、圆屏额外底部留白和内接区域；不声称 JVM 测到了实际布局或字体。
  ./gradlew :app:testStandardDebugUnitTest --tests '*WatchDeviceInsetsTest'
- profiles 文件：app/src/test/resources/watch-ui/device-profiles.tsv。先跑 466×466/320、
  378×496/320、372×430/320，再跑 402×476/320、480×480/320、320×360/240；
  466×466 另设 240/360 dpi，同 233dp 下则比较 233×233/160 和 466×466/320。
  方形包括正方和竖长方，不能拿同一分辨率的圆 AVD 代替非圆 AVD。
- physical_ppi 是公开物理规格，density_dpi 是 Android 逻辑密度。除 466×466/320 的
  用户实报，sweep 均为人选模拟档，不能标成型号的默认逻辑密度。真机读 adb shell wm size
  和 adb shell wm density，再核实资源宽度和形状；API <23 要外部核实形状。资源 dp 可以与整屏 dp 不同。
- 高占比但原表缺项的补查：Xiaomi Watch 5 两版本归为 480×480 圆屏（小米规格表）；
  一加 Watch 2 国行 OPWW234 的面板可参考一加 Watch 2 官方系列规格（圆屏 466×466、326 PPI，
  https://www.oneplus.com/uk/oneplus-watch-2/specs），归入 466 圆屏，不拿 326 当逻辑 DPI。
  小天才 Z7/Z8 和 D3 按开放平台明确列出的尺寸入矩阵，不外推给 Z8A、Z9_SN 或 Z10。
  TicWatch Pro 3 GPS 按厂商文档补 454×454 圆屏。
- CD_Watch_A 公开故障报告的一条 BiDeZhi 构建名带 410×502；这只能支持加压力档，
  不能证明整组分辨率/形状。BW WATCH ULTRA、FRM_Watch 和 A6-A66 等存在型号/固件重名，
  不按 SoC、设备代号或营销名硬配规格，也不把内嵌像素数当真机验证。优先用已去标识的
  实机 wm size、wm density 和 isScreenRound 验证。矩阵不包含原始统计表或设备数。
- 运行此批设备测试（提前装好标准 Debug 和 AndroidTest，测试机保持干净）：
  python scripts/watch-ui/run_profile.py --list
  python scripts/watch-ui/run_profile.py --serial emulator-5554 --profile square-378x496-320 --clean-device
  脚本只读取生效的 wm 配置，不替你改分辨率、DPI、系统字号或卸载应用；
  instrumentation 再验 px 宽/高、宽 dp、逻辑 DPI，以及 API 23+ 的形状。
  返回 0 才表示该组通过，1 是布局断言红灯，2 是配置错误或未完成。不把“跑了 0 条”当通过。
- 240×240 档的 Android 4.4 真机仍需单独验收；新系统模拟相同像素不等于覆盖旧系统。

4. 原 GitHub Actions 配置和全量机型核对
- 手表 UI 回归已移出 CI/CD。scripts/watch-ui/watch-ui.yml 仅存档，PR、推送和手动触发均不再运行它。
  本地设备测试见第 1、3 节。以下是原工作流的执行方式：构建一次测试包；
  圆屏/方屏 job 的每个公开分辨率和逻辑 DPI 档都跑实际 Android View，应用字号 0.5×/1×/2×，
  系统默认字和 1.30× 两轮。shape、像素、密度、字号错，或只运行 0 条，均不算通过。
  每档独立留日志，遇到断言失败不停止后面的档。CI 红灯不是动 UI 的许可。
- 新增收藏夹场景：实际收藏夹页面加载 12 张离线视频卡，复现「默认收藏夹、分享、时钟、标题」；
  断言顶栏文字不互遮，展开和滚动定位后至少有一张完整视频卡。允许长标题/大字合理省略，
  不因滚动途中的普通边缘半卡误报。离线夹具只走已有 View 生产绑定，不访问真实账号、收藏夹或分享。
- 机型统计属于私密输入，不提交到公开仓库。原工作流只在受信任的 main 执行全表核对，使用
  watch-fleet-private 环境（部署分支仅限 main）下的 Secret WATCH_FLEET_CATALOG。
  不要使用 pull_request_target，不要把原始表、含机型的逐行对照或密钥粘进 PR、日志或 Actions artifact。
  生成（全部从仓库外取输入/写输出）：
    python3 scripts/watch-ui/fleet.py import /private/device-stats.csv \
      --secret-file /private/fleet.ci-secret --review /private/fleet-review.csv
  可传 --supplements 指向带 brand,model,shape,width_px,height_px 的规格补表。
  真实配置另传 --measured，表头 row,shape,width_px,height_px,density_dpi,api：row 为原表数据行
  （表头之后从 1 开始），shape=round/square；用实机 wm size、wm density、API 和屏形确认。
  同一行可以登记多个固件配置。厂商 PPI 与猜测、模拟器试跑密度不能填到实测列。
- 每行都参与覆盖核对，可以复用参数相同的模拟运行；机型表缺项、无对应 Android API / UI 档、
  仪器结果缺失和任一字号的断言失败，都会阻止全量通过。公开 AVD 目前实际运行 API 34，
  其它 API 不外推；要验证老系统需提供相应系统映像和同样可追溯的仪器结果。模拟只证明可复现的
  显示条件，不证明厂商 ROM、触控死区或实机帧率；真实机验证仍应单列。

5. 逐页面而非逐布局取样
- page-roster.json 从生产 XML、运行时底栏调用和实际宿主审查得到。共享布局不等于共享测试；
  例如缓存页、缓存文件夹列表、夹内页各自有独立仪器用例。测试用例按页面单独计入设备报告。
- 仪器 start、忽略、找不到测试、未返回终态、测试环境异常都不算通过；界面断言失败单独标识，
  不能因一个宿主的断言盖掉别的宿主。用 python scripts/watch-ui/page_inventory.py check --require-complete 检查页面清单漂移和覆盖缺口。
- 移除按 34dp/76px 的一刀切高度失败规则。日志继续记录可用高度和底栏占位；验证的是已定位的
  内容里是否能完整显示所选卡片、是否被操作栏遮住。允许正常滚动裁边、页面安全区、合法空态、
  有意换行的状态说明和可以实际点开的“更多”。播放器/设置的控制条不套用视频卡片规则。
- 原工作流按屏形分片；每个配置、每个系统字号都选择清单中全部已实现的方法并逐条取 JUnit
  终态。清单记的是已写的具体状态，不代表同一页面所有业务路径都已测。
- 每个页面独立启动并限时。夹具挂起时清理本次模拟器里的测试进程，再跑下一个页面；挂起不等于 UI 断言。

6. 短视频
- 正式源码的新版播放器总闸当前关闭。默认矩阵运行真实短视频旧版：加载合成素材并收到播放器首帧后，
  核对标题、播放器操作及进度条，并走轻点收起和再展开。不依赖真实推荐或账号。
- 新版实验另建临时 Git 工作树，仅该副本打开实验总闸；只构建 Debug 与 AndroidTest，
  在 466×466 圆屏和 378×496 长方屏做独立冒烟。实验结果不替代正式矩阵；不修改、发版或合并总闸配置。
- 两套用例在 Fragment 建视图之前装入内存短视频源；合成条目没有可上报的真实 ID，API 网络客户端在本用例拒绝联网。
  没有首帧或装错新版/旧版测试包算未运行到断言；不把空壳当 UI 通过。

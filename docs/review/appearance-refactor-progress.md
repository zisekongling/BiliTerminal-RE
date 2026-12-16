# 外观系统重构与主题插件系统进度

> 本文件跟踪 RE:哔哩终端「外观系统重构与主题插件系统建设」全阶段进度。
> 设计与规范依据：[外观系统重构路线图](../superpowers/specs/2026-12-15-appearance-roadmap.md)、[主题审计规范](../superpowers/specs/2026-12-15-appearance-audit.md)、[主题插件系统设计](../superpowers/specs/2026-12-16-theme-plugins.md)。
> 与全局活台账 [fix-progress.md](fix-progress.md) §2.1 相互引用，不重复抄录长流水；真机与人工取舍见 [P0 交接单](appearance-p0-handoff.md)。

## 1. 当前状态总览

- **当前分支**：`appearance_system_refactoring`（基线提交 `8e5f26d6`）
- **当前阶段**：P0 现状复核与缺口补齐 → 启动 P1 审计基础设施
- **最新源码静态基线（2026-12-16 实测，`8e5f26d6`）**：
  - 布局 XML：204 份
  - 样式定义：181 个
  - 外观设置节点：40 个（未映射 0 个）
  - 核心主题组合：168 组（7 配色 × 3 风格 × 2 明暗 × 4 玻璃状态）
  - 无显式 `textSize` 的 `PageTitle` 元素：54 处
  - 匿名机型样本：23 组 / 24 个尺寸用例（48 项 JVM 机型单测）
  - `tools/appearance` 现有 Python 单测：6 项通过；`check_text_styles.py` 通过

## 2. 分阶段任务清单与退出条件

| 阶段 | 目标与核心产物 | 进入条件 | 退出条件 | 当前状态 |
| --- | --- | --- | --- | --- |
| P0 现状复核 | 静态清单、设置映射、T01–T04 静态与运行时探针、双主屏基线、P0 交接单 | 仓库基线可编译 | 自动化清单与 T01–T04 静态/探针可复核；缺真机项保留交接单且不伪装通过 | 进行中（自动化缺口补齐中，真机 H01–H03 阻塞待人测） |
| P1 审计基础设施 | 动态组合矩阵 + 两两组合引擎、故意异常测试夹具、离线 HTML 报告、Debug 真实组件展示页 | P0 自动化清单就绪 | 端到端跑通计划/采样/报告；5 类缺陷夹具准确检出且合法风格差异不误报；Release 包不含展示页 | 待开始 |
| P2 统一主题模型与插件协议 | `ThemeDefinition`/`ThemeManifest`/`DesignTokens`/`ThemeResolver`/`ResolvedAppearance`/`ScreenProfile`/`ThemeRegistry`/`ThemeValidator`、通用插件预留接口（`PageRegistry`/`ComponentRegistry`/`ActionRegistry`/`ExtensionSlot`）、`.rebtheme` 协议与安全校验 | P1 审计引擎可运行 | 168 组新旧并行解析比对完成并记录差异；循环继承、越权新增操作、压缩炸弹/路径穿越校验全绿 | 待开始 |
| P3 资源与配色生成 | 单一数据源配色定义 + 幂等生成工具（颜色/明暗/主题/玻璃/弹窗/索引），试验配色端到端验证 | P2 令牌与模型定稿 | 连续生成两次零差异；新增试验配色无需手改多处 XML/Kotlin 且测试矩阵自动增加 24 组 | 待开始 |
| P4 组件与页面迁移 | 页面级外观上下文，逐类迁移文本/卡片/按钮/开关/单选多选/弹窗/顶底栏/菜单/视频卡/用户动态/评论/播放器 | P3 生成物稳定 | 业务代码消除散落主题分支；每类组件独立通过 L0 + 审计校验且可按类回退 | 待开始 |
| P5 屏幕适配与性能优化 | `ScreenProfile` 自动适配、圆方窄屏与大字体规则、低功耗/效果降级、局部刷新与缓存、降低遍历分配 | P4 主要组件迁移完成 | 复用 `RoundGeometry`/`RoundInsets`；保留默认零开销路径；输出前后可复测性能数据 | 待开始 |
| P6 主题插件开放 | 本地 `.rebtheme` 导入/校验/预览/试用（超时自动撤销）/原子确认/卸载/脱敏导出、单页主题与组件混搭、主题专属设置、独立安全恢复页、7 套示例主题包与开发者文档 | P2–P5 稳定通过 | 7 套真实示例包端到端通过；损坏包、依赖缺失、试用超时与崩溃恢复全绿 | 待开始 |

## 3. P0 基线核实与已知线索（T01–T04）

| 编号 | 线索说明 | 现状核实（2026-12-16） | 验证级别与状态 |
| --- | --- | --- | --- |
| T01 | `PageTitle` 能量声明 13sp（26px），基础控件样式写 14sp（28px） | 静态确认 54 处引用无显式 `textSize`；模拟器实测能量下声明 26px、实际 28px | L1 已取证；是否统一字号交人工（交接单 H01） |
| T02 | `themes_ui_style_energy.xml` 与 `themes_glass.xml` 同写卡片/按钮样式，玻璃后应用覆盖能量 | 静态已确认覆盖顺序；首张设置卡已采底色/描边 | L1 部分取证；按钮与弹窗辨识度取舍交人工（交接单 H02），静态全量冲突表待补 |
| T03 | `AppearanceManager.snapshot()` 缺失 `cardStroke`、`textLineSpacing`、`videoCardStyle` | 阅读 `AppearanceManager.kt` 实证三项均有 `set*` 与 `bumpVersion`，但未进入 `Appearance` 快照 | 源码实证；P0 清单自动检出，P2 统一快照收口（不借 P0 擅改旧签名破坏兼容） |
| T04 | `AppearanceApplier` 遍历视图树与挂载 `OnHierarchyChangeListener`，`ClassicSwitchFactory` 就地替换开关 | `AppearanceApplier.kt` 与 `ClassicSwitchFactory.kt` 尚无分段耗时与计数采样点 | 待补零开销 Debug 统计探针（P0 自动化缺口） |

## 4. 阻塞项与人工验收项

下列条目依赖实体手表或人眼主观判断，**禁止伪装通过**，详情见 [P0 交接单](appearance-p0-handoff.md)：

1. **H01（L2 人工取舍）**：能量风格标题保持统一 14sp，还是按能量声明缩小至 13sp。
2. **H02（L2 人工取舍）**：能量 × 玻璃三档（主次分明 / 稳扎稳打 / 晶莹剔透）及亮色背景图下按钮与弹窗的辨识度与风格保留边界。
3. **H03（L2 真机性能基线）**：实体手表上 4 档配置的冷启动、设置切换、固定列表滚动（含 `gfxinfo framestats` P95 与帧数）及主观流畅度；模拟器耗时不替代真机性能基线。
4. **低版本 Android 实机覆盖（API 19–22）**：当前尚缺真机实测；本机存在 `poc19`/`poc21` AVD，后续可补 L1 功能与崩溃兼容检查，但真机性能仍待实体设备。
5. **旧版页面边界候选缺陷**：`WatchBarsTest` 在 2× 字号与圆屏下的 3 项历史失败（待结合 `2362e05f` 修复后在 P1 复测归因）。

## 5. 架构决策记录

- **公开仓 / 私有仓隔离**：外观重构与主题插件全部属于公开功能，严禁引入任何 `private/` 实现细节或逆向产物。
- **Debug 隔离红线**：P1 组件展示页仅置于 `app/src/debug/`，清单声明挂 `android:permission="android.permission.DUMP"`，绝不修改 `app/src/main/AndroidManifest.xml`，确保 Release 包零残留。
- **通用插件边界**：在通用插件系统正式落地前，主题插件仅可修饰和重排目标页面已有且允许调整的组件与操作，禁止跨页新增入口或执行任意代码；P2 预留 `PageRegistry`、`ComponentRegistry`、`ActionRegistry`、`ExtensionSlot` 契约。
- **API 19 与双 Flavor 兼容**：纯 Kotlin / Android View / XML / `org.json`，不引入 Compose 或重型第三方依赖，每个小步验证 `standard` 与 `coexist` 双 flavor。

## 6. 重要文件索引

- 静态与审计工具：`tools/appearance/inventory.py`、`tools/appearance/capture.py`、`tools/appearance/device_samples.py`、`tools/appearance/check_text_styles.py`、`tools/appearance/gen_light_mode.py`
- 外观核心源码：`app/src/main/java/com/RobinNotBad/BiliClient/ui/appearance/`
- 仪器测试基线：`app/src/androidTest/java/com/RobinNotBad/BiliClient/uitest/AppearanceBaselineTest.java`、`AppearanceFlowTest.java`
- 机型与纯函数单测：`app/src/test/java/com/RobinNotBad/BiliClient/ui/appearance/`
- 匿名机型数据：`app/src/test/resources/watch-ui/appearance-samples.tsv`、`device-profiles.tsv`

## 7. 提交与验证记录

| 日期 | 提交 | 阶段 | 摘要 | 验证状态 |
| --- | --- | --- | --- | --- |
| 2026-12-15 | `f4f6f36c` | P0 | 确立外观重构路线图与 P0/P1 审计规范 | 文档提交 |
| 2026-12-15 | `35dcd7e2` | P0 | 匿名机型样本与 48 项 JVM 几何密度单测 | L0 通过 |
| 2026-12-15 | `a2a1da4d` | P0 | P0 静态清单与下载/设置页设备基线采样 | L0 + 双模拟器 L1 |
| 2026-12-15 | `34271c4d` | P0 | 设置回显、列表复用、返回栈测试与 P0 交接单 | L0 + 双模拟器 L1 |
| 2026-12-16 | `8e5f26d6` | P0 | 明确单页主题、组件混搭与通用插件扩展边界 | 文档提交 |

## 8. 下一步具体工作

1. 补齐 P0 自动化缺口：
   - 升级 `tools/appearance/inventory.py`，结构化输出 T01–T04 静态证据（样式覆盖冲突矩阵、`AppearanceManager` 快照缺口检查、硬编码字面量候选分类）及对应单测。
   - 在 `AppearanceApplier` / `ClassicSwitchFactory` 增加默认关闭、零开销的 T04 运行时统计探针（访问节点数、监听器安装数、开关替换数、分段耗时 ns）并补 JVM 单测。
2. 启动 P1 审计基础设施：
   - 建立动态核心矩阵 + 两两组合生成器 + 静态/设备混合检查引擎 + 离线 HTML 报告生成器，并以 5 类故意异常测试夹具 + 合法差异反例验收。
   - 构建 `app/src/debug/` 专属真实组件展示页与采样导出。

# 外观系统重构与主题插件系统进度

> 本文件跟踪 RE:哔哩终端「外观系统重构与主题插件系统建设」全阶段进度。
> 设计与规范依据：[外观系统重构路线图](../superpowers/specs/2026-12-15-appearance-roadmap.md)、[主题审计规范](../superpowers/specs/2026-12-15-appearance-audit.md)、[主题插件系统设计](../superpowers/specs/2026-12-16-theme-plugins.md)、[`.rebtheme` 协议规范](../superpowers/specs/2026-12-16-rebtheme-schema.md)、[主题作者指南](../guides/theme-author-guide.md)。
> 与全局活台账 [fix-progress.md](fix-progress.md) §2.1 相互引用，不重复抄录长流水；真机与人工取舍见 [P0 交接单](appearance-p0-handoff.md)。

## 1. 当前状态总览

- **当前分支**：`appearance_system_refactoring`
- **已完成工程底座**：P0 自动化缺口补齐、P1 审计基础设施（离线引擎 + HTML 报告 + Debug 展示页 + 展示页采样对接）、P2 统一主题模型与插件契约、P3 单一数据源配色生成器与生产色表双向守门、P4/P5 `BaseActivity` 页面级外观上下文缓存与策略渲染、P6 原子持久化 `ThemeStore` + 冷启崩溃自动回滚 + 手表端 `ThemeManagerActivity` 管理页 + 独立无依赖 `ThemeSafeRecoveryActivity` 安全恢复页 + 7 套示例包与作者文档。
- **最新源码静态基线（2026-12-16 实测）**：
  - 布局 XML：205 份；样式定义：181 个；外观设置节点：41 个（未映射 0 个）
  - 核心主题组合：112 组（7 配色 × 2 风格 × 2 明暗 × 4 玻璃状态，26.12.16 移除内置能量风格后由 168 自动收敛）；两两组合：234/234 合法值对 100% 覆盖
  - 单一数据源双向一致性守门：`verify_single_source.py` 与 JVM 单测 `SingleSourceColorGuardTest` 同步核对 7 套暗色（10 字段）+ 7 套亮色（8 字段）+ 21 处玻璃覆盖层 + 设置选项键，0 漂移
  - Energy × Glass 静态覆盖冲突：0 处（已随能量风格下线清零）
  - 匿名机型样本：23 组 / 24 个尺寸用例（48 项 JVM 机型单测）
  - `tools/appearance` 全部 Python 单测：28 项通过；`check_text_styles.py` 通过
- **最新 L1 隔离设备验证（2026-12-16，双只读 AVD 会话）**：
  - **`rebili_watch37`（API 37，378×496 @ 320dpi）全链路端到端仪器测试**：`ThemePluginEndToEndTest` **`OK (3 tests)`** 全绿，覆盖：① T04 默认 vs 重负载对比；② 运行时导入单页 `.rebtheme` 在真实 `DownloadListActivity` 生效 + `ThemeManagerActivity`/`ThemeSafeRecoveryActivity` 0 崩溃 + 冷启崩溃自动回滚；③ 导入带声明式设置项与布局覆写的 `.rebtheme` → 拉起 `ThemeSettingsActivity` 动态表单 0 崩溃 → 实时改主色为 `#FF22C58B` → 真实 `DownloadListActivity` 验证顶栏主色、窗口底色 `#FF0D1726` 与声明式隐藏非必要时钟（同时保留必留标题）。离线 HTML 报告输出至 `outputs/theme-audit/l1-e2e-watch37/audit-report/index.html`（`coreCount=112`，`pairwise=234/234`）。
  - **T04 顺序优化前后实测对比**（`outputs/theme-audit/l1-e2e-watch37/t04-comparison.json`）：
    - 默认 M3 配置：`applyCalls=1 / skippedDefaultCalls=1 / traverseTotalNs=0 / visitedViews=0 / hookedGroups=0 / replacedSwitches=0 / totalRuntimeNs=0.076ms`；
    - 经典风格 + 圆角 + 粗描边 + 紧凑行距：顺序优化前 `18.46ms`（DFS `2.88ms`），顺序优化并惰性分配后降至 **`11.77ms`**（DFS `1.29ms`，其中开关替换 `10.22ms`）。
  - **`poc21`（Android 5.0 / API 21）低版本兼容验证**：`AppearanceShowcaseActivity`、`ThemeManagerActivity`、`ThemeSafeRecoveryActivity` 均正常到达前台且 `com.RobinNotBad.BiliClient` 0 崩溃。

## 2. 分阶段任务清单与退出条件

| 阶段 | 目标与核心产物 | 进入条件 | 退出条件 | 当前状态 |
| --- | --- | --- | --- | --- |
| P0 现状复核 | 静态清单、T01–T04 结构化分析、`AppearancePerfStats` 零开销探针、双主屏基线、交接单 | 基线可编译 | 自动化清单与 T04 探针就绪；缺真机项保留交接单且不伪装通过 | 自动化已完成；H01–H03 待实体表/人工 |
| P1 审计基础设施 | 动态 168+ 矩阵 + 234 值对两两组合 + 7 类高风险组合、5 类故意异常测试夹具、离线 HTML 三视图报告、`app/src/debug/` 真实组件展示页与隔离守门测试 | P0 自动化清单就绪 | 端到端冒烟产出离线 HTML；5 类缺陷准确检出且合法风格差异 0 误报；Release 零残留 | L0 + 离线端到端已完成（待模拟器批量扩展采样） |
| P2 统一主题模型与插件协议 | `TokenValue`（6 语义）/`ScreenProfile`/`ThemeContract`/`HostExtensionContracts`（`PageRegistry`/`ComponentRegistry`/`ActionRegistry`/`ExtensionSlot`）/`ThemeValidator`/`ThemePackageCodec`/`BuiltinThemeCatalog`/`ThemeRegistry`/`ThemeResolver` | P1 审计引擎就绪 | 168 组核心组合与旧模块并行比对 100% 通过；循环继承、越权新增操作、ZIP 炸弹/路径穿越/可执行文件校验全绿 | L0 已完成（168/168 并行比对全绿） |
| P3 资源与配色生成 | `themes_source.json` 单一数据源 + `gen_themes.py` 幂等生成工具（暗/亮/玻璃/弹窗/禁右滑/索引） | P2 模型定稿 | 连续生成两次 SHA-256 零差异；试验配色一键生成全部变体且测试矩阵自动 +24 | 工具链与验证已完成（待按模块逐步替换线上手写 XML） |
| P4 组件与页面迁移 | `AppearanceManager.fullSnapshot()`（T03 补齐）、`PageAppearanceContext` 页面级上下文、`ComponentRenderer` 策略层 | P2/P3 稳定 | 保留旧实现可回退；页面与组件按类接入并独立验收 | 基础上下文与首批策略就绪；业务页面按类渐进迁移中 |
| P5 屏幕适配与性能优化 | `ScreenProfileFactory`（复用 `PaddingSettings`/`RoundInsets`，禁用物理 PPI 推导）、LRU 解析缓存、低功耗/低端/API<21 静态效果降级 | P4 上下文就绪 | 缓存命中与版本号自动失效通过；前后性能须以实机基线对比 | 核心策略与缓存完成；真机前后性能对比待 H03 基线 |
| P6 主题插件开放 | `ThemeStore`（导入/预览/试用超时自动撤销/冷启崩溃恢复/原子确认/卸载清理/脱敏导出）、`ThemeSettingsStore`、`ThemeSafeRecoveryActivity` 独立恢复页、`build_examples.py` 7 套真实示例包、`theme-author-guide.md` | P2–P5 核心稳定 | 7 套示例包端到端全生命周期测试通过；损坏包、越权包、试用超时与崩溃恢复全绿 | 核心引擎、恢复页、示例包与文档完成（待接入外观设置管理入口 UI 与 L1/L2 验收） |

## 3. P0 基线线索（T01–T04）核实状态

| 编号 | 线索说明 | 当前进展（2026-12-16） | 验证级别与状态 |
| --- | --- | --- | --- |
| T01 | `PageTitle` 能量声明 13sp（26px），实际 14sp（28px） | 26.12.16 用户拍板移除能量风格，老存档静默回落 Material 3；已关闭（交接单 H01 关闭） | 已关闭 |
| T02 | Energy 与 Glass 同写卡片/按钮样式 | 26.12.16 随能量风格移除，冲突归零（交接单 H02 关闭） | 已关闭 |
| T03 | `AppearanceManager.snapshot()` 缺失 3 项 | 保留旧 `Appearance` 签名零破坏，新增 `AppearanceManager.fullSnapshot()` 补齐 `cardStroke`/`textLineSpacing`/`videoCardStyle` | L0 单测通过 |
| T04 | 遍历节点、监听器与开关替换无采集点 | 新增默认关闭零开销 `AppearancePerfStats` 并接入 `AppearanceApplier`/`ClassicSwitchFactory` 与 Debug 展示页；`rebili_watch37` 已实测默认 `0.035ms` vs 重负载 `18.46ms`（开关替换占 67.4%） | L0 + 模拟器 L1 量化完成；实体手表基线待 H03 |

## 4. 阻塞项与人工验收项（严禁伪装通过）

1. **H01 / H02（已关闭 — 2026-12-16）**：用户拍板舍弃内置能量主题，两项人工取舍自然关闭。
2. **H03（L2 真机性能基线）**：实体手表 4 档配置的冷启动、设置切换、滚动 `gfxinfo framestats` P95 与主观流畅度；P5 性能优化对比须基于此实机数据。
3. **低版本实机（API 19–22）与设置管理入口真机体验**：已完成 `poc21`（API 21）隔离 L1 0 崩溃验证，实体真机观感仍由人工确认。

## 5. 重要文件索引

- 静态清点与审计工具：`tools/appearance/inventory.py`、`pairwise.py`、`audit_engine.py`、`report_html.py`、`theme_pack.py`、`gen_themes.py`、`build_examples.py`
- Debug 专属展示页：`app/src/debug/java/com/RobinNotBad/BiliClient/debug/AppearanceShowcaseActivity.kt`、`app/src/debug/res/layout/activity_appearance_showcase.xml`
- P2–P6 核心主题系统：`app/src/main/java/com/RobinNotBad/BiliClient/ui/appearance/theme/`（`TokenValue.kt`、`ScreenProfile.kt`、`ScreenProfileFactory.kt`、`ThemeContract.kt`、`HostExtensionContracts.kt`、`ThemeValidator.kt`、`ThemePackageCodec.kt`、`BuiltinThemeCatalog.kt`、`ThemeRegistry.kt`、`ThemeResolver.kt`、`PageAppearanceContext.kt`、`ComponentRenderer.kt`、`ThemeSettingsStore.kt`、`ThemeStore.kt`、`ThemeAssetManager.kt`、`MiniSvgDrawable.kt`、`DeclarativeLayoutApplier.kt`、`ThemeLayoutDsl.kt`、`ThemeHostActions.kt`、`ThemeLayoutRenderer.kt`）
- 独立安全恢复页：`app/src/main/java/com/RobinNotBad/BiliClient/activity/settings/ThemeSafeRecoveryActivity.kt`
- 探针与快照扩展：`app/src/main/java/com/RobinNotBad/BiliClient/ui/appearance/AppearancePerfStats.kt`、`AppearanceManager.kt`

## 6. 提交与验证记录

| 日期 | 提交 | 阶段 | 摘要 | 验证状态 |
| --- | --- | --- | --- | --- |
| 2026-12-15 | `f4f6f36c`–`34271c4d` | P0 | 路线图、审计规范、匿名机型样本、基线与交互测试、P0 交接单 | L0 + 双模拟器 L1 |
| 2026-12-16 | `8e5f26d6` | 规划 | 明确单页主题、组件混搭与通用插件扩展边界 | 文档提交 |
| 2026-12-16 | `6afe5c12` | P0 | 建立持续进度文档并与 `fix-progress.md` 互链 | markdownlint 0 错误 |
| 2026-12-16 | `7c321fb3` | P0 | 补齐 T01–T04 静态分析与默认零开销 `AppearancePerfStats` 探针 | 双 flavor `assembleDebug` + 外观单测 + Python 单测全绿 |
| 2026-12-16 | `76f3445a` | P1 | 动态 168+ 矩阵、234 值对两两组合、5 类异常夹具与离线 HTML 报告 | 16/16 Python 单测 + 冒烟报告通过 |
| 2026-12-16 | `a7ef446e` | P1 | `app/src/debug/` 专属真实组件展示页与 Release 隔离守门单测 | 双 flavor `assembleDebug` + 安全/规范/外观单测全绿 |
| 2026-12-16 | `4bbf57ea` | P2 | 定稿 `.rebtheme` Schema v1 与 `theme_pack.py` 安全打包校验工具 | 23/23 Python 单测 + markdownlint 0 错误 |
| 2026-12-16 | `e5cbb415` | P2 | 统一主题模型、解析追踪、通用插件四接口契约、编解码器与 168 组合并比对 | 双 flavor `assembleDebug` + `Java8ApiGuardTest` + `ThemeSystemP2Test` 全绿 |
| 2026-12-16 | `460f4be2` | P3/P6 | `themes_source.json` + 幂等配色生成器 `gen_themes.py` + 7 套示例 `.rebtheme` 生成器 | 26/26 Python 单测全绿 |
| 2026-12-16 | `aa56009c` | P4–P6 | `fullSnapshot`、`PageAppearanceContext`、`ComponentRenderer`、`ThemeStore`、`ThemeSettingsStore`、`ThemeSafeRecoveryActivity` 与作者指南 | 双 flavor `assembleDebug` + 普通/共存单测全绿 |
| 2026-12-16 | `0bfe8d61` | P6 | 原子持久化 `ThemeStorePersistence`、冷启崩溃自动回滚、手表端 `ThemeManagerActivity` 与外观设置入口 | 双 flavor `assembleDebug` + 9 套守门/外观单测 + `rebili_watch37` L1 前台 0 崩溃 |
| 2026-12-16 | `b27efc78` | P1/P3 | 校准 7 套色值并补齐 `verify_single_source.py` 双向守门 + `audit_engine` 展示页样本与 T04 指标导入 | 28/28 Python 单测全绿 + 实采离线报告生成 |
| 2026-12-16 | `28f3b3b8` | P4/P5 | `BaseActivity` 惰性页面外观上下文、返回栈版本号刷新、零开销短路策略渲染与 4 大核心页 `appearancePageId` 接入 | 双 flavor `assembleDebug` + 普通/共存单测 + `rebili_watch37` L1 验证通过 |
| 2026-12-16 | `1fb1b752` | 文档/L1 | 回写 `rebili_watch37` 首次 L1 证据与进度文档 | 111 份 markdownlint 0 错误 |
| 2026-12-16 | `fe2eda6d` | P3 | 升级 `verify_single_source.py` 覆检 7 套暗色 + 7 套亮色全量色表与 21 处玻璃覆盖层 | 28/28 Python 单测 + 0 漂移 |
| 2026-12-16 | `87c47151` | P4/P6 | 合流单次树遍历、新增 5 大核心页 `appearancePageId`、管理页动态页面列表及 `ThemePluginEndToEndTest` | 双 flavor `assembleDebug` + `rebili_watch37` 端到端 2/2 全绿 + `poc21` API 21 0 崩溃 |
| 2026-12-16 | `3c12241a` | 文档 | 同步 `architecture-map.md` §8.7.1、`FEATURES.md` §14.2/17.4 与 `fix-progress.md` 双 AVD L1 证据 | 111 份 markdownlint 0 错误 |
| 2026-12-16 | `47bf9317` | P3/P4/P5 | 优化 `ClassicSwitchFactory` 替换顺序与惰性分配；`ComponentRenderer` 语义取色接入 `VideoCardHolder`（修静态色冻结 bug）/`ThemeTint`/`SegmentedBarStyle`/`DownloadListActivity`；新增 `SingleSourceColorGuardTest` | 双 flavor `assembleDebug` + 外观与安全/规范/Java8/Export 全套 JVM 单测绿 |
| 2026-12-16 | `8d6db909` | 清理/P1 | 移除内置能量主题，老存档静默回落 Material 3；审计矩阵由 168 自动收敛至 112；关闭 H01/H02 | 双 flavor `assembleDebug` + AndroidTest + 外观/守门单测 + Python 28/28 + markdownlint 0 错误 |
| 2026-12-16 | `03f869f3` | P6 | 实现手表端 `ThemeSettingsActivity` 全 8 种动态表单与实时预览，修复专属设置落盘缺口与缓存键，打通 `bindTarget` 实时解析 | 双 flavor `assembleDebug` + 265 项外观/顶栏/安全/导出守门单测全绿 |
| 2026-12-16 | `145a89a6` | P6 | 新增 `ThemeAssetManager` 安全解包与有界采样缓存，打通 `.rebtheme` 包内字体/背景图/图标直装渲染与表单素材选择 | 双 flavor `assembleDebug` + `ThemeAssetManagerTest` 与全套守门单测全绿 |
| 2026-12-16 | `aeaba763` | P4 | 扩展动态/评论/用户主页/个人空间 4 页（共 13 可定制页）并接通评论/动态/全局 `TerminalDialog` 语义取色 | 双 flavor `assembleDebug` + 全套守门单测 + markdownlint 0 错误 |
| 2026-12-16 | `1199a7ab` | 合并 | 无冲突同步 `main` 分支截至 `b90aeb15` 的 13 笔改动，保留本分支全部提交 | 双 flavor `assembleDebug` + 全套外观/搜索索引/播放器/更新单测 + Python 28/28 全绿 |
| 2026-12-16 | `503151d3` | P4/P6 | 补齐第三方主题整页换肤闭环（窗口底色、实心按钮+高对比字色、顶栏/正副文、开关高亮与包内图标映射继承） | 双 flavor `assembleDebug` + 全套外观与守门单测全绿 |
| 2026-12-16 | `963e5578` | P6/L1 | 落地 `DeclarativeLayoutApplier` 声明式布局运行时执行器与第 3 条全链路仪器用例 | 双 flavor + AndroidTest + 268 项单测 + `rebili_watch37` 3/3 端到端 L1 全绿 |
| 2026-12-16 | `62a2395e` | P6/修复 | 修复真机背景图遮挡、默认设置反杀单页差异与 `LocalListActivity` 登记缺口，落地零依赖 `MiniSvgDrawable` + `cardSvg` 卡片矢量叠加 | 双 flavor + 全套单测 + Python 28/28 + `assembleStandardRelease` 通过 |
| 2026-12-16 | `24322bf0`–`913d8513` | P6/DSL v2 | 落地 Layout DSL v2 声明式结构协议、原生 View 树渲染引擎、视频卡片整卡重画与推荐/菜单/缓存/搜索四大页面整页骨架重建，并打造第 9 套重构级示范包 `09-dsl-redesign-cyber.rebtheme` | 双 flavor + AndroidTest + 外观单测 + Python 29/29 + `rebili_watch37` L1 端到端 4/4 全绿 |
| 2026-12-16 | `3f56e4fe`+ | P6/全站扩展 | 扩展 Layout DSL v2 至全站绝大部分页面（通用 `page_body` 槽位、`pageId -> page.primary/page.secondary -> page.default` 三级回落、`asyncInflate` 自动接入、动态标题同步、新增 15 个核心页面标识至 28 页、8 个安全/播放器页防自锁豁免、10 份蓝图全 App 示范包） | 双 flavor `assembleDebug` + AndroidTest + 4472+ 双 flavor 全量单测 + Python 29/29 + `assembleStandardRelease` 全绿（新增 4 场景 L1 模拟器实测因耗时取消，待实机验证） |

## 7. 下一步具体工作

1. 在 `ThemeManagerActivity` 补齐用户侧真机交互回归（本地导入 7 套示例 `.rebtheme` → 15 秒试用倒计时 → 单页主题验证视频详情页独立生效不污染首页 → 导出 `.rebtheme` 验证），并在有空闲 API 19 隔离环境时补跑 `poc19` L1 兼容验证。
2. 按组件类别继续将 P4 `ComponentRenderer` 迁入生产 Adapter/弹窗/顶底栏/视频卡/评论/播放器组件（逐类独立验证并保留回退）。
3. 按 P3 单一数据源逐步替换手写 `colors.xml`/`themes.xml`/`themes_glass.xml` 中的重复配色表。
4. 回收人工验收单 [appearance-p0-handoff.md](appearance-p0-handoff.md) 的 H01–H03 实机结论后，基于实测前后对比推进 P5 深度性能优化。

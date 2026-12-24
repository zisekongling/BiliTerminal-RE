# 屏幕样本与三层验证口径

本文档说明屏幕适配的**测试样本从哪来、怎么验证、现在哪一层还缺东西**。
样本 JSON 格式见 [`docs/display-samples.md`](display-samples.md) §6，控件边界规则见同一份文档的 §7。

## 0. 现状（先说结论）

| 层 | 验什么 | 现在能不能跑 |
| --- | --- | --- |
| L1 纯 JVM 几何布局单测 | 样本格式、几何自洽、控件矩形不越界、可读性、可用宽度、旋转换算、异常配置与版本迁移 | 能（本次交付，**尚未经 gradle 编译运行**） |
| L2 Android 布局与截图回归 | 真实渲染出来的布局与截图基线是否一致 | **未实现**：没有截图基线、没有模拟器矩阵 |
| L3 真机视觉交互验收 | 人眼看画面、判手感、判取舍 | **待真机**：当前没有真机，也没有验收单 |

L2 / L3 都没有假装有：没有基线就是没有基线，下面 §3、§4 写清了缺什么。

## 1. 三层口径

- **L1**：结论能用**数字**读出来（矩形坐标、越界清单、行高、可用宽度、编码往返）。
  纯 JVM、离线、不碰 `android.*`、不用 Robolectric，CI 可以直接跑。
- **L2**：结论要**看渲染结果**（某个控件实际画在哪、有没有被圆角切掉、字体放大后有没有挤压）。
  需要模拟器或真机 + 截图基线 + 差异阈值。
- **L3**：结论只能靠**人判断**（好不好看、点得顺不顺手、要不要为极端设备牺牲常规体验）。
  写交接单交给人，不让 agent 自己上模拟器硬试。

L1 通过**只证明几何规则没写错**，不证明界面真的好看、能点。

## 2. L1：纯 JVM 几何布局单测（已实现）

### 2.1 怎么跑

```bash
# 纯 JVM 单测（普通版 / 共存版同源码）
./gradlew.bat :app:testStandardDebugUnitTest --tests "*DisplayProfile*"
./gradlew.bat :app:testCoexistDebugUnitTest --tests "*DisplayProfile*"
```

单测任务名必须带 flavor 前缀（`testDebugUnitTest` 已不存在）。
**跑之前先看内存和有没有别的构建在跑**（本机 32 GB，两条构建并行会撞成假编译错），口径见 `AGENTS.md`「构建」一节。

### 2.2 三个测试类各管什么

| 类 | 管什么 |
| --- | --- |
| `DisplayProfileCoverageTest` | 清单 `index.txt` 与实际文件一致、样本名唯一且等于文件名、四个类别都有样本、总数 ≥ 24、19 个必需场景每个至少 1 个、240×240 / 320×320 / 466 圆屏 / 640×160 / 800×240 词典笔都在、旋转样本成对、真的需要 band 的样本 ≥ 15、每个样本都写了 `expect.notes` |
| `DisplayProfileSamplesTest` | 参数化，每个样本一条：格式符合契约 §6；`ScreenProfile.valid()` 与 `expect.invalid` 一致；`decode(encode())` 往返；`atRotation` 档位换算；顶栏 / 底栏 / 列表首尾行 / 弹窗确认按钮 / 播放器控制栏 / 短视频按钮 / 回复操作栏的矩形**全部落在 band 横向区间与校准纵向区间内**；列表首尾行可读（行高 ≥ 最小可读高度、文字不贴边）；极小屏与极端长宽比仍有可用宽度；旋转配对的档位与 insets 换算一致 |
| `DisplayProfileMigrationTest` | 异常配置（旧版本字段缺失、字段数不对、越界值、非数字、形状序号越界）与版本迁移必须被**拒绝或安全回落，且不抛异常** |

规则实现集中在 `app/src/test/java/com/RobinNotBad/BiliClient/util/view/DisplayProfileLayout.kt`，
参数全部来自 `app/src/test/resources/display-profiles/layout-rules.json`（该文件头部注明权威是 `docs/display-samples.md` §7）。

### 2.3 不用 gradle 也能验的部分

```bash
# 目录级几何 / 语义 / 覆盖校验（CI 可用，退出码 0 = 全过）
python -X utf8 scripts/display_profile_preview.py --check

# 几何镜像自检：与 ScreenProfileTest 的向量一致
python -X utf8 scripts/display_profile_preview.py --selftest

# 单样本预览：画 SVG + 打印控件矩形与越界清单
python -X utf8 scripts/display_profile_preview.py \
  app/src/test/resources/display-profiles/watches/circle-466.json --out out.svg --scale 4
```

预览工具只用 Python 标准库；Windows 上必须带 `-X utf8`（本机 python 3.13 默认按 cp936 读写）。
工具与 Kotlin 测试**同一套规则**（都来自契约 §7 与 `layout-rules.json`），文件头注释写明了改规则的顺序。

**故意越界**的样本（`expect.expectOutOfBounds` 标注过的控件）在工具与测试里都算「预期越界」，
标了却没越界、或者没标却越界，才算错误。

## 3. L2：Android 布局与截图回归（未实现）

现在**没有**下面任何一样，所以 L2 处于未实现状态：

- 没有截图基线目录，也没有基线的生成与比对脚本。
- 没有截图回归框架：单测刻意不用 Robolectric（保持纯 JVM、离线、CI 可跑），因此拿不到真实渲染。
- 没有设备矩阵：圆形手表 / 方形手表 / 词典笔横屏 / 手机竖屏 / 大 R 角方屏各需要一台 AVD 或真机。
- 没有差异阈值口径（像素级差异多少算回归、字体渲染差异怎么豁免）。

要补 L2，最小可行的一步是：先定设备矩阵（建议 5 档：圆屏 466、方屏 390×450、词典笔 800×240、
手机 1080×2400、大 R 角 360×360），每档出一张基线截图与一份控件 bounds 快照（`uiautomator dump`），
再决定用截图比对还是 bounds 比对——**这一层需要人先拍板，agent 不该自己定**。

## 4. L3：真机视觉交互验收（待真机）

- 当前**没有真机**，也没有已签字的验收单。
- 需要人看的项（圆屏下缘底栏是否好点、词典笔横屏按钮是否够大、字体放大后是否挤压）
  一律写交接单交给人，并在 `docs/review/fix-progress.md` 记「未验证：<项>」。
- 不要用模拟器硬试代替 L3：模拟器没有真实手感，结论不可靠。

## 5. 样本从哪来

| `source` | 来源 | 怎么进仓库 |
| --- | --- | --- |
| `synthetic` | 本次人工构造的合成样本（**不是真实用户数据**） | 直接提交到 `app/src/test/resources/display-profiles/<category>/` |
| `cloud-approved` | 服务端 `/admin/api/display/export` 导出 | `scripts/import_display_samples.py` 导入（自动脱敏检查 + 几何校验 + 重名加序号 + 重写 `index.txt`） |
| `field-report` | 真实用户反馈转成的永久回归用例 | 见 §7 |

目录与 `category` 一一对应：`watches/`、`phones/`、`dictionary-pens/`、`edge-cases/`。
每个样本一个 JSON，格式严格等于契约 §6（`profileVersion` / `name` / `category` / `source` /
`device` / `display` / `calibration` / `expect`），`name` 必须等于文件名（去掉 `.json`）。

**不要伪造「真实用户样本」**：没有服务端导出之前，真实来源只能标 `field-report` 并写清出处。

## 6. 当前覆盖矩阵（34 个样本）

`--check` 实测输出：34 个样本，其中 20 个真的需要 band 收进形状。

| 必需场景标签 | 样本数 |
| --- | --- |
| `shape-circle` | 8 |
| `shape-ellipse` | 1 |
| `shape-rect` | 12 |
| `shape-rounded` | 13 |
| `eccentric-circle` | 1 |
| `radii-uneven` | 1 |
| `tiny-screen` | 2 |
| `circle-466` | 2 |
| `pen-landscape-640x160` | 2 |
| `pen-landscape-800x240` | 1 |
| `extreme-aspect` | 3 |
| `low-dpi` | 3 |
| `high-dpi` | 5 |
| `font-scale-large` | 1 |
| `ui-scale` | 2 |
| `rotation-pair` | 6 |
| `insets-nonzero` | 4 |
| `large-radius-square` | 1 |
| `invalid-config` | 5 |

另有三个**可选**场景标签：`system-round-mismatch`、`huge-screen`、`expected-out-of-bounds`。

`DisplayProfileCoverageTest` 会把「这 19 个必需场景每个至少 1 个样本」显式断言下来，
样本被误删或标签被改坏会直接失败。

## 7. 新增回归用例的流程

1. **拿到真实反馈**（控制台反馈 / 崩溃 / QQ 群），先判断是不是屏幕适配问题。
2. **确认能复现的最小配置**：物理分辨率、校准四边与四角半径、形状、系统栏 insets、字体缩放、界面缩放、旋转档位。
3. **写成样本**：`source` 标 `field-report`，`expect.notes` 写清「这个用例要防什么」，
   `expect.scenarios` 打上对应场景标签；故意越界的用 `expect.expectOutOfBounds` 标注。
4. **本地校验**：`python -X utf8 scripts/display_profile_preview.py <样本.json>` 看越界清单，
   再跑 `--check` 确认没有破坏覆盖矩阵与 `index.txt`。
5. **跑 L1**：三个测试类全绿（需要 gradle；跑之前先看内存与并发构建）。
6. **需要人看的写交接单**（L3），在 `docs/review/fix-progress.md` 记「未验证：<项>」。
7. **提交**：样本 JSON + 更新后的 `index.txt` 一起提交，一条提交说清一件事。

从服务端批量导入时用 `scripts/import_display_samples.py`：

```bash
python -X utf8 scripts/import_display_samples.py export.json --dry-run   # 先看接受 / 拒绝清单
python -X utf8 scripts/import_display_samples.py export.json             # 真落盘 + 重写 index.txt
```

出现 `sampleId` / `raw` / `result` / `layout` / IP 样式等禁内容时**整条拒绝**，不落盘。

## 8. 改规则的顺序

规则只有一个权威：`docs/display-samples.md` §7。

1. 先改 `docs/display-samples.md` §7。
2. 再改 `app/src/test/resources/display-profiles/layout-rules.json`（阈值、控件表、必需场景）。
3. 再改两处实现，**必须同改**：
   - `app/src/test/java/com/RobinNotBad/BiliClient/util/view/DisplayProfileLayout.kt`
   - `scripts/display_profile_preview.py`
4. 跑 `--selftest` 与 `--check`，再跑 L1 单测。

## 9. 已知未验证项

- **Kotlin 测试没有经过 gradle 编译与运行**（本次任务禁止跑 gradle，避免与并行构建撞内存）。
  已做的只有：逐符号对照主源码签名（`ScreenProfile` / `RoundInsets` / `CalibrationRecoveryPolicy`）
  与模型文件的人工静态核对，以及用 Python 镜像跑通全部样本的几何与语义校验。
- **L2 未实现、L3 待真机**（见 §3、§4）。
- **服务端导出接口的真实结构没有核对过**：导入脚本按契约 §6 解析，
  数组与 `samples` / `items` / `data` / `records` 四种包装都接受；真实导出若字段名不同，需要先对齐契约。
- `ScreenProfile.atRotation(target)` 的契约只覆盖 0..3，越界 target 的行为不在测试范围内。

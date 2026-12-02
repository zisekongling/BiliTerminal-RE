# 图文动态与专栏正文的排版能力审计（26.12.02 实测）

本文件回答一个问题：**关于文字动态（opus）和专栏这类「文章型内容」，我们现在的正文排版缺什么、该按什么顺序补、补到什么程度算够。** 全部结论来自当场实测——浏览器抓线上真实数据、JVM 跑真实 HTML、模拟器读真实控件树，没有一条是照接口文档或凭印象推的。

## 1. 结论先行

1. **我们不是「缺 WebView」，而是缺「块级语义」。** 全仓没有一条正文 WebView 通道（`grep WebView` 的 52 处命中全在 `CaptchaWebViewActivity` 登录验证码），文章正文 100% 走 `RecyclerView` + `TextView`。所以「无 WebView 降级」这个说法在我们这里不成立——我们只有这一条通道，而它现在把**标题、列表、代码、引用全部拍平成同一种 13sp 灰字**（`OpusContentAdapter.kt:159-160`，除图片/投票/链接卡外一律 inflate `cell_article_textview`）。
2. **官方网页本身也不花哨。** 正文是 708px 一列、17px/29px（行高 1.7）的连续文字，块级区分只靠「字号 +2px 且加粗」「列表缩进 + 自绘符号」「代码换等宽」「图注小一号居中」这几件事。**所以补强不需要富文本渲染器，只需要把已经解析出来的结构信息（`item.level`、`para_type`、`font_level`）真的用在布局上。**
3. **最刺眼的三处缺口，都已在设备上看见实物**：有序列表被塞进同一个 `TextView` 用 `\n` 连着（一屏 332px 一整块）；无序列表每项只有「· 」前缀、换行后第二行顶到屏幕最左边；代码块按普通正文排（无等宽、无底色、长行不横向滚动）。
4. **HTML 兜底通道确实在丢信息**：同一篇 cv15868378，官方渲染出 38 个带符号列表项，我们解析结果是 **0 个符号**。
5. **#379「长文本动态无法显示」与本审计同源但已单独修完**（`font_size: 0` 被当成 0 号字，commit `9350a1fd`），不在本清单里重复。

## 2. 取证方式

| 通道 | 做了什么 | 产物 |
| --- | --- | --- |
| 浏览器（真实 Chrome，带登录态） | 直连 `api.bilibili.com/x/polymer/web-dynamic/v1/opus/detail` 抓 8 篇原生图文动态（20 段）+ 3 篇专栏形态 opus（320 段）；打开 `www.bilibili.com/opus/642595384644861958` 量官方排版 | 统计见 §3，度量见 §4 |
| 浏览器 + 抓 HTML | 15 篇真实专栏页 HTML 存盘（12 篇可解析） | `outputs/opus-layout-probe/corpus/` |
| JVM（同一份源码编译后跑） | `javac` 编译 `ArticleHtmlConverter` + `OpusParagraph` 副本，对同一篇 HTML 产出我们的段落序列 | `outputs/opus-layout-probe/ours-15868378.txt`（70 段 / 4239 字符） |
| 对照脚本（`ref.mjs`） | 用同一份 HTML 按「保留结构」的方式产出参考序列 | `outputs/opus-layout-probe/ref-15868378.txt`（3863 字符） |
| 模拟器（AVD rebili_watch37，384×384 / 320dpi / Android 17） | 装 Debug 包，deep link 直达 `opus/642595384644861958`，`dumpsys activity top` 读每个正文控件的 `bounds` | 控件数值见 §5 |

复现命令：

```bash
adb shell am start -a android.intent.action.VIEW \
  -d "https://www.bilibili.com/opus/642595384644861958" com.RobinNotBad.BiliClient
adb shell dumpsys activity top | grep -A2 "app:id/textView"
```

## 3. 真实内容里到底有什么

### 3.1 原生图文动态（8 篇 / 20 段）

- 段落类型：`para_type` = 1（文字）8 段、2（图片）7 段、6（链接卡）5 段。**没有标题、列表、代码、引用、分割线**——短动态就是「文字 + 图 + 卡片」。
- 图片段里出现 `picCount = 3`（一段三张图），其余 6 段各 1 张 → **多图段确实存在**。
- 链接卡 5 段：`LINK_CARD_TYPE_COMMON` 4 个、`LINK_CARD_TYPE_EVA3_TOY` 1 个。
- 行内富文本：TOPIC 13 / EMOJI 7 / WEB 5 / AT 3；粗体、斜体、删除线、下划线**全为 0**；`font_size` 全是 17。

### 3.2 专栏形态的 opus（3 篇 / 320 段）

| 维度 | 实测值 |
| --- | --- |
| `para_type` | 1（文字）271、2（图片）6、4（引用）2、5（列表）38、7（代码）3 |
| 列表样式 | `style=2`（无序）33 项、`style=1`（有序）5 项；`item.level` 最大 1（**字段存在**） |
| 字号 | `font_size` 17 的 411 段、24 的 19 段；`font_level` 里 `xxLarge` 19 段 |
| 缩进 | `format.indent` 非零 273 段（绝大多数段落） |
| 对齐 | `align != 0` 仅 1 段 |
| 代码 | `code.text` 3 段、`code.pic` 0 段（不是语法高亮截图形态） |
| 标题 | `para_type=8` **0 段** |

**这里有个关键认知**：专栏里的「小标题」拿到 opus 数据里**不是 `para_type=8`，而是 `font_size=24` 的普通文字段**。所以判标题只能看字号/字号等级，不能只看类型。

### 3.3 专栏 HTML（15 篇存盘，12 篇可解析）

- `para_type` 分布：文字 891、图片 68、列表 1、标题 8（`h2` 5 个、`h3` 3 个）。
- **`table` / `tr` / `td` 全为 0** —— 这批判专栏没有表格。
- 其余结构标记（列表、引用、代码、对齐、多图）在这 12 篇里的批量口径均为 0，说明**这批专栏以「段落 + 图片」为主，重排版的文章是少数**；但「少数」不等于可以不管——见 §3.4 的单篇。

### 3.4 单篇深度对照（cv15868378，一篇真正的技术长文）

同一份 HTML，两套解析：

| 指标 | 官方渲染（参考脚本） | 我们（`ArticleHtmlConverter`） |
| --- | --- | --- |
| 字符数 | 3863 | 4239 |
| `<li>` 列表符号 | `"• "` 出现 **38** 次 | `"· "` 出现 **0** 次 |
| 代码块正文（`ws2mschat`） | 0 次 | 0 次 |

两条都要说清楚，别说过头：

- **列表符号是我们真丢的**：官方 38 个带符号项，我们一个都没有，`<li>` 里的文字被接成了裸段落。
- **代码块在 HTML 里谁也拿不到**：3 个代码块的正文根本不在文本节点里，而在 `<pre codecontent="…">` 的**属性**里（`<code>` 是空的），所以参考脚本和我们一样是 0 次。结论应写成「**HTML 通道天然取不到这种形态的代码正文，要读 `codecontent` 属性**」，不能写成「对照有、我们没有」。
- 图注：`<figcaption>` 常常是空的，真正的图注在紧随其后的 `<p class="pgc-img-caption">` 里（有时就是一个 `<br>`），所以我们的解析把它当成普通正文段——视觉上和正文分不开。

## 4. 官方网页怎么排的（度量，opus/642595384644861958）

容器宽 708px，dpr 1.5。

| 元素 | 官方值 | 备注 |
| --- | --- | --- |
| `p` | 17px / 行高 29px（1.7）/ `rgb(47,50,56)` | 唯一的正文基准 |
| `h1` | 19px / `font-weight 500` / 行高 32px | **只比正文大 2px**，靠加粗和上下留白区分 |
| `li` | `display:grid` / 17px / 29px / `list-style:none` | 符号是 DOM 自己画的，不是原生项目符号；左右有缩进 |
| `pre` | `SF Mono, Consolas, monospace` / 12px / `white-space:pre` / 背景透明 | 代码块是浅色卡片包裹；`clientWidth == scrollWidth == 559`，长行在 708px 里不横向滚动 |
| 结构计数 | `ol` 5、`ul` 4、`pre` 3、`h1` 5、`figure` 0 | 该 id 的 figure 在服务端已转成 `p` + `img` |

**要点**：官方是「窄栏、大行高、弱块级强调」。手表端照抄不得行高（一屏放不下），但**行高和块级区分的方向是对的**。

## 5. 我们现在怎么排的（逐元素对照）

设备实测数值来自 `opus/642595384644861958`（同一篇文章的 opus 形态）。

| 元素 | 我们的实现 | 设备实测 | 差距 |
| --- | --- | --- | --- |
| 正文段 | `cell_article_textview.xml`：单 `TextView`，13sp，`marginHorizontal=6dp`、`marginVertical=2dp`，**未设行距** | 正文段 360×23px（单行） | 行高约 1.0–1.1，官方 1.7；13sp 在 320dpi 下 = 26px，可读但偏挤 |
| 标题段 | 只挂 `RelativeSizeSpan(24/17≈1.41)`，无加粗、无额外上下留白 | 「传统架构」360×**53**px（放大了，占两行） | 有字号差、没有字重和间距，视觉上像「大了点的正文」 |
| 无序列表 | `analyzeList` style=2 → 每项前缀 `"· "` | 每项一个 `TextView`，如 `"· login：…"`，**无左缩进、无悬挂缩进**，换行回最左边 | 官方有缩进 + 自绘符号 + 1.7 行高；我们只有个字符 |
| 有序列表 | style=1 → 前缀 `"N. "`，**整个列表是同一个段落** | 一个 `TextView` 高 **332px**，文本是 `"1. …\n2. …\n3. …"` | 前缀对，但整块不可分项、无缩进层级 |
| 列表层级 | **完全不读 `item.level`** | — | 二级列表与一级混在同一行 |
| 引用块 | 只把 `children[].text` 拼成一段 + `BackgroundColorSpan(正文色 33% alpha)` | — | 无左边框、无缩进、无引用标记，看着像「有底色的正文」 |
| 代码块 | `analyzeCode` 取 `code.content` 后**当普通文字**返回 | — | 无等宽、无底色、长行不横向滚动（360px 宽下手表必滚） |
| 图片 | 只显示 `urls[0]`，多于一张时右下角标「共 N 张图片」 | — | 多图不可同屏对比；`adjustViewBounds` + `wrap_content`，**长图没有最大高度** |
| 图注 | 无此概念（`caption` 被当正文段） | 图注与正文同字号同色 | 官方是小字居中弱化 |
| 链接卡 | `voteId != 0` 出投票卡；**`voteId == 0` 直接 `GONE`**（`OpusContentAdapter.kt:462-464`） | — | 真实数据里 COMMON 4 个 + EVA3_TOY 1 个全部整块消失，正文出现断口 |
| 分割线 | `para_type=3` → 走图片单元格 | — | 待核（未见实物） |
| 公式 | 直接输出 `latex_content` 源码 | — | 可接受（见 §8 不做） |
| 行内富文本 | TOPIC/EMOJI/WEB/AT 走 `OpusRichTextParser`；粗斜体走 `StyleSpan` | — | 已对（实测粗斜体出现 0 次，但不是我们的问题） |
| 缩进 | 不读 `format.indent`（273/320 段有值） | — | 中文长文缺首行缩进 |
| 表格 | 无 | 15 篇里 0 个 | 不需要 |

另有两处**死分支**（不是排版问题，顺手记下）：`OpusContentAdapter.kt:425-426` 的 `TYPE_VIDEO` 与 `:428-429` 的 `TYPE_ARTICLE` 都是空实现，而全仓没有任何解析器产出这两个 type。

## 6. 降级表现（四种情形，逐个说）

1. **opus 直取（主路径）** —— 结构最全（`para_type`、`item.level`、`font_size`、`format.indent` 都在），但**适配器把结构拍平了**。所有能力补齐都应该落在这条路径上。
2. **HTML 抓取兜底（`fetchDetailFromHtml` → `ArticleHtmlConverter`）** —— 实测三处丢：`<li>` 一个符号都不出；`<pre codecontent>` 的代码正文读不到；`figcaption`/图注混进正文。**它是兜底，不该指望它排版更好；但至少要保住「这是列表」「这是代码」。**
3. **旧版动态（`TYPE_DYNAMIC_OLD_STYLE` → `DynamicInfoActivity`）** —— 正文只有一段纯文本 `content`，**天然没有段落结构**。这是合理的降级：宁可一段平文，也不能空屏。已验证 `desc == null`（#379 那种纯视频动态）不会崩，能正常出视频卡。
4. **圆屏 / 小屏** —— 正文左右各只有 6dp 余量，圆角切边处容易贴边（**推测，未实测**）。有序列表整块 332px 已接近一屏可视高度（`recyclerView` 高 330px），列表越长越像「一堵墙」。圆屏是这批改动的第一约束：**任何新增留白都要先算 300×300 方屏和一屏圆屏放得下几行。**

**一句话的降级原则（建议写进口径）**：结构丢了就降成「带前缀的平文」，绝不允许「整块不显示」（链接卡 `GONE` 就是反例）。

## 7. 补强清单（按优先级）

工作量：S ≈ 半天内、M ≈ 1 天、L ≈ 2 天以上（含 L0/L1 验证）。

### P0：出现频率高 + 观感落差大 + 改动局部

| # | 项 | 改法 | 量 | 风险 |
| --- | --- | --- | --- | --- |
| P0-1 | **正文行距** | `cell_article_textview.xml` 加 `lineSpacingMultiplier`（建议 1.35–1.5，非官方 1.7） | S | 同一屏可见行数减少约 25–35%，滚动变长——**需要用户拍板** |
| P0-2 | **列表块级化** | `OpusParagraph` 保留 `items[]`（含 `order`/`level`），适配器让每项独立成行；缩进用 `leftMargin = 6dp + level*10dp`，配合悬挂缩进 | M | 改动解析模型 + 适配器两处；旧数据兼容（`items` 缺失时退化成现在的字符串） |
| P0-3 | **代码块** | 新增 `TYPE_CODE`，单元格用等宽 `Typeface.MONOSPACE` + 浅底卡片 + `HorizontalScrollView`（360px 宽必须能横滚） | M | 需新增一个 cell 布局；深色主题下底色要跟主题 |
| P0-4 | **链接卡不再消失** | `voteId == 0` 时渲染「[卡片] 标题」的可点行（有封面就小图），点开跳 `jump_url` | S–M | 有一个现成 `cell_dynamic_vote` 可参考；注意 `jump_url` 是协议相对地址 |

### P1：结构正确性，但出现频率中等

| # | 项 | 改法 | 量 |
| --- | --- | --- | --- |
| P1-1 | **标题块级化** | `font_size >= 24`（或 `font_level == xxLarge`）的段落独立成 `TYPE_HEADING`：加粗 + 上下各 6–8dp 留白，字号保持 1.41× | S |
| P1-2 | **引用块** | 左侧 2dp 竖线（`Drawable`）+ 左缩进 8dp + 弱化色；颜色别再只用 `BackgroundColorSpan` | S–M |
| P1-3 | **图注 + 多图** | 识别 `caption`/「（图片来源：…）」段：12sp、居中、弱化；多图从「只显示第一张 + 角标」改为纵向堆叠（手表宽度放不下并排） | M |
| P1-4 | **HTML 兜底补 li/ol 与 codecontent** | `ArticleHtmlConverter` 读 `<pre codecontent>` 属性；`<li>` 输出带层次的前缀（`"· "` / `"  · "`） | S |

### P2：可以做但收益有限

- **P2-1 首行缩进**：读 `format.indent.first_line_indent`，中文字号下缩进 2 字符。手表 360px 宽下每行字符少，缩进反而浪费宽度，建议**不做或只在手机宽屏做**。
- **P2-2 图片最大高度**：长图（1080×3000）会独占数屏，加一个 `maxHeight ≈ 1.2×屏宽` 的裁切 + 点击看全图。
- **P2-3 分割线实物核对**：`para_type=3` 现在走图片单元格，需先找到一条真实数据确认渲染结果再决定改不改。

## 8. 明确不做

| 项 | 理由 |
| --- | --- |
| 正文 WebView 通道 | 手表端内存与功耗都不允许；且实测官方排版本身很简单，`TextView` 方案够用 |
| 表格渲染 | 15 篇专栏 HTML 里 `table/tr/td` 全为 0，实测无需求 |
| 公式渲染（LaTeX） | 未在样本中出现；输出源码文本是可接受的降级 |
| 颜色按 `word.color` 上色 | 该字段是 `var(--Ga9, #2F3238)` 这类 CSS 变量串，只在浅色主题下成立；要做得按主题在 `color`/`dark_color` 间选，属单独一项（#379 已记此决策） |
| 对齐 `align` | 320 段里只有 1 段非 0，收益极低 |

## 9. 证据文件索引（`outputs/` 已 gitignore，不入库）

- `outputs/opus-layout-probe/corpus/` —— 15 份真实专栏 HTML + `corpus-manifest.json`
- `outputs/opus-layout-probe/agg.json` —— 12 篇可解析专栏的结构聚合
- `outputs/opus-layout-probe/ours-15868378.txt` / `ref-15868378.txt` —— 同一篇 HTML 的两套解析结果
- `outputs/opus-layout-probe/jvm/` —— `Main.java` / `Main2.java` / 已编译 classes（复跑解析用）
- 模拟器截图：`screenshot-emulator-5554-8.png`（标题段 + 正文）、`-11.png`（图注与「· login」列表）、`-12.png`…`-14.png`

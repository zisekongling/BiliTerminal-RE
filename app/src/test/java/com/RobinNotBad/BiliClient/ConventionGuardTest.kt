package com.RobinNotBad.BiliClient

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 把 `docs/agents/` 里那些「文档写了、但违反时不会有任何东西变红」的约定变成断言。
 *
 * 来路（26.11.22）：199 条硬性表述里只有 `verifyVersionConsistency` 有机器校验，
 * 其余全靠改动者读过文档并记得住。这里挑的都是**能精确判定、当前代码本来就干净**的条目——
 * 宁可少接几条，也不接一条动辄误报的（误报会训练人忽略红灯）。
 *
 * 判定前一律先 strip 注释：这些文档条目本身就在注释里互相解释，不 strip 会把说明文字当成违规。
 * strip 是**抹成等长空白**而不是删掉——删掉会让后面每一行整体前移，断言报的 `文件:行号`
 * 就对不上真实位置（26.11.26 实测过差 33 行，照着报错找过去是一段无关代码）。
 *
 * 路径约定同 `DebugActivityExportTest`：Gradle 单测工作目录是 `app/`。
 */
class ConventionGuardTest {

    private fun javaSources(): List<File> =
        File("src/main/java").walkTopDown()
            .filter { it.isFile && (it.extension == "kt" || it.extension == "java") }
            .toList()

    /** 把命中段抹成等长空白：换行与列位都保留，行号才和源文件对得上。 */
    private fun blankOut(text: String, pattern: Regex): String =
        pattern.replace(text) { m -> m.value.replace(Regex("[^\n]"), " ") }

    private fun stripJavaComments(text: String): String =
        blankOut(blankOut(text, Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL)), Regex("//[^\n]*"))

    private fun stripXmlComments(text: String): String =
        blankOut(text, Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL))

    /** 行号从 1 起，便于直接跳转。 */
    private fun hits(file: File, pattern: Regex, strip: (String) -> String = ::stripJavaComments): List<String> {
        if (!file.isFile) return emptyList()
        val body = strip(file.readText())
        return body.lines().withIndex()
            .filter { pattern.containsMatchIn(it.value) }
            .map { "${file.path}:${it.index + 1}  ${it.value.trim().take(120)}" }
    }

    /**
     * `docs/agents/dev-conventions.md`：统一走 `util/TerminalDialog.kt`，业务代码里不许裸写
     * `AlertDialog.Builder`（26.10.05 已全量迁移 17 处）。裸写会让弹窗样式与危险项标记各说各话。
     */
    @Test
    fun `除 TerminalDialog 外不出现 AlertDialog`() {
        val sources = javaSources()
        assertTrue("src/main/java 只扫到 ${sources.size} 个源文件，路径八成变了", sources.size > 400)

        // DialogSizing 是 TerminalDialog 的尺寸辅助类，合法持有 AlertDialog 类型。
        val allowed = setOf("TerminalDialog.kt", "DialogSizing.kt")
        val bad = sources.filter { it.name !in allowed }
            .flatMap { hits(it, Regex("\\bAlertDialog\\b")) }

        assertTrue(
            "这些位置仍在直接使用 AlertDialog，请改走 util/TerminalDialog.kt " +
                "（menu / singleChoice / confirm / alert 四型；破坏性项进 danger）：\n" +
                bad.joinToString("\n"),
            bad.isEmpty()
        )
    }

    /**
     * `docs/agents/dev-conventions.md`：`?attr/` 不能写进**颜色状态列表 / drawable XML**。
     * 两者在 API 19–22 上走原生 `TypedArray.getColor`，遇到主题属性会静默退成哨兵红 `#FFFF0000`。
     * `drawable-v21/` 这类带限定符的目录只在 API 21+ 被取，允许使用，所以不扫。
     */
    @Test
    fun `res_color 与 res_drawable 里不出现主题属性`() {
        val targets = listOf(File("src/main/res/color"), File("src/main/res/drawable"))
            .filter { it.isDirectory }
            .flatMap { dir -> dir.listFiles { f: File -> f.isFile && f.extension == "xml" }.orEmpty().toList() }
        assertTrue("只扫到 ${targets.size} 个颜色/drawable XML，路径八成变了", targets.size > 20)

        val bad = targets.flatMap { hits(it, Regex("\\?(android:)?attr/"), ::stripXmlComments) }
        assertTrue(
            "这些 drawable/color XML 里用了 ?attr/，API 19–22 会静默变成 #FFFF0000。\n" +
                "要么改用具体颜色资源，要么把这份放平到 -v21 等限定符目录里：\n" +
                bad.joinToString("\n"),
            bad.isEmpty()
        )
    }

    /**
     * `docs/agents/dev-conventions.md`：不要在 `values-notnight` 覆盖 `terminal_bgblack` / `bgblack`。
     * 冷启动窗口按**系统** uiMode 绘制，覆盖会让暗色用户先闪一帧白。
     */
    @Test
    fun `values_notnight 不覆盖 bgblack`() {
        val resRoot = File("src/main/res")
        val notnightDirs = resRoot.listFiles { f: File -> f.isDirectory && "notnight" in f.name }.orEmpty()
        assertTrue("找不到 values-notnight* 目录，路径或命名变了", notnightDirs.isNotEmpty())

        val bad = notnightDirs
            .flatMap { dir -> dir.listFiles { f: File -> f.isFile && f.extension == "xml" }.orEmpty().toList() }
            .flatMap { hits(it, Regex("name=\"(terminal_)?bgblack\""), ::stripXmlComments) }

        assertTrue(
            "values-notnight 里覆盖了 bgblack：冷启动窗口按系统 uiMode 绘制，暗色用户会先闪一帧白。\n" +
                bad.joinToString("\n"),
            bad.isEmpty()
        )
    }

    /**
     * `docs/agents/pitfalls.md`：设备档位参数一律从 `PerformanceManager` 取。
     * `GlideUtil` 的 `QUALITY_*` / `MAX_W_*` 已于 26.10.04 删除，任何调用点重新写死就又是「两处真相」。
     */
    @Test
    fun `设备档位常量不在 GlideUtil 之外被引用`() {
        val sources = javaSources()
        assertTrue("src/main/java 只扫到 ${sources.size} 个源文件，路径八成变了", sources.size > 400)

        val bad = sources.filter { !it.name.startsWith("GlideUtil") }
            .flatMap { hits(it, Regex("\\b(QUALITY|MAX_W)_[A-Z_]+\\b")) }

        assertTrue(
            "这些位置仍在引用设备档位常量，请改从 PerformanceManager 取：\n" +
                bad.joinToString("\n"),
            bad.isEmpty()
        )
    }

    /**
     * `docs/agents/pitfalls.md`：`SettingsKeys.PLAYER` / `PLAY_QN` 已收敛（26.10.04），
     * 新代码不要再写 `"player"` / `"play_qn"` 字面量。
     * 两处例外：`SettingsKeys.kt` 是常量定义本身；`SettingMainActivity.kt` 的 `"player"` 是菜单分组 id，不是 SP 键。
     * 第三处例外：`DisplaySamplePayload.kt` 的 `"player"` 是 `docs/display-samples.md` §2 规定的**页面类型枚举值**
     * （与 `shortvideo` / `reply` / `list` 并列），不是 SP 键，改成别的字面量服务端就不认了。
     */
    @Test
    fun `不再新写 player 与 play_qn 字面量`() {
        val sources = javaSources()
        assertTrue("src/main/java 只扫到 ${sources.size} 个源文件，路径八成变了", sources.size > 400)

        val allowed = mapOf(
            "SettingsKeys.kt" to setOf("\"player\"", "\"play_qn\""),
            "SettingMainActivity.kt" to setOf("\"player\""),
            "DisplaySamplePayload.kt" to setOf("\"player\""),
        )
        val bad = sources.flatMap { file ->
            val allowedLiterals = allowed[file.name].orEmpty()
            hits(file, Regex("\"(player|play_qn)\"")).filter { hit ->
                // hit 形如 "path:line  <code>"，从代码部分取出实际出现的字面量
                val code = hit.substringAfter("  ")
                allowedLiterals.none { code.contains(it) }
            }
        }

        assertTrue(
            "这些位置新写了 player / play_qn 字面量，请改用 SettingsKeys：\n" +
                bad.joinToString("\n"),
            bad.isEmpty()
        )
    }

    /**
     * `AGENTS.md`：单测任务名必须带 flavor 前缀（`testDebugUnitTest` 已不存在）。
     * 写错了 CI 会在「任务不存在」上失败，而那条报错很难一眼看出是任务名问题。
     */
    @Test
    fun `工作流里不出现裸单测任务名`() {
        val dir = File("../.github/workflows")
        val files = dir.listFiles { f: File -> f.isFile && (f.extension == "yml" || f.extension == "yaml") }.orEmpty()
        assertTrue("找不到 $dir，路径可能变了", files.isNotEmpty())

        val bad = files.flatMap { file ->
            val body = file.readText().lines()
                .joinToString("\n") { it.substringBefore('#') }   // 注释里说明「已不存在」是合法的
            body.lines().withIndex()
                .filter { Regex("test(Debug|Release)UnitTest").containsMatchIn(it.value) }
                .map { "${file.path}:${it.index + 1}  ${it.value.trim()}" }
        }

        assertTrue(
            "工作流里出现裸单测任务名，必须带 flavor 前缀（testStandardDebugUnitTest / testCoexistDebugUnitTest）：\n" +
                bad.joinToString("\n"),
            bad.isEmpty()
        )
    }

    /**
     * `AGENTS.md`：用户可见文案一律进 `res/values/strings.xml`。
     *
     * 只守**布局文件**这一面：`android:text` 之类写死中文是纯增量错误，没有"老代码例外"，
     * 而且 XML 静态可判。代码侧（`UiText.of("…")`）有 348 处 26.10.19 之前的存量，
     * 文档明确「迁移未覆盖的老代码可以留着，改到哪块顺手迁哪块」，所以不做一刀切。
     */
    @Test
    fun `布局里不写死中文文案`() {
        val layoutDir = File("src/main/res/layout")
        val files = layoutDir.listFiles { f: File -> f.isFile && f.extension == "xml" }.orEmpty().toList()
        assertTrue("找不到 $layoutDir 或目录为空，路径可能变了", files.size > 20)

        val bad = files.flatMap { hits(it, Regex("android:(text|hint|contentDescription|title)\\s*=\\s*\"[^\"]*[\\u4e00-\\u9fff]"), ::stripXmlComments) }
        assertTrue(
            "这些布局把中文写死在 android:text/hint/contentDescription 里，请改成 @string/…：\n" +
                bad.joinToString("\n"),
            bad.isEmpty()
        )
    }

    /**
     * `AGENTS.md`：不许 `git add -f` 绕过 `.gitignore`。
     *
     * `git ls-files -ci --exclude-standard` 一条命令就能列出「已被跟踪、但按规则本应忽略」的文件——
     * 出现任何一条都说明有人强推过被忽略的东西（本仓库 `.gitignore` 里有 `private/`、`outputs/`、
     * `.mcp.json` 这类含敏感内容的路径，误提交代价很高）。
     */
    @Test
    fun `没有被强推入库的忽略文件`() {
        val repoRoot = File("..")
        assertTrue("找不到 ${repoRoot.absolutePath} 下的 .git，路径可能变了", File(repoRoot, ".git").exists())

        val process = ProcessBuilder("git", "-C", repoRoot.absolutePath, "ls-files", "-ci", "--exclude-standard")
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText()
        val exit = process.waitFor()
        assertTrue("git ls-files 执行失败（exit=$exit）：$output", exit == 0)

        val offenders = output.lines().map { it.trim() }.filter { it.isNotEmpty() }
        assertTrue(
            "这些文件已被跟踪，但按 .gitignore 本应被忽略——说明用了 git add -f 强推。" +
                "确认里面不含 private/ 内容或凭据后，从索引里移除（git rm --cached <路径>）：\n" +
                offenders.joinToString("\n"),
            offenders.isEmpty()
        )
    }

    /**
     * `docs/agents/dev-conventions.md` 的「图标 / 矢量图」一节：加载图标必须走 `AppCompatResources`
     * （统一入口 `util/StringUtil.getDrawable`），**不许**用 `ContextCompat.getDrawable` /
     * `ResourcesCompat.getDrawable`——本项目开了 `vectorDrawables.useSupportLibrary`，
     * API&lt;21 没有 PNG 兜底，那两条在这里仍是原生加载路径，遇到 `<vector>` 直接抛
     * `Resources$NotFoundException`。
     *
     * 为什么补这条（26.11.26）：`VectorDrawableCompatTest` 只扫 `res/` 下的 XML，
     * **代码侧一直是靠记性守的**。26.11.24 给 GlideUtil 加占位图缓存时就用了
     * `ContextCompat.getDrawable`，成了全仓第一处，CI 全绿、无人发现。
     */
    @Test
    fun `代码侧取图不用 ContextCompat 或 ResourcesCompat`() {
        val sources = javaSources()
        assertTrue("src/main/java 只扫到 ${sources.size} 个源文件，路径八成变了", sources.size > 400)

        // SDK>=21 分支显式使用：那里要加载的是「含矢量的 selector」，AppCompatResources 解不了，
        // 与 VectorDrawableCompatTest 对 drawable/player_selector_progress.xml 的白名单同源。
        val allowed = setOf("HighEnergyProgressBar.kt")
        val bad = sources.filter { it.name !in allowed }
            .flatMap { hits(it, Regex("(ContextCompat|ResourcesCompat)\\.getDrawable\\b")) }

        assertTrue(
            "这些位置用 ContextCompat/ResourcesCompat 取图，API<21 的矢量资源会崩。" +
                "改走 AppCompatResources.getDrawable（或 util/StringUtil.getDrawable）：\n" +
                bad.joinToString("\n"),
            bad.isEmpty()
        )
    }

    /**
     * 占位图 / 兜底图不许直接传资源 id。
     *
     * Glide 的 `placeholder(int)` / `error(int)` 不是「记下 id 以后再用」——构建请求时会
     * `Context.getDrawable(resId)` 现解一份。Resources 的 drawable cache 在低内存下会被
     * `onTrimMemory` 整个清空，cache 一空就是每次 bind 重解一遍，`onBindViewHolder` 里直接把
     * 低端机打 OOM（控制台崩溃 #401：262156 B = 256×256×4 + Bitmap 头）。
     *
     * `setImageResource(R.mipmap.placeholder)` 是同一个坑的另一种写法：它同样现解一份位图，
     * 而且多在 `onBindViewHolder` 里调用（26.11.26 首轮改漏了 3 处）。
     *
     * 统一入口是 `GlideUtil.withPlaceholder(context, resId)`（一次设好占位 + 兜底）或
     * `GlideUtil.placeholderDrawable(context, resId)`（需要单独用一张 Drawable 时，配 `setImageDrawable`）。
     *
     * 只拦 `R.mipmap.*`：那是位图类资源，正是这条崩溃的来路；`R.drawable.*` 里多为 shape，
     * 本来就不占位图，一刀切会误报。`setImageResource` 只针对 `placeholder` 这一张——
     * 图标类（`morehide` / `danmakuon` / `loading_2233_error` 等）是 UI 状态切换，不在这条线上。
     */
    @Test
    fun `占位图不直传 mipmap 资源 id`() {
        val sources = javaSources()
        assertTrue("src/main/java 只扫到 ${sources.size} 个源文件，路径八成变了", sources.size > 400)

        val bad = sources.flatMap { hits(it, Regex("\\.(placeholder|error)\\(\\s*R\\.mipmap\\.")) } +
            sources.flatMap { hits(it, Regex("setImageResource\\(\\s*R\\.mipmap\\.placeholder\\b")) }
        assertTrue(
            "这些位置把 mipmap 资源 id 直接交给 placeholder/error/setImageResource，" +
                "低内存下每次 bind 都会重解位图。改用 GlideUtil.withPlaceholder(context, R.mipmap.*)，" +
                "或 setImageDrawable(GlideUtil.placeholderDrawable(context, R.mipmap.placeholder))：\n" +
                bad.joinToString("\n"),
            bad.isEmpty()
        )
    }
    /**
     * `TerminalDialog` 的工厂方法**只 create 不 show**，调用点必须自己接上 `.show()`。
     *
     * 为什么补这条（26.12.03）：缓存页 `showSortMenu()` 写了 `TerminalDialog.menu(...) { ... }`
     * 却没接 `.show()`，底部「排序」点了什么都不发生（T67 那次改动引入的回归）。
     * 26.11.x 踩过同款（`VideoInfoFragment` 的转发菜单），当时结论是「脚本扫全仓只有一处漏」，
     * 那是因为脚本不认**尾随 lambda**（`TerminalDialog.confirm(...) { ... }.show()` 被判成没接）。
     * 换成能配对括号、跳过尾随 lambda 与 `.apply/.also/.run/.let { }` 链的扫描后，又查出 5 处。
     *
     * 判定（宁可漏判也不误报——误报会训练人忽略红灯）：
     * - 调用链以 `.show()` 收尾 → 通过；
     * - `val x = ...` / `var x = ...` / `return ...` / 属性赋值 `x = ...` 把句柄交出去 → 通过，
     *   其中 `val/var` 那种还要求同文件里能找到 `x.show()`（ShareSheet 就是这种写法）；
     * - `progress(...)` 返回自带 `show()` 的句柄，不在扫描范围内。
     */
    @Test
    fun `TerminalDialog 的弹窗调用点都接了 show`() {
        val sources = javaSources()
        assertTrue("src/main/java 只扫到 ${sources.size} 个源文件，路径八成变了", sources.size > 400)

        val bad = sources
            .filter { it.name != "TerminalDialog.kt" }   // 工厂方法自己的定义本来就没有 .show()
            .flatMap { unshownDialogCalls(it) }

        assertTrue(
            "这些 TerminalDialog 调用既没接 .show()、也没把句柄交给变量或 return，" +
                "点下去不会有任何反应（工厂方法只 create 不 show）：\n" + bad.joinToString("\n"),
            bad.isEmpty()
        )
    }

    /** 返回「弹窗建了但没显示」的调用点，形如 `文件:行号  代码`。 */
    private fun unshownDialogCalls(file: File): List<String> {
        if (!file.isFile) return emptyList()
        val raw = file.readText()
        // 括号 / 花括号配对在抹掉字面量之后做：字符串里的括号不会打乱配对。
        val code = maskLiterals(raw)
        val out = mutableListOf<String>()
        for (name in DIALOG_FACTORIES) {
            val pattern = Regex("\\bTerminalDialog\\." + name + "\\s*\\(")
            for (m in pattern.findAll(code)) {
                val open = code.indexOf('(', m.range.first)
                val close = matchClose(code, open, '(', ')')
                val shown = close >= 0 && (chainTail(code, close + 1) == "show" || handedOutAndShown(code, m.range.first))
                if (shown) continue
                out += file.path + ":" + lineOf(raw, m.range.first) + "  " + snippet(raw, m.range.first)
            }
        }
        return out
    }

    /**
     * 句柄是否交出去显示了：`val x = …` / `var x = …` 还要同文件里真能找到 `x.show()`；
     * `return …` 与属性赋值 `x = …` 直接放行（负责显示的是另一处，比如 `getEposideChooseDialog`）。
     */
    private fun handedOutAndShown(code: String, callStart: Int): Boolean {
        val trimmed = code.substring(maxOf(0, callStart - 120), callStart).trimEnd()
        if (trimmed.endsWith("return") || trimmed.endsWith("->")) return true
        if (!trimmed.endsWith("=")) return false
        if (trimmed.endsWith("==") || trimmed.endsWith("!=") || trimmed.endsWith(">=") || trimmed.endsWith("<=")) return false
        val beforeEq = trimmed.dropLast(1).trimEnd()
        val name = beforeEq.takeLastWhile { it.isLetterOrDigit() || it == '_' }
        if (name.isEmpty()) return true                                  // `dialog = …`：属性赋值，交出去了
        val head = beforeEq.dropLast(name.length).trimEnd()
        if (!head.endsWith("val") && !head.endsWith("var")) return true   // 同上，不是新变量声明
        return code.contains(name + ".show(") ||
            code.contains(name + "!!.show(") ||
            code.contains(name + "?.show(")
    }

    /** 从 `)` 之后吃掉尾随 lambda 与作用域链，返回链尾名字（`show` = 已显示，`null` = 链断了）。 */
    private fun chainTail(code: String, from: Int): String? {
        var i = from
        while (true) {
            i = skipSpace(code, i)
            if (i >= code.length) return null
            if (code[i] == '{') {
                val end = matchClose(code, i, '{', '}')
                if (end < 0) return null
                i = end + 1
                continue
            }
            if (code[i] != '.') return null
            val nameStart = skipSpace(code, i + 1)
            val name = identifierAt(code, nameStart)
            if (name.isEmpty()) return null
            val afterName = skipSpace(code, nameStart + name.length)
            if (name in SCOPE_FUNCTIONS && afterName < code.length && code[afterName] == '{') {
                val end = matchClose(code, afterName, '{', '}')
                if (end < 0) return null
                i = end + 1
                continue
            }
            return name
        }
    }

    /** 抹掉字符串 / 字符 / 原始字符串与注释（等长空白、保行号）：配对括号不会被字面量里的括号带偏。 */
    private fun maskLiterals(text: String): String {
        val sb = StringBuilder(text)
        fun blankFrom(from: Int, to: Int) {
            for (k in from until to) if (sb[k] != '\n') sb[k] = ' '
        }
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '/' && i + 1 < text.length && text[i + 1] == '/') {
                var j = i
                while (j < text.length && text[j] != '\n') j++
                blankFrom(i, j)
                i = j
            } else if (c == '/' && i + 1 < text.length && text[i + 1] == '*') {
                var j = i + 2
                while (j + 1 < text.length && !(text[j] == '*' && text[j + 1] == '/')) j++
                val end = minOf(j + 2, text.length)
                blankFrom(i, end)
                i = end
            } else if (c == '"' && text.startsWith("\"\"\"", i)) {
                var j = i + 3
                while (j + 2 < text.length && !text.startsWith("\"\"\"", j)) j++
                val end = minOf(j + 3, text.length)
                blankFrom(i, end)
                i = end
            } else if (c == '"' || c == '\'') {
                var j = i + 1
                while (j < text.length) {
                    val d = text[j]
                    if (d == '\\') {
                        j += 2
                    } else if (d == c) {
                        j += 1
                        break
                    } else if (d == '\n') {
                        break
                    } else {
                        j += 1
                    }
                }
                val end = minOf(j, text.length)
                blankFrom(i, end)
                i = end
            } else {
                i += 1
            }
        }
        return sb.toString()
    }

    private fun matchClose(code: String, openIndex: Int, open: Char, close: Char): Int {
        if (openIndex < 0) return -1
        var depth = 0
        for (i in openIndex until code.length) {
            val c = code[i]
            if (c == open) {
                depth++
            } else if (c == close) {
                depth--
                if (depth == 0) return i
            }
        }
        return -1
    }

    private fun skipSpace(code: String, from: Int): Int {
        var i = from
        while (i < code.length && code[i].isWhitespace()) i++
        return i
    }

    private fun identifierAt(code: String, from: Int): String {
        var i = from
        while (i < code.length && (code[i].isLetterOrDigit() || code[i] == '_')) i++
        return code.substring(from, i)
    }

    private fun lineOf(text: String, index: Int): Int =
        text.substring(0, minOf(index, text.length)).count { it == '\n' } + 1

    private fun snippet(text: String, index: Int): String {
        val start = text.lastIndexOf('\n', index - 1) + 1
        val end = text.indexOf('\n', index).let { if (it < 0) text.length else it }
        return text.substring(start, end).trim().take(120)
    }

    private companion object {
        /** `TerminalDialog` 里「建好要调用方自己 show」的工厂方法；`progress` 返回自带 show 的句柄，不在此列。 */
        val DIALOG_FACTORIES = listOf("menu", "actionList", "singleChoice", "confirm", "choice", "input", "alert")

        /** 作用域函数：`x.apply { … }.show()` 中间会夹一个花括号块。 */
        val SCOPE_FUNCTIONS = setOf("apply", "also", "run", "let")
    }
}

package com.RobinNotBad.BiliClient.ui.appearance.theme

import com.RobinNotBad.BiliClient.R
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * 校验结果：区分阻断性错误与非阻断降级警告。
 * 旧文案保留在 errors/warnings；新增提示走资源化的 messageErrors/messageWarnings，由界面格式化。
 */
data class ThemeValidationResult(
    val errors: List<String>,
    val warnings: List<String>,
    val messageErrors: List<ThemeMessage> = emptyList(),
    val messageWarnings: List<ThemeMessage> = emptyList()
) {
    val isValid: Boolean get() = errors.isEmpty() && messageErrors.isEmpty()
}

/**
 * 主题协议与 `.rebtheme` 容器安全校验器（API 19 兼容）。
 */
object ThemeValidator {

    const val PARTIAL_CAPABILITY = "theme.partial_v1"
    const val SUPPORTED_SCHEMA_VERSION = 1
    const val MAX_INHERITANCE_DEPTH = 8
    const val MAX_ZIP_ENTRIES = 256
    const val MAX_SINGLE_FILE_BYTES = 4 * 1024 * 1024
    const val MAX_TOTAL_UNCOMPRESSED_BYTES = 16 * 1024 * 1024
    const val MAX_COMPRESSION_RATIO = 50.0

    private val ID_REGEX = Regex("^[a-z0-9]+(\\.[a-z0-9_-]+)+$")
    private val SETTING_ID_REGEX = Regex("^[a-zA-Z0-9_.-]+$")

    val KNOWN_HOST_CAPABILITIES: Set<String> = setOf(
        "colors.semantic",
        "typography.scale",
        "shapes.radius",
        "shapes.stroke",
        "effects.glass",
        "effects.ambient_glow",
        "effects.background_scrim",
        PARTIAL_CAPABILITY,
        ThemeHostGlyphs.CAP,
        "layout.template",
        "layout.dsl_v2",
        PlayerHudContract.CAPABILITY,
        ThemeHardwareSpec.CAP,
        PlayerControlScene.CAPABILITY,
        MenuSurfaceContract.CAPABILITY,
        MenuSurfaceContract.FAN_CAPABILITY,
        CornerShortcuts.CAPABILITY,
        InAppNoticePresentation.CAPABILITY,
        InAppNoticePresentation.SHAKE,
        DialogPresentation.CAPABILITY,
        MessageComposerSpec.CAPABILITY,
        ScrollOverlaySpec.CAP,
        WatchComfort.CAPABILITY,
        ListPageSurfaceContract.CAPABILITY,
        NativeFrameContract.CAPABILITY,
        DashboardLayout.CAPABILITY,
        ThemeModuleSlot.CAPABILITY,
        LayoutVariants.CAPABILITY,
        "motion.transition",
        "settings.declarative",
        ThemeSettingsForm.CAPABILITY,
        "scope.page",
        "scope.component"
    ) + NativeThemeModules.CAPABILITIES

    private val FORBIDDEN_EXTENSIONS: Set<String> = setOf(
        ".dex", ".apk", ".so", ".jar", ".class", ".js", ".mjs", ".cjs",
        ".lua", ".sh", ".bat", ".cmd", ".ps1", ".py", ".exe", ".dll", ".dylib"
    )

    private val SENSITIVE_TOKENS: List<String> = listOf(
        "SESSDATA", "bili_jct", "DedeUserID", "/storage/emulated/", "/data/user/", "C:\\Users\\"
    )

    /** 校验主题定义本身及其继承链、宿主能力、数值范围、页面操作边界与专属设置。 */
    fun validateDefinition(
        definition: ThemeDefinition,
        lookupTheme: (String) -> ThemeDefinition? = { null },
        pageRegistry: PageRegistry = DefaultHostExtensionRegistry,
        actionRegistry: ActionRegistry = DefaultHostExtensionRegistry,
        hostCapabilities: Set<String> = KNOWN_HOST_CAPABILITIES
    ): ThemeValidationResult {
        val errors = ArrayList<String>()
        val warnings = ArrayList<String>()
        val messageErrors = ArrayList<ThemeMessage>()
        val messageWarnings = ArrayList<ThemeMessage>()
        val m = definition.manifest
        errors += definition.nativeModules.validate(definition)
        definition.cornerShortcuts?.let { errors += it.validate(definition) }
        if ((DialogPresentation.CAPABILITY in m.requires) != (definition.dialogPresentation != null)) {
            errors.add("dialogPresentation 与 requires: dialog.presentation_v1 必须同时声明")
        }
        if ((MessageComposerSpec.CAPABILITY in m.requires) != (definition.messageComposer != null)
            || definition.messageComposer?.valid() == false) {
            errors.add("messageComposer 必须与 requires 中的 message.composer_v1 同时声明并使用有效的原生槽位")
        }
        definition.scrollOverlay?.let {
            if (ScrollOverlaySpec.CAP !in m.requires) errors.add("scrollOverlay 须声明 requires: ${ScrollOverlaySpec.CAP}")
            runCatching { it.check() }.exceptionOrNull()?.let { e -> errors.add(e.message ?: "scrollOverlay 非法") }
        }
        errors.addAll(ThemeModuleSlot.validate(definition))

        if (m.schemaVersion != SUPPORTED_SCHEMA_VERSION) {
            errors.add("不支持的协议版本 schemaVersion=${m.schemaVersion}")
        }
        if (!ID_REGEX.matches(m.id)) {
            errors.add("主题 ID 格式非法：${m.id}")
        }
        if (m.name.isBlank() || m.name.length > 64) {
            errors.add("主题名称缺失或过长")
        }
        if (m.author.isBlank() || m.author.length > 64) {
            errors.add("主题作者缺失或过长")
        }
        if (m.version.isBlank()) {
            errors.add("主题版本号缺失")
        }

        definition.hardwareInput?.let {
            if (ThemeHardwareSpec.CAP !in m.optional && ThemeHardwareSpec.CAP !in m.requires)
                errors.add("hardwareInput 必须声明 ${ThemeHardwareSpec.CAP}")
            if (!it.valid()) errors.add("hardwareInput 字段超出允许范围")
        }

        // 继承链循环与深度检测
        if (m.extendsThemeId != null && !ID_REGEX.matches(m.extendsThemeId)) {
            messageErrors.add(ThemeMessage(R.string.msg_theme_invalid_parent_id, listOf(m.extendsThemeId)))
        }
        if (PARTIAL_CAPABILITY in m.requires && m.extendsThemeId == null) {
            messageErrors.add(ThemeMessage(R.string.msg_theme_partial_extends_required))
        }
        if (PARTIAL_CAPABILITY in m.optional) {
            messageErrors.add(ThemeMessage(R.string.msg_theme_partial_requires_required))
        }
        checkInheritanceCycle(definition, lookupTheme, errors, messageWarnings)

        // 能力声明校验
        for (req in m.requires) {
            if (req !in hostCapabilities) {
                errors.add("缺少必需宿主能力：$req")
            }
        }
        for (opt in m.optional) {
            if (opt !in hostCapabilities) {
                warnings.add("宿主不支持可选能力（将静态回退）：$opt")
            }
        }

        if ((InAppNoticePresentation.SHAKE in m.optional || InAppNoticePresentation.SHAKE in m.requires) &&
            InAppNoticePresentation.CAPABILITY !in m.requires)
            errors.add("notice.shake_dismiss_v1 需要 notice.presentation_v1")
        val notice = definition.noticePresentation
        if ((notice != null) != (InAppNoticePresentation.CAPABILITY in m.requires) || notice?.valid() == false)
            errors.add("noticePresentation 必须与 manifest.requires 的 notice.presentation_v1 同时声明且样式合法")
        definition.watchComfort?.let { comfort ->
            if (WatchComfort.CAPABILITY !in m.optional && WatchComfort.CAPABILITY !in m.requires) {
                errors.add("watchComfort 必须声明 watch.comfort_v1")
            }
            if (comfort.roundInsetDp !in 0..24) errors.add("watchComfort.roundInsetDp 仅可为 0–24 的整数")
        }
        if (definition.dashboard != null &&
            (DashboardLayout.CAPABILITY !in m.requires && DashboardLayout.CAPABILITY !in m.optional)) {
            errors.add("dashboard 必须声明 ${DashboardLayout.CAPABILITY}")
        }

        // 令牌数值范围检查
        validateTokens("dark", definition.darkTokens, errors)
        validateTokens("light", definition.lightTokens, errors)

        // 页面覆盖边界校验：禁止跨页操作、禁止修改伪装页、禁止隐藏必留入口
        for (ov in definition.pageOverrides) {
            val page = pageRegistry.getPage(ov.pageId)
            if (page == null) {
                errors.add("页面覆盖引用了未登记页面：${ov.pageId}")
                continue
            }
            if (page.isolatedTheme) {
                errors.add("页面 ${ov.pageId} 属于独立隔离主题，禁止外部主题覆盖")
            }
            if (ov.layoutTemplate != null && ov.layoutTemplate !in page.allowedTemplates) {
                errors.add("页面 ${ov.pageId} 不支持模板：${ov.layoutTemplate}")
            }
            for (hidden in ov.hiddenComponents) {
                if (hidden in page.requiredComponents) {
                    errors.add("页面 ${ov.pageId} 禁止隐藏必留组件：$hidden")
                }
            }
            for (actionId in ov.requestedActions) {
                if (!actionRegistry.isActionAllowedOnPage(ov.pageId, actionId)) {
                    errors.add("页面 ${ov.pageId} 禁止引入跨页或未授权操作：$actionId")
                }
            }
            validateTokens("page:${ov.pageId}", ov.tokens, errors)
        }

        // Layout DSL v2 声明映射校验（禁止覆写隔离页面、路径必须位于 layouts/*.json）
        if (!PlayerControlScene.validTargets(definition.layoutOverrides.keys)) errors.add("播放器控制层必须完整声明四个画面")
        for ((targetKey, relPath) in definition.layoutOverrides) {
            if (!relPath.startsWith("layouts/") || !relPath.endsWith(".json") || relPath.contains("..")) {
                errors.add("layouts[$targetKey] 路径非法：$relPath")
            }
            val page = pageRegistry.getPage(targetKey)
            if (page != null && page.isolatedTheme) {
                errors.add("页面 $targetKey 属于独立隔离主题，禁止外部 Layout DSL 覆盖")
            }
        }

        // 主题专属设置校验
        errors.addAll(ThemeSettingsForm.validate(definition.settings, definition.manifest.requires))
        val settingIds = HashSet<String>()
        for (setting in definition.settings) {
            if (!SETTING_ID_REGEX.matches(setting.id)) {
                errors.add("设置项 ID 非法：${setting.id}")
            } else if (!settingIds.add(setting.id)) {
                errors.add("设置项 ID 重复：${setting.id}")
            }
            if (setting.bindTarget != null &&
                (setting.bindTarget.startsWith("global.") || setting.bindTarget.startsWith("prefs."))
            ) {
                errors.add("主题设置项 ${setting.id} 禁止绑定宿主全局键：${setting.bindTarget}")
            }
            if (setting.type == ThemeSettingType.SLIDER) {
                val lo = setting.min
                val hi = setting.max
                val dv = setting.defaultValue.toFloatOrNull()
                if (lo == null || hi == null || dv == null || lo >= hi || dv < lo || dv > hi) {
                    errors.add("滑动条设置 ${setting.id} 范围或默认值非法")
                }
            }
        }

        return ThemeValidationResult(
            errors = errors,
            warnings = warnings,
            messageErrors = messageErrors,
            messageWarnings = messageWarnings
        )
    }

    private fun checkInheritanceCycle(
        root: ThemeDefinition,
        lookup: (String) -> ThemeDefinition?,
        errors: MutableList<String>,
        messageWarnings: MutableList<ThemeMessage>
    ) {
        val visited = LinkedHashSet<String>()
        visited.add(root.manifest.id)
        var parentId = root.manifest.extendsThemeId
        var depth = 0
        while (parentId != null) {
            depth++
            if (depth > MAX_INHERITANCE_DEPTH) {
                errors.add("主题继承深度超过上限 $MAX_INHERITANCE_DEPTH")
                return
            }
            if (!visited.add(parentId)) {
                errors.add("检测到主题循环继承：${visited.joinToString(" -> ")} -> $parentId")
                return
            }
            val parent = lookup(parentId)
            if (parent == null) {
                if (PARTIAL_CAPABILITY in root.manifest.requires) {
                    messageWarnings.add(ThemeMessage(
                        R.string.msg_theme_partial_parent_missing,
                        listOf(visited.joinToString(" -> "))
                    ))
                }
                return
            }
            parentId = parent.manifest.extendsThemeId
        }
    }

    private fun validateTokens(tag: String, tokens: DesignTokens, errors: MutableList<String>) {
        checkRange(tag, "cardRadiusDp", tokens.shapes.cardRadiusDp, 0f, 999f, errors)
        checkRange(tag, "buttonRadiusDp", tokens.shapes.buttonRadiusDp, 0f, 999f, errors)
        checkRange(tag, "dialogRadiusDp", tokens.shapes.dialogRadiusDp, 0f, 999f, errors)
        checkRange(tag, "cardStrokeDp", tokens.shapes.cardStrokeDp, 0f, 8f, errors)
        checkRange(tag, "pageTitleSp", tokens.typography.pageTitleSp, 8f, 32f, errors)
        checkRange(tag, "cardTitleSp", tokens.typography.cardTitleSp, 8f, 32f, errors)
        checkRange(tag, "bodySp", tokens.typography.bodySp, 8f, 32f, errors)
        checkRange(tag, "captionSp", tokens.typography.captionSp, 8f, 32f, errors)
        checkRange(tag, "lineSpacingMultiplier", tokens.typography.lineSpacingMultiplier, 0.7f, 2.0f, errors)
        checkIntRange(tag, "backgroundScrimPercent", tokens.effects.backgroundScrimPercent, 0, 100, errors)
        checkRange(tag, "cardElevationDp", tokens.effects.cardElevationDp, 0f, 12f, errors)
    }

    private fun checkRange(
        tag: String,
        name: String,
        token: TokenValue<Float>,
        min: Float,
        max: Float,
        errors: MutableList<String>
    ) {
        if (token is TokenValue.Explicit<Float>) {
            val v = token.value
            if (v.isNaN() || v < min || v > max) {
                errors.add("$tag.$name 超出允许范围 [$min, $max]：$v")
            }
        }
    }

    private fun checkIntRange(
        tag: String,
        name: String,
        token: TokenValue<Int>,
        min: Int,
        max: Int,
        errors: MutableList<String>
    ) {
        if (token is TokenValue.Explicit<Int>) {
            val v = token.value
            if (v < min || v > max) {
                errors.add("$tag.$name 超出允许范围 [$min, $max]：$v")
            }
        }
    }

    /** 扫描导出文本是否包含禁止外泄的账号凭据或本机绝对路径。 */
    fun checkSensitiveLeak(serialized: String): List<String> {
        val hits = ArrayList<String>()
        for (token in SENSITIVE_TOKENS) {
            if (serialized.contains(token)) {
                hits.add("导出内容包含敏感信息或本机路径：$token")
            }
        }
        return hits
    }

    /** 安全读取并校验 `.rebtheme` ZIP 输入流，返回条目内容映射或错误列表。 */
    fun readSecureZip(input: InputStream): Pair<Map<String, ByteArray>, List<String>> {
        val errors = ArrayList<String>()
        val entries = LinkedHashMap<String, ByteArray>()
        var count = 0
        var totalBytes = 0L

        val zis = ZipInputStream(input)
        try {
            while (true) {
                val entry = zis.nextEntry ?: break
                count++
                if (count > MAX_ZIP_ENTRIES) {
                    errors.add("ZIP 条目数量超过上限 $MAX_ZIP_ENTRIES")
                    break
                }
                val name = entry.name
                if (entry.isDirectory || name.endsWith("/")) {
                    zis.closeEntry()
                    continue
                }
                if (name.startsWith("/") || name.startsWith("\\") || name.contains("\\") ||
                    (name.length >= 2 && name[1] == ':')
                ) {
                    errors.add("非法路径（绝对路径或反斜杠）：$name")
                    zis.closeEntry()
                    continue
                }
                val parts = name.split("/")
                var hasTraversal = false
                for (p in parts) {
                    if (p.isEmpty() || p == "." || p == "..") {
                        hasTraversal = true
                        break
                    }
                }
                if (hasTraversal) {
                    errors.add("非法路径穿越：$name")
                    zis.closeEntry()
                    continue
                }
                if (entries.containsKey(name)) {
                    errors.add("ZIP 内存在重复文件：$name")
                    zis.closeEntry()
                    continue
                }
                val lower = name.lowercase(Locale.ROOT)
                var forbidden = false
                for (ext in FORBIDDEN_EXTENSIONS) {
                    if (lower.endsWith(ext)) {
                        errors.add("禁止携带可执行或脚本文件：$name")
                        forbidden = true
                        break
                    }
                }
                if (forbidden) {
                    zis.closeEntry()
                    continue
                }

                // 边读边控字节上限，防止伪造 zip header 触发压缩炸弹 OOM
                val buf = ByteArray(8192)
                val out = ByteArrayOutputStream()
                var fileBytes = 0
                var exceeded = false
                while (true) {
                    val read = zis.read(buf)
                    if (read <= 0) break
                    fileBytes += read
                    if (fileBytes > MAX_SINGLE_FILE_BYTES) {
                        errors.add("单文件解压体积超过上限：$name")
                        exceeded = true
                        break
                    }
                    totalBytes += read
                    if (totalBytes > MAX_TOTAL_UNCOMPRESSED_BYTES) {
                        errors.add("总解压体积超过上限 $MAX_TOTAL_UNCOMPRESSED_BYTES bytes")
                        exceeded = true
                        break
                    }
                    out.write(buf, 0, read)
                }
                zis.closeEntry()
                if (exceeded) {
                    if (totalBytes > MAX_TOTAL_UNCOMPRESSED_BYTES) break
                    continue
                }
                val compressed = entry.compressedSize
                if (compressed > 0 && (fileBytes.toDouble() / compressed.toDouble()) > MAX_COMPRESSION_RATIO) {
                    errors.add("疑似压缩炸弹（压缩比超限）：$name")
                    continue
                }
                entries[name] = out.toByteArray()
            }
        } catch (e: Exception) {
            errors.add("读取 ZIP 失败：${e.message}")
        } finally {
            try {
                zis.close()
            } catch (_: Exception) {
            }
        }
        return entries to errors
    }
}

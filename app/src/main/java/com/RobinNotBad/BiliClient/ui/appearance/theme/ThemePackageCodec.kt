package com.RobinNotBad.BiliClient.ui.appearance.theme

import com.RobinNotBad.BiliClient.R
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** `.rebtheme` 导入结果：包含解码后的主题与校验结论。 */
data class ThemeImportResult(
    val definition: ThemeDefinition?,
    val validation: ThemeValidationResult
) {
    val isSuccess: Boolean get() = definition != null && validation.isValid
}

/**
 * `.rebtheme` 协议编解码器（纯 Kotlin + `org.json`，兼容 Android API 19）。
 *
 * - 安装时一次性解码与校验，禁止在列表绑定或绘制帧中调用。
 * - 导出时强制执行脱敏检查，不携带用户账号、本机路径或未授权资源。
 */
object ThemePackageCodec {

    fun decodeZip(
        input: InputStream,
        source: ThemeSource = ThemeSource.IMPORTED,
        lookupTheme: (String) -> ThemeDefinition? = { null }
    ): ThemeImportResult {
        val (entries, zipErrors) = ThemeValidator.readSecureZip(input)
        val errors = ArrayList(zipErrors)
        val manifestBytes = entries["manifest.json"]
        val themeBytes = entries["theme.json"]
        if (manifestBytes == null) errors.add("缺少必填文件 manifest.json")
        if (themeBytes == null) errors.add("缺少必填文件 theme.json")
        if (errors.isNotEmpty()) {
            return ThemeImportResult(null, ThemeValidationResult(errors, emptyList()))
        }

        val manifestText = manifestBytes!!.toString(Charsets.UTF_8)
        val themeText = themeBytes!!.toString(Charsets.UTF_8)
        val leakErrors = ThemeValidator.checkSensitiveLeak(manifestText + "\n" + themeText)
        if (leakErrors.isNotEmpty()) {
            return ThemeImportResult(null, ThemeValidationResult(leakErrors, emptyList()))
        }

        return try {
            val manifestJson = JSONObject(manifestText)
            val themeJson = JSONObject(themeText)
            val definition = decodeJson(manifestJson, themeJson, source)
            val validation = ThemeValidator.validateDefinition(definition, lookupTheme)
            val allErrors = ArrayList(validation.errors)
            val messageErrors = ArrayList(validation.messageErrors)
            if (ThemeValidator.PARTIAL_CAPABILITY in definition.manifest.requires) {
                // 覆盖包如显式声明文件，文件必须位于本包正确分类；要继承则省略该键。
                fun asset(path: String, prefix: String) {
                    if (!isSafeExtraEntryPath(path) || !path.startsWith(prefix) || path !in entries)
                        messageErrors.add(ThemeMessage(R.string.msg_theme_partial_asset_invalid, listOf(path, prefix)))
                }
                fun tokens(t: DesignTokens) {
                    (t.typography.fontAssetPath as? TokenValue.Explicit)?.let { asset(it.value, "assets/fonts/") }
                    (t.effects.backgroundAssetPath as? TokenValue.Explicit)?.let { asset(it.value, "assets/backgrounds/") }
                }
                // 对输入原值做校验，不能先转为 Int 再把 30.6、字符串或无效对象静默截断。
                fun block(raw: JSONObject?) {
                    if (raw == null) return
                    if (raw.has("spacing")) {
                        val spacing = raw.optJSONObject("spacing")
                        if (spacing == null) messageErrors.add(ThemeMessage(R.string.msg_theme_partial_spacing_object)) else {
                            for (key in listOf("paddingHPercent", "paddingTopPercent", "paddingBottomPercent")) {
                                if (!spacing.has(key)) continue
                                val v = spacing.opt(key)
                                if (!(v is Int && v in 0..30) &&
                                    !(v is String && v in setOf("@inherit", "@follow", "@reset", "@off")))
                                    messageErrors.add(ThemeMessage(R.string.msg_theme_partial_spacing_invalid, listOf(key)))
                            }
                        }
                    }
                    if (raw.has("cardSvg")) asset(raw.optJSONObject("cardSvg")?.optString("asset") ?: "", "assets/icons/")
                }
                block(themeJson)
                block(themeJson.optJSONObject("light"))
                val pages = themeJson.optJSONObject("pages")
                pages?.keys()?.forEach { block(pages.optJSONObject(it)) }
                val rules = themeJson.optJSONArray("rules")
                if (rules != null) for (i in 0 until rules.length()) block(rules.optJSONObject(i)?.optJSONObject("apply"))
                tokens(definition.darkTokens)
                tokens(definition.lightTokens)
                definition.screenRules.forEach { tokens(it.applyTokens) }
                definition.pageOverrides.forEach { ov ->
                    tokens(ov.tokens); ov.cardSvg?.let { asset(it.assetPath, "assets/icons/") }
                }
                definition.cardSvg?.let { asset(it.assetPath, "assets/icons/") }
                definition.iconOverrides.values.forEach { asset(it, "assets/icons/") }
            }
            // 校验 ZIP 内所有声明与携带的 layouts/*.json 符合 Layout DSL v2 规范
            for ((targetKey, relPath) in definition.layoutOverrides) {
                val layoutBytes = entries[relPath]
                if (layoutBytes == null) {
                    allErrors.add("layouts[$targetKey] 声明的布局文件缺失：$relPath")
                } else {
                    val parsed = ThemeLayoutParser.parse(layoutBytes.toString(Charsets.UTF_8))
                    if (parsed.document != null) {
                        val doc = parsed.document
                        if (doc.variants.isNotEmpty() && LayoutVariants.CAPABILITY !in
                            (definition.manifest.requires + definition.manifest.optional))
                            allErrors += "layouts[$targetKey]: 未声明 ${LayoutVariants.CAPABILITY}"
                        val partial = ThemeValidator.PARTIAL_CAPABILITY in definition.manifest.requires
                        fun checkLayoutAssets(node: LayoutNode) {
                            node.svgAsset?.let { if (!isSafeExtraEntryPath(it) || it !in entries)
                                messageErrors.add(ThemeMessage(R.string.msg_theme_partial_layout_asset_missing, listOf(targetKey, it))) }
                            node.children.forEach(::checkLayoutAssets)
                        }
                        for (view in doc.allViews()) {
                            if (ThemeHostGlyphs.usedBy(view.root) && (targetKey == MenuSurfaceContract.TARGET ||
                                ThemeHostGlyphs.CAP !in definition.manifest.requires + definition.manifest.optional))
                                allErrors.add("layouts[$targetKey]: hostGlyph requires a labelled DSL button and ${ThemeHostGlyphs.CAP}; menu.surface uses showIcons")
                            if (partial) checkLayoutAssets(view.root)
                            allErrors.addAll(PlayerHudContract.validate(view, targetKey, definition))
                            allErrors.addAll(MenuSurfaceContract.validate(view, targetKey, definition))
                        }
                        allErrors.addAll(ListPageSurfaceContract.checkMapping(doc, targetKey, definition))
                        allErrors.addAll(NativeFrameContract.checkMapping(doc, targetKey, definition))
                    }
                    if (!parsed.isValid) {
                        allErrors.add("layouts[$targetKey] ($relPath) 校验失败：${parsed.errors.joinToString("; ")}")
                    }
                }
            }
            val mergedValidation = ThemeValidationResult(
                allErrors,
                validation.warnings,
                messageErrors,
                validation.messageWarnings
            )
            ThemeImportResult(if (mergedValidation.isValid) definition else null, mergedValidation)
        } catch (e: Exception) {
            ThemeImportResult(null, ThemeValidationResult(listOf("JSON 解析异常：${e.message}"), emptyList()))
        }
    }

    fun encodeZip(definition: ThemeDefinition, extraFiles: Map<String, ByteArray> = emptyMap()): ByteArray {
        val manifestStr = encodeManifest(definition.manifest).toString(2)
        val themeStr = encodeTheme(definition).toString(2)
        val leakErrors = ThemeValidator.checkSensitiveLeak(manifestStr + "\n" + themeStr)
        if (leakErrors.isNotEmpty()) {
            throw IllegalArgumentException(leakErrors.joinToString("; "))
        }
        val payloads = LinkedHashMap<String, ByteArray>()
        payloads["manifest.json"] = manifestStr.toByteArray(Charsets.UTF_8)
        payloads["theme.json"] = themeStr.toByteArray(Charsets.UTF_8)
        for ((path, bytes) in extraFiles.toSortedMap()) {
            if (!isSafeExtraEntryPath(path)) {
                throw IllegalArgumentException("非法主题资源路径：$path")
            }
            if (path.endsWith(".svg") || path.endsWith(".json")) {
                val assetLeaks = ThemeValidator.checkSensitiveLeak(bytes.toString(Charsets.UTF_8))
                if (assetLeaks.isNotEmpty()) {
                    throw IllegalArgumentException(assetLeaks.joinToString("; "))
                }
            }
            payloads[path] = bytes
        }
        for ((targetKey, relPath) in definition.layoutOverrides) {
            if (!payloads.containsKey(relPath)) {
                throw IllegalArgumentException("layouts[$targetKey] 声明的布局文件缺失：$relPath")
            }
        }
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            for ((path, bytes) in payloads) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    /** 仅允许 `layouts/` 与 `assets/` 下的安全相对路径，禁止覆盖标准入口或越出主题根目录。 */
    private fun isSafeExtraEntryPath(path: String): Boolean {
        if (path.isEmpty() || path.startsWith("/") || path.contains('\\') || path.contains("..")) return false
        if (!path.startsWith("layouts/") && !path.startsWith("assets/")) return false
        return path.split('/').none { it.isEmpty() || it == "." }
    }

    fun decodeZipBytes(
        bytes: ByteArray,
        source: ThemeSource = ThemeSource.IMPORTED,
        lookupTheme: (String) -> ThemeDefinition? = { null }
    ): ThemeImportResult = decodeZip(ByteArrayInputStream(bytes), source, lookupTheme)

    fun decodeJson(manifestObj: JSONObject, themeObj: JSONObject, source: ThemeSource): ThemeDefinition {
        val manifest = ThemeManifest(
            schemaVersion = manifestObj.optInt("schemaVersion", -1),
            id = manifestObj.optString("id", ""),
            name = manifestObj.optString("name", ""),
            author = manifestObj.optString("author", ""),
            version = manifestObj.optString("version", ""),
            minHostVersion = manifestObj.optString("minHostVersion", "").ifEmpty { null },
            extendsThemeId = manifestObj.optString("extends", "").ifEmpty { null },
            requires = readStringList(manifestObj.optJSONArray("requires")),
            optional = readStringList(manifestObj.optJSONArray("optional")),
            supportedScopes = readStringList(manifestObj.optJSONArray("supportedScopes")).toSet()
                .ifEmpty { setOf("global") },
            source = source,
            moduleExports = if (!manifestObj.has("moduleExports")) null else {
                val arr = manifestObj.optJSONArray("moduleExports") ?: error("moduleExports 必须为字符串数组")
                (0 until arr.length()).map { arr.opt(it) as? String ?: error("moduleExports 项必须为字符串") }
            }
        )
        val darkTokens = decodeDesignTokens(themeObj)
        val lightObj = themeObj.optJSONObject("light")
        val lightTokens = if (lightObj != null) decodeDesignTokens(lightObj) else darkTokens

        val pageOverrides = ArrayList<PageOverrideDef>()
        val pagesObj = themeObj.optJSONObject("pages")
        if (pagesObj != null) {
            val keys = pagesObj.keys()
            while (keys.hasNext()) {
                val pageId = keys.next()
                val pObj = pagesObj.optJSONObject(pageId) ?: continue
                pageOverrides.add(
                    PageOverrideDef(
                        pageId = pageId,
                        regionId = pObj.optString("region", "").ifEmpty { null },
                        componentId = pObj.optString("component", "").ifEmpty { null },
                        layoutTemplate = pObj.optString("template", "").ifEmpty { null },
                        reorderedComponents = readStringList(pObj.optJSONArray("reorderedComponents")),
                        hiddenComponents = readStringList(pObj.optJSONArray("hiddenComponents")).toSet(),
                        requestedActions = readStringList(pObj.optJSONArray("addActions")),
                        tokens = decodeDesignTokens(pObj),
                        cardSvg = decodeCardSvg(pObj.optJSONObject("cardSvg"))
                    )
                )
            }
        }

        val rules = ArrayList<ThemeScreenRule>()
        val rulesArr = themeObj.optJSONArray("rules")
        if (rulesArr != null) {
            for (i in 0 until rulesArr.length()) {
                val rObj = rulesArr.optJSONObject(i) ?: continue
                val wObj = rObj.optJSONObject("when") ?: JSONObject()
                val applyObj = rObj.optJSONObject("apply") ?: JSONObject()
                rules.add(
                    ThemeScreenRule(
                        id = rObj.optString("id", "rule_$i"),
                        whenShape = parseShape(wObj.optString("shape", "")),
                        maxWidthDp = if (wObj.has("maxWidthDp")) wObj.optDouble("maxWidthDp").toFloat() else null,
                        minWidthDp = if (wObj.has("minWidthDp")) wObj.optDouble("minWidthDp").toFloat() else null,
                        minFontScale = if (wObj.has("minFontScale")) wObj.optDouble("minFontScale").toFloat() else null,
                        maxApiLevel = if (wObj.has("maxApiLevel")) wObj.optInt("maxApiLevel") else null,
                        lowPowerOnly = wObj.optBoolean("lowPowerOnly", false),
                        applyTokens = decodeDesignTokens(applyObj)
                    )
                )
            }
        }

        val settings = ArrayList<ThemeSettingDef>()
        val settingsArr = themeObj.optJSONArray("settings")
        if (settingsArr != null) {
            for (i in 0 until settingsArr.length()) {
                val sObj = settingsArr.optJSONObject(i) ?: continue
                val type = parseSettingType(sObj.optString("type", "")) ?: continue
                settings.add(
                    ThemeSettingDef(
                        id = sObj.optString("id", ""),
                        title = sObj.optString("title", ""),
                        type = type,
                        defaultValue = sObj.opt("default")?.toString() ?: "",
                        min = if (sObj.has("min")) sObj.optDouble("min").toFloat() else null,
                        max = if (sObj.has("max")) sObj.optDouble("max").toFloat() else null,
                        options = readStringList(sObj.optJSONArray("options")),
                        unit = sObj.optString("unit", "").ifEmpty { null },
                        bindTarget = sObj.optString("bindTarget", "").ifEmpty { null },
                        scope = if (sObj.has("scope")) sObj.opt("scope") as? String ?: "" else null,
                        orderGroup = if (sObj.has("orderGroup")) sObj.opt("orderGroup") as? String ?: "" else null
                    )
                )
            }
        }

        val iconOverrides = LinkedHashMap<String, String>()
        val iconsObj = themeObj.optJSONObject("icons")
        if (iconsObj != null) {
            val keys = iconsObj.keys()
            while (keys.hasNext()) {
                val iconKey = keys.next().trim()
                val relPath = iconsObj.optString(iconKey, "").trim()
                if (iconKey.isNotEmpty() && relPath.startsWith("assets/icons/") && !relPath.contains("..")) {
                    iconOverrides[iconKey] = relPath
                }
            }
        }

        val layoutOverrides = LinkedHashMap<String, String>()
        val layoutsObj = themeObj.optJSONObject("layouts")
        if (layoutsObj != null) {
            val keys = layoutsObj.keys()
            while (keys.hasNext()) {
                val targetKey = keys.next().trim()
                val relPath = layoutsObj.optString(targetKey, "").trim()
                if (targetKey.isNotEmpty() && relPath.isNotEmpty()) {
                    layoutOverrides[targetKey] = relPath
                }
            }
        }

        return ThemeDefinition(
            manifest = manifest,
            nativeModules = NativeThemeModules.decode(themeObj, manifest),
            dialogPresentation = DialogPresentation.decode(themeObj),
            darkTokens = darkTokens,
            lightTokens = lightTokens,
            pageOverrides = pageOverrides,
            screenRules = rules,
            settings = settings,
            iconOverrides = iconOverrides,
            layoutOverrides = layoutOverrides,
            cornerShortcuts = CornerShortcuts.decode(themeObj),
            noticePresentation = InAppNoticePresentation.decode(themeObj),
            messageComposer = MessageComposerSpec.decode(themeObj),
            scrollOverlay = ScrollOverlaySpec.read(themeObj),
            hardwareInput = ThemeHardwareSpec.read(themeObj),
            dashboard = DashboardLayout.decode(themeObj),
            cardSvg = decodeCardSvg(themeObj.optJSONObject("cardSvg")),
            watchComfort = WatchComfort.decode(themeObj, manifest)
        )
    }

    private fun decodeCardSvg(obj: JSONObject?): CardSvgDecoration? {
        if (obj == null) return null
        val asset = obj.optString("asset", "").trim()
        if (!asset.startsWith("assets/icons/") || asset.contains("..")) return null
        val gravity = obj.optString("gravity", "top_end").trim().ifEmpty { "top_end" }
        val sizeDp = obj.optDouble("sizeDp", 28.0).toFloat().coerceIn(8f, 160f)
        val alpha = obj.optDouble("alpha", 0.30).toFloat().coerceIn(0.05f, 1f)
        val tint = obj.optString("tint", "primary").trim().ifEmpty { "primary" }
        return CardSvgDecoration(assetPath = asset, gravity = gravity, sizeDp = sizeDp, alpha = alpha, tintMode = tint)
    }

    private fun encodeCardSvg(dec: CardSvgDecoration): JSONObject = JSONObject().apply {
        put("asset", dec.assetPath)
        put("gravity", dec.gravity)
        put("sizeDp", dec.sizeDp.toDouble())
        put("alpha", dec.alpha.toDouble())
        put("tint", dec.tintMode)
    }

    private fun decodeDesignTokens(obj: JSONObject): DesignTokens {
        val c = obj.optJSONObject("colors")
        val t = obj.optJSONObject("typography")
        val s = obj.optJSONObject("shapes")
        val e = obj.optJSONObject("effects")
        val comp = obj.optJSONObject("components")
        return DesignTokens(
            colors = if (c == null) ColorTokens() else ColorTokens(
                primary = parseColorToken(c, "primary"),
                primaryDark = parseColorToken(c, "primaryDark"),
                primaryLight = parseColorToken(c, "primaryLight"),
                secondary = parseColorToken(c, "secondary"),
                surface = parseColorToken(c, "surface"),
                surfaceContainerHigh = parseColorToken(c, "surfaceContainerHigh"),
                surfaceContainerHighest = parseColorToken(c, "surfaceContainerHighest"),
                card = parseColorToken(c, "card"),
                background = parseColorToken(c, "background"),
                textPrimary = parseColorToken(c, "textPrimary"),
                textSecondary = parseColorToken(c, "textSecondary"),
                textTertiary = parseColorToken(c, "textTertiary"),
                onPrimary = parseColorToken(c, "onPrimary"),
                onSurface = parseColorToken(c, "onSurface"),
                error = parseColorToken(c, "error"),
                warning = parseColorToken(c, "warning"),
                success = parseColorToken(c, "success"),
                outlineVariant = parseColorToken(c, "outlineVariant"),
                link = parseColorToken(c, "link")
            ),
            typography = if (t == null) TypographyTokens() else TypographyTokens(
                pageTitleSp = parseFloatToken(t, "pageTitleSp", "sp"),
                cardTitleSp = parseFloatToken(t, "cardTitleSp", "sp"),
                bodySp = parseFloatToken(t, "bodySp", "sp"),
                captionSp = parseFloatToken(t, "captionSp", "sp"),
                lineSpacingMultiplier = parseFloatToken(t, "lineSpacingMultiplier", ""),
                fontAssetPath = parseStringToken(t, "fontAsset")
            ),
            shapes = if (s == null) ShapeTokens() else ShapeTokens(
                cardRadiusDp = parseFloatToken(s, "cardRadiusDp", "dp"),
                buttonRadiusDp = parseFloatToken(s, "buttonRadiusDp", "dp"),
                dialogRadiusDp = parseFloatToken(s, "dialogRadiusDp", "dp"),
                cardStrokeDp = parseFloatToken(s, "cardStrokeDp", "dp")
            ),
            effects = if (e == null) EffectTokens() else EffectTokens(
                glassEnabled = parseBoolToken(e, "glassEnabled"),
                glassPreset = parseStringToken(e, "glassPreset"),
                ambientGlowEnabled = parseBoolToken(e, "ambientGlowEnabled"),
                ambientGlowSource = parseStringToken(e, "ambientGlowSource"),
                backgroundScrimPercent = parseIntToken(e, "backgroundScrimPercent"),
                cardElevationDp = if (e.has("cardElevationDp")) {
                    parseFloatToken(e, "cardElevationDp", "dp")
                } else {
                    parseFloatToken(e, "elevationDp", "dp")
                },
                backgroundAssetPath = parseStringToken(e, "backgroundAsset")
            ),
            spacing = obj.optJSONObject("spacing")?.let { sp ->
                SpacingTokens(
                    paddingHPercent = parseIntToken(sp, "paddingHPercent"),
                    paddingTopPercent = parseIntToken(sp, "paddingTopPercent"),
                    paddingBottomPercent = parseIntToken(sp, "paddingBottomPercent"),
                    cardPaddingDp = parseFloatToken(sp, "cardPaddingDp", "dp")
                )
            } ?: SpacingTokens(),
            motion = obj.optJSONObject("motion")?.let { mo ->
                MotionTokens(
                    loadTransitionEnabled = parseBoolToken(mo, "loadTransitionEnabled"),
                    pageMotionEnabled = parseBoolToken(mo, "pageMotionEnabled"),
                    emoteAnimationEnabled = parseBoolToken(mo, "emoteAnimationEnabled")
                )
            } ?: MotionTokens(),
            components = if (comp == null) ComponentStyleTokens() else ComponentStyleTokens(
                switchWidgetKind = parseSwitchToken(comp, "switchWidgetKind"),
                menuStyle = parseStringToken(comp, "menuStyle"),
                videoCardStyle = parseStringToken(comp, "videoCardStyle")
            )
        )
    }

    fun encodeManifest(m: ThemeManifest): JSONObject = JSONObject().apply {
        put("schemaVersion", m.schemaVersion)
        put("id", m.id)
        put("name", m.name)
        put("author", m.author)
        put("version", m.version)
        if (m.minHostVersion != null) put("minHostVersion", m.minHostVersion)
        if (m.extendsThemeId != null) put("extends", m.extendsThemeId)
        put("requires", JSONArray(m.requires))
        put("optional", JSONArray(m.optional))
        put("supportedScopes", JSONArray(m.supportedScopes.toList()))
        m.moduleExports?.let { put("moduleExports", JSONArray(it)) }
    }

    fun encodeTheme(def: ThemeDefinition): JSONObject = JSONObject().apply {
        def.dialogPresentation?.let { put(DialogPresentation.KEY, it.encode()) }
        def.nativeModules.toJson().takeIf { it.length() > 0 }?.let { put(NativeThemeModules.FIELD, it) }
        putTokensInto(this, def.darkTokens)
        def.cornerShortcuts?.let { put("cornerShortcuts", it.encode()) }
        if (def.lightTokens != def.darkTokens) {
            put("light", JSONObject().also { putTokensInto(it, def.lightTokens) })
        }
        if (def.pageOverrides.isNotEmpty()) {
            val pagesObj = JSONObject()
            for (ov in def.pageOverrides) {
                val pObj = JSONObject()
                if (ov.regionId != null) pObj.put("region", ov.regionId)
                if (ov.componentId != null) pObj.put("component", ov.componentId)
                if (ov.layoutTemplate != null) pObj.put("template", ov.layoutTemplate)
                if (ov.reorderedComponents.isNotEmpty()) pObj.put("reorderedComponents", JSONArray(ov.reorderedComponents))
                if (ov.hiddenComponents.isNotEmpty()) pObj.put("hiddenComponents", JSONArray(ov.hiddenComponents.toList()))
                if (ov.requestedActions.isNotEmpty()) pObj.put("addActions", JSONArray(ov.requestedActions))
                putTokensInto(pObj, ov.tokens)
                ov.cardSvg?.let { pObj.put("cardSvg", encodeCardSvg(it)) }
                pagesObj.put(ov.pageId, pObj)
            }
            put("pages", pagesObj)
        }
        if (def.screenRules.isNotEmpty()) {
            val arr = JSONArray()
            for (r in def.screenRules) {
                arr.put(JSONObject().apply {
                    put("id", r.id)
                    put("when", JSONObject().apply {
                        if (r.whenShape != null) put("shape", r.whenShape.name.lowercase(Locale.ROOT))
                        if (r.maxWidthDp != null) put("maxWidthDp", r.maxWidthDp.toDouble())
                        if (r.minWidthDp != null) put("minWidthDp", r.minWidthDp.toDouble())
                        if (r.minFontScale != null) put("minFontScale", r.minFontScale.toDouble())
                        if (r.maxApiLevel != null) put("maxApiLevel", r.maxApiLevel)
                        if (r.lowPowerOnly) put("lowPowerOnly", true)
                    })
                    put("apply", JSONObject().also { putTokensInto(it, r.applyTokens) })
                })
            }
            put("rules", arr)
        }
        if (def.settings.isNotEmpty()) {
            val arr = JSONArray()
            for (s in def.settings) {
                arr.put(JSONObject().apply {
                    put("id", s.id)
                    put("title", s.title)
                    put("type", s.type.name.lowercase(Locale.ROOT))
                    // SDK 和宿主打包器均接受数值型 slider 默认值；不能把距离写成字符串再导出。
                    val sliderDefault = if (s.type == ThemeSettingType.SLIDER) s.defaultValue.toDoubleOrNull() else null
                    if (sliderDefault != null && sliderDefault.isFinite()) put("default", sliderDefault)
                    else put("default", s.defaultValue)
                    if (s.min != null) put("min", s.min.toDouble())
                    if (s.max != null) put("max", s.max.toDouble())
                    if (s.options.isNotEmpty()) put("options", JSONArray(s.options))
                    if (s.unit != null) put("unit", s.unit)
                    if (s.bindTarget != null) put("bindTarget", s.bindTarget)
                    if (s.scope != null) put("scope", s.scope)
                    if (s.orderGroup != null) put("orderGroup", s.orderGroup)
                })
            }
            put("settings", arr)
        }
        if (def.iconOverrides.isNotEmpty()) {
            val iconsObj = JSONObject()
            for ((k, v) in def.iconOverrides) iconsObj.put(k, v)
            put("icons", iconsObj)
        }
        if (def.layoutOverrides.isNotEmpty()) {
            val layoutsObj = JSONObject()
            for ((k, v) in def.layoutOverrides) layoutsObj.put(k, v)
            put("layouts", layoutsObj)
        }
        def.messageComposer?.let { put(MessageComposerSpec.FIELD, it.toJson()) }
        def.hardwareInput?.let { put("hardwareInput", it.toJson()) }
        def.dashboard?.let { put("dashboard", it.encode()) }
        def.cardSvg?.let { put("cardSvg", encodeCardSvg(it)) }
        def.noticePresentation?.let { put(InAppNoticePresentation.FIELD, it.encode()) }
        def.scrollOverlay?.let { put("scrollOverlay", it.json()) }
        def.watchComfort?.let { put("watchComfort", it.encode()) }
    }

    private fun putTokensInto(target: JSONObject, tokens: DesignTokens) {
        val c = JSONObject()
        putColorToken(c, "primary", tokens.colors.primary)
        putColorToken(c, "primaryDark", tokens.colors.primaryDark)
        putColorToken(c, "primaryLight", tokens.colors.primaryLight)
        putColorToken(c, "secondary", tokens.colors.secondary)
        putColorToken(c, "surface", tokens.colors.surface)
        putColorToken(c, "surfaceContainerHigh", tokens.colors.surfaceContainerHigh)
        putColorToken(c, "surfaceContainerHighest", tokens.colors.surfaceContainerHighest)
        putColorToken(c, "card", tokens.colors.card)
        putColorToken(c, "background", tokens.colors.background)
        putColorToken(c, "textPrimary", tokens.colors.textPrimary)
        putColorToken(c, "textSecondary", tokens.colors.textSecondary)
        putColorToken(c, "textTertiary", tokens.colors.textTertiary)
        putColorToken(c, "onPrimary", tokens.colors.onPrimary)
        putColorToken(c, "onSurface", tokens.colors.onSurface)
        putColorToken(c, "error", tokens.colors.error)
        putColorToken(c, "warning", tokens.colors.warning)
        putColorToken(c, "success", tokens.colors.success)
        putColorToken(c, "outlineVariant", tokens.colors.outlineVariant)
        putColorToken(c, "link", tokens.colors.link)
        if (c.length() > 0) target.put("colors", c)

        val t = JSONObject()
        putFloatToken(t, "pageTitleSp", tokens.typography.pageTitleSp, "sp")
        putFloatToken(t, "cardTitleSp", tokens.typography.cardTitleSp, "sp")
        putFloatToken(t, "bodySp", tokens.typography.bodySp, "sp")
        putFloatToken(t, "captionSp", tokens.typography.captionSp, "sp")
        putFloatToken(t, "lineSpacingMultiplier", tokens.typography.lineSpacingMultiplier, "")
        putStringToken(t, "fontAsset", tokens.typography.fontAssetPath)
        if (t.length() > 0) target.put("typography", t)

        val s = JSONObject()
        putFloatToken(s, "cardRadiusDp", tokens.shapes.cardRadiusDp, "dp")
        putFloatToken(s, "buttonRadiusDp", tokens.shapes.buttonRadiusDp, "dp")
        putFloatToken(s, "dialogRadiusDp", tokens.shapes.dialogRadiusDp, "dp")
        putFloatToken(s, "cardStrokeDp", tokens.shapes.cardStrokeDp, "dp")
        if (s.length() > 0) target.put("shapes", s)

        val sp = JSONObject()
        putIntToken(sp, "paddingHPercent", tokens.spacing.paddingHPercent)
        putIntToken(sp, "paddingTopPercent", tokens.spacing.paddingTopPercent)
        putIntToken(sp, "paddingBottomPercent", tokens.spacing.paddingBottomPercent)
        putFloatToken(sp, "cardPaddingDp", tokens.spacing.cardPaddingDp, "dp")
        if (sp.length() > 0) target.put("spacing", sp)

        val e = JSONObject()
        putBoolToken(e, "glassEnabled", tokens.effects.glassEnabled)
        putStringToken(e, "glassPreset", tokens.effects.glassPreset)
        putBoolToken(e, "ambientGlowEnabled", tokens.effects.ambientGlowEnabled)
        putStringToken(e, "ambientGlowSource", tokens.effects.ambientGlowSource)
        putStringToken(e, "backgroundAsset", tokens.effects.backgroundAssetPath)
        putIntToken(e, "backgroundScrimPercent", tokens.effects.backgroundScrimPercent)
        putFloatToken(e, "cardElevationDp", tokens.effects.cardElevationDp, "dp")
        if (e.length() > 0) target.put("effects", e)

        val mo = JSONObject()
        putBoolToken(mo, "loadTransitionEnabled", tokens.motion.loadTransitionEnabled)
        putBoolToken(mo, "pageMotionEnabled", tokens.motion.pageMotionEnabled)
        putBoolToken(mo, "emoteAnimationEnabled", tokens.motion.emoteAnimationEnabled)
        if (mo.length() > 0) target.put("motion", mo)

        val comp = JSONObject()
        putSwitchToken(comp, "switchWidgetKind", tokens.components.switchWidgetKind)
        putStringToken(comp, "menuStyle", tokens.components.menuStyle)
        putStringToken(comp, "videoCardStyle", tokens.components.videoCardStyle)
        if (comp.length() > 0) target.put("components", comp)
    }

    private fun parseColorHex(raw: String): Int {
        val clean = raw.removePrefix("#")
        val value = clean.toLong(16)
        return when (clean.length) {
            6 -> (0xFF000000L or value).toInt()
            8 -> value.toInt()
            else -> throw IllegalArgumentException("非法颜色格式：$raw")
        }
    }

    private fun formatColorHex(argb: Int): String = String.format(Locale.ROOT, "#%08X", argb)

    private fun parseColorToken(obj: JSONObject, key: String): TokenValue<Int> {
        if (!obj.has(key) || obj.isNull(key)) return TokenValue.Unspecified
        val raw = obj.optString(key, "")
        return parseSpecialSemantic<Int>(raw) ?: TokenValue.Explicit(parseColorHex(raw))
    }

    private fun parseFloatToken(obj: JSONObject, key: String, unit: String): TokenValue<Float> {
        if (!obj.has(key) || obj.isNull(key)) return TokenValue.Unspecified
        val raw = obj.opt(key)
        if (raw is String) {
            parseSpecialSemantic<Float>(raw)?.let { return it }
            val stripped = if (unit.isNotEmpty() && raw.endsWith(unit)) raw.dropLast(unit.length) else raw
            val num = stripped.toFloat()
            return if (num == 0f) TokenValue.ExplicitZero else TokenValue.Explicit(num)
        }
        val num = (raw as Number).toFloat()
        return if (num == 0f) TokenValue.ExplicitZero else TokenValue.Explicit(num)
    }

    private fun parseIntToken(obj: JSONObject, key: String): TokenValue<Int> {
        if (!obj.has(key) || obj.isNull(key)) return TokenValue.Unspecified
        val raw = obj.opt(key)
        if (raw is String) {
            parseSpecialSemantic<Int>(raw)?.let { return it }
            val num = raw.toInt()
            return if (num == 0) TokenValue.ExplicitZero else TokenValue.Explicit(num)
        }
        val num = (raw as Number).toInt()
        return if (num == 0) TokenValue.ExplicitZero else TokenValue.Explicit(num)
    }

    private fun parseBoolToken(obj: JSONObject, key: String): TokenValue<Boolean> {
        if (!obj.has(key) || obj.isNull(key)) return TokenValue.Unspecified
        val raw = obj.opt(key)
        if (raw is String) {
            parseSpecialSemantic<Boolean>(raw)?.let { return it }
            return TokenValue.Explicit(raw.equals("true", ignoreCase = true))
        }
        return TokenValue.Explicit(raw as Boolean)
    }

    private fun parseStringToken(obj: JSONObject, key: String): TokenValue<String> {
        if (!obj.has(key) || obj.isNull(key)) return TokenValue.Unspecified
        val raw = obj.optString(key, "")
        return parseSpecialSemantic<String>(raw) ?: TokenValue.Explicit(raw)
    }

    private fun parseSwitchToken(obj: JSONObject, key: String): TokenValue<SwitchWidgetKind> {
        if (!obj.has(key) || obj.isNull(key)) return TokenValue.Unspecified
        val raw = obj.optString(key, "")
        parseSpecialSemantic<SwitchWidgetKind>(raw)?.let { return it }
        return TokenValue.Explicit(SwitchWidgetKind.valueOf(raw.uppercase(Locale.ROOT)))
    }

    private fun <T> parseSpecialSemantic(raw: String): TokenValue<T>? = when (raw) {
        "@inherit" -> TokenValue.Inherit
        "@follow" -> TokenValue.FollowTheme
        "@off" -> TokenValue.ExplicitOff
        "@reset" -> TokenValue.ResetToDefault
        else -> null
    }

    private fun putColorToken(obj: JSONObject, key: String, value: TokenValue<Int>) {
        when (value) {
            TokenValue.Unspecified -> Unit
            TokenValue.Inherit -> obj.put(key, "@inherit")
            TokenValue.FollowTheme -> obj.put(key, "@follow")
            TokenValue.ExplicitOff -> obj.put(key, "@off")
            TokenValue.ExplicitZero -> obj.put(key, "#00000000")
            TokenValue.ResetToDefault -> obj.put(key, "@reset")
            is TokenValue.Explicit -> obj.put(key, formatColorHex(value.value))
        }
    }

    private fun putFloatToken(obj: JSONObject, key: String, value: TokenValue<Float>, unit: String) {
        when (value) {
            TokenValue.Unspecified -> Unit
            TokenValue.Inherit -> obj.put(key, "@inherit")
            TokenValue.FollowTheme -> obj.put(key, "@follow")
            TokenValue.ExplicitOff -> obj.put(key, "@off")
            TokenValue.ExplicitZero -> obj.put(key, if (unit.isEmpty()) 0.0 else "0$unit")
            TokenValue.ResetToDefault -> obj.put(key, "@reset")
            is TokenValue.Explicit -> {
                if (unit.isEmpty()) obj.put(key, value.value.toDouble())
                else obj.put(key, "${trimFloat(value.value)}$unit")
            }
        }
    }

    private fun putIntToken(obj: JSONObject, key: String, value: TokenValue<Int>) {
        when (value) {
            TokenValue.Unspecified -> Unit
            TokenValue.Inherit -> obj.put(key, "@inherit")
            TokenValue.FollowTheme -> obj.put(key, "@follow")
            TokenValue.ExplicitOff -> obj.put(key, "@off")
            TokenValue.ExplicitZero -> obj.put(key, 0)
            TokenValue.ResetToDefault -> obj.put(key, "@reset")
            is TokenValue.Explicit -> obj.put(key, value.value)
        }
    }

    private fun putBoolToken(obj: JSONObject, key: String, value: TokenValue<Boolean>) {
        when (value) {
            TokenValue.Unspecified -> Unit
            TokenValue.Inherit -> obj.put(key, "@inherit")
            TokenValue.FollowTheme -> obj.put(key, "@follow")
            TokenValue.ExplicitOff -> obj.put(key, "@off")
            TokenValue.ExplicitZero -> obj.put(key, false)
            TokenValue.ResetToDefault -> obj.put(key, "@reset")
            is TokenValue.Explicit -> obj.put(key, value.value)
        }
    }

    private fun putStringToken(obj: JSONObject, key: String, value: TokenValue<String>) {
        when (value) {
            TokenValue.Unspecified -> Unit
            TokenValue.Inherit -> obj.put(key, "@inherit")
            TokenValue.FollowTheme -> obj.put(key, "@follow")
            TokenValue.ExplicitOff -> obj.put(key, "@off")
            TokenValue.ExplicitZero -> obj.put(key, "")
            TokenValue.ResetToDefault -> obj.put(key, "@reset")
            is TokenValue.Explicit -> obj.put(key, value.value)
        }
    }

    private fun putSwitchToken(obj: JSONObject, key: String, value: TokenValue<SwitchWidgetKind>) {
        when (value) {
            TokenValue.Unspecified -> Unit
            TokenValue.Inherit -> obj.put(key, "@inherit")
            TokenValue.FollowTheme -> obj.put(key, "@follow")
            TokenValue.ExplicitOff -> obj.put(key, "@off")
            TokenValue.ExplicitZero -> Unit
            TokenValue.ResetToDefault -> obj.put(key, "@reset")
            is TokenValue.Explicit -> obj.put(key, value.value.name.lowercase(Locale.ROOT))
        }
    }

    private fun trimFloat(v: Float): String {
        val asInt = v.toInt()
        return if (v == asInt.toFloat()) asInt.toString() else v.toString()
    }

    private fun readStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val list = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) list.add(arr.optString(i, ""))
        return list
    }

    private fun parseShape(raw: String): ScreenShape? = when (raw.lowercase(Locale.ROOT)) {
        "round" -> ScreenShape.ROUND
        "square" -> ScreenShape.SQUARE
        "rect" -> ScreenShape.RECT
        else -> null
    }

    private fun parseSettingType(raw: String): ThemeSettingType? = when (raw.lowercase(Locale.ROOT)) {
        "switch" -> ThemeSettingType.SWITCH
        "single_choice" -> ThemeSettingType.SINGLE_CHOICE
        "slider" -> ThemeSettingType.SLIDER
        "number" -> ThemeSettingType.NUMBER
        "color" -> ThemeSettingType.COLOR
        "image" -> ThemeSettingType.IMAGE
        "font" -> ThemeSettingType.FONT
        "section" -> ThemeSettingType.SECTION
        else -> null
    }
}

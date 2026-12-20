package com.RobinNotBad.BiliClient.ui.appearance.theme

import com.RobinNotBad.BiliClient.ui.appearance.AppearanceManager
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import org.json.JSONObject
import java.io.File

/**
 * [ThemeStore] 的原子文件持久化引擎（API 19 兼容）。
 *
 * 目录结构：
 * ```text
 * <baseDir>/
 *   ├── state.json            # 生效配置、单页映射、混搭、主题专属设置；不含未确认的试用
 *   └── packages/<id>.rebtheme # 已校验通过并安装的第三方主题包
 * ```
 *
 * 安全策略：
 * - 写入先落盘 `state.json.tmp` 再原子替换，避免安装/更新中断留下半截 JSON；
 * - 读取时若 `state.json` 或某个 `.rebtheme` 损坏，记录告警并安全回退内置默认，绝不导致启动崩溃。
 */
class ThemeStorePersistence(private val baseDir: File) {

    private val stateFile: File = File(baseDir, "state.json")
    private val packagesDir: File = File(baseDir, "packages")

    data class LoadReport(
        val store: ThemeStore,
        val recoveredFromCorruption: Boolean,
        val recoveredFromTrialGuard: Boolean,
        val skippedCorruptPackages: List<String>
    )

    /** 仅当持久化目录已存在且有状态文件时才读取（未装外部主题时零 IO）。 */
    fun hasPersistedState(): Boolean = stateFile.isFile

    /** 加载已安装主题包与已确认的配置；兼容早期版本写到磁盘的未确认试用。 */
    fun load(): LoadReport {
        val registry = ThemeRegistry()
        val settingsBacking = LinkedHashMap<String, String>()
        val settingsStore = ThemeSettingsStore(settingsBacking)
        val skipped = ArrayList<String>()

        if (packagesDir.isDirectory) {
            val files = packagesDir.listFiles()?.sortedBy { it.name }.orEmpty()
            for (pkgFile in files) {
                if (!pkgFile.isFile || !pkgFile.name.endsWith(".rebtheme")) continue
                try {
                    val res = ThemePackageCodec.decodeZipBytes(
                        bytes = pkgFile.readBytes(),
                        source = ThemeSource.IMPORTED,
                        lookupTheme = { id -> registry.get(id) }
                    )
                    if (res.isSuccess && res.definition != null && pkgFile.name == "${res.definition.manifest.id}.rebtheme") {
                        // 注册身份必须与安装包文件及其资产目录相同；错名/损坏文件不接管其他提供方。
                        val reg = registry.register(res.definition, allowSameSourceReplace = true)
                        if (!reg.isValid) skipped.add(pkgFile.name)
                    } else {
                        skipped.add(pkgFile.name)
                    }
                } catch (_: Exception) {
                    skipped.add(pkgFile.name)
                }
            }
        }

        val store = ThemeStore(registry = registry, settingsStore = settingsStore)
        if (!stateFile.isFile) {
            settingsStore.reconcilePanelBindings(registry.all())
            return LoadReport(store, false, false, skipped)
        }

        return try {
            val json = JSONObject(stateFile.readText(Charsets.UTF_8))
            val defaultId = BuiltinThemeCatalog.schemeThemeId(ColorScheme.THEME_DEFAULT)
            val savedActive = json.optString("activeThemeId", defaultId)
            val savedLastGood = json.optString("lastKnownGoodThemeId", defaultId)

            val safeLastGood = if (registry.get(savedLastGood) != null) savedLastGood else defaultId
            val safeActive = if (registry.get(savedActive) != null) savedActive else safeLastGood

            // 恢复主题专属设置
            val settingsObj = json.optJSONObject("themeSettings")
            if (settingsObj != null) {
                val keys = settingsObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    settingsBacking[k] = settingsObj.optString(k, "")
                }
            }

            settingsStore.migrateLegacy(registry.all())
            val normalizedPanelGrants = settingsStore.reconcilePanelBindings(registry.all())

            // 恢复单页主题与组件混搭（自动剔除已丢失主题）
            val moduleObj = json.optJSONObject("moduleChoices")
            if (moduleObj != null) for (slot in ThemeModuleSlot.values()) {
                if (moduleObj.has(slot.key) && !store.selectModule(slot, moduleObj.optString(slot.key))) {
                    store.selectModule(slot, ThemeModuleSlot.NATIVE)
                }
            }
            val pageObj = json.optJSONObject("pageThemeOverrides")
            if (pageObj != null) {
                val keys = pageObj.keys()
                while (keys.hasNext()) {
                    val pageId = keys.next()
                    val tid = pageObj.optString(pageId, "")
                    if (tid.isNotEmpty() && registry.get(tid) != null) {
                        store.setPageTheme(pageId, tid)
                    }
                }
            }
            val mixinObj = json.optJSONObject("componentMixins")
            if (mixinObj != null) {
                val keys = mixinObj.keys()
                while (keys.hasNext()) {
                    val compId = keys.next()
                    val tid = mixinObj.optString(compId, "")
                    if (tid.isNotEmpty() && registry.get(tid) != null) {
                        store.setComponentMixin(compId, tid)
                    }
                }
            }

            // 老版本会把候选写为 active，并把最后确认的主题记在 lastKnownGood。
            // 不用已经过期的会话时间，也不推测当时两项独立的旧外观偏好。
            val recoveredTrial = json.optJSONObject("trial") != null
            store.restoreConfig(if (recoveredTrial) safeLastGood else safeActive, safeLastGood)
            if (recoveredTrial || normalizedPanelGrants) {
                saveState(store, settingsBacking)
            }
            LoadReport(store, false, recoveredTrial, skipped)
        } catch (_: Exception) {
            settingsStore.reconcilePanelBindings(registry.all(), revoke = true)
            store.safeRecoverToBuiltinDefault()
            saveState(store, settingsBacking)
            LoadReport(store, true, false, skipped)
        }
    }

    /** 持久化安装单个主题包文件（先写临时文件再原子重命名）。 */
    fun savePackageBytes(themeId: String, zipBytes: ByteArray): File {
        if (!packagesDir.exists()) packagesDir.mkdirs()
        val safeName = themeId.replace(Regex("[^a-zA-Z0-9._-]"), "_") + ".rebtheme"
        val target = File(packagesDir, safeName)
        val tmp = File(packagesDir, "$safeName.tmp")
        tmp.writeBytes(zipBytes)
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            target.writeBytes(zipBytes)
            tmp.delete()
        }
        // 安装期一次性安全解包字体/背景图/图标至沙箱目录，运行时不再读 ZIP
        ThemeAssetManager.extractAssetsFromZip(baseDir, themeId, zipBytes)
        return target
    }

    /** 删除已卸载主题的本地包文件与解包资产目录。 */
    fun deletePackageFile(themeId: String) {
        val safeName = themeId.replace(Regex("[^a-zA-Z0-9._-]"), "_") + ".rebtheme"
        File(packagesDir, safeName).delete()
        ThemeAssetManager.deleteThemeAssets(baseDir, themeId)
    }

    /** 原子落盘当前配置与主题专属设置。 */
    fun saveState(store: ThemeStore, settingsBacking: Map<String, String>) =
        saveState(store.currentConfig(), settingsBacking)

    internal fun saveState(cfg: ActiveThemeConfig, settingsBacking: Map<String, String>) {
        if (!baseDir.exists()) baseDir.mkdirs()
        val json = JSONObject().apply {
            put("activeThemeId", cfg.activeThemeId)
            put("lastKnownGoodThemeId", cfg.lastKnownGoodThemeId)
            put("revision", cfg.revision)
            put("moduleChoices", JSONObject().apply {
                for ((slot, provider) in cfg.moduleChoices) put(slot.key, provider)
            })
            put("pageThemeOverrides", JSONObject().apply {
                for ((k, v) in cfg.pageThemeOverrides) put(k, v)
            })
            put("componentMixins", JSONObject().apply {
                for ((k, v) in cfg.componentMixins) put(k, v)
            })
            put("themeSettings", JSONObject().apply {
                for ((k, v) in settingsBacking) put(k, v)
            })
        }
        val tmp = File(baseDir, "state.json.tmp")
        tmp.writeText(json.toString(2), Charsets.UTF_8)
        // 同目录 rename 在 Android 文件系统上原子替换；失败保留上一次已确认状态。
        if (!tmp.renameTo(stateFile)) {
            // Windows 上 File.renameTo 不能覆盖已存在目标，用备份轮换保留旧状态；Android/Linux 走上面的原子替换。
            val backup = File(baseDir, "state.json.bak")
            backup.delete()
            if (stateFile.exists() && !stateFile.renameTo(backup)) {
                tmp.delete()
                throw java.io.IOException("无法替换主题设置文件")
            }
            if (!tmp.renameTo(stateFile)) {
                if (backup.exists()) backup.renameTo(stateFile)
                tmp.delete()
                throw java.io.IOException("无法替换主题设置文件")
            }
            backup.delete()
        }
    }
}

/** 应用级本地主题包管理门面（未安装外部主题时启动零开销）。 */
object AppThemeStore {

    private val lock = Any()
    @Volatile
    private var persistence: ThemeStorePersistence? = null
    @Volatile
    private var store: ThemeStore? = null
    @Volatile
    private var cachedHasOverrides: Boolean? = null
    @Volatile
    private var revisionCounter: Int = 0

    /** 内存级主题包配置版本号：供 BaseActivity.onResume 只比一个 Int 判断是否需要重建。 */
    fun storeRevision(): Int = revisionCounter

    /**
     * 快速判定是否存在需要运行时套用的外部主题、单页主题或组件混搭。
     * 未安装任何外部主题时仅首次检查一次文件存在性即缓存为 false，默认用户零开销。
     */
    fun hasActivePluginOverrides(filesDir: File): Boolean {
        cachedHasOverrides?.let { return it }
        synchronized(lock) {
            cachedHasOverrides?.let { return it }
            val p = persistence ?: ThemeStorePersistence(File(filesDir, "rebili_themes"))
            if (!p.hasPersistedState()) {
                cachedHasOverrides = false
                return false
            }
            // get 在同一把锁内加载并计算标记，避免旧探测并发覆盖刚开始的试用状态。
            get(filesDir)
            return cachedHasOverrides == true
        }
    }

    fun hasModuleOverrides(filesDir: File, slot: ThemeModuleSlot): Boolean =
        hasActivePluginOverrides(filesDir) || store?.currentConfig()?.moduleChoices?.containsKey(slot) == true

    private fun recomputeOverrideFlag(s: ThemeStore): Boolean {
        val cfg = s.currentConfig()
        val activeDef = s.registry.get(cfg.effectiveThemeId)
        val has = (activeDef != null && activeDef.manifest.source != ThemeSource.BUILTIN) ||
            cfg.pageThemeOverrides.isNotEmpty() ||
            cfg.componentMixins.isNotEmpty() ||
            cfg.moduleChoices[ThemeModuleSlot.PALETTE]?.let { it != ThemeModuleSlot.NATIVE } == true
        val preview = activeDef?.takeIf { cfg.trial != null && it.manifest.source == ThemeSource.BUILTIN }
        if (builtinPreview !== preview) {
            builtinPreview = preview
            ColorScheme.invalidateCache()
        }
        cachedHasOverrides = has
        return has
    }

    /** 只查内存；渲染旧配色/风格时不初始化主题仓库，不写 SharedPreferences。 */
    fun currentTrial(): TrialState? = store?.currentConfig()?.trial

    @Volatile private var builtinPreview: ThemeDefinition? = null
    fun previewSchemeKey(): String? = builtinPreview?.legacySchemeKey
    fun previewUiStyleKey(): String? = builtinPreview?.legacyUiStyleKey

    private fun notifyTrialChanged(s: ThemeStore) {
        recomputeOverrideFlag(s)
        revisionCounter++
        PageAppearanceContext.clearCache()
    }

    fun startTrial(filesDir: File, candidateId: String, nowMs: Long): Boolean = synchronized(lock) {
        val s = get(filesDir)
        if (!s.startTrial(candidateId, nowMs)) return false
        notifyTrialChanged(s)
        true
    }

    /** expected 来自用户看见的横幅；延迟到达的旧按钮事件不应确认或取消后一次试用。 */
    fun confirmTrial(filesDir: File, expected: TrialState, nowMs: Long): Boolean = synchronized(lock) {
        val s = get(filesDir)
        if (s.currentConfig().trial !== expected) return false
        val confirmed = s.confirmTrial(nowMs)
        if (confirmed) {
            val def = s.registry.get(expected.candidateThemeId)
            persistence?.saveState(s, s.settingsStore.exportAll())
            if (def?.manifest?.source == ThemeSource.BUILTIN) {
                def.legacySchemeKey?.let(AppearanceManager::setTheme)
                def.legacyUiStyleKey?.let(AppearanceManager::setUiStyle)
            }
        }
        notifyTrialChanged(s)
        confirmed
    }

    fun cancelTrial(expected: TrialState): Boolean = synchronized(lock) {
        val s = store ?: return false
        if (s.currentConfig().trial !== expected || !s.cancelTrial()) return false
        notifyTrialChanged(s)
        true
    }

    fun expireTrial(nowMs: Long): Boolean = synchronized(lock) {
        val s = store ?: return false
        if (!s.expireTrial(nowMs)) return false
        notifyTrialChanged(s)
        true
    }

    /** 冷启动自检：若从未写入过主题包状态则零 IO 立即返回；若上次试用异常退出则自动回滚。 */
    fun recoverOnColdStart(filesDir: File): Boolean {
        val dir = File(filesDir, "rebili_themes")
        val p = ThemeStorePersistence(dir)
        if (!p.hasPersistedState()) {
            cachedHasOverrides = false
            return false
        }
        synchronized(lock) {
            persistence = p
            val report = p.load()
            store = report.store
            recomputeOverrideFlag(report.store)
            return report.recoveredFromTrialGuard || report.recoveredFromCorruption
        }
    }

    fun get(filesDir: File): ThemeStore {
        store?.let { return it }
        synchronized(lock) {
            store?.let { return it }
            val dir = File(filesDir, "rebili_themes")
            val p = ThemeStorePersistence(dir)
            persistence = p
            val report = p.load()
            store = report.store
            recomputeOverrideFlag(report.store)
            return report.store
        }
    }

    fun importAndPersist(filesDir: File, zipBytes: ByteArray): ThemeImportResult {
        val s = get(filesDir)
        val res = s.importPackage(zipBytes)
        if (res.isSuccess && res.definition != null) {
            synchronized(lock) {
                persistence?.savePackageBytes(res.definition.manifest.id, zipBytes)
                persistence?.saveState(s, s.settingsStore.exportAll())
                recomputeOverrideFlag(s)
                revisionCounter++
            }
            PageAppearanceContext.clearCache()
        }
        return res
    }

    /** 导出主题：把安装时解包到沙箱的布局与静态资产一并写回 `.rebtheme`，保证可再次导入。 */
    fun exportPackage(filesDir: File, themeId: String): ByteArray {
        val s = get(filesDir)
        val dir = File(filesDir, "rebili_themes")
        val extras = ThemeAssetManager.collectThemeFiles(dir, themeId)
        return s.exportPackage(themeId, extras)
    }

    /** 草稿在页面内存中。保存前再比对安装包和触及的键，避免覆盖另一窗口的编辑。 */
    fun applySettingsDraft(filesDir: File, draft: ThemeSettingsDraft): Boolean = synchronized(lock) {
        val s = get(filesDir)
        val approved = synchronized(s.settingsStore) commit@{
            if (s.registry.get(draft.definition.manifest.id) !== draft.definition ||
                !draft.canApply(s.settingsStore)) return@commit false
            val staged = ThemeSettingsStore(s.settingsStore.exportAll().toMutableMap())
            draft.applyChanges(staged)
            val disk = persistence ?: return@commit false
            try {
                disk.saveState(s, staged.exportAll())
            } catch (_: java.io.IOException) {
                return@commit false
            }
            draft.applyChanges(s.settingsStore)
            true
        }
        if (!approved) return@synchronized false
        s.notifySettingsChanged()
        recomputeOverrideFlag(s)
        revisionCounter++
        PageAppearanceContext.clearCache()
        true
    }

    /** 不激活提供包；磁盘写入成功后才公布这一个槽位的新选择。 */
    fun selectModule(filesDir: File, slot: ThemeModuleSlot, id: String?): Boolean = synchronized(lock) {
        val s = get(filesDir)
        val disk = persistence ?: return@synchronized false
        val old = s.currentConfig()
        val ok = s.selectModule(slot, id) { next -> disk.saveState(next, s.settingsStore.exportAll()) }
        if (ok && old !== s.currentConfig()) {
            recomputeOverrideFlag(s)
            revisionCounter++
            PageAppearanceContext.clearCache()
        }
        ok
    }

    fun persistCurrent(filesDir: File) {
        val s = get(filesDir)
        synchronized(lock) {
            s.notifySettingsChanged()
            persistence?.saveState(s, s.settingsStore.exportAll())
            recomputeOverrideFlag(s)
            revisionCounter++
        }
        PageAppearanceContext.clearCache()
    }

    fun uninstallAndPersist(filesDir: File, themeId: String): Pair<Boolean, List<String>> {
        val s = get(filesDir)
        val result = s.uninstall(themeId)
        if (result.first) {
            synchronized(lock) {
                persistence?.deletePackageFile(themeId)
                persistence?.saveState(s, s.settingsStore.exportAll())
                recomputeOverrideFlag(s)
                revisionCounter++
            }
            PageAppearanceContext.clearCache()
        }
        return result
    }

    /** 仅用于单测重置内存状态。 */
    internal fun resetForTest() {
        synchronized(lock) {
            persistence = null
            store = null
            cachedHasOverrides = null
            builtinPreview = null
            ColorScheme.invalidateCache()
            revisionCounter = 0
        }
    }
}

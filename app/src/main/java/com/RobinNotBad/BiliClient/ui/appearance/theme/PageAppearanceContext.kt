package com.RobinNotBad.BiliClient.ui.appearance.theme

import com.RobinNotBad.BiliClient.ui.appearance.AppearanceManager

/**
 * P4/P5 页面级外观上下文与无泄漏解析缓存。
 *
 * - 只缓存不可变 [ResolvedAppearance] 快照，绝不持有 Activity / View / Drawable 引用。
 * - 缓存键包含 `appearanceVersion`、`storeRevision`、`scope.stableKey`、`screen` 关键维度与明暗态，
 *   任一输入变化自动失效，列表绑定与复用路径 O(1) 命中，避免重复解析与重复读 SharedPreferences。
 */
object PageAppearanceContext {

    private const val MAX_CACHE_SIZE = 32

    private data class CacheKey(
        val resolver: ThemeResolver,
        val appearanceVersion: Int,
        val storeRevision: Int,
        val activeThemeId: String,
        val styleThemeId: String?,
        val isLightMode: Boolean,
        val scopeKey: String,
        val shape: ScreenShape,
        val widthDpBucket: Int,
        val fontScaleBucket: Int,
        val lowPower: Boolean,
        val userOverridesHash: Int,
        val pages: Map<String, String>,
        val mixins: Map<String, String>,
        val themeSettingsHash: Int,
        val paletteId: String?,
        val explicitPalette: Boolean,
        val paletteSettingsHash: Int
    )

    private val lock = Any()
    private val cache = object : LinkedHashMap<CacheKey, ResolvedAppearance>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CacheKey, ResolvedAppearance>?): Boolean =
            size > MAX_CACHE_SIZE
    }

    @Volatile
    var cacheHits: Long = 0L
        private set

    @Volatile
    var cacheMisses: Long = 0L
        private set

    fun clearCache() {
        synchronized(lock) {
            cache.clear()
        }
        cacheHits = 0L
        cacheMisses = 0L
    }

    fun resolveCached(
        resolver: ThemeResolver,
        request: ThemeResolveRequest,
        appearanceVersion: Int = AppearanceManager.version(),
        storeRevision: Int = 0,
        paletteRequest: ThemeResolveRequest? = null,
        selectedPaletteId: String? = null
    ): ResolvedAppearance {
        val key = CacheKey(
            resolver = resolver,
            appearanceVersion = appearanceVersion,
            storeRevision = storeRevision,
            activeThemeId = request.activeThemeId,
            styleThemeId = request.styleThemeId,
            isLightMode = request.isLightMode,
            scopeKey = request.scope.stableKey,
            shape = request.screen.shape,
            widthDpBucket = request.screen.availableWidthDp.toInt(),
            fontScaleBucket = (request.screen.fontScale * 100f).toInt(),
            lowPower = request.screen.shouldDegradeEffects,
            userOverridesHash = request.userOverrides.hashCode(),
            pages = request.pageThemeOverrides,
            mixins = request.componentMixins,
            themeSettingsHash = request.themeSettingsOverrides.hashCode(),
            paletteId = paletteRequest?.activeThemeId,
            explicitPalette = selectedPaletteId != null,
            paletteSettingsHash = paletteRequest?.themeSettingsOverrides?.hashCode() ?: 0
        )
        synchronized(lock) {
            cache[key]?.let {
                cacheHits++
                return it
            }
        }
        val base = resolver.resolve(request)
        val resolved = paletteRequest?.let { base.withPalette(resolver.resolve(it), selectedPaletteId) } ?: base
        synchronized(lock) {
            cacheMisses++
            cache[key] = resolved
        }
        return resolved
    }
}

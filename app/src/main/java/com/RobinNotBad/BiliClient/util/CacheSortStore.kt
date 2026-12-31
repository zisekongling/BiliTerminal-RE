package com.RobinNotBad.BiliClient.util

/**
 * 缓存页排序方式的持久化（26.12.03 反馈 #385）。
 *
 * 全局只记一份：用户在某块存储里选了「按大小」，换个缓存根目录、进文件夹页都还是按大小。
 * 排序方式是「我这个人的偏好」，不属于某块存储，所以不像 [CacheListOrderStore] 那样按根路径分键。
 */
object CacheSortStore {

    /** 读回上次选的排序方式；未选过时分类文件夹默认原合集，根页保持手动。 */
    fun load(classifiedFolder: Boolean = false): CacheSortOrder.Spec {
        val field = CacheSortOrder.fieldForScope(
            SharedPreferencesUtil.getString(SettingsKeys.CACHE_SORT_FIELD, null), classifiedFolder
        )
        if (field == CacheSortOrder.Field.MANUAL) return CacheSortOrder.Spec.MANUAL
        if (field == CacheSortOrder.Field.COLLECTION) return CacheSortOrder.Spec.of(field)
        // 方向缺失时用该字段的默认方向：从旧版本升上来的用户只有字段、没有方向，
        // 这时给「新的 / 大的在前」比一律 false（旧→新、小→大）更接近直觉。
        val ascending = SharedPreferencesUtil.getBoolean(
            SettingsKeys.CACHE_SORT_ASCENDING,
            field.defaultAscending
        )
        return CacheSortOrder.Spec(field, ascending)
    }

    /** 存下当前排序方式。选完立刻写，不随页面退出再做。 */
    fun save(spec: CacheSortOrder.Spec) {
        SharedPreferencesUtil.putString(SettingsKeys.CACHE_SORT_FIELD, spec.field.key)
        SharedPreferencesUtil.putBoolean(SettingsKeys.CACHE_SORT_ASCENDING, spec.ascending)
    }
}

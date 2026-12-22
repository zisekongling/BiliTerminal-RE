package com.RobinNotBad.BiliClient.ui.appearance

import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/**
 * 桌面应用图标档位与切换计划（纯函数，可在 JVM 单测里直接跑）。
 *
 * - 实际清单里的启动器入口是两个指向 `.activity.SplashActivity` 的 `<activity-alias>`：
 *   [ALIAS_RE]（RE 版图标）与 [ALIAS_CLASSIC]（经典 2233 版图标）。
 * - `standard` 默认启用 [RE]，`coexist` 默认启用 [CLASSIC]（与 `app/build.gradle` 的
 *   `manifestPlaceholders` 保持一致）。
 * - 注意清单合并时相对别名按 `namespace`（[COMPONENT_NAMESPACE]）展开，**不**按共存版的
 *   `applicationIdSuffix` 展开；构造 `ComponentName` 时必须用 [fullAliasName]。
 */
object AppIcon {
    /** 存档键，见 `util/SettingsKeys`。 */
    const val KEY = SettingsKeys.UI_APP_ICON

    /** 清单 namespace；与 `app/build.gradle` 的 `android.namespace` 一致。 */
    const val COMPONENT_NAMESPACE = "com.RobinNotBad.BiliClient"

    /** RE 版图标（纳西妲）。 */
    const val RE = "re"

    /** 经典版图标（2233 上游原版）。 */
    const val CLASSIC = "classic"

    /** 清单里的 `<activity-alias>` 相对名。 */
    const val ALIAS_RE = ".activity.LauncherRe"
    const val ALIAS_CLASSIC = ".activity.LauncherClassic"

    /** 全部合法值，顺序即设置页顺序。 */
    val VALUES: List<String> = listOf(RE, CLASSIC)

    /** 档位 → 别名相对名。 */
    private val ALIASES: Map<String, String> = linkedMapOf(
        RE to ALIAS_RE,
        CLASSIC to ALIAS_CLASSIC,
    )

    /** 该发行渠道安装时的默认图标。 */
    fun defaultFor(isCoexist: Boolean): String = if (isCoexist) CLASSIC else RE

    /** 规整存档值：缺失或非法值回落到该渠道默认值。 */
    fun normalize(saved: String?, isCoexist: Boolean = false): String =
        if (saved != null && saved in VALUES) saved else defaultFor(isCoexist)

    /** 当前存档对应的图标档位。 */
    fun current(isCoexist: Boolean): String =
        normalize(SharedPreferencesUtil.getString(KEY, null), isCoexist)

    /** 档位对应的清单别名相对名。 */
    fun aliasOf(value: String, isCoexist: Boolean = false): String =
        ALIASES.getValue(normalize(value, isCoexist))

    /** 档位对应的完整组件类名（`coexist` 下仍以 [COMPONENT_NAMESPACE] 为前缀）。 */
    fun fullAliasName(value: String, isCoexist: Boolean = false): String =
        COMPONENT_NAMESPACE + aliasOf(value, isCoexist)

    /**
     * 生成切换组件启用状态的有序操作列表：`(完整组件类名, 是否启用)`。
     *
     * **目标别名永远排第一并启用，其余别名排在后面禁用**，保证切换中途任何时刻
     * 至少有一个启用中的桌面入口，避免部分 ROM 把应用当成无入口应用隐藏。
     */
    fun componentChanges(targetValue: String, isCoexist: Boolean = false): List<Pair<String, Boolean>> {
        val target = normalize(targetValue, isCoexist)
        val result = ArrayList<Pair<String, Boolean>>(VALUES.size)
        result.add(fullAliasName(target, isCoexist) to true)
        for (value in VALUES) {
            if (value != target) {
                result.add(fullAliasName(value, isCoexist) to false)
            }
        }
        return result
    }
}

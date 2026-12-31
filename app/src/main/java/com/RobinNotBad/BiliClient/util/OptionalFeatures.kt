package com.RobinNotBad.BiliClient.util

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.fragment.app.Fragment
import com.RobinNotBad.BiliClient.model.MessageCard
import com.RobinNotBad.BiliClient.model.PrivateMsgSession
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.model.SettingSection
import com.RobinNotBad.BiliClient.adapter.video.VideoCardAdapter
import com.RobinNotBad.BiliClient.player.audio.AudioLyricResult
import com.RobinNotBad.BiliClient.player.audio.AudioTrack
import com.RobinNotBad.BiliClient.player.audio.LyricLine
import com.RobinNotBad.BiliClient.player.audio.LyricSource
import com.RobinNotBad.BiliClient.model.DmSegMobileReply
import master.flame.danmaku.danmaku.parser.BaseDanmakuParser
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method

/**
 * 可选私有功能的反射门面。
 *
 * 有一小批功能只存在于私有构建：源码在仓库根目录的 `private/`（已 gitignore，
 * 由 CI 从私有仓库 checkout 进来），公开仓库里只有这个门面与少量条件挂点。
 * 机制说明见 `docs/optional-features.md`。
 *
 * 规则：
 *  - **这里绝不写实现**，只反射转发到 `com.RobinNotBad.BiliClient.feature.FeatureHolder`；
 *  - 私有代码不在场时返回 null / no-op；有明确失败约定的请求交给调用方处理异常，其他方法保持容错默认值；
 *  - 于是公开仓库能编、能跑、能发版，私有构建才多出这些功能。
 *
 * 私有侧的 FeatureHolder 用 @JvmStatic 暴露同名静态方法，参数只有框架类型。
 */
object OptionalFeatures {
    private val motionHandler by lazy {
        runCatching {
            holder?.getMethod("dispatchOptionalMotion", View::class.java, android.view.MotionEvent::class.java, Activity::class.java)
        }.getOrNull()
    }

    fun dispatchOptionalMotion(root: View, event: android.view.MotionEvent, host: Activity? = null): Boolean {
        if (event.actionMasked != android.view.MotionEvent.ACTION_SCROLL) return false
        val method = motionHandler ?: return false
        return runCatching { method.invoke(null, root, event, host) == true }.getOrDefault(false)
    }

    fun inputPreference(context: Context): com.RobinNotBad.BiliClient.model.SettingSection? {
        if (!optionalInputTuningActive()) return null
        return runCatching {
            holder?.getMethod("inputPreference", Context::class.java)?.invoke(null, context)
                as? com.RobinNotBad.BiliClient.model.SettingSection
        }.getOrNull()
    }

    // ==================== 表冠适配：参数与设置页 ====================
    //
    // 公共侧只保留通用的旋转输入控件（`ui/widget/Rotary*`）；这里的每个值都是「可调参数」，
    // 由私有注入给出，取不到时用中性默认值。总开关是唯一例外：公共构建没有私有注入、
    // 也就没有设置项能关它，默认启用，由顶层 `CrownScrollController` 统一接管。

    /** 表冠参数类别。与私有侧的口径一致，**不要改数值**。 */
    const val INPUT_KIND_LIST = 1
    const val INPUT_KIND_SCROLL = 2
    const val INPUT_KIND_IMAGE = 3
    const val INPUT_KIND_VIDEO = 4

    /** ConcurrentHashMap 不允许存 null，用哨兵区分「已查过且不存在」与「尚未查过」。 */
    private val MISSING_METHOD = Any()
    private val holderMethods = java.util.concurrent.ConcurrentHashMap<String, Any>()

    /** 反射 `FeatureHolder` 的静态方法；按名字+参数类型线程安全缓存。找不到时返回 null。 */
    private fun holderMethod(name: String, vararg types: Class<*>): java.lang.reflect.Method? {
        val h = holder ?: return null
        val key = name + '/' + types.joinToString(",") { it.name }
        val cached = holderMethods[key]
        if (cached != null) return cached as? java.lang.reflect.Method
        val resolved = runCatching { h.getMethod(name, *types) }.getOrNull()
        // 兼容 minSdk 19：不用 API 24 的 computeIfAbsent，改用 Java 5 起就有的 putIfAbsent
        holderMethods.putIfAbsent(key, resolved ?: MISSING_METHOD)
        return resolved
    }

    /**
     * 私有旧表冠参数当前是否仍在使用。
     *
     * 新版私有实现会明确报告旧参数是否仍在使用；旧版私有实现没有这个方法，
     * 仍按是否提供分档灵敏度来兼容。两者都没有时就是公共构建。
     */
    private fun optionalInputTuningActive(): Boolean {
        val declared = holderMethod("inputTuningActive")
        if (declared != null) {
            return runCatching { declared.invoke(null) == true }.getOrDefault(false)
        }
        return holderMethod("inputSensitivity", Integer.TYPE, java.lang.Float.TYPE) != null
    }

    /** 表冠适配总开关。私有旧参数未接管（公共构建或由公共控制器接管）时默认启用。 */
    fun inputEnabled(): Boolean {
        if (!optionalInputTuningActive()) return true
        return runCatching {
            // 私有 FeatureHolder 在场时仍由它决定（支持用户手动关闭）；
            // 取不到该方法（公共构建 / 旧版私有注入）时按启用处理：表冠适配已是公共代码的一部分，
            // 由顶层 CrownScrollController 统一接管，所有容器走同一套基准，不再依赖框架的 64dp 换算。
            val method = holderMethod("inputEnabled")
            if (method == null) true else method.invoke(null) == true
        }.getOrDefault(true)
    }

    /** 系统漏报圆屏时，是否允许按设备特征兜底启用圆屏布局。 */
    fun inputRoundFallback(): Boolean = runCatching {
        holderMethod("inputRoundFallback")?.invoke(null) == true
    }.getOrDefault(false)

    /** 某类控件的灵敏度倍数；私有注入取不到时用 [fallback] × 公共倍率（[CrownSpeedPrefs]）。 */
    fun inputSensitivity(kind: Int, fallback: Float): Float {
        if (!optionalInputTuningActive()) return fallback * CrownSpeedPrefs.scale()
        return runCatching {
            holderMethod("inputSensitivity", Integer.TYPE, java.lang.Float.TYPE)
                ?.invoke(null, kind, fallback) as? Float
        }.getOrNull() ?: (fallback * CrownSpeedPrefs.scale())
    }

    /** 私有侧当前是否接管表冠参数（接管时公共的单一倍率项不显示，也不参与换算）。 */
    fun inputSensitivityInjected(): Boolean =
        optionalInputTuningActive()

    /** 可选实现可以依据实际目标取值，旧版本继续使用原接口。 */
    fun inputSensitivity(target: View, kind: Int, fallback: Float): Float {
        if (!optionalInputTuningActive()) return fallback * CrownSpeedPrefs.scale()
        return runCatching {
            holderMethod("inputTargetSensitivity", View::class.java, Integer.TYPE, java.lang.Float.TYPE)
                ?.invoke(null, target, kind, fallback) as? Float
        }.getOrNull() ?: inputSensitivity(kind, fallback)
    }

    /** 编码器一格的基准倍率。 */
    fun inputScrollScale(): Float {
        if (!optionalInputTuningActive()) return 1f
        return runCatching {
            holderMethod("inputScrollScale")?.invoke(null) as? Float
        }.getOrNull() ?: 1f
    }

    /** 表冠兼容档是否开启。 */
    fun inputCompatMode(): Boolean {
        if (!optionalInputTuningActive()) return false
        return runCatching {
            holderMethod("inputCompatMode")?.invoke(null) == true
        }.getOrDefault(false)
    }

    /** 上报一次事件来源，让私有侧做一次性的档位判定（每进程只生效一次）。 */
    fun inputNoteAutoCompat(isWheelSource: Boolean, factorPx: Float) {
        if (!optionalInputTuningActive()) return
        runCatching {
            holderMethod(
                "inputNoteAutoCompat",
                java.lang.Boolean.TYPE,
                java.lang.Float.TYPE
            )?.invoke(null, isWheelSource, factorPx)
        }
    }

    /** 系统给的滚动基准；私有注入会在此兜底下限。 */
    fun inputScrollFactor(view: View, raw: Float): Float {
        if (!optionalInputTuningActive()) return raw
        return runCatching {
            holderMethod("inputScrollFactor", View::class.java, java.lang.Float.TYPE)
                ?.invoke(null, view, raw) as? Float
        }.getOrNull() ?: raw
    }

    /** 单次滚轮事件最多折算几格；[reading] 为详情页那类阅读容器。 */
    fun inputWheelMaxSteps(reading: Boolean): Float {
        if (!optionalInputTuningActive()) return 1f
        return runCatching {
            holderMethod("inputWheelMaxSteps", java.lang.Boolean.TYPE)
                ?.invoke(null, reading) as? Float
        }.getOrNull() ?: 1f
    }

    /** 单次滚轮事件的比例是否算「粗跳」。 */
    fun inputWheelCoarse(ratio: Float): Boolean {
        if (!optionalInputTuningActive()) return false
        return runCatching {
            holderMethod("inputWheelCoarse", java.lang.Float.TYPE)?.invoke(null, ratio) == true
        }.getOrDefault(false)
    }

    /** 某类页面的表冠缩放开关。 */
    fun inputZoomEnabled(kind: Int): Boolean {
        if (!optionalInputTuningActive()) return false
        return runCatching {
            holderMethod("inputZoomEnabled", Integer.TYPE)?.invoke(null, kind) == true
        }.getOrDefault(false)
    }

    /** 只在缩放事件已被识别后映射其轴值；没有可选实现的旧包按原方向处理。 */
    fun inputZoomAxis(axis: Float): Float {
        if (!optionalInputTuningActive()) return axis
        return runCatching {
            holderMethod("inputZoomAxis", java.lang.Float.TYPE)?.invoke(null, axis) as? Float
        }.getOrNull() ?: axis
    }

    /** 某类页面的每格缩放倍数。 */
    fun inputZoomStep(kind: Int): Float {
        if (!optionalInputTuningActive()) return 1f
        return runCatching {
            holderMethod("inputZoomStep", Integer.TYPE)?.invoke(null, kind) as? Float
        }.getOrNull() ?: 1f
    }

    /** 设置页里属于表冠适配的那一组行。 */
    fun inputSettingsSections(context: Context): List<com.RobinNotBad.BiliClient.model.SettingSection> =
        runCatching {
            @Suppress("UNCHECKED_CAST")
            holderMethod("inputSettingsSections", Context::class.java)?.invoke(null, context)
                as? List<com.RobinNotBad.BiliClient.model.SettingSection>
        }.getOrNull().orEmpty()

    /** 设置页搜索索引里属于表冠适配的那几条。 */
    fun inputSettingsSearchLabels(context: Context): List<String> = runCatching {
        @Suppress("UNCHECKED_CAST")
        holderMethod("inputSettingsSearchLabels", Context::class.java)?.invoke(null, context)
            as? List<String>
    }.getOrNull().orEmpty()

    // ==================== 评论区翻译：入口与设置 ====================
    //
    // 公开侧只有「有没有这一项」与调用点：按钮显隐、设置行、toast 文案都取自私有注入，
    // 引擎/端点/语种清单/默认参数不在本仓。取不到时翻译入口整体不出现，评论列表照旧。

    /** 私有侧是否提供评论区翻译。 */
    fun translateAvailable(): Boolean = runCatching {
        holderMethod("translateAvailable")?.invoke(null) == true
    }.getOrDefault(false)

    fun translateGroupTitle(context: Context): String? =
        runCatching {
            holderMethod("translateGroupTitle", Context::class.java)?.invoke(null, context) as? String
        }.getOrNull()

    fun translateEntryLabel(context: Context): String? =
        runCatching {
            holderMethod("translateEntryLabel", Context::class.java)?.invoke(null, context) as? String
        }.getOrNull()

    fun translateEntryDesc(context: Context): String? =
        runCatching {
            holderMethod("translateEntryDesc", Context::class.java)?.invoke(null, context) as? String
        }.getOrNull()

    @Suppress("UNCHECKED_CAST")
    fun translateSettingsSearchLabels(context: Context): List<String> = runCatching {
        holderMethod("translateSettingsSearchLabels", Context::class.java)?.invoke(null, context)
            as? List<String>
    }.getOrNull().orEmpty()

    @Suppress("UNCHECKED_CAST")
    fun translateReplySettingLabels(context: Context): List<String> = runCatching {
        holderMethod("translateReplySettingLabels", Context::class.java)?.invoke(null, context)
            as? List<String>
    }.getOrNull().orEmpty()

    /** 评论设置页里由本功能追加的行（总开关 + 进入翻译设置）。 */
    fun translateReplySettingsSections(context: Context): List<com.RobinNotBad.BiliClient.model.SettingSection> =
        runCatching {
            @Suppress("UNCHECKED_CAST")
            holderMethod("translateReplySettingsSections", Context::class.java)?.invoke(null, context)
                as? List<com.RobinNotBad.BiliClient.model.SettingSection>
        }.getOrNull().orEmpty()

    /** 翻译设置分组里的整屏行。 */
    fun translateGroupSections(context: Context): List<com.RobinNotBad.BiliClient.model.SettingSection> =
        runCatching {
            @Suppress("UNCHECKED_CAST")
            holderMethod("translateGroupSections", Context::class.java)?.invoke(null, context)
                as? List<com.RobinNotBad.BiliClient.model.SettingSection>
        }.getOrNull().orEmpty()

    /** 「文A」按钮这一刻该不该显示（私有侧的总开关 + 用户自己的开关）。 */
    fun replyTranslateEnabled(): Boolean = runCatching {
        holderMethod("replyTranslateEnabled")?.invoke(null) == true
    }.getOrDefault(false)

    /**
     * 翻译一条评论的正文；返回 null 表示没有译文。
     *
     * <p>同步阻塞，调用方要在后台线程；抛异常表示请求失败（与「没有译文」区分）。
     */
    fun translateReply(type: Int, oid: Long, rpid: Long, message: String, isTop: Boolean): String? =
        invokeReplyTranslation(
            holderMethod(
                "translateReply",
                Integer.TYPE,
                java.lang.Long.TYPE,
                java.lang.Long.TYPE,
                String::class.java,
                java.lang.Boolean.TYPE
            ),
            type, oid, rpid, message, isTop
        )

    /**
     * 可选入口缺失时仍返回 null；已经调用的请求异常不能当作空结果。
     * 反射会包装目标异常，交回原 Exception 便于调用方按类型处理；目标 Error
     * 则保留反射包装，让后台请求的 Exception 兜底仍能保护宿主。
     */
    internal fun invokeReplyTranslation(
        method: Method?, type: Int, oid: Long, rpid: Long, message: String, isTop: Boolean
    ): String? = try {
        method?.invoke(null, type, oid, rpid, message, isTop) as String?
    } catch (e: InvocationTargetException) {
        throw (e.targetException as? Exception ?: e)
    }

    fun translateNoneText(context: Context): String? =
        runCatching {
            holderMethod("translateNoneText", Context::class.java)?.invoke(null, context) as? String
        }.getOrNull()

    fun translateFailedText(context: Context): String? =
        runCatching {
            holderMethod("translateFailedText", Context::class.java)?.invoke(null, context) as? String
        }.getOrNull()

    // ==================== 「关注了我」新增粉丝数 ====================
    //
    // 公开侧只保留「展示一个数字」：口径、翻页上限、缓存与基准都在私有注入里。
    // 不在场时 `cached/refresh` 恒为 -1（不显示数字），`markSeen` 什么都不做。

    /** 私有侧是否提供新增粉丝数。 */
    fun fansNewCountAvailable(): Boolean = runCatching {
        holderMethod("fansNewCountAvailable")?.invoke(null) == true
    }.getOrDefault(false)

    /** 上次算出的新增数；-1 = 未知（不显示）。 */
    fun fansNewCountCached(): Int = runCatching {
        holderMethod("fansNewCountCached")?.invoke(null) as? Int ?: -1
    }.getOrDefault(-1)

    /** 重算一次（同步阻塞，后台线程调）；-1 = 未知。 */
    fun fansNewCountRefresh(force: Boolean): Int = runCatching {
        holderMethod("fansNewCountRefresh", java.lang.Boolean.TYPE)?.invoke(null, force) as? Int ?: -1
    }.getOrDefault(-1)

    /** 角标内容；null = 不显示（未知或没有新增）。 */
    fun fansNewCountBadge(count: Int): String? = runCatching {
        holderMethod("fansNewCountBadge", Integer.TYPE)?.invoke(null, count) as? String
    }.getOrNull()

    /** 记下「这张粉丝列表我看过了」，把基准推到最新一条。 */
    fun fansNewCountMarkSeen(users: List<com.RobinNotBad.BiliClient.model.UserInfo>?): Boolean = runCatching {
        holderMethod("fansNewCountMarkSeen", java.util.List::class.java)?.invoke(null, users) == true
    }.getOrDefault(false)

    /** 卡片上带角标的成品文案（格式化在私有资源里）。 */
    fun fansNewBadgeLabel(context: Context, badge: String): String? =
        runCatching {
            holderMethod("fansNewBadgeLabel", Context::class.java, String::class.java)
                ?.invoke(null, context, badge) as? String
        }.getOrNull()
    private const val HOLDER_CLASS = "com.RobinNotBad.BiliClient.feature.FeatureHolder"

    /** 私有注入是否在场。null = 不在场（公开构建、PR 构建、别人的开发机）。 */
    private val holder: Class<*>? by lazy {
        try {
            Class.forName(HOLDER_CLASS)
        } catch (e: Throwable) {
            null
        }
    }

    val available: Boolean
        get() = holder != null

    /** 菜单项 key，不在场时为 null。 */
    fun menuKey(): String? = invokeString("menuKey")

    /**
     * 全部私有菜单入口的 key（26.11.27 起支持多入口）。
     *
     * 私有侧若提供了 `menuKeys()`（返回 `String[]`）就用它；否则**回退到旧的单入口**
     * [`menuKey`]——老版本的私有注入、以及带私有功能的历史构建都还能照旧只挂一项，
     * 公开构建里两者都为空，结果是空列表。
     */
    fun menuKeys(): List<String> {
        val multi = try {
            (holder?.getMethod("menuKeys")?.invoke(null) as? Array<*>)
                ?.mapNotNull { (it as? String)?.takeIf { s -> s.isNotBlank() } }
                ?.distinct()
        } catch (e: Throwable) {
            null
        }
        // 空数组与「没有这个方法」同等对待：都退化成旧的单入口。
        // （私有侧真想一个入口都不挂，应该不提供 menuKeys，而不是返回空数组。）
        if (!multi.isNullOrEmpty()) return multi
        return listOfNotNull(menuKey()?.takeIf { s -> s.isNotBlank() })
    }

    /** 菜单项显示名，不在场时为 null。 */
    fun menuLabel(context: Context): String? = try {
        holder?.getMethod("menuLabel", Context::class.java)?.invoke(null, context) as? String
    } catch (e: Throwable) {
        null
    }

    /**
     * 按 key 取菜单项显示名。
     *
     * 先试私有侧的 `menuLabel(Context, String)`；没有这个方法（旧注入）就回退到无参版本，
     * 单入口场景下两者等价。
     */
    fun menuLabel(context: Context, key: String): String? {
        val multi = try {
            holder?.getMethod("menuLabel", Context::class.java, String::class.java)
                ?.invoke(null, context, key) as? String
        } catch (e: Throwable) {
            null
        }
        return multi ?: menuLabel(context)
    }

    /** 菜单项对应的页面 Class，不在场时为 null。 */
    fun menuActivity(): Class<*>? = try {
        holder?.getMethod("menuActivity")?.invoke(null) as? Class<*>
    } catch (e: Throwable) {
        null
    }

    /** 按 key 取菜单项页面 Class；私有侧没有 `menuActivity(String)` 时回退到无参版本。 */
    fun menuActivity(key: String): Class<*>? {
        val multi = try {
            holder?.getMethod("menuActivity", String::class.java)?.invoke(null, key) as? Class<*>
        } catch (e: Throwable) {
            null
        }
        return multi ?: menuActivity()
    }

    /**
     * 往视频详情页的动作区插一行按钮（插在 [anchor] 之前）。具体插什么、点了做什么，
     * 全部由私有侧决定；不在场时什么都不做，调用方不用判空。
     */
    fun attachDetailActionRow(
        container: ViewGroup,
        anchor: View,
        videoId: String,
        aid: Long,
        title: String
    ) {
        try {
            holder?.getMethod(
                "attachDetailActionRow",
                ViewGroup::class.java,
                View::class.java,
                String::class.java,
                java.lang.Long.TYPE,
                String::class.java
            )?.invoke(null, container, anchor, videoId, aid, title)
        } catch (e: Throwable) {
            // 私有功能异常绝不能影响详情页正常显示
            Logu.w("OptionalFeatures", "attachDetailActionRow failed: " + e.message)
        }
    }

    /**
     * 评论操作面板里可选私有功能项的文案。
     *
     * 私有构建返回它自己的字符串，公开构建返回 null —— 调用方据此决定**要不要加这一项**，
     * 于是公开构建里的操作面板与引入私有功能之前完全一致。
     */
    fun replyReportLabel(context: Context): String? = try {
        holder?.getMethod("replyReportLabel", Context::class.java)?.invoke(null, context) as? String
    } catch (e: Throwable) {
        Logu.w("OptionalFeatures", "replyReportLabel failed: " + e.message)
        null
    }

    /**
     * 打开可选私有功能面板。
     *
     * 具体流程全在私有侧，公共侧只转交这三个参数：
     * [oid] 评论区 oid、[replyType] 评论区类型（不是稿件类型）、[rpid] 目标评论。
     */
    fun replyReport(context: Context, oid: Long, replyType: Int, rpid: Long) {
        try {
            holder?.getMethod(
                "replyReport",
                Context::class.java,
                java.lang.Long.TYPE,
                Integer.TYPE,
                java.lang.Long.TYPE
            )?.invoke(null, context, oid, replyType, rpid)
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "replyReport failed: " + e.message)
        }
    }

    /**
     * 用户主页「更多」页里「举报」条目的文案。
     *
     * 与 [replyReportLabel] 同一口径：私有构建返回自己的字符串、公开构建返回 null，
     * 调用方据此决定**要不要加这一项**——公开构建里这一页与引入私有功能之前完全一致。
     */
    fun userReportLabel(context: Context): String? = try {
        holder?.getMethod("userReportLabel", Context::class.java)?.invoke(null, context) as? String
    } catch (e: Throwable) {
        Logu.w("OptionalFeatures", "userReportLabel failed: " + e.message)
        null
    }

    /** 打开可选私有的「举报用户」流程；[mid] 是被举报的用户。 */
    fun userReport(context: Context, mid: Long) {
        try {
            holder?.getMethod(
                "userReport",
                Context::class.java,
                java.lang.Long.TYPE
            )?.invoke(null, context, mid)
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "userReport failed: " + e.message)
        }
    }

    /**
     * 用私有实现填充一条「可选类别」消息卡片（[itemJson] 是消息条目的原始 JSON）。
     *
     * 返回 false 表示私有侧不认识这条消息（或不在场），调用方按「无法识别这个类别」处理。
     * [fromLike] 区分「收到的赞」与「回复我的」两条流。
     */
    fun fillOptionalMessage(card: MessageCard, itemJson: String, fromLike: Boolean): Boolean = try {
        holder?.getMethod(
            "fillOptionalMessage",
            MessageCard::class.java,
            String::class.java,
            java.lang.Boolean.TYPE
        )?.invoke(null, card, itemJson, fromLike) as? Boolean ?: false
    } catch (e: Throwable) {
        Logu.w("OptionalFeatures", "fillOptionalMessage failed: " + e.message)
        false
    }

    /**
     * 点击一条「可选类别」消息。返回 true 表示私有侧已经处理。
     *
     * [itemType] 与 [bvid] 都由公共侧从消息里取好再传，私有侧不用再碰卡片结构。
     */
    fun openOptionalMessage(context: Context, itemType: String?, bvid: String?): Boolean = try {
        holder?.getMethod(
            "openOptionalMessage",
            Context::class.java,
            String::class.java,
            String::class.java
        )?.invoke(null, context, itemType, bvid) as? Boolean ?: false
    } catch (e: Throwable) {
        Logu.w("OptionalFeatures", "openOptionalMessage failed: " + e.message)
        false
    }

    /**
     * 视频详情页的「背景音乐」入口：让私有侧打开它自己的音乐详情页。
     *
     * 返回 true 表示私有侧已经接手；false 表示私有注入不在场（公开构建），
     * 提示文案由调用方给——门面这一层不弹任何东西。
     *
     * [musicId] 非空才调用；[musicTitle] 是接口原样给的标题（可能是整句，私有侧自己归一）；
     * [jumpUrl] 是官方 h5 详情地址，私有侧可作兜底。
     */
    fun openMusicDetail(context: Context, musicId: String, musicTitle: String, jumpUrl: String): Boolean = try {
        holder?.getMethod(
            "openMusicDetail",
            Context::class.java,
            String::class.java,
            String::class.java,
            String::class.java
        )?.invoke(null, context, musicId, musicTitle, jumpUrl) as? Boolean ?: false
    } catch (e: Throwable) {
        Logu.w("OptionalFeatures", "openMusicDetail failed: " + e.message)
        false
    }

    // ==================== 创作玩具（toy） ====================

    /**
     * 打开一条玩具链接（26.11.30）。
     *
     * [url] 原样交给私有侧：它自己判断这是单个玩具（`/toy/<slug>/…`）还是广场那一套
     * （`/btoy/…`），前者开详情页、后者开广场页。
     *
     * 返回 true = 私有侧接手了（无论页面开没开成功）；false = 私有注入不在场，
     * 调用方据此退回系统浏览器——公开构建里就是这个行为，用户仍然看得到玩具。
     *
     * 26.12 起每次进来都记一条 `toy` 日志（反馈 #482）。页面上「要登录使用」有两种成因：
     * 本来就没登录（站点的正常限制），或已登录但 WebView 没拿到 Cookie（真问题）。日志只留
     * 判断依据——`mid` 是否为 0、URL 的 host、私有注入在不在场、最终返回值；
     * **绝不写 Cookie / SESSDATA 等凭证**（口径见 docs/agents/security.md）。
     */
    fun openToyFromUrl(context: Context, url: String): Boolean {
        val result = try {
            holder?.getMethod("openToyFromUrl", Context::class.java, String::class.java)
                ?.invoke(null, context, url) as? Boolean ?: false
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "openToyFromUrl failed: " + e.message)
            false
        }
        // 只记结论，不记凭证：判断是「真的没登录」还是「登录了但 WebView 没拿到 Cookie」
        val loggedIn = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0) != 0L
        val host = try {
            Uri.parse(url).host
        } catch (e: Throwable) {
            null
        } ?: "(无host)"
        Logu.d("toy",
            "打开玩具链接：mid=" + (if (loggedIn) "非0（已登录）" else "0（未登录）") +
                " host=" + host +
                " 私有注入=" + (if (available) "在场" else "不在场") +
                " 结果=" + result)
        return result
    }

    /**
     * 玩具页是否禁用右划返回（26.12.08，反馈 #452），默认开。
     *
     * 这一条是**公开开关、不是私有实现**：偏好由公开侧设置页读写，私有玩具页进来时
     * 读它决定要不要覆盖 `forceNoSwipeTheme`，所以这里直接读偏好、不走反射转发。
     * 公开构建里没有玩具页时它只是个孤立的读值，不产生任何行为。
     */
    fun toySwipeBackDisabled(): Boolean =
        SharedPreferencesUtil.getBoolean(SettingsKeys.TOY_NO_SWIPE, true)

    // ==================== 番剧资料（Bgm）与第三方片源：门面 ====================
    //
    // 实现全在 private/ 里；公开构建下这些方法全部是空操作 / null。
    // 调用方（搜索页、番剧详情页、列表适配器、播放页）只按返回值的「有/无」决定要不要多一块内容。

    /**
     * 搜索混排：让私有侧往 [out] 追加它认识的条目（B 站没有的番剧）。
     *
     * 只在关键词搜索第一页、且**在后台线程**调用；私有侧不在场时什么也不加。
     * 失败必须静默——补充源挂掉不能影响 B 站搜索结果本身。
     */
    fun appendBangumiSearchExtras(context: Context, keyword: String, out: MutableList<VideoCard>) {
        try {
            holder?.getMethod(
                "appendBangumiSearchExtras",
                Context::class.java,
                String::class.java,
                MutableList::class.java
            )?.invoke(null, context, keyword, out)
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "appendBangumiSearchExtras failed: " + e.message)
        }
    }

    /**
     * 番剧详情页：让私有侧在 [root] 里装它自己的资料行（评分等）并异步加载。
     *
     * [seasonId] / [mediaId] 用于让私有侧做条目匹配；私有侧不在场时什么都不做。
     */
    fun attachBangumiDetails(root: ViewGroup, title: String, seasonId: Long, mediaId: Long) {
        try {
            holder?.getMethod(
                "attachBangumiDetails",
                ViewGroup::class.java,
                String::class.java,
                java.lang.Long.TYPE,
                java.lang.Long.TYPE
            )?.invoke(null, root, title, seasonId, mediaId)
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "attachBangumiDetails failed: " + e.message)
        }
    }

    /**
     * 大会员详情页：让私有侧在 [container] 里装「权益与福利」区（权益清单、大积分、卡券包）。
     *
     * 返回私有侧是否接手；没接手（没有 private/ 或加载失败）时调用方保留自己那段简单福利列表。
     */
    fun attachVipRights(activity: Activity, container: ViewGroup): Boolean {
        return try {
            holder?.getMethod("attachVipRights", Activity::class.java, ViewGroup::class.java)
                ?.invoke(null, activity, container) as? Boolean ?: false
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "attachVipRights failed: " + e.message)
            false
        }
    }

    /**
     * 直播间信息页底部的入口槽：让私有侧把自己的入口挂进 [container]。
     *
     * 返回是否挂上。没挂上（没有 private/、直播间数据不全、或私有侧自己决定不挂）时
     * [container] 保持空槽即可——空槽高度为 0，页面表现与本功能引入前完全一致。
     */
    fun attachLiveInfoEntry(
        context: Context,
        container: ViewGroup,
        roomId: Long,
        ruid: Long,
        areaParentId: Int,
        areaId: Int,
    ): Boolean {
        return try {
            val method = holder?.getMethod(
                "attachLiveInfoEntry",
                Context::class.java,
                ViewGroup::class.java,
                java.lang.Long.TYPE,
                java.lang.Long.TYPE,
                Integer.TYPE,
                Integer.TYPE
            ) ?: return false
            method.invoke(null, context, container, roomId, ruid, areaParentId, areaId) == true
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "attachLiveInfoEntry failed: " + e.message)
            false
        }
    }

    /**
     * 番剧详情页加载完成：让私有侧异步预热片源（“点播放时立刻能播”）。
     *
     * [hasVipEpisode] 为 false 时调用方根本不会调（没有会员集就不需要备用源）；私有侧自己再判账号态。
     */
    fun warmUpBangumiSource(title: String, hasVipEpisode: Boolean) {
        try {
            holder?.getMethod(
                "warmUpBangumiSource",
                String::class.java,
                java.lang.Boolean.TYPE
            )?.invoke(null, title, hasVipEpisode)
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "warmUpBangumiSource failed: " + e.message)
        }
    }

    /**
     * 点「播放」时先问私有侧是否接管（无感换源）。
     *
     * [episodeLabel] 是 B 站那一集的真实集名（如「第5话」）：私有侧拿它显示标题、并按集号对齐
     * 采集站的集列表——只看 [episodeIndex] 会因两边列表里夹着 PV/预告而串集。
     *
     * 返回 true = 私有侧已经把这次播放接过去了（例如静默改用备用片源），调用方**不要再走 B 站播放**；
     * 返回 false = 私有侧不接管，照旧走 B 站。私有侧不在场时永远 false。
     */
    fun interceptBangumiPlay(
        context: Context,
        title: String,
        episodeIndex: Int,
        badge: String,
        episodeLabel: String
    ): Boolean = try {
        holder?.getMethod(
            "interceptBangumiPlay",
            Context::class.java,
            String::class.java,
            Integer.TYPE,
            String::class.java,
            String::class.java
        )?.invoke(null, context, title, episodeIndex, badge, episodeLabel) as? Boolean ?: false
    } catch (e: Throwable) {
        Logu.w("OptionalFeatures", "interceptBangumiPlay failed: " + e.message)
        false
    }

    /**
     * 番剧详情页的「角色」页（私有侧提供时才有）。
     *
     * 返回 null = 不提供这一页，调用方保持原来的页数。
     */
    fun mediaActorsFragment(aid: Long): Fragment? = try {
        holder?.getMethod("mediaActorsFragment", java.lang.Long.TYPE)?.invoke(null, aid) as? Fragment
    } catch (e: Throwable) {
        Logu.w("OptionalFeatures", "mediaActorsFragment failed: " + e.message)
        null
    }

    /** 「角色」页的标题；null = 不提供该页。 */
    fun mediaActorsPageTitle(context: Context): String? = try {
        holder?.getMethod("mediaActorsPageTitle", Context::class.java)?.invoke(null, context) as? String
    } catch (e: Throwable) {
        null
    }

    /**
     * 列表卡片点击：私有侧认识的卡片（它自己产出的那些类型）返回 true 表示已处理跳转。
     *
     * 公开侧只在既有的 `when (type)` 分支都命不中时才问它，公开构建的点击行为不变。
     */
    fun handleVideoCardClick(context: Context, card: VideoCard): Boolean = try {
        holderMethod("handleVideoCardClick", Context::class.java, VideoCard::class.java)
            ?.invoke(null, context, card) as? Boolean ?: false
    } catch (e: Throwable) {
        Logu.w("OptionalFeatures", "handleVideoCardClick failed: " + e.message)
        false
    }

    /**
     * 卡片封面的地址覆盖：返回非 null 时用它，null 时按公开侧的默认规则（高画质后缀）。
     *
     * 私有侧的卡片封面可能带 query 串，加高画质后缀会 404，所以由它自己给出最终地址。
     */
    fun coverUrlOverride(card: VideoCard): String? = try {
        holderMethod("coverUrlOverride", VideoCard::class.java)
            ?.invoke(null, card) as? String
    } catch (e: Throwable) {
        null
    }

    /** 长按卡片时的「快速缓存」是否跳过（私有侧的卡片没有 B 站 aid/cid）。 */
    fun skipQuickCache(card: VideoCard): Boolean = try {
        holderMethod("skipQuickCache", VideoCard::class.java)
            ?.invoke(null, card) as? Boolean ?: false
    } catch (e: Throwable) {
        false
    }

    /**
     * 「备用片源解析」的回调。
     *
     * 播放页收到待解析的 intent 时先照常初始化并停在载入中，然后调 [requestThirdPartyResolve]
     * 把解析工作交给私有侧；解析结果通过这个回调回到播放页（私有侧保证在主线程回调）。
     */
    interface ThirdPartyResolveCallback {
        /** 解析成功：给出可直接播放的地址和（可空）该地址需要的 Referer。 */
        fun onResolved(url: String, referer: String?)

        /** 解析失败：失败原因已由私有侧处理完，播放页只需要收尾退出。 */
        fun onFailed()
    }

    /**
     * 请求私有侧解析备用片源，结果走 [callback]。
     *
     * 返回 true 表示私有侧已接手（无论成败都会回调）；false 表示私有侧不在场，
     * 调用方自己要给用户一个交代后退出。
     */
    fun requestThirdPartyResolve(
        activity: Activity,
        intent: Intent,
        callback: ThirdPartyResolveCallback
    ): Boolean = try {
        holder?.getMethod(
            "requestThirdPartyResolve",
            Context::class.java,
            Intent::class.java,
            ThirdPartyResolveCallback::class.java
        )?.invoke(null, activity, intent, callback) as? Boolean ?: false
    } catch (e: Throwable) {
        Logu.w("OptionalFeatures", "requestThirdPartyResolve failed: " + e.message)
        false
    }

    /**
     * 请私有侧准备「第三方弹幕」（换源播放时用弹弹play 的弹幕）。
     *
     * 私有侧拿到参数后自己准备数据，就绪后回调宿主页面做挂载；失败时什么都不做（播放不受影响）。
     *
     * 返回 true 表示私有侧接手了这次弹幕准备；false = 私有功能不在场 / 未注入凭据 / 用户关掉了
     * 第三方弹幕，调用方据此把「有弹幕」状态翻回 false。
     *
     * [bgmSubjectId] 是 BGM 条目 id（0 = 未知，私有侧退回按标题搜索）；[episodeNumber] 是集号（从 1 起）。
     */
    fun attachThirdPartyDanmaku(
        activity: Activity,
        title: String?,
        altTitle: String?,
        bgmSubjectId: Long,
        episodeNumber: Int
    ): Boolean = try {
        holder?.getMethod(
            "attachThirdPartyDanmaku",
            Context::class.java,
            String::class.java,
            String::class.java,
            java.lang.Long.TYPE,
            Integer.TYPE
        )?.invoke(null, activity, title, altTitle, bgmSubjectId, episodeNumber) as? Boolean ?: false
    } catch (e: Throwable) {
        Logu.w("OptionalFeatures", "attachThirdPartyDanmaku failed: " + e.message)
        false
    }

    /**
     * 能把「备用片源解析到哪一步」显示出来的宿主页面。
     *
     * 由播放页实现；门面只认这个接口，不认具体是哪个 Activity——util 层不反向依赖 activity 层。
     */
    interface ResolveHintHost {
        /** 更新载入界面上那行状态文案。 */
        fun showResolveHint(text: CharSequence?)
    }

    /**
     * 私有侧把「备用片源解析到哪一步」推给宿主页面（26.11.06）。
     *
     * 没有私有功能时不会被调用；传进来的不是 [ResolveHintHost]（或已销毁）时什么也不做。
     */
    fun updateThirdPartyResolveHint(activity: Activity?, text: CharSequence?) {
        val host = activity as? ResolveHintHost ?: return
        try {
            host.showResolveHint(text)
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "updateThirdPartyResolveHint failed: " + e.message)
        }
    }

    /**
     * 进程启动后让私有侧在后台静默预热自己的数据（26.11.07）。
     *
     * <p>公开侧只负责「叫一声」：要预热什么、多久做一次、要不要发网络请求，全由私有侧自己决定，
     * 而且必须立刻返回（活都在后台线程上）。没有私有功能时是空操作，也不会抛异常。
     */
    fun warmUpOptionalData() {
        try {
            holder?.getMethod("warmUpOptionalData")?.invoke(null)
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "warmUpOptionalData failed: " + e.message)
        }
    }

    // ==================== 番剧设置（第三方源 / 第三方弹幕） ====================

    /**
     * 「番剧设置」这个大类的两页是否可用（26.11.07）。
     *
     * <p>两页都在 private/ 里；公开构建、PR 构建、别人的开发机上这里返回 false，
     * 设置页面据此**整组不出现**——否则用户会看到点了没反应的入口。
     * 私有侧还会再判一次「两个页面类是不是真都在」（见 FeatureHolder），分步注入时也不会漏。
     */
    val thirdPartySettingsAvailable: Boolean
        get() = try {
            holder?.getMethod("hasThirdPartySettings")?.invoke(null) as? Boolean ?: false
        } catch (e: Throwable) {
            false
        }

    /** 打开「番剧设置 → 管理源」（第三方番剧源列表、开关、排序、测活）。 */
    fun openThirdPartySourceSettings(context: Context) {
        try {
            holder?.getMethod("openThirdPartySourceSettings", Context::class.java)
                ?.invoke(null, context)
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "openThirdPartySourceSettings failed: " + e.message)
        }
    }

    /** 打开「番剧设置 → 管理弹幕」（第三方弹幕的开关、简繁转换、偏移与屏蔽）。 */
    fun openThirdPartyDanmakuSettings(context: Context) {
        try {
            holder?.getMethod("openThirdPartyDanmakuSettings", Context::class.java)
                ?.invoke(null, context)
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "openThirdPartyDanmakuSettings failed: " + e.message)
        }
    }

    // ==================== 数据迁移 ====================

    /** 「数据迁移」页是否可用（26.11）。页面在 private/ 里，公开构建下返回 false，设置页不显示这张卡片。 */
    val migrationAvailable: Boolean
        get() = try {
            holder?.getMethod("hasMigration")?.invoke(null) as? Boolean ?: false
        } catch (e: Throwable) {
            false
        }

    /** 打开「数据迁移」页：扫描其他分支的已下载视频，有 root 时还能带设置与登录状态。 */
    fun openMigration(context: Context) {
        try {
            holder?.getMethod("openMigration", Context::class.java)?.invoke(null, context)
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "openMigration failed: " + e.message)
        }
    }

    // ==================== 写评论页的「@ 提到用户」 ====================
    //
    // 入口是写评论页的一张「@ 提到用户」卡片；卡片显不显示、点下去做什么、
    // 发送时要不要附加参数，全由私有侧决定。这里只负责转发，公开构建里恒为「没有这个功能」。

    /** 私有构建才提供「@ 选人」；公开构建里写评论页那张卡整个隐藏。 */
    fun replyMentionAvailable(): Boolean = try {
        holder?.getMethod("hasReplyMention")?.invoke(null) as? Boolean ?: false
    } catch (e: Throwable) {
        false
    }

    /** 写评论页打开时调一次：把「正在回复谁」交给私有侧，由它决定要不要预先登记成一条提及。 */
    fun onReplyCompose(activity: Activity) {
        try {
            holder?.getMethod("onReplyCompose", Activity::class.java)?.invoke(null, activity)
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "onReplyCompose failed: " + e.message)
        }
    }

    /** 「@」卡片点击：选人与插入正文整个交给私有侧；返回 false 表示没接手。 */
    fun pickReplyMention(activity: Activity, editText: EditText): Boolean = try {
        holder?.getMethod("pickReplyMention", Activity::class.java, EditText::class.java)
            ?.invoke(null, activity, editText) as? Boolean ?: false
    } catch (e: Throwable) {
        false
    }

    /** 发送评论前取私有侧算出的附加查询片段；公开构建恒为空串。 */
    fun replyMentionParams(activity: Activity, text: String): String = try {
        holder?.getMethod("replyMentionParams", Activity::class.java, String::class.java)
            ?.invoke(null, activity, text) as? String ?: ""
    } catch (e: Throwable) {
        ""
    }

    /**
     * 短视频取流参数交给私有侧覆盖三处取值（request_from / video_mode / network）。
     *
     * 公开构建里没有任何实现，参数表原样保留；表里其它字段与顺序都不动。
     */
    fun applyStoryFeedParams(params: MutableList<Pair<String, String>>, networkKind: String) {
        try {
            holder?.getMethod("storyFeedParams", MutableList::class.java, String::class.java)
                ?.invoke(null, params, networkKind)
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "applyStoryFeedParams failed: " + e.message)
        }
    }

    /** 短视频播放进度心跳；公开构建里没有这条通道，直接什么也不做。 */
    fun reportStoryWatchHeartbeat(aid: Long, cid: Long, playedSec: Long) {
        try {
            holder?.getMethod(
                "storyWatchHeartbeat",
                java.lang.Long.TYPE, java.lang.Long.TYPE, java.lang.Long.TYPE
            )?.invoke(null, aid, cid, playedSec)
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "reportStoryWatchHeartbeat failed: " + e.message)
        }
    }

    private fun invokeString(name: String): String? = try {
        holder?.getMethod(name)?.invoke(null) as? String
    } catch (e: Throwable) {
        null
    }

    /**
     * 动态卡片里的「附加卡片」扩展位。
     *
     * 公开侧不解释附加模块的内容，只把原始 JSON 交给私有侧；私有侧渲染成功返回 true，
     * 卡片据此决定附加区域是否可见。公开构建里恒为 false，附加区域的显隐规则与从前一致。
     *
     * @param container     卡片里的附加区域容器（竖向 LinearLayout）
     * @param dynamicId     这条动态的 id（字符串形式，服务端按字符串收）
     * @param additionalJson 附加模块的原始 JSON；为空表示这条动态没有附加卡片
     */
    fun attachDynamicAdditionalCard(
        container: ViewGroup,
        dynamicId: String,
        additionalJson: String?
    ): Boolean = try {
        holder?.getMethod(
            "attachDynamicAdditionalCard",
            ViewGroup::class.java, String::class.java, String::class.java
        )?.invoke(null, container, dynamicId, additionalJson) as? Boolean ?: false
    } catch (e: Throwable) {
        // 私有功能异常绝不能影响动态列表正常显示
        Logu.w("OptionalFeatures", "attachDynamicAdditionalCard failed: " + e.message)
        false
    }

    /**
     * 动态详情页底部的扩展入口。
     *
     * 公开构建里什么也不挂（容器保持空、不占高度）；私有侧挂上自己的入口后返回 true。
     *
     * @param title 这条动态**自己的**标题（下游页面拿它当首屏摘要）。调用方从当前渲染的那条
     *              动态上取；不要在详情页里按 id 反查视图——同一页里还挂着动态卡、正文片段等
     *              带同一 id 的控件，反查命中上一条是常事（26.12.05 的「直播标题跑到抽奖页」）。
     */
    fun attachDynamicDetailFooter(
        container: ViewGroup,
        dynamicId: String,
        title: String?
    ): Boolean = try {
        val target = holder
        if (target == null) {
            false
        } else {
            // 三参版本是当前挂点；旧的私有源码只有两参，退回去调它（标题由它自己想办法）
            val withTitle = try {
                target.getMethod(
                    "attachDynamicDetailFooter",
                    ViewGroup::class.java, String::class.java, String::class.java
                )
            } catch (e: NoSuchMethodException) {
                null
            }
            if (withTitle != null) {
                withTitle.invoke(null, container, dynamicId, title ?: "") as? Boolean ?: false
            } else {
                target.getMethod("attachDynamicDetailFooter", ViewGroup::class.java, String::class.java)
                    .invoke(null, container, dynamicId) as? Boolean ?: false
            }
        }
    } catch (e: Throwable) {
        Logu.w("OptionalFeatures", "attachDynamicDetailFooter failed: " + e.message)
        false
    }

    /**
     * 正文里「链接卡片段落」的扩展位。
     *
     * 公开侧不解释卡片内容，只把原始 JSON 交给私有侧；私有侧把它画成卡片后返回 true，
     * 适配器据此收起那一行占位文字。公开构建里恒为 false，段落照旧显示成一行文字。
     *
     * @param container    段落里的卡片容器（竖向 LinearLayout）
     * @param opusId       这篇正文所属的动态 id（字符串形式，服务端按字符串收）
     * @param linkCardJson 链接卡片 card 对象的原始 JSON；为空表示没有卡片
     */
    fun attachOpusLinkCard(container: ViewGroup, opusId: String, linkCardJson: String?): Boolean = try {
        holder?.getMethod(
            "attachOpusLinkCard",
            ViewGroup::class.java, String::class.java, String::class.java
        )?.invoke(null, container, opusId, linkCardJson) as? Boolean ?: false
    } catch (e: Throwable) {
        // 私有功能异常绝不能影响正文正常显示
        Logu.w("OptionalFeatures", "attachOpusLinkCard failed: " + e.message)
        false
    }

    // ==================== 「我的」页可选入口 ====================

    /**
     * 可选入口在「我的」页显示所需的一行信息：图标 / 文案 / key。
     *
     * 公开侧只把它当作普通的一行菜单项渲染，**不解释** key 与文案的语义；
     * 排序与分区仍由 `MySpaceConfig` 统一管理。
     */
    data class MenuEntry(val key: String, val iconRes: Int, val label: String)

    /**
     * 可选功能追加的功能入口 key（按默认顺序）。
     *
     * 供 `MySpaceConfig` 校验用户配置与算默认布局用；公开构建（私有注入不在场）返回空表，
     * 于是「我的」页的入口集合与没有这些功能时完全一致。
     */
    fun mySpaceEntryKeys(): List<String> = try {
        (holder?.getMethod("mySpaceEntryKeys")?.invoke(null) as? Array<*>)
            ?.mapNotNull { (it as? String)?.takeIf { s -> s.isNotBlank() } }
            ?.distinct()
            ?: emptyList()
    } catch (e: Throwable) {
        emptyList()
    }

    /**
     * 可选功能追加的功能入口（key + 图标 + 文案）；`MySpaceConfig` 里那些 key 的展示信息。
     *
     * 公开构建返回空表，调用方拼出来就是内置的那些项。
     */
    fun mySpaceEntries(context: Context): List<MenuEntry> = try {
        (holder?.getMethod("mySpaceEntries", Context::class.java)?.invoke(null, context) as? Array<*>)
            ?.mapNotNull { it as? MenuEntry }
            ?: emptyList()
    } catch (e: Throwable) {
        emptyList()
    }

    /**
     * 执行某个功能入口；私有侧认得这个 key 就自己跳页面并返回 true。
     *
     * 公开构建恒为 false，调用方照旧走内置分支——或者某个 key 谁都不认，那就是什么都不做。
     */
    fun openMySpaceEntry(activity: Activity, key: String, mid: Long): Boolean = try {
        holder?.getMethod(
            "openMySpaceEntry",
            Activity::class.java, String::class.java, java.lang.Long.TYPE
        )?.invoke(null, activity, key, mid) as? Boolean ?: false
    } catch (e: Throwable) {
        Logu.w("OptionalFeatures", "openMySpaceEntry failed: " + e.message)
        false
    }

    // ==================== 顶栏动作位 ====================

    /**
     * 「别人的收藏夹」页顶栏的动作位；私有侧认领后自己放控件，返回 true。
     *
     * 公开构建恒为 false：动作位保持隐藏，顶栏与没有这些功能时完全一致。
     *
     * @param mediaId  收藏夹 id；非正表示这一页拿不到它
     * @param readOnly 这一页是不是只读（别人的收藏夹）
     */
    fun attachFavoriteFolderTopbarAction(activity: Activity, mediaId: Long, readOnly: Boolean): Boolean = try {
        holder?.getMethod(
            "attachFavoriteFolderTopbarAction",
            Activity::class.java, java.lang.Long.TYPE, java.lang.Boolean.TYPE
        )?.invoke(null, activity, mediaId, readOnly) as? Boolean ?: false
    } catch (e: Throwable) {
        Logu.w("OptionalFeatures", "attachFavoriteFolderTopbarAction failed: " + e.message)
        false
    }

    /**
     * 收藏夹管理页中默认收藏夹的可选名称编辑挂点；返回 true 表示可选实现已接管。
     *
     * 公开构建恒为 false：保持默认收藏夹只读状态，不暴露任何可选实现细节。
     */
    fun attachFavoriteFolderRenameEditor(
        activity: Activity,
        mediaId: Long,
        titleInput: android.widget.EditText,
        saveButton: android.view.View,
        onSaved: Runnable
    ): Boolean = try {
        holder?.getMethod(
            "attachFavoriteFolderRenameEditor",
            Activity::class.java,
            java.lang.Long.TYPE,
            android.widget.EditText::class.java,
            android.view.View::class.java,
            Runnable::class.java
        )?.invoke(null, activity, mediaId, titleInput, saveButton, onSaved) as? Boolean ?: false
    } catch (e: Throwable) {
        Logu.w("OptionalFeatures", "attachFavoriteFolderRenameEditor failed: " + e.message)
        false
    }

    /**
     * 「合集详情」页顶栏的动作位；私有侧认领后自己放控件，返回 true。
     *
     * 公开构建恒为 false：动作位保持隐藏，顶栏与没有这些功能时完全一致。
     *
     * @param seasonId   合集 id
     * @param creatorMid 合集创建者；0 表示这一页不知道
     */
    fun attachCollectionTopbarAction(activity: Activity, seasonId: Long, creatorMid: Long): Boolean = try {
        holder?.getMethod(
            "attachCollectionTopbarAction",
            Activity::class.java, java.lang.Long.TYPE, java.lang.Long.TYPE
        )?.invoke(null, activity, seasonId, creatorMid) as? Boolean ?: false
    } catch (e: Throwable) {
        Logu.w("OptionalFeatures", "attachCollectionTopbarAction failed: " + e.message)
        false
    }

    // ==================== 私信会话 ====================

    /**
     * 会话列表长按菜单的宿主回调。
     *
     * 菜单本身在私有侧，但「改完重拉列表」和「打开只在私有构建里存在的页面、并接住它的返回结果」
     * 是公开侧才有的能力（launcher 在 Activity 里），私有侧拿不到，就通过这个接口回调。
     *
     * 私有功能整个缺失时，这个接口一次也不会被调用。
     */
    interface ChatSessionMenuHost {
        /** 菜单里某个动作改动了服务端状态，列表该按服务端状态重拉一次。 */
        fun onOptionalSessionsChanged()

        /**
         * 打开一个只在私有构建里存在的页面；intent 已经由私有侧拼好。
         *
         * 宿主用 launcher 开，这样页面的 `RESULT_OK` 能被接住——回来同样走
         * [onOptionalSessionsChanged]，与长按菜单里的动作保持一致。
         */
        fun onOpenOptionalPage(intent: Intent)
    }

    /**
     * 会话列表的长按入口。
     *
     * 公开构建里（没有 `private/`）恒为 false，调用方必须把长按事件**放回去**：
     * 于是公开版的会话列表长按与「该功能不存在」的版本完全一致——什么都不发生，
     * 也不会白吞一次长按。
     *
     * @return true 表示已在私有侧弹出菜单、这次长按已被消费
     */
    fun showChatSessionMenu(
        context: Context,
        session: PrivateMsgSession,
        host: ChatSessionMenuHost?
    ): Boolean = try {
        holder?.getMethod(
            "showChatSessionMenu",
            Context::class.java, PrivateMsgSession::class.java, ChatSessionMenuHost::class.java
        )?.invoke(null, context, session, host) as? Boolean ?: false
    } catch (e: Throwable) {
        // 私有功能异常绝不能影响会话列表本身的显示与点击
        Logu.w("OptionalFeatures", "showChatSessionMenu failed: " + e.message)
        false
    }

    // =====================================================================
    // 播放页「附加标注覆盖层」
    //
    // 公开侧不知道标注从哪来、怎么算：分段、颜色、提示文案、要不要跳都由私有侧决定，
    // 播放页只负责把结果画到进度条 / 顶栏 / 看点卡片上，并照指示 seek。
    // 私有侧不在场时 createSegmentOverlay() 返回 null，播放页走「没有任何标注」那条路
    // （不跳过、无标记、无提示、无胶囊），与从未有过这个功能的构建等价。
    //
    // 约定：下面所有接口方法都在主线程被调用；私有侧自己保证在后台线程做的活会切回来。
    // =====================================================================

    /** 覆盖层向播放页要的信息与动作（由 [com.RobinNotBad.BiliClient.activity.player.PlayerActivity] 实现）。 */
    interface SegmentOverlayHost {
        /** 播放页上下文，私有侧取文案 / 资源用。 */
        fun uiContext(): Context

        /** 主线程执行。 */
        fun runOnUiThread(action: Runnable)

        /** 提示条要挂的锚点（整页 content 视图）。 */
        fun contentView(): View?

        fun seekToMs(ms: Long, userInitiated: Boolean)
        fun toast(text: String)

        /** 片段表 / 开关变化后请播放页重画标记、看点按钮、进度文案、顶栏。 */
        fun refreshUi()

        fun positionSec(): Double
        fun durationSec(): Double
        fun currentAid(): Long
        fun currentCid(): Long
        fun currentBvid(): String
        fun isPgcPlayback(): Boolean
        fun isOnlineVideo(): Boolean
        fun isLiveMode(): Boolean
    }

    /** 进度条上的一条区间（毫秒 + 颜色）。 */
    class SegmentMark(val fromMs: Int, val toMs: Int, val color: Int)

    /** 进度条上的一个点（毫秒 + 颜色）。 */
    class SegmentPoint(val posMs: Int, val color: Int)

    /** 看点卡片里的一行：key 只用于回传「这条点过了」。 */
    class SegmentHighlight(val key: String, val text: String, val posSec: Double)

    /** 覆盖层本体（私有侧实现）。 */
    interface SegmentOverlay {
        fun attach(host: SegmentOverlayHost)

        /** 换视频 / 换分 P / 播放器重建时调一次，丢弃上一份状态。 */
        fun reset()

        /** 进度回调（约 250ms 一次）。 */
        fun onTick(positionSec: Double)

        /** 用户主动拖动 / 按键跳转。 */
        fun onUserSeek(positionMs: Long)

        /** 从设置页返回、回到前台时调：按最新设置重算并重画。 */
        fun refresh()

        /** 离线缓存里带回来的不透明载荷（看本地视频时用）。 */
        fun onOfflinePayload(payload: String, cid: Long, isPgc: Boolean)

        fun marks(): List<SegmentMark>
        fun points(): List<SegmentPoint>
        fun highlights(): List<SegmentHighlight>

        /** 顶栏标题前的胶囊文案；没有就返回 null。 */
        fun titleBadge(): String?

        /** 本条视频按当前设置能省掉的毫秒数（进度文案里的括号）。 */
        fun savedMs(): Long

        fun markHighlightSeen(key: String)
    }

    fun createSegmentOverlay(): SegmentOverlay? = try {
        holder?.getMethod("createSegmentOverlay")?.invoke(null) as? SegmentOverlay
    } catch (e: Throwable) {
        Logu.w("OptionalFeatures", "createSegmentOverlay failed: " + e.message)
        null
    }

    // ---- 详情页胶囊 / 缓存载荷 / 设置页分组 ----

    /** 一段不透明的标注载荷：json 公开侧从不解析，count 只用来提示条数。 */
    class SegmentPayload(val json: String, val count: Int)

    /** 查一次某视频的标注载荷（阻塞，调用方放后台线程）。 */
    fun fetchSegmentPayload(bvid: String, cid: Long): SegmentPayload? = try {
        holder?.getMethod("fetchSegmentPayload", String::class.java, java.lang.Long.TYPE)
            ?.invoke(null, bvid, cid) as? SegmentPayload
    } catch (e: Throwable) {
        Logu.w("OptionalFeatures", "fetchSegmentPayload failed: " + e.message)
        null
    }

    /** 载荷里大致有几条（只用于「已缓存 N 条」这类措辞；公开构建恒为 0）。 */
    fun segmentPayloadCount(payload: String?): Int {
        val json = payload ?: return 0
        return try {
            (holder?.getMethod("segmentPayloadCount", String::class.java)
                ?.invoke(null, json) as? Int) ?: 0
        } catch (e: Throwable) {
            0
        }
    }

    /** 详情页标题旁的小标签；公开构建恒为 null（一行都不显示）。 */
    fun videoBadge(bvid: String, durationSec: Double): String? = try {
        holder?.getMethod("videoBadge", String::class.java, java.lang.Double.TYPE)
            ?.invoke(null, bvid, durationSec) as? String
    } catch (e: Throwable) {
        null
    }

    /** 追加到设置页末尾的私有分组（含分组标题行）；公开构建返回空表。 */
    fun settingsSections(): List<SettingSection> = try {
        @Suppress("UNCHECKED_CAST")
        holder?.getMethod("settingsSections")?.invoke(null) as? List<SettingSection> ?: emptyList()
    } catch (e: Throwable) {
        Logu.w("OptionalFeatures", "settingsSections failed: " + e.message)
        emptyList()
    }

    /** 设置页搜索索引里的一条（含它的叶子关键词）。 */
    class SettingsSearchEntry(
        val title: String,
        val subtitle: String,
        val pageTitle: String,
        val page: Class<*>,
        val leaves: List<String>,
    )

    fun settingsSearchEntries(): List<SettingsSearchEntry> = try {
        @Suppress("UNCHECKED_CAST")
        holder?.getMethod("settingsSearchEntries")?.invoke(null) as? List<SettingsSearchEntry>
            ?: emptyList()
    } catch (e: Throwable) {
        emptyList()
    }

    // ---- 音频播放的附加跳段 ----

    /** 音频播放里一次跳段的结论。 */
    class AudioSkipAction(
        /** 跳到的毫秒位置。 */
        val targetMs: Long,
        /** true：这一条意味着本曲结束，直接切下一首。 */
        val skipToNextTrack: Boolean,
        /** 跳过去之后要显示一句的状态文案（可空）。 */
        val statusText: String?,
    )

    /** 音频播放的附加跳段（私有侧实现，状态留在私有侧）。 */
    interface AudioSegmentSkipper {
        /**
         * 换曲时调一次。本地曲目传它自己的缓存目录（私有侧自己读盘，公开侧不解析），
         * 在线曲目传空串。
         */
        fun onTrack(bvid: String, cid: Long, durationSec: Long, localDir: String)

        /** 每次 tick 调；返回 null 表示不跳。 */
        fun onTick(positionMs: Long, durationMs: Long): AudioSkipAction?

        /** 停止播放 / 清队列时调。 */
        fun reset()

        /** 当前是否启用（三档开关 + 本类别档位）；公开构建恒为 false。 */
        fun isEnabled(): Boolean

        /** 一键切换本类别开关，返回切换后的状态。 */
        fun toggleEnabled(): Boolean

        /** 听歌工具面板里那一项的标题（带当前开 / 关状态）；私有侧不在场时用不到。 */
        fun toolItemLabel(context: Context): String?
    }

    fun createAudioSegmentSkipper(): AudioSegmentSkipper? = try {
        holder?.getMethod("createAudioSegmentSkipper")?.invoke(null) as? AudioSegmentSkipper
    } catch (e: Throwable) {
        Logu.w("OptionalFeatures", "createAudioSegmentSkipper failed: " + e.message)
        null
    }

    // ==================== 信息流的「屏蔽作者」入口与过滤 ====================

    /** 信息流的视频卡片菜单里是否有「屏蔽作者」这一项；公开构建里恒为 false。 */
    fun hasBlockAuthor(): Boolean = try {
        holder?.getMethod("hasBlockAuthor")?.invoke(null) as? Boolean ?: false
    } catch (e: Throwable) {
        false
    }

    /** 菜单项显示名；不在场时为 null（调用方据此不挂这一项）。 */
    fun blockAuthorLabel(context: Context): String? = try {
        holder?.getMethod("blockAuthorLabel", Context::class.java)?.invoke(null, context) as? String
    } catch (e: Throwable) {
        null
    }

    /** 点了「屏蔽作者」：返回 true 表示调用方应把该作者已显示的卡片从列表里移除。 */
    fun blockAuthor(context: Context, videoCard: VideoCard): Boolean = try {
        holder?.getMethod("blockAuthor", Context::class.java, VideoCard::class.java)
            ?.invoke(null, context, videoCard) as? Boolean ?: false
    } catch (e: Throwable) {
        Logu.w("OptionalFeatures", "blockAuthor failed: " + e.message)
        false
    }

    /** 列表过滤：公开构建里原样返回（不做任何过滤）。 */
    fun filterBlockedAuthors(cards: List<VideoCard>?): List<VideoCard> {
        if (cards == null) return emptyList()
        return try {
            holder?.getMethod("filterBlockedAuthors", List::class.java)
                ?.invoke(null, cards) as? List<VideoCard> ?: cards
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "filterBlockedAuthors failed: " + e.message)
            cards
        }
    }

    /** 设置页里是否有「屏蔽的作者」管理入口；公开构建里恒为 false。 */
    fun hasBlockedAuthorsPage(): Boolean = try {
        holder?.getMethod("hasBlockedAuthorsPage")?.invoke(null) as? Boolean ?: false
    } catch (e: Throwable) {
        false
    }

    /** 管理入口的标题；不在场时为 null。 */
    fun blockedAuthorsLabel(context: Context): String? = try {
        holder?.getMethod("blockedAuthorsLabel", Context::class.java)?.invoke(null, context) as? String
    } catch (e: Throwable) {
        null
    }

    /** 管理入口的说明；不在场时为 null。 */
    fun blockedAuthorsDesc(context: Context): String? = try {
        holder?.getMethod("blockedAuthorsDesc", Context::class.java)?.invoke(null, context) as? String
    } catch (e: Throwable) {
        null
    }

    /** 打开「屏蔽的作者」管理页；公开构建里什么也不做。 */
    fun openBlockedAuthorsPage(context: Context) {
        try {
            holder?.getMethod("openBlockedAuthorsPage", Context::class.java)
                ?.invoke(null, context)
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "openBlockedAuthorsPage failed: " + e.message)
        }
    }

    // ==================== 番剧详情页的「上次看到哪一集」 ====================

    /**
     * 详情页进页后、状态接口回来时要不要按「上次看到」动界面。
     *
     * 公开构建里恒为 false：页面保持用户自己的选择 / 调用方带进来的集，不被挪走。
     *
     * @param callerEpid 调用方自己带进来的集（非 0 表示进页时就已指定，历史行为不变）
     * @param userPicked 用户是否已经在页面上手动点过某一集
     */
    fun lastWatchedShouldApply(callerEpid: Long, userPicked: Boolean): Boolean = try {
        holder?.getMethod(
            "lastWatchedShouldApply",
            java.lang.Long.TYPE, java.lang.Boolean.TYPE
        )?.invoke(null, callerEpid, userPicked) as? Boolean ?: false
    } catch (e: Throwable) {
        false
    }

    /** 状态接口结果里「上次观看」那一集的 id；公开构建里恒为 0（没有记录）。 */
    fun lastWatchedEpid(status: org.json.JSONObject?): Long = try {
        holder?.getMethod("lastWatchedEpid", org.json.JSONObject::class.java)
            ?.invoke(null, status) as? Long ?: 0L
    } catch (e: Throwable) {
        0L
    }

    /** 状态接口结果里的集号文案；公开构建里恒为空串。 */
    fun lastWatchedIndex(status: org.json.JSONObject?): String = try {
        holder?.getMethod("lastWatchedIndex", org.json.JSONObject::class.java)
            ?.invoke(null, status) as? String ?: ""
    } catch (e: Throwable) {
        ""
    }

    /** 状态行里「上次看到…」后面的标签；公开构建里恒为空串（不追加）。 */
    fun lastWatchedLabel(episodeTitle: String?, recordIndex: String?): String = try {
        holder?.getMethod(
            "lastWatchedLabel",
            String::class.java, String::class.java
        )?.invoke(null, episodeTitle, recordIndex) as? String ?: ""
    } catch (e: Throwable) {
        ""
    }

    /** 状态行要追加的整段文字（自带前导分隔符）；公开构建里恒为空串。 */
    fun lastWatchedSuffix(context: Context, label: String): String = try {
        holder?.getMethod("lastWatchedSuffix", Context::class.java, String::class.java)
            ?.invoke(null, context, label) as? String ?: ""
    } catch (e: Throwable) {
        ""
    }

    /** 观看记录兜底定位：返回要定位到的剧集 id；公开构建里恒为 0。 */
    fun findLastWatchedEpid(epIds: Set<Long>?): Long = try {
        holder?.getMethod("findLastWatchedEpid", Set::class.java)
            ?.invoke(null, epIds) as? Long ?: 0L
    } catch (e: Throwable) {
        0L
    }

    /** 自动定位成功后给一句提示；公开构建里什么也不做。 */
    fun announceLastWatchedLocated(context: Context, episodeTitle: String) {
        try {
            holder?.getMethod(
                "announceLastWatchedLocated",
                Context::class.java, String::class.java
            )?.invoke(null, context, episodeTitle)
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "announceLastWatchedLocated failed: " + e.message)
        }
    }

    // ==================== 收藏夹多选 ====================

    /**
     * 收藏夹列表页需要提供给私有实现的最小读写面。
     *
     * <p>都是公开类型（列表、adapter、id、布尔），私有侧拿到 Activity 后自己转型；
     * 公开构建里没有实现方，这些方法也就不会被调到。
     */
    interface FavoriteSelectionHost {
        fun favoriteSelectionList(): MutableList<VideoCard>

        fun favoriteSelectionAdapter(): VideoCardAdapter?

        fun favoriteSelectionFolderId(): Long

        fun favoriteSelectionUserId(): Long

        fun favoriteSelectionWritable(): Boolean

        /** 选择态变化后刷新底栏显隐。 */
        fun favoriteSelectionRefreshEntryBar()

        /** 由实现调用：把指定 aid 从已加载列表里移除并刷新。 */
        fun favoriteSelectionRemoveLoaded(aids: Set<Long>)
    }

    private fun favoriteSelectionMethod(name: String, vararg types: Class<*>): java.lang.reflect.Method? =
        try {
            holder?.getMethod(name, *types)
        } catch (e: Throwable) {
            null
        }

    /** 私有构建是否带收藏夹多选实现。公开构建恒 false，页面保持单条操作。 */
    fun favoriteSelectionAvailable(): Boolean =
        favoriteSelectionMethod("favoriteSelectionAttach", Activity::class.java) != null

    /** 页面创建时接入（只对实现了 [FavoriteSelectionHost] 的页面生效）。 */
    fun favoriteSelectionAttach(activity: Activity) {
        try {
            favoriteSelectionMethod("favoriteSelectionAttach", Activity::class.java)
                ?.invoke(null, activity)
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "favoriteSelectionAttach failed: " + e.message)
        }
    }

    /** 当前是否多选态；公开构建恒 false。 */
    fun favoriteSelectionActive(activity: Activity): Boolean = try {
        favoriteSelectionMethod("favoriteSelectionActive", Activity::class.java)
            ?.invoke(null, activity) as? Boolean ?: false
    } catch (e: Throwable) {
        false
    }

    /** 新 adapter 建好后交给实现重新挂接。 */
    fun favoriteSelectionBindAdapter(activity: Activity, adapter: VideoCardAdapter) {
        try {
            favoriteSelectionMethod(
                "favoriteSelectionBindAdapter",
                Activity::class.java, VideoCardAdapter::class.java
            )?.invoke(null, activity, adapter)
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "favoriteSelectionBindAdapter failed: " + e.message)
        }
    }

    /** 首屏内容就绪后通知实现。 */
    fun favoriteSelectionOnFirstPage(activity: Activity, hasContent: Boolean) {
        try {
            favoriteSelectionMethod(
                "favoriteSelectionOnFirstPage",
                Activity::class.java, java.lang.Boolean.TYPE
            )?.invoke(null, activity, hasContent)
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "favoriteSelectionOnFirstPage failed: " + e.message)
        }
    }

    /** 排序/关键词变化导致整份重拉前调用。 */
    fun favoriteSelectionOnListReset(activity: Activity) {
        try {
            favoriteSelectionMethod("favoriteSelectionOnListReset", Activity::class.java)
                ?.invoke(null, activity)
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "favoriteSelectionOnListReset failed: " + e.message)
        }
    }

    /** 页面销毁时收尾。 */
    fun favoriteSelectionOnDestroy(activity: Activity) {
        try {
            favoriteSelectionMethod("favoriteSelectionOnDestroy", Activity::class.java)
                ?.invoke(null, activity)
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "favoriteSelectionOnDestroy failed: " + e.message)
        }
    }

    /** 长按菜单里追加的入口文案；公开构建为 null。 */
    fun favoriteSelectionMenuLabel(activity: Activity): String? = try {
        favoriteSelectionMethod("favoriteSelectionMenuLabel", Activity::class.java)
            ?.invoke(null, activity) as? String
    } catch (e: Throwable) {
        null
    }

    /** 用户点了长按菜单里的多选入口。 */
    fun favoriteSelectionMenuEnter(activity: Activity) {
        try {
            favoriteSelectionMethod("favoriteSelectionMenuEnter", Activity::class.java)
                ?.invoke(null, activity)
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "favoriteSelectionMenuEnter failed: " + e.message)
        }
    }

    /** 多选态下点击条目：翻转勾选。 */
    fun favoriteSelectionToggle(activity: Activity, position: Int) {
        try {
            favoriteSelectionMethod(
                "favoriteSelectionToggle", Activity::class.java, Integer.TYPE
            )?.invoke(null, activity, position)
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "favoriteSelectionToggle failed: " + e.message)
        }
    }

    // ==================== 播放器拖动进度条时的附加画面 ====================
    //
    // 公开侧只做「转发 + 显示」：数据怎么取、缩略图裁哪一块、怎么异步加载全在私有侧，
    // 这里只把一个不透明句柄原样传回去。没有 private/ 时五个方法都返回中性值，
    // 拖动预览退化成「只有三行文字」——不能因此崩，也不该多发一次请求。

    /**
     * 取某个视频当前位置要显示的附加画面数据。
     *
     * 返回内容公开侧不解释，只当不透明句柄交给 [updateSeekThumb]；null = 没有可用数据。
     */
    fun fetchSeekThumbData(aid: Long, cid: Long): Any? = try {
        holder?.getMethod("fetchSeekThumbData", java.lang.Long.TYPE, java.lang.Long.TYPE)
            ?.invoke(null, aid, cid)
    } catch (e: Throwable) {
        Logu.w("OptionalFeatures", "fetchSeekThumbData failed: " + e.message)
        null
    }

    /** 新建附加画面的控件；缺私有功能时返回 null（调用方据此整块跳过）。 */
    fun newSeekThumb(context: Context): View? = try {
        holder?.getMethod("newSeekThumb", Context::class.java)?.invoke(null, context) as? View
    } catch (e: Throwable) {
        Logu.w("OptionalFeatures", "newSeekThumb failed: " + e.message)
        null
    }

    /**
     * 按屏幕尺寸摆一次附加画面的位置与大小。
     *
     * @param gapDp 与首行文字之间的间隙（dp，已按屏幕缩放算好）
     * @return false = 这块空间放不下，控件已被隐藏
     */
    fun placeSeekThumb(
        view: View?,
        widthDp: Float,
        round: Boolean,
        firstRowTopDp: Float,
        topBarBottomDp: Float,
        gapDp: Float
    ): Boolean = try {
        holder?.getMethod(
            "placeSeekThumb",
            View::class.java, java.lang.Float.TYPE, java.lang.Boolean.TYPE,
            java.lang.Float.TYPE, java.lang.Float.TYPE, java.lang.Float.TYPE
        )?.invoke(null, view, widthDp, round, firstRowTopDp, topBarBottomDp, gapDp)
            as? Boolean ?: false
    } catch (e: Throwable) {
        Logu.w("OptionalFeatures", "placeSeekThumb failed: " + e.message)
        false
    }

    /** 换了拖动位置：让附加画面换成对应的内容。 */
    fun updateSeekThumb(view: View?, shot: Any?, positionMs: Long) {
        try {
            holder?.getMethod(
                "updateSeekThumb",
                View::class.java, Any::class.java, java.lang.Long.TYPE
            )?.invoke(null, view, shot, positionMs)
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "updateSeekThumb failed: " + e.message)
        }
    }

    /** 离开播放页：让私有侧放掉附加画面的缓存。 */
    fun clearSeekThumbCache() {
        try {
            holder?.getMethod("clearSeekThumbCache")?.invoke(null)
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "clearSeekThumbCache failed: " + e.message)
        }
    }

    // =====================================================================
    // 听歌页「可选歌词源」
    //
    // 公开侧只知道「另有一个歌词来源」，不知道它是谁、怎么查、怎么打分：查询、解析、
    // 候选排序与全部文案都在私有侧。公开构建里下面每个方法都退化成「没有这个来源」：
    // 设置页不多那一行、歌词页两个入口不显示、自动兜底一步直接跳过。
    //
    // 歌词的落盘与读取仍在公开侧的 AudioLyricProvider 里（缓存结构、绑定目录、随缓存目录
    // 另存那套都与来源无关），私有侧只负责「查什么、选哪条」。
    // =====================================================================

    /** 自动兜底开关（私有侧读自己的设置键）。公开构建恒为 false。 */
    fun audioLyricsFallbackEnabled(): Boolean = try {
        holder?.getMethod("audioLyricsFallbackEnabled")?.invoke(null) as? Boolean ?: false
    } catch (e: Throwable) {
        false
    }

    /**
     * 自动兜底：按视频标题去可选来源找一份歌词（**阻塞，调用方放后台线程**）。
     *
     * 没实现、没网、没有足够匹配的结果都返回空表——调用方照「这份来源没词」处理。
     */
    fun audioLyricsFetchAuto(title: String, durationSec: Int): List<LyricLine> {
        val raw = try {
            @Suppress("UNCHECKED_CAST")
            holder?.getMethod("audioLyricsFetchAuto", String::class.java, Int::class.javaPrimitiveType)
                ?.invoke(null, title, durationSec) as? List<LyricLine>
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "audioLyricsFetchAuto failed: " + e.message)
            null
        }
        return raw ?: emptyList()
    }

    /** 歌词页顶栏 / 空态里「手动选词」入口的文案；null = 公开构建，入口整块不显示。 */
    fun audioLyricsManualEntryLabel(context: Context, compact: Boolean): String? = try {
        holder?.getMethod(
            "audioLyricsManualEntryLabel",
            Context::class.java, java.lang.Boolean.TYPE
        )?.invoke(null, context, compact) as? String
    } catch (e: Throwable) {
        null
    }

    /** 歌词来源角标文案；null 时调用方用中性兜底文案。 */
    fun audioLyricSourceLabel(context: Context, source: LyricSource, boundLabel: String): String? = try {
        holder?.getMethod(
            "audioLyricSourceLabel",
            Context::class.java, LyricSource::class.java, String::class.java
        )?.invoke(null, context, source, boundLabel) as? String
    } catch (e: Throwable) {
        null
    }

    /**
     * 老版本落盘的来源标识 → 中性枚举。
     *
     * 升级前写下的缓存 / 永久绑定里存的是旧标识，公开枚举认不出来；私有侧把它映射回
     * OPTIONAL_AUTO / OPTIONAL_BOUND，老用户的歌词不至于变成「未知来源」。
     */
    fun lyricSourceFromStorage(value: String?): LyricSource? = try {
        holder?.getMethod("lyricSourceFromStorage", String::class.java)
            ?.invoke(null, value) as? LyricSource
    } catch (e: Throwable) {
        null
    }

    /** 设置页「听歌模式」组里属于可选歌词源的行；公开构建返回空表。 */
    fun audioLyricSettingsSections(context: Context): List<SettingSection> = try {
        @Suppress("UNCHECKED_CAST")
        holder?.getMethod("audioLyricSettingsSections", Context::class.java)
            ?.invoke(null, context) as? List<SettingSection> ?: emptyList()
    } catch (e: Throwable) {
        emptyList()
    }

    /** 上面那几行在设置搜索索引里的名字（必须与行标题逐字一致）；公开构建返回空表。 */
    fun audioLyricSettingSearchLabels(context: Context): List<String> = try {
        @Suppress("UNCHECKED_CAST")
        holder?.getMethod("audioLyricSettingSearchLabels", Context::class.java)
            ?.invoke(null, context) as? List<String> ?: emptyList()
    } catch (e: Throwable) {
        emptyList()
    }

    /**
     * 手动搜索并绑定歌词时，私有侧要向听歌页问的几件事、回传的几件事。
     *
     * 由 AudioPlayerActivity 实现；私有侧只在这一轮交互里持有它，不缓存。
     */
    interface AudioLyricSearchHost {
        /** 当前曲目；队列为空时返回 null（私有侧自己提示，不弹搜索框）。 */
        fun currentTrack(): AudioTrack?

        /** 当前歌词来源（用来决定要不要给「恢复自动匹配」那一项）。 */
        fun currentSource(): LyricSource

        /** 绑定成功：立刻换成这份歌词并通知服务。 */
        fun onBound(result: AudioLyricResult)

        /** 提示一句话（私有侧给文案）。 */
        fun toast(text: String)
    }

    /**
     * 打开「手动搜索并绑定歌词」的整条交互（输入 → 多选 → 绑定 / 恢复自动）。
     *
     * 返回 false 表示没有实现，调用方什么都不做。
     */
    fun openAudioLyricSearch(activity: Activity, host: AudioLyricSearchHost): Boolean = try {
        holder?.getMethod(
            "openAudioLyricSearch",
            Activity::class.java, AudioLyricSearchHost::class.java
        )?.invoke(null, activity, host) as? Boolean ?: false
    } catch (e: Throwable) {
        Logu.w("OptionalFeatures", "openAudioLyricSearch failed: " + e.message)
        false
    }

    // ==================== 弹幕域的额外过滤与发送配色 ====================

    /**
     * 弹幕「额外过滤」的门面接口。
     *
     * 公开侧只按这个接口判定，不知道它由谁实现、按什么规则过滤：
     * [isEmpty] 用来省掉包装解析器的开销，[shouldDrop] 判一条弹幕该不该丢，
     * [wrapParser] 让实现挂进解析链（首窗口那批弹幕必须走这里，与逐条追加路径语义对齐）。
     *
     * 私有注入不在场时 [createDanmakuExtraFilter] 恒为 null，公开侧的两个挂点都退化成"不过滤"。
     */
    interface DanmakuExtraFilter {

        /** 什么都不做时为 true（调用方据此跳过包装 / 逐条判断）。 */
        val isEmpty: Boolean

        /**
         * 这条弹幕是否应该**不显示**。
         *
         * @param text       弹幕正文
         * @param senderHash 发送者 hash（`BaseDanmaku.userHash` / `DanmakuElem.midHash`）
         * @param weight     弹幕权重（0~10）；来源拿不到时传负数，实现应放过
         */
        fun shouldDrop(text: CharSequence?, senderHash: String?, weight: Int): Boolean

        /** 把实现挂进解析链：返回一个在 parse 阶段就地过滤的包装器。 */
        fun wrapParser(delegate: BaseDanmakuParser): BaseDanmakuParser
    }

    /**
     * 取一份本轮的弹幕额外过滤器；私有注入不在场、或本轮无须过滤时返回 null。
     *
     * @param liveMode 直播场景（实现方通常不在直播里启用过滤）
     */
    @JvmStatic
    fun createDanmakuExtraFilter(liveMode: Boolean): DanmakuExtraFilter? = try {
        holder?.getMethod("createDanmakuExtraFilter", java.lang.Boolean.TYPE)
            ?.invoke(null, liveMode) as? DanmakuExtraFilter
    } catch (e: Throwable) {
        Logu.w("OptionalFeatures", "createDanmakuExtraFilter failed: " + e.message)
        null
    }

    /**
     * 首窗口加载前的整段预筛。
     *
     * 解析器吐出来的弹幕对象拿不到 `weight`，所以只有在这里（还看得见原始分段）才能按等级筛。
     * 私有注入不在场时**原样返回入参**，调用方不必分叉。
     */
    @JvmStatic
    fun filterDanmakuSegments(
        segments: List<DmSegMobileReply>,
        liveMode: Boolean
    ): List<DmSegMobileReply> = try {
        val filtered = holder?.getMethod(
            "filterDanmakuSegments",
            java.util.List::class.java, java.lang.Boolean.TYPE
        )?.invoke(null, segments, liveMode) as? List<*>
        // 只认元素类型对得上的结果：私有侧签名漂移时退回原列表，绝不能把弹幕整段弄丢
        filtered?.filterIsInstance<DmSegMobileReply>()?.takeIf { it.size == filtered.size } ?: segments
    } catch (e: Throwable) {
        Logu.w("OptionalFeatures", "filterDanmakuSegments failed: " + e.message)
        segments
    }

    /**
     * 弹幕相关设置页里由私有侧提供的附加行（按原位插进设置列表）。
     *
     * 不在场时为空列表，公开构建的设置页与从前完全一致。
     */
    @JvmStatic
    fun danmakuExtraSettingsRows(context: Context): List<SettingSection> = try {
        val rows = holder?.getMethod("danmakuExtraSettingsRows", Context::class.java)
            ?.invoke(null, context) as? List<*>
        rows?.filterIsInstance<SettingSection>()?.takeIf { it.size == rows.size } ?: emptyList()
    } catch (e: Throwable) {
        Logu.w("OptionalFeatures", "danmakuExtraSettingsRows failed: " + e.message)
        emptyList()
    }

    /** 发送弹幕用的颜色（十进制 RGB888）；不在场时为白色。 */
    @JvmStatic
    fun danmakuSendColor(): Int = try {
        holder?.getMethod("danmakuSendColor")?.invoke(null) as? Int ?: DEFAULT_DANMAKU_COLOR
    } catch (e: Throwable) {
        DEFAULT_DANMAKU_COLOR
    }

    /** 发送弹幕是否要求「彩色」档；不在场时恒为 false。 */
    @JvmStatic
    fun danmakuSendColorful(): Boolean = try {
        holder?.getMethod("danmakuSendColorful")?.invoke(null) as? Boolean ?: false
    } catch (e: Throwable) {
        false
    }

    /** 发送成功后本地回显该用的颜色；不在场时为白色。 */
    @JvmStatic
    fun danmakuSendEchoColor(): Int = try {
        holder?.getMethod("danmakuSendEchoColor")?.invoke(null) as? Int ?: DEFAULT_DANMAKU_COLOR
    } catch (e: Throwable) {
        DEFAULT_DANMAKU_COLOR
    }

    /**
     * 发弹幕卡片里的配色条。
     *
     * 公开侧只留容器与调用点，色块由私有侧填充；不在场时返回 false，
     * 调用方把整条藏掉（卡片其余部分照旧）。
     *
     * @param scroll   横向滚动容器（`R.id.danmaku_color_scroll`）
     * @param row      色块行（`R.id.danmaku_color_row`）
     * @param liveMode 直播场景（配色表来自该直播间）
     * @param roomId   直播间号（`liveMode` 时有效，否则传 0）
     */
    @JvmStatic
    fun attachDanmakuSendColorBar(
        host: Activity,
        scroll: View?,
        row: View?,
        liveMode: Boolean,
        roomId: Long
    ): Boolean = try {
        holder?.getMethod(
            "attachDanmakuSendColorBar",
            Activity::class.java, View::class.java, View::class.java,
            java.lang.Boolean.TYPE, java.lang.Long.TYPE
        )?.invoke(null, host, scroll, row, liveMode, roomId) as? Boolean ?: false
    } catch (e: Throwable) {
        Logu.w("OptionalFeatures", "attachDanmakuSendColorBar failed: " + e.message)
        false
    }

    /**
     * 发视频弹幕（可选私有功能接管：选中的颜色与「彩色」档参数都在实现方决定）。
     *
     * 返回 null = 私有注入不在场，调用方改走普通发送接口；返回非 null = 已由实现方发过，
     * 值是接口返回码（0 = 成功），调用方直接按码提示。
     */
    @JvmStatic
    fun sendVideoDanmakuExt(
        cid: Long,
        msg: String,
        aid: Long,
        progress: Long,
        mode: Int
    ): Int? = try {
        holder?.getMethod(
            "sendVideoDanmakuExt",
            java.lang.Long.TYPE, String::class.java, java.lang.Long.TYPE,
            java.lang.Long.TYPE, Integer.TYPE
        )?.invoke(null, cid, msg, aid, progress, mode) as? Int
    } catch (e: Throwable) {
        // 私有侧出错不能把发送整个吞掉：退回普通发送路径，用户至少还能发出去
        Logu.w("OptionalFeatures", "sendVideoDanmakuExt failed: " + e.message)
        null
    }

    /** 弹幕默认色（白）——公开发送路径的兜底值，与接口文档里的 RGB888 白色一致。 */
    private const val DEFAULT_DANMAKU_COLOR = 0xFFFFFF

    // ==================== 小黑屋详情页的评论页 ====================

    /**
     * 小黑屋详情页给评论页提供的最小读写面。
     *
     * 评论页本身在私有侧，它拿到 Activity 后自己 `as?` 到这个接口；公开构建里没有实现方，
     * 这些方法也就不会被调到。方法参数与返回值只用框架类型（id、计数），不暴露私有结构。
     */
    interface BlackroomCommentHost {
        /** 评论区的 oid（= 这条封禁公示的 id）。 */
        fun blackroomCommentOid(): Long

        /** 服务端给出的评论总数；<= 0 表示未知。 */
        fun blackroomCommentCount(): Int
    }

    /**
     * 小黑屋详情页的评论页（私有侧提供时才有）。
     *
     * 返回 null = 不提供这一页，调用方保持只有详情页、不做别的处理。
     */
    fun blackroomCommentFragment(activity: Activity): Fragment? = try {
        holder?.getMethod("blackroomCommentFragment", Activity::class.java)
            ?.invoke(null, activity) as? Fragment
    } catch (e: Throwable) {
        // 评论页异常绝不能影响详情页本身正常显示
        Logu.w("OptionalFeatures", "blackroomCommentFragment failed: " + e.message)
        null
    }

    // ==================== 旧播放器控制层的可选工具挂点 ====================

    /**
     * 旧版控制层重摆按钮后调用，让可选功能有机会往右列补自己的工具按钮。
     *
     * 公开构建里没有实现方，这里是 no-op；私有实现不在场时播放器行为不变。
     * 新 UI 分支不调用：它由另一套 overlay 接管，不共用旧按钮槽位。
     */
    fun refreshPlayerToolbar(activity: Activity) {
        try {
            holderMethod("refreshPlayerToolbar", Activity::class.java)?.invoke(null, activity)
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "refreshPlayerToolbar failed: " + e.message)
        }
    }

    /** 真实互动节点的元数据已绑定；可选实现与媒体准备事件配对。fromEdge 仅用于真实选项。 */
    fun interactionNodeArrived(activity: Activity, fromEdge: Long, accountGeneration: Long) {
        try {
            holderMethod("interactionNodeArrived", Activity::class.java, java.lang.Long.TYPE, java.lang.Long.TYPE)
                ?.invoke(null, activity, fromEdge, accountGeneration)
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "interactionNodeArrived failed: " + e.message)
        }
    }

    /** 保持媒体实例身份；0=提交准备、1=准备成功、2=失败。公开侧没有实现时是 no-op。 */
    fun interactionMediaEvent(activity: Activity, player: Any, event: Int) {
        try {
            holderMethod("interactionMediaEvent", Activity::class.java, Any::class.java, Integer.TYPE)
                ?.invoke(null, activity, player, event)
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "interactionMediaEvent failed: " + e.message)
        }
    }

    /**
     * 旧播放器弹出互动选项后调用：让私有实现把原生大选项板换成手表可用的紧凑样式。
     *
     * 公开构建里是 no-op，原有选项的尺寸、间距、点击回调全部不变；私有实现只重排
     * 与美化已经带有点击回调的子 View，不接触图数据与选择逻辑。
     */
    fun styleInteractionChoices(activity: Activity, container: ViewGroup) {
        try {
            holderMethod(
                "styleInteractionChoices",
                Activity::class.java,
                ViewGroup::class.java
            )?.invoke(null, activity, container)
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "styleInteractionChoices failed: " + e.message)
        }
    }

    /**
     * 当前播放页是不是私有互动离线包。公开构建/普通在线和本地视频都返回 false。
     */
    fun isOfflineInteraction(activity: Activity): Boolean {
        return try {
            holderMethod("isOfflineInteraction", Activity::class.java)?.invoke(null, activity) as? Boolean ?: false
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "isOfflineInteraction failed: " + e.message)
            false
        }
    }

    /**
     * 从离线包恢复互动状态；返回 true 表示已接管，不再走在线取图/取边。
     */
    fun loadOfflineInteraction(activity: Activity): Boolean {
        return try {
            holderMethod("loadOfflineInteraction", Activity::class.java)?.invoke(null, activity) as? Boolean ?: false
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "loadOfflineInteraction failed: " + e.message)
            false
        }
    }

    /**
     * 离线包内处理一次互动选项；返回 true 表示已接管，不再走在线取边/在线取流。
     */
    fun handleOfflineInteractionChoice(activity: Activity, choice: Any): Boolean {
        return try {
            val method = holderMethod(
                "handleOfflineInteractionChoice",
                Activity::class.java,
                // 私有侧签名是 (Activity, Any)，Kotlin 的 Any 编译后是 java.lang.Object。
                // 不能按 InteractionChoice 精确匹配，否则 getMethod 找不到方法并静默返回 false。
                Any::class.java
            )
            method?.invoke(null, activity, choice) as? Boolean ?: false
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "handleOfflineInteractionChoice failed: " + e.message)
            false
        }
    }

    /**
     * 普通缓存页点中一条缓存时先问私有实现：它是不是互动视频缓存？
     * 返回 true 表示已由私有实现起播（或已提示尚未缓存完），公开侧不要再走普通多 P 播放。
     * 公开构建恒为 false，普通缓存行为不变。
     */
    fun openOfflineInteractionCache(activity: Activity, title: String, externalRoot: String?): Boolean {
        return try {
            holderMethod(
                "openOfflineInteractionCache",
                Activity::class.java,
                String::class.java,
                String::class.java
            )?.invoke(null, activity, title, externalRoot) as? Boolean ?: false
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "openOfflineInteractionCache failed: " + e.message)
            false
        }
    }

    /** 整夹连播 / 听歌队列用它跳过互动视频缓存，避免把各个分镜当成普通多 P 或音频曲目。 */
    fun isOfflineInteractionCache(activity: Activity, title: String, externalRoot: String?): Boolean {
        return try {
            holderMethod(
                "isOfflineInteractionCache",
                Activity::class.java,
                String::class.java,
                String::class.java
            )?.invoke(null, activity, title, externalRoot) as? Boolean ?: false
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "isOfflineInteractionCache failed: " + e.message)
            false
        }
    }
    /** 互动时间线页的请求码；结果只用于把当前播放定位到时间线选中的分镜。 */
    const val REQUEST_INTERACTION_TIMELINE = 0x4956

    /**
     * 接收互动时间线选中的节点/选项。私有实现按当前是离线包还是在线互动播放决定换边、换流。
     * 普通页面或其他请求码直接忽略；公开构建恒为 false。
     */
    fun handleInteractionTimelineJump(
        activity: Activity,
        requestCode: Int,
        resultCode: Int,
        data: Intent?,
    ): Boolean {
        if (requestCode != REQUEST_INTERACTION_TIMELINE || resultCode != Activity.RESULT_OK) return false
        return try {
            holderMethod(
                "handleInteractionTimelineJump",
                Activity::class.java,
                Integer.TYPE,
                Integer.TYPE,
                Intent::class.java,
            )?.invoke(null, activity, requestCode, resultCode, data) as? Boolean ?: false
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "handleInteractionTimelineJump failed: " + e.message)
            false
        }
    }

    /**
     * 普通视频下载入队前交给可选实现判断：是否为需要整套缓存的视频，以及是否已经接管这次入队。
     * 返回 false 时调用方继续原来的单视频入队；公开构建始终返回 false，不增加请求、不改变队列。
     */
    fun handleInteractiveDownload(
        context: Context,
        aid: Long,
        cid: Long,
        title: String,
        cover: String,
        qn: Int,
        downloadType: String,
        audioUrl: String,
    ): Boolean {
        return try {
            holderMethod(
                "handleInteractiveDownload",
                Context::class.java,
                java.lang.Long.TYPE,
                java.lang.Long.TYPE,
                String::class.java,
                String::class.java,
                Integer.TYPE,
                String::class.java,
                String::class.java,
            )?.invoke(null, context, aid, cid, title, cover, qn, downloadType, audioUrl) as? Boolean ?: false
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "handleInteractiveDownload failed: " + e.message)
            false
        }
    }

    // ==================== 可选登录页与推荐 / 会话刷新挂点 ====================

    /** APP 推荐流请求场景：首屏加载 / 手动刷新 / 上拉翻页。 */
    const val APP_RECOMMEND_SCENE_INIT = 0
    const val APP_RECOMMEND_SCENE_REFRESH = 1
    const val APP_RECOMMEND_SCENE_LOAD_MORE = 2

    /** 可选负反馈未接管时的哨兵返回值。 */
    const val OPTIONAL_DISLIKE_UNHANDLED = Int.MIN_VALUE
    /** 可选负反馈已接管但请求失败；不得再回退到另一条通道重复提交。 */
    const val OPTIONAL_DISLIKE_FAILED = -2

    /** 可选令牌刷新结果码（与 AppTokenRefreshApi.RefreshResult 一一对应；-1 表示未接管）。 */
    const val OPTIONAL_TOKEN_UNHANDLED = -1
    const val OPTIONAL_TOKEN_OK = 0
    const val OPTIONAL_TOKEN_RETRY = 1
    const val OPTIONAL_TOKEN_NEED_LOGIN = 2
    const val OPTIONAL_TOKEN_MISMATCH = 3

    /** 可选密码登录页 Fragment；公开构建恒返回 null，沿用默认页。 */
    @JvmStatic
    fun optionalLoginPasswordFragment(fromSetup: Boolean): Fragment? {
        return try {
            holderMethod("optionalLoginPasswordFragment", java.lang.Boolean.TYPE)
                ?.invoke(null, fromSetup) as? Fragment
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "optionalLoginPasswordFragment failed: " + e.message)
            null
        }
    }

    /** 可选短信登录页 Fragment；公开构建恒返回 null，沿用默认页。 */
    @JvmStatic
    fun optionalLoginSmsFragment(fromSetup: Boolean): Fragment? {
        return try {
            holderMethod("optionalLoginSmsFragment", java.lang.Boolean.TYPE)
                ?.invoke(null, fromSetup) as? Fragment
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "optionalLoginSmsFragment failed: " + e.message)
            null
        }
    }

    /** 是否隐藏独立的短信登录入口；公开构建恒返回 false。 */
    @JvmStatic
    fun hideSmsLoginTab(): Boolean {
        return try {
            holderMethod("hideSmsLoginTab")?.invoke(null) == true
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "hideSmsLoginTab failed: " + e.message)
            false
        }
    }

    /** 私有侧是否已具备可用的推荐流凭据（或兜底能力）；公开构建恒返回 false。 */
    @JvmStatic
    fun hasOptionalAppRecommendCredential(): Boolean {
        return try {
            holderMethod("hasOptionalAppRecommendCredential")?.invoke(null) == true
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "hasOptionalAppRecommendCredential failed: " + e.message)
            false
        }
    }

    /**
     * 可选 APP 推荐流拉取；返回非 null 游标表示已接管，返回 null 时调用方回退默认实现。
     */
    @JvmStatic
    fun fetchOptionalAppRecommend(out: MutableList<VideoCard>, cursor: String, scene: Int): String? {
        // 先暂存，只有私有实现正常返回才发布到调用方的列表。若已经写了一半再抛异常，
        // 既不能留下半批卡片，也不能回退公共请求把同一批内容追加第二遍。
        val staged = ArrayList<VideoCard>()
        return try {
            val method = holderMethod(
                "fetchOptionalAppRecommend",
                java.util.List::class.java,
                String::class.java,
                Integer.TYPE
            ) ?: return null
            (method.invoke(null, staged, cursor, scene) as? String)?.also { out.addAll(staged) }
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "fetchOptionalAppRecommend failed: " + e.message)
            // 私有实现可能已经发出请求，返回原游标表示本轮不再回退；调用方拿不到卡片时仍会展示网页源。
            cursor
        }
    }

    /**
     * 可选推荐流负反馈提交；返回 [OPTIONAL_DISLIKE_UNHANDLED] 表示未接管，调用方回退默认实现。
     */
    @JvmStatic
    fun optionalRecommendDislike(aid: Long, upMid: Long, bvid: String, trackId: String): Int {
        val method = holderMethod(
            "optionalRecommendDislike",
            java.lang.Long.TYPE,
            java.lang.Long.TYPE,
            String::class.java,
            String::class.java
        ) ?: return OPTIONAL_DISLIKE_UNHANDLED
        return try {
            (method.invoke(null, aid, upMid, bvid, trackId) as? Int) ?: OPTIONAL_DISLIKE_FAILED
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "optionalRecommendDislike failed: " + e.message)
            // 调用可能已经落地才抛错，回退到 Web 接口会二次提交「不感兴趣」。
            OPTIONAL_DISLIKE_FAILED
        }
    }

    /**
     * 可选令牌刷新实现（调用方已持有 RefreshGuard.LOCK）。
     * 返回 [OPTIONAL_TOKEN_UNHANDLED] 表示未接管，调用方回退默认实现。
     */
    @JvmStatic
    fun refreshOptionalAppToken(force: Boolean): Int {
        return try {
            (holderMethod("refreshOptionalAppToken", java.lang.Boolean.TYPE)
                ?.invoke(null, force) as? Int) ?: OPTIONAL_TOKEN_UNHANDLED
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "refreshOptionalAppToken failed: " + e.message)
            OPTIONAL_TOKEN_UNHANDLED
        }
    }

    /**
     * 可选令牌刷新硬期限判定；返回 null 时沿用公开侧默认策略。
     */
    @JvmStatic
    fun shouldForceAppTokenByDeadline(lastOkMs: Long, nowMs: Long): Boolean? {
        return try {
            holderMethod(
                "shouldForceAppTokenByDeadline",
                java.lang.Long.TYPE,
                java.lang.Long.TYPE
            )?.invoke(null, lastOkMs, nowMs) as? Boolean
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "shouldForceAppTokenByDeadline failed: " + e.message)
            null
        }
    }

    /** 账号切换、登录或退出后的可选清理回调。 */
    @JvmStatic
    fun onAccountStateReset(reason: String) {
        try {
            holderMethod("onAccountStateReset", String::class.java)?.invoke(null, reason)
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "onAccountStateReset failed: " + e.message)
        }
    }

    /** 单轮刷新周期完成后的可选收尾回调。 */
    @JvmStatic
    fun onRefreshCycleCompleted(webRefreshed: Boolean) {
        try {
            holderMethod("onRefreshCycleCompleted", java.lang.Boolean.TYPE)
                ?.invoke(null, webRefreshed)
        } catch (e: Throwable) {
            Logu.w("OptionalFeatures", "onRefreshCycleCompleted failed: " + e.message)
        }
    }
    /**
     * 特殊登录「导入模式」的可选额外入口文案；公开构建返回 null（不展示入口）。
     */
    fun credentialImportEntryLabel(context: Context): String? = runCatching {
        holderMethod("credentialImportEntryLabel", Context::class.java)
            ?.invoke(null, context) as? String
    }.getOrNull()?.takeIf { it.isNotBlank() }

    /**
     * 打开特殊登录「导入模式」的可选额外入口；返回 true 表示可选实现已接手。
     */
    fun openCredentialImportEntry(activity: Activity): Boolean = runCatching {
        holderMethod("openCredentialImportEntry", Activity::class.java)
            ?.invoke(null, activity) == true
    }.getOrDefault(false)

    // ==================== 可选账号入口与请求域挂点 ====================

    /** 请求域常量（用于可选请求凭据路由；公开构建下恒回落默认凭据）。 */
    const val REQUEST_SCOPE_DISCOVERY = 1
    const val REQUEST_SCOPE_PROGRESS = 2
    const val REQUEST_SCOPE_MEDIA = 3

    /** 可选媒体状态掩码位。 */
    const val MEDIA_STATE_UNHANDLED = -1
    const val MEDIA_STATE_LOGGED_IN = 1
    const val MEDIA_STATE_VIP = 2

    /** 账号分组是否提供额外可选入口；公开构建恒返回 false。 */
    @JvmStatic
    fun accountExtraEntryAvailable(): Boolean = runCatching {
        holderMethod("accountExtraEntryAvailable")?.invoke(null) == true
    }.getOrDefault(false)

    /** 账号分组额外可选入口的标题；公开构建返回 null。 */
    @JvmStatic
    fun accountExtraEntryLabel(context: Context): String? = runCatching {
        holderMethod("accountExtraEntryLabel", Context::class.java)
            ?.invoke(null, context) as? String
    }.getOrNull()?.takeIf { it.isNotBlank() }

    /** 账号分组额外可选入口的说明；公开构建返回 null。 */
    @JvmStatic
    fun accountExtraEntryDesc(context: Context): String? = runCatching {
        holderMethod("accountExtraEntryDesc", Context::class.java)
            ?.invoke(null, context) as? String
    }.getOrNull()

    /** 账号分组额外可选入口的搜索关键词；公开构建返回空串。 */
    @JvmStatic
    fun accountExtraEntrySearchKeywords(context: Context): String = runCatching {
        holderMethod("accountExtraEntrySearchKeywords", Context::class.java)
            ?.invoke(null, context) as? String
    }.getOrNull().orEmpty()

    /** 打开账号分组额外可选入口；返回 true 表示已接手。 */
    @JvmStatic
    fun openAccountExtraEntry(context: Context): Boolean = runCatching {
        holderMethod("openAccountExtraEntry", Context::class.java)
            ?.invoke(null, context) == true
    }.getOrDefault(false)

    /** 指定请求域是否覆写 Cookie；返回 null 表示沿用默认登录态。 */
    @JvmStatic
    fun optionalScopeCookies(scope: Int): String? = runCatching {
        holderMethod("optionalScopeCookies", Integer.TYPE)
            ?.invoke(null, scope) as? String
    }.getOrNull()?.takeIf { it.isNotEmpty() }

    /** 指定请求域是否覆写 access_key；返回 null 表示沿用默认登录态。 */
    @JvmStatic
    fun optionalScopeAccessKey(scope: Int): String? = runCatching {
        holderMethod("optionalScopeAccessKey", Integer.TYPE)
            ?.invoke(null, scope) as? String
    }.getOrNull()?.takeIf { it.isNotEmpty() }

    /** 指定请求域是否处于非默认路由态（用于判断是否允许沿用默认 access_key）。 */
    @JvmStatic
    fun isOptionalScopeOverridden(scope: Int): Boolean = runCatching {
        holderMethod("isOptionalScopeOverridden", Integer.TYPE)
            ?.invoke(null, scope) == true
    }.getOrDefault(false)

    /** 指定请求域的 csrf 快照；返回 null 表示沿用默认登录态。 */
    @JvmStatic
    fun optionalScopeCsrf(scope: Int): String? = runCatching {
        holderMethod("optionalScopeCsrf", Integer.TYPE)
            ?.invoke(null, scope) as? String
    }.getOrNull()

    /** 指定请求域的目标 mid；0 表示沿用默认登录态。 */
    @JvmStatic
    fun optionalScopeMid(scope: Int): Long = runCatching {
        holderMethod("optionalScopeMid", Integer.TYPE)
            ?.invoke(null, scope) as? Long ?: 0L
    }.getOrDefault(0L)

    /** 指定请求域的覆写凭据鉴权失败时的回调。 */
    @JvmStatic
    fun onOptionalScopeAuthExpired(scope: Int) {
        runCatching {
            holderMethod("onOptionalScopeAuthExpired", Integer.TYPE)?.invoke(null, scope)
        }
    }

    /** 媒体域的可选账号状态掩码；返回 [MEDIA_STATE_UNHANDLED] 时沿用默认账号状态。 */
    @JvmStatic
    fun optionalMediaState(refresh: Boolean): Int = runCatching {
        holderMethod("optionalMediaState", java.lang.Boolean.TYPE)
            ?.invoke(null, refresh) as? Int ?: MEDIA_STATE_UNHANDLED
    }.getOrDefault(MEDIA_STATE_UNHANDLED)

    /** 账号从本地列表移除后的可选清理回调。 */
    @JvmStatic
    fun onAccountRemoved(mid: Long) {
        runCatching {
            holderMethod("onAccountRemoved", java.lang.Long.TYPE)?.invoke(null, mid)
        }
    }

    // ==================== 显示数据可选扩展挂点 ====================

    /** 启动期后台补传可选队列；公开构建空操作。 */
    @JvmStatic
    fun retryOptionalDisplayUploads(context: Context) {
        runCatching {
            holderMethod("retryOptionalDisplayUploads", Context::class.java)?.invoke(null, context)
        }
    }

    /** 布局分组的可选扩展设置行；公开构建返回空表。 */
    @JvmStatic
    @Suppress("UNCHECKED_CAST")
    fun optionalLayoutExtraSections(activity: Activity): List<SettingSection> = runCatching {
        holderMethod("optionalLayoutExtraSections", Activity::class.java)
            ?.invoke(null, activity) as? List<SettingSection>
    }.getOrNull().orEmpty()

    /** 反馈与支持分组的可选扩展设置行；公开构建返回空表。 */
    @JvmStatic
    @Suppress("UNCHECKED_CAST")
    fun optionalDisplayContribSettingsSections(activity: Activity, onRebuild: Runnable): List<SettingSection> = runCatching {
        holderMethod("optionalDisplayContribSettingsSections", Activity::class.java, Runnable::class.java)
            ?.invoke(null, activity, onRebuild) as? List<SettingSection>
    }.getOrNull().orEmpty()

    /** 可选扩展设置行的全局搜索标签；公开构建返回空表。 */
    @JvmStatic
    @Suppress("UNCHECKED_CAST")
    fun optionalDisplayContribSearchLabels(context: Context): List<String> = runCatching {
        holderMethod("optionalDisplayContribSearchLabels", Context::class.java)
            ?.invoke(null, context) as? List<String>
    }.getOrNull().orEmpty()

    // ==================== 可选更新口令解析挂点 ====================

    interface OptionalBetaShareCallback {
        fun onApk(title: String, versionLine: String, desc: String, fileName: String, downloadUrl: String)
        fun onText(title: String, loadingText: String, downloadUrl: String)
        fun onError(message: String)
    }

    interface OptionalTextCallback {
        fun onText(text: String)
        fun onError(message: String)
    }

    /** 长按检查更新时的可选输入入口；公开构建返回 false。 */
    @JvmStatic
    fun showOptionalBetaCodePrompt(activity: Activity): Boolean = runCatching {
        holderMethod("showOptionalBetaCodePrompt", Activity::class.java)
            ?.invoke(null, activity) == true
    }.getOrDefault(false)

    /** 可选口令解析中的提示文案；公开构建返回 null。 */
    @JvmStatic
    fun optionalBetaCheckingText(context: Context): String? = runCatching {
        holderMethod("optionalBetaCheckingText", Context::class.java)
            ?.invoke(null, context) as? String
    }.getOrNull()

    /** 解析可选更新口令；返回 true 表示已接管，false 表示公开构建无实现。 */
    @JvmStatic
    fun resolveOptionalBetaShare(
        context: Context,
        code: String,
        callback: OptionalBetaShareCallback
    ): Boolean = runCatching {
        holderMethod(
            "resolveOptionalBetaShare",
            Context::class.java,
            String::class.java,
            OptionalBetaShareCallback::class.java
        )?.invoke(null, context, code, callback) == true
    }.getOrDefault(false)

    /** 拉取可选口令指向的纯文本内容；返回 true 表示已接管。 */
    @JvmStatic
    fun downloadOptionalBetaText(url: String, callback: OptionalTextCallback): Boolean = runCatching {
        holderMethod("downloadOptionalBetaText", String::class.java, OptionalTextCallback::class.java)
            ?.invoke(null, url, callback) == true
    }.getOrDefault(false)

    // ==================== DASH 可选远端配置挂点 ====================

    /** 获取可选远端配置缓存 JSON；公开构建返回 null（沿用内置默认）。 */
    @JvmStatic
    fun optionalDashCloudConfigJson(): String? = runCatching {
        holderMethod("optionalDashCloudConfigJson")?.invoke(null) as? String
    }.getOrNull()

    /** 后台按节流刷新可选远端配置；公开构建空操作。 */
    @JvmStatic
    fun refreshOptionalDashConfig() {
        runCatching {
            holderMethod("refreshOptionalDashConfig")?.invoke(null)
        }
    }

    /** DASH 设置页顶部的可选状态说明文案；公开构建返回 null（不展示）。 */
    @JvmStatic
    fun optionalDashCloudNote(context: Context, forceDisable: Boolean): String? = runCatching {
        holderMethod("optionalDashCloudNote", Context::class.java, java.lang.Boolean.TYPE)
            ?.invoke(null, context, forceDisable) as? String
    }.getOrNull()

    // ==================== 可选启动说明、统计与崩溃上报挂点 ====================

    /** 启动期可选说明弹窗；返回 true 表示弹窗已展示并将在完成后调用 [onContinue]。 */
    @JvmStatic
    fun showOptionalPrivacyGate(activity: Activity, onContinue: Runnable): Boolean = runCatching {
        holderMethod("showOptionalPrivacyGate", Activity::class.java, Runnable::class.java)
            ?.invoke(null, activity, onContinue) == true
    }.getOrDefault(false)

    /** 启动期可选统计上报；公开构建空操作。 */
    @JvmStatic
    fun reportOptionalTelemetry() {
        runCatching {
            holderMethod("reportOptionalTelemetry")?.invoke(null)
        }
    }

    /** 启动期可选待传崩溃补传；公开构建空操作。 */
    @JvmStatic
    fun retryOptionalCrashUploads(context: Context) {
        runCatching {
            holderMethod("retryOptionalCrashUploads", Context::class.java)?.invoke(null, context)
        }
    }

    /** 崩溃页可选自动上报区绑定；公开构建返回 false（隐藏相关控件）。 */
    @JvmStatic
    fun attachOptionalCrashReport(
        activity: Activity,
        cardView: View,
        autoStatusView: android.widget.TextView,
        attachLogBox: android.widget.CheckBox,
        exception: String?,
        message: String?,
        crashThread: String?,
        stack: String?,
        trail: String?,
        ringLog: String?,
        uptime: Long
    ): Boolean = runCatching {
        holderMethod(
            "attachOptionalCrashReport",
            Activity::class.java,
            View::class.java,
            android.widget.TextView::class.java,
            android.widget.CheckBox::class.java,
            String::class.java,
            String::class.java,
            String::class.java,
            String::class.java,
            String::class.java,
            String::class.java,
            java.lang.Long.TYPE
        )?.invoke(
            null,
            activity,
            cardView,
            autoStatusView,
            attachLogBox,
            exception,
            message,
            crashThread,
            stack,
            trail,
            ringLog,
            uptime
        ) == true
    }.getOrDefault(false)

    /** 原生播放库加载失败的可选上报；公开构建返回 false。 */
    @JvmStatic
    fun reportOptionalNativeLibFailure(
        context: Context,
        throwable: Throwable,
        trail: String,
        ringLog: String
    ): Boolean = runCatching {
        holderMethod(
            "reportOptionalNativeLibFailure",
            Context::class.java,
            Throwable::class.java,
            String::class.java,
            String::class.java
        )?.invoke(null, context, throwable, trail, ringLog) == true
    }.getOrDefault(false)

    /** 设置页可选统计与崩溃开关行；公开构建返回空表。 */
    @JvmStatic
    @Suppress("UNCHECKED_CAST")
    fun optionalTelemetrySettingsSections(context: Context): List<SettingSection> = runCatching {
        holderMethod("optionalTelemetrySettingsSections", Context::class.java)
            ?.invoke(null, context) as? List<SettingSection>
    }.getOrNull().orEmpty()

    // ==================== 可选公告挂点 ====================

    /** 启动期可选公告拉取；公开构建空操作。 */
    @JvmStatic
    fun checkOptionalAnnouncement() {
        runCatching {
            holderMethod("checkOptionalAnnouncement")?.invoke(null)
        }
    }

    /** 设置页可选公告入口标题；公开构建返回 null。 */
    @JvmStatic
    fun optionalAnnouncementEntryLabel(context: Context): String? = runCatching {
        holderMethod("optionalAnnouncementEntryLabel", Context::class.java)
            ?.invoke(null, context) as? String
    }.getOrNull()?.takeIf { it.isNotBlank() }

    /** 设置页可选公告入口描述；公开构建返回 null。 */
    @JvmStatic
    fun optionalAnnouncementEntryDesc(context: Context): String? = runCatching {
        holderMethod("optionalAnnouncementEntryDesc", Context::class.java)
            ?.invoke(null, context) as? String
    }.getOrNull()

    /** 打开可选公告列表页；公开构建返回 false。 */
    @JvmStatic
    fun openOptionalAnnouncements(context: Context): Boolean = runCatching {
        holderMethod("openOptionalAnnouncements", Context::class.java)
            ?.invoke(null, context) == true
    }.getOrDefault(false)

    // ==================== 可选支持通道与图片扩展头挂点 ====================

    /** 针对指定图片 URL 附加的可选请求头；公开构建返回空表。 */
    @JvmStatic
    @Suppress("UNCHECKED_CAST")
    fun optionalImageHeaders(url: String?): Map<String, String> = runCatching {
        holderMethod("optionalImageHeaders", String::class.java)
            ?.invoke(null, url) as? Map<String, String>
    }.getOrNull().orEmpty()

    /** 跨主机图片请求需统一剥离的可选头名列表；公开构建返回空表。 */
    @JvmStatic
    @Suppress("UNCHECKED_CAST")
    fun optionalImageHeadersToStrip(): List<String> = runCatching {
        holderMethod("optionalImageHeadersToStrip")
            ?.invoke(null) as? List<String>
    }.getOrNull().orEmpty()

    /** 应用冷启动的可选后台任务；公开构建空操作。 */
    @JvmStatic
    fun onAppOptionalColdStart(context: Context) {
        runCatching {
            holderMethod("onAppOptionalColdStart", Context::class.java)?.invoke(null, context)
        }
    }

    /** Activity 回到前台的可选回调；公开构建空操作。 */
    @JvmStatic
    fun onAppOptionalActivityResumed(activity: Activity) {
        runCatching {
            holderMethod("onAppOptionalActivityResumed", Activity::class.java)?.invoke(null, activity)
        }
    }

    /** Activity 离开前台的可选回调；公开构建空操作。 */
    @JvmStatic
    fun onAppOptionalActivityPaused(activity: Activity) {
        runCatching {
            holderMethod("onAppOptionalActivityPaused", Activity::class.java)?.invoke(null, activity)
        }
    }

    /** 设置首页可选入口标题；公开构建返回 null。 */
    @JvmStatic
    fun optionalMainFeedbackTitle(context: Context): String? = runCatching {
        holderMethod("optionalMainFeedbackTitle", Context::class.java)
            ?.invoke(null, context) as? String
    }.getOrNull()?.takeIf { it.isNotBlank() }

    /** 设置首页可选入口描述；公开构建返回 null。 */
    @JvmStatic
    fun optionalMainFeedbackDesc(context: Context): String? = runCatching {
        holderMethod("optionalMainFeedbackDesc", Context::class.java)
            ?.invoke(null, context) as? String
    }.getOrNull()

    /** 打开设置首页可选入口；公开构建返回 false。 */
    @JvmStatic
    fun openOptionalFeedbackForm(context: Context): Boolean = runCatching {
        holderMethod("openOptionalFeedbackForm", Context::class.java)
            ?.invoke(null, context) == true
    }.getOrDefault(false)

    /** 可选子入口标题；公开构建返回 null。 */
    @JvmStatic
    fun optionalMineFeedbackTitle(context: Context): String? = runCatching {
        holderMethod("optionalMineFeedbackTitle", Context::class.java)
            ?.invoke(null, context) as? String
    }.getOrNull()?.takeIf { it.isNotBlank() }

    /** 可选子入口描述；公开构建返回 null。 */
    @JvmStatic
    fun optionalMineFeedbackDesc(context: Context): String? = runCatching {
        holderMethod("optionalMineFeedbackDesc", Context::class.java)
            ?.invoke(null, context) as? String
    }.getOrNull()

    /** 打开可选子入口页；公开构建返回 false。 */
    @JvmStatic
    fun openOptionalFeedbackList(context: Context): Boolean = runCatching {
        holderMethod("openOptionalFeedbackList", Context::class.java)
            ?.invoke(null, context) == true
    }.getOrDefault(false)

    /** 关于分组中的可选子组标题；公开构建返回 null。 */
    @JvmStatic
    fun optionalAboutFeedbackGroupTitle(context: Context): String? = runCatching {
        holderMethod("optionalAboutFeedbackGroupTitle", Context::class.java)
            ?.invoke(null, context) as? String
    }.getOrNull()?.takeIf { it.isNotBlank() }

    /** 关于分组中的可选子组描述；公开构建返回 null。 */
    @JvmStatic
    fun optionalAboutFeedbackGroupDesc(context: Context): String? = runCatching {
        holderMethod("optionalAboutFeedbackGroupDesc", Context::class.java)
            ?.invoke(null, context) as? String
    }.getOrNull()

    /** 关于页的可选入口卡片绑定；公开构建返回 false（保持隐藏）。 */
    @JvmStatic
    fun bindOptionalAboutFeedbackEntry(
        activity: Activity,
        card: View,
        titleView: android.widget.TextView,
        descView: android.widget.TextView
    ): Boolean = runCatching {
        holderMethod(
            "bindOptionalAboutFeedbackEntry",
            Activity::class.java,
            View::class.java,
            android.widget.TextView::class.java,
            android.widget.TextView::class.java
        )?.invoke(null, activity, card, titleView, descView) == true
    }.getOrDefault(false)

    /** 可选支持与偏好分组的整组行；公开构建返回空表。 */
    @JvmStatic
    @Suppress("UNCHECKED_CAST")
    fun optionalFeedbackGroupSections(activity: Activity, onRebuild: Runnable): List<SettingSection> = runCatching {
        holderMethod("optionalFeedbackGroupSections", Activity::class.java, Runnable::class.java)
            ?.invoke(null, activity, onRebuild) as? List<SettingSection>
    }.getOrNull().orEmpty()
}

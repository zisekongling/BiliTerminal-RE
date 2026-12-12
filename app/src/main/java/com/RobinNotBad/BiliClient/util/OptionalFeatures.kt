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
import com.RobinNotBad.BiliClient.model.VideoCard

/**
 * 可选私有功能的反射门面。
 *
 * 有一小批功能只存在于私有构建：源码在仓库根目录的 `private/`（已 gitignore，
 * 由 CI 从私有仓库 checkout 进来），公开仓库里只有这个门面与少量条件挂点。
 * 机制说明见 `docs/optional-features.md`。
 *
 * 规则：
 *  - **这里绝不写实现**，只反射转发到 `com.RobinNotBad.BiliClient.feature.FeatureHolder`；
 *  - 所有方法都吞异常：私有代码不在场时返回 null / no-op，公共构建的行为与从前完全一致；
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

    fun inputPreference(context: Context): com.RobinNotBad.BiliClient.model.SettingSection? =
        runCatching {
            holder?.getMethod("inputPreference", Context::class.java)?.invoke(null, context)
                as? com.RobinNotBad.BiliClient.model.SettingSection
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
        holder?.getMethod("handleVideoCardClick", Context::class.java, VideoCard::class.java)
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
        holder?.getMethod("coverUrlOverride", VideoCard::class.java)
            ?.invoke(null, card) as? String
    } catch (e: Throwable) {
        null
    }

    /** 长按卡片时的「快速缓存」是否跳过（私有侧的卡片没有 B 站 aid/cid）。 */
    fun skipQuickCache(card: VideoCard): Boolean = try {
        holder?.getMethod("skipQuickCache", VideoCard::class.java)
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
}

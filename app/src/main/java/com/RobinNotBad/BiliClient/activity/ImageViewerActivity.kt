package com.RobinNotBad.BiliClient.activity

import com.RobinNotBad.BiliClient.util.UiText

import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.viewpager.widget.ViewPager
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.activity.reply.ReplyCardActions
import com.RobinNotBad.BiliClient.activity.reply.ReplyCardExport
import com.RobinNotBad.BiliClient.activity.reply.ReplyCardFiles
import com.RobinNotBad.BiliClient.adapter.viewpager.ViewPagerViewAdapter
import com.RobinNotBad.BiliClient.ui.widget.BigImageView
import com.RobinNotBad.BiliClient.ui.widget.PhotoViewpager
import com.RobinNotBad.BiliClient.ui.widget.RotaryEventPolicy
import com.RobinNotBad.BiliClient.ui.widget.RotaryZoomPolicy
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.FileUtil
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.RobinNotBad.BiliClient.util.ImageRequestPolicy
import com.RobinNotBad.BiliClient.util.ImageTilePolicy
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.FutureTarget
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.Target
import com.github.chrisbanes.photoview.PhotoView
import java.io.File
import kotlin.math.abs

/**
 * 双击缩放的档位策略（纯逻辑，JVM 单测见 `ImageViewerZoomPolicyTest`）。
 *
 * 用户要的是「一次双击放大、再一次更大、第三次回原比例」（反馈 #14 的原话：
 * 「双击图片不能切换一次放大，二次放大和原比例」），与 PhotoView 自带的
 * min → mid → max → min 循环一致；这里把它抽成纯函数，方便脱离设备测边界。
 */
internal object ImageViewerZoomPolicy {

    /** 最小档 = 原比例。 */
    const val DEFAULT_MIN_SCALE = 1.0f

    /** 中间档 = 第一次双击放到的倍率；PhotoView 默认 1.75 在手表小屏上不够明显，取 2.0。 */
    const val DEFAULT_MID_SCALE = 2.0f

    /** 最大档；沿用原来的 `maximumScale = 6.25f`。 */
    const val DEFAULT_MAX_SCALE = 6.25f

    /** 浮点比较容差：缩放手势会留下 0.0001 级误差，直接 == 判断会把「已经在中间档」判错。 */
    const val EPSILON = 0.01f

    /**
     * 相对倍率的绝对上限：再大屏幕上也看不出更多细节，反而把分块缓存撑爆。
     * 「至少能到 1:1」与这个上限取小的那个（见 [maxLevelFor]）。
     */
    const val ABSOLUTE_MAX_LEVEL = 12f

    /**
     * 这张图实际允许放到的最大相对倍率。
     *
     * 反馈 #270「超长图只能放大一点点」：倍率是**相对整图适配**算的，而超长图的适配比例很小
     * （4000px 高塞进 400px 屏，{@code baseScale≈0.1}），固定 6.25 倍只到原生尺寸的 0.625 倍，
     * 再加就顶住上限了。所以上限至少要够放到 1:1（一个源像素对一屏幕像素）。
     *
     * @param baseScale 整图适配倍率（{@code ImageTilePolicy.fitScale} 的结果）
     */
    @JvmStatic
    fun maxLevelFor(baseScale: Float, defaultMax: Float = DEFAULT_MAX_SCALE): Float {
        // 布局还没量好时 baseScale 是 1f/0 这类值：按默认档走，别把上限算成 Infinity
        if (baseScale.isNaN() || baseScale.isInfinite() || baseScale <= 0f) return defaultMax
        val oneToOne = 1f / baseScale
        return minOf(maxOf(defaultMax, oneToOne), ABSOLUTE_MAX_LEVEL)
    }

    /**
     * 下一次双击应该落到哪个倍率。
     *
     * 判据按「当前值离哪一档近」放宽一个 [EPSILON]：
     * - 低于中间档（含少量误差） → 中间档；
     * - 中间档到最大档之间 → 最大档；
     * - 已在最大档（含误差） → 回原比例。
     *
     * 这样即使用户先双指捏到 3.2 倍，再双击也是「放到最大档」，不会出现点了没反应。
     */
    @JvmStatic
    fun nextScale(current: Float, minimum: Float, medium: Float, maximum: Float): Float {
        val low = sanitizeLevel(minimum, DEFAULT_MIN_SCALE)
        val mid = sanitizeLevel(medium, DEFAULT_MID_SCALE).coerceAtLeast(low + EPSILON)
        val high = sanitizeLevel(maximum, DEFAULT_MAX_SCALE).coerceAtLeast(mid + EPSILON)
        // 读不到当前倍率（NaN / Infinity）时按「还没放大的原比例」处理：双击一次就该放大
        if (current.isNaN() || current.isInfinite()) return mid
        return when {
            current < mid - EPSILON -> mid
            current < high - EPSILON -> high
            else -> low
        }
    }

    /** 档位参数兜底：非有限值 / 非正数时回落到给定默认值。 */
    private fun sanitizeLevel(value: Float, fallback: Float): Float =
        if (value.isNaN() || value.isInfinite() || value <= 0f) fallback else value
}

/**
 * 「这一页的整图 [android.widget.ImageView] 现在该不该让 Glide 清掉」的判据
 * （纯逻辑，JVM 单测见 `ImageViewerClearPolicyTest`）。
 *
 * 起因：线上崩溃 `IllegalStateException: Cannot recycle a resource while it is still acquired`
 * （`ResourceRecycler$ResourceRecyclerCallback.handleMessage` → `EngineResource.recycle`）。
 * 那条崩溃栈是**主线程消息队列里的延迟回收**，不是某次调用现场的异常；Glide 4.16 里
 * `EngineResource.recycle()` 只在 `acquired > 0` 时抛，所以只能从「少制造回收流量」这一侧收敛。
 *
 * 这里能收敛的是：「对同一个 View 反复 clear」。`RequestManager.clear(View)` 清的是**当前挂在该
 * View 上的那一次请求**，因此
 * - 这一页其实没发起过整图加载（探测失败直接走了分块 / 从没轮到这一页）时，clear 是空转；
 * - 已经清过一次之后再 clear，是又一次 `untrackOrDelegate` → `glide.removeFromManagers` 的空转
 *   （`RequestManager.untrack` 在 target 没有 request 时直接返回，见 RequestManager.java:670-684）。
 * 空转本身不致命，但它让「释放/淘汰/延迟回收」的节奏多跑了几遍，正好落在上面那条崩溃的概率窗口里。
 */
internal object ImageViewerClearPolicy {

    /**
     * 这一次是否真的要向 Glide 发起 clear。
     *
     * @param photoLoadStarted 这一页是否**真的**对整图 View 发起过加载（[ImageViewerActivity.attachPhoto]）
     * @param photoCleared 那一整图请求是否已经被清过
     * @return 只有「发起过、且还没清过」才返回 true，保证同一个请求最多 clear 一次
     */
    @JvmStatic
    fun shouldClearPhoto(photoLoadStarted: Boolean, photoCleared: Boolean): Boolean =
        photoLoadStarted && !photoCleared
}

/**
 * 加载失败提示该用哪一条文案（纯逻辑，JVM 单测见 `ImageViewerFailureTextTest`）。
 *
 * 反馈 #282「赞赏收款码一直空白」：看图页走 Glide **异步**加载，失败回调发生在主线程消息里，
 * 原来的 try/catch 只接得住同步异常，于是网络/图源出问题时用户看到的永远是一张白图、一句提示都没有。
 * 现在失败会盖一层可点重试的提示，并按图源分两种说法——赞赏码在 gitee 上属于**站外**图，
 * 失败多半是对方限流 / 防盗链，说「请检查网络」会把人带偏；B 站图床失败才是自己这边的网络。
 */
internal object ImageViewerFailureText {

    /**
     * @param external 图源是否站外域名（判据与 [ImageRequestPolicy.shouldAttachSession] 相反）
     * @return 该显示的字符串资源 id
     */
    @JvmStatic
    fun resFor(external: Boolean): Int =
        if (external) {
            R.string.text_image_viewer_load_failed_external
        } else {
            R.string.text_image_viewer_load_failed
        }
}

/** 页状态：还没探测出这张图该走哪条路径。 */
private const val PAGE_PENDING = 0

/** 普通整图路径（PhotoView + Glide）：小图，以及分块不可用时的回退目标。 */
private const val PAGE_PHOTO = 1

/** 分块路径（[BigImageView]）：长图 / 超大图。 */
private const val PAGE_BIG = 2

/**
 * 一页的全部状态。
 *
 * [container] 交给 `PagerAdapter`；[photoView] 是原来的整图路径（逻辑一字未改，只是从
 * 「直接当页」变成「装在容器里」）；[bigView] 只在探测出「这张图太大」时才懒创建、叠在
 * PhotoView 上层。
 */
private class ImagePage(val container: FrameLayout, val photoView: PhotoView) {

    var bigView: BigImageView? = null

    var mode: Int = PAGE_PENDING

    /** 每页只探测一次尺寸（探测结果同时决定路径）。 */
    var probeStarted = false

    /** 探测到的磁盘原图路径：大图页被切走释放后，切回来用它重新打开。 */
    var filePath: String? = null

    var sourceWidth: Int = 0

    var sourceHeight: Int = 0

    /** 「清晰度已降低」只提示一次。 */
    var degradedNotified = false

    /** 进行中的尺寸探测请求，活动销毁时要取消（否则 Glide 会往已销毁的宿主里回调）。 */
    var probeRequest: FutureTarget<File>? = null

    /** 是否真的对 [photoView] 发起过整图加载：探测失败 / 只走分块路径时它是 false。 */
    var photoLoadStarted = false

    /** 那次整图加载是否已经被 clear 过：同一个请求只清一次（判据见 [ImageViewerClearPolicy]）。 */
    var photoCleared = false

    /**
     * 加载失败时盖在容器中央的「点一下重试」提示（反馈 #282）。
     *
     * 第一次失败才创建、之后复用同一个 View：来回翻页反复失败时不会越叠越多层。
     */
    var failureView: TextView? = null
}

/** 原图尺寸探测结果（`inJustDecodeBounds` 的解码结果，只读文件头）。 */
private data class ImageBounds(val width: Int, val height: Int, val mimeType: String?)

class ImageViewerActivity : BaseActivity() {
    /** 看图页自己在 [onGenericMotionEvent] 里处理表冠缩放，基类控制器放行。 */
    override fun rotaryHandledByPage(): Boolean = true

    /** 可选输入模块通过反射调用，只负责应用页面已有的缩放限制。 */
    @androidx.annotation.Keep
    fun scaleContentBy(factor: Float): Boolean {
        if (!factor.isFinite() || factor <= 0f) return false
        if (!::viewPager.isInitialized) return false
        val page = pages.getOrNull(viewPager.currentItem) ?: return false
        if (page.mode == PAGE_BIG) return page.bigView?.scaleByFactor(factor) == true
        if (page.mode != PAGE_PHOTO) return false
        val photo = page.photoView
        val target = (photo.scale * factor).coerceIn(photo.minimumScale, photo.maximumScale)
        if (abs(target - photo.scale) <= ImageViewerZoomPolicy.EPSILON) return false
        photo.setScale(target, photo.width / 2f, photo.height / 2f, false)
        return true
    }


    /**
     * 看图时左右翻页、放大后拖动都是横向手势，手表的系统右滑返回会把它们抢成退出（反馈 #38）。
     * 清单里虽然写了 `Theme.NoSwipe`，但 `BaseActivity.onCreate` 会按用户主题重新 `setTheme`
     * 把它覆盖掉，所以必须走这个钩子。退出靠返回键 / 表冠键。
     */
    override val forceNoSwipeTheme: Boolean
        get() = true

    /** 与 ViewPager 的页序一一对应；每页一个容器，容器里可能同时有 PhotoView 与 BigImageView。 */
    private val pages = ArrayList<ImagePage>()

    private lateinit var viewPager: PhotoViewpager
    private lateinit var imageList: ArrayList<String>
    private var replyCard: File? = null

    /**
     * 下载入口的一次性闸门。
     *
     * 下载改成**单击直接开始**之后，快速连点两下会连开两个下载页（两个页面都想写同一个文件）。
     * 这里在拉起下载页时置位、回到本页的 onResume 复位。
     */
    private var downloadLaunched = false

    /** 顶栏标题：方屏显示「图片查看」，圆屏适配时改成页数（见 [applyRoundLayout]）。 */
    private lateinit var titleView: TextView

    /** 左下角的页数标签：方屏用它，圆屏时隐藏（页数改到 [titleView]）。 */
    private lateinit var pageCountView: TextView

    /** 当前是否按圆屏排版（= 设置里的圆屏适配开关），每次 onStart 重算。 */
    private var roundLayout = false

    private var doubleTapVerifyGeneration = 0L

    /**
     * 表冠缩放在 PhotoView 路径上的延迟校验任务（见 [rotaryZoomPhotoView]）。
     *
     * 只留最后一次：快速连转时每格都挂一个 240ms 的回调会把主线程队列塞满，而中间那些校验
     * 的目标倍率早就过时了，补钉反而会把画面拽回去。
     */
    private var rotaryVerifyRunnable: Runnable? = null

    /**
     * 下载键的原始右边距（px，布局里给的 1dp——可见底靠 drawable 四周内缩 7dp，合计距屏边仍是 8dp）。
     * 圆屏把它居中后，切回方屏要用它还原。
     */
    private var downloadEndMarginPx = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 主题由 BaseActivity 按用户选择设置，这里不再强制回 B站粉
        setContentView(R.layout.activity_image_viewer)
        val intent = intent
        // 本页面 exported=false，只被应用内入口拉起；但历史上有过空 Intent 进来，缺参数时退出而非崩溃
        val urls = if (intent.hasExtra(ReplyCardExport.EXTRA_CARD)) {
            val file = ReplyCardFiles.resolve(cacheDir, intent.getStringExtra(ReplyCardExport.EXTRA_CARD))
            if (file == null) {
                MsgUtil.showMsgLong(getString(R.string.reply_card_missing))
                finish()
                return
            }
            replyCard = file
            arrayListOf(file.name)
        } else intent.getStringArrayListExtra("imageList")
        if (urls.isNullOrEmpty()) {
            MsgUtil.showMsgLong(UiText.of("未收到图片数据"))
            finish()
            return
        }
        imageList = urls

        viewPager = findViewById(R.id.viewPager)
        titleView = findViewById(R.id.pageName)
        pageCountView = findViewById(R.id.text_page)
        com.RobinNotBad.BiliClient.util.view.WatchChrome.capText(pageCountView)

        // ============ 下载入口（反馈 #17） ============
        // 原来要求「3 秒内点两次」：第一次点击的提示是页面底部的 Snackbar，**正好盖住左下角的下载
        // 按钮本身**，用户按提示去点中间的文字时落不到按钮上；3 秒窗口一过又要重来。评论区图片本来
        // 就是「看一眼 → 想存下来」，这个确认既不防误触（按钮在角落、下载也不是破坏性操作），
        // 又把唯一入口挡住了，所以改成单击直接开始下载（失败提示由 DownloadActivity 负责）。
        val download = findViewById<ImageButton>(R.id.btn_download)
        // 记下布局里的原始右边距：圆屏适配把按钮挪到正中后，切回方屏要按这个值还原
        val bar = findViewById<View>(R.id.image_actions)
        downloadEndMarginPx = (bar.layoutParams as RelativeLayout.LayoutParams).marginEnd
        val actions = replyCard?.let { file ->
            val cardActions = ReplyCardActions(this, file)
            download.alpha = 1f
            download.contentDescription = getString(R.string.reply_card_save)
            findViewById<ImageButton>(R.id.btn_share).apply {
                visibility = View.VISIBLE
                setOnClickListener { cardActions.share() }
            }
            // 给二维码和长图底部留出完整的可见空间。
            (viewPager.layoutParams as RelativeLayout.LayoutParams).addRule(RelativeLayout.ABOVE, bar.id)
            cardActions
        }
        download.setOnClickListener {
            if (actions != null) {
                actions.save()
                return@setOnClickListener
            }
            if (downloadLaunched) return@setOnClickListener
            val position = viewPager.currentItem
            if (position !in imageList.indices) return@setOnClickListener
            // 协议相对地址 / 明文 http 在这里先规范化（失败时的提示交给 DownloadActivity 统一给）
            val link = PictureDownloadPolicy.normalizeUrl(imageList[position]) ?: imageList[position]
            downloadLaunched = true
            startActivity(
                Intent(this, DownloadActivity::class.java)
                    .putExtra("link", link)
                    .putExtra("path", FileUtil.getPicturePath().absolutePath)
                    .putExtra("type", 0)
            )
        }

        // 每页：容器 + PhotoView（原来的整图路径）。BigImageView 等探测出「这是长图/超大图」再叠上去，
        // 小图完全走原逻辑，不产生任何额外开销。
        for (i in imageList.indices) {
            val container = FrameLayout(this)
            val photoView = PhotoView(this)
            // 显式给三档，别只改 maximumScale：PhotoView 的中间档默认 1.75，手表上双击后
            // 放大不明显，用户会觉得"没放大"。
            photoView.setScaleLevels(
                ImageViewerZoomPolicy.DEFAULT_MIN_SCALE,
                ImageViewerZoomPolicy.DEFAULT_MID_SCALE,
                ImageViewerZoomPolicy.DEFAULT_MAX_SCALE
            )
            // 关掉 PhotoView 自带的那套双击：双击统一由 PhotoViewpager 在最外层识别（原因见
            // PhotoViewpager 类注释），否则容器拦截时它收不到事件，没被拦截时又会和我们的
            // 缩放动画叠在一起。
            photoView.setOnDoubleTapListener(NOOP_DOUBLE_TAP_LISTENER)
            container.addView(
                photoView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
            pages.add(ImagePage(container, photoView))
        }

        // 26.10.27 性能：原来 onCreate 里一次性把**所有**图按原尺寸（SIZE_ORIGINAL）解码，
        // 九宫格动态就是 9 张 1024w ARGB 位图同时进内存，手表上容易 OOM（而且 Glide 的异步 OOM
        // 根本不会落到这里的 catch）。现在只加载当前页和左右各一页，翻页时再补。
        // 26.11.06 大图：加载前先异步探一次「文件尺寸 + 格式」——单边 >4096、面积 >16M，
        // 或是一张长图（高 ≥ 2 倍宽且 ≥100 万像素，26.12.12 起）走 BigImageView 分块解码
        // （见 ImageTilePolicy），否则仍走原来的 PhotoView 整图路径。
        val pageViews = ArrayList<View>(pages.size)
        for (page in pages) pageViews.add(page.container)
        viewPager.adapter = ViewPagerViewAdapter(pageViews)

        // 双击 → 当前页在触点位置放大 / 再放大 / 复原
        viewPager.onDoubleTap = { x, y -> zoomAt(viewPager.currentItem, x, y) }

        viewPager.addOnPageChangeListener(object : ViewPager.OnPageChangeListener {
            override fun onPageScrolled(position: Int, positionOffset: Float, positionOffsetPixels: Int) {
                if (positionOffset % 1 == 0f) updatePageLabel(position)
            }

            override fun onPageSelected(position: Int) {
                doubleTapVerifyGeneration++
                loadAround(position)
                // 离当前页两页以上的分块页立刻释放块位图与 decoder：长图一张就可能占几十 MB，
                // 九宫格翻到后面时前面的分块页不能继续占着。
                for (i in pages.indices) {
                    if (abs(i - position) > 1) {
                        val p = pages[i]
                        p.bigView?.releaseImage()
                        if (p.mode != PAGE_BIG && p.photoLoadStarted && !p.photoCleared) {
                            p.photoCleared = true
                            p.photoLoadStarted = false
                            p.probeStarted = false
                            runCatching { Glide.with(this@ImageViewerActivity).clear(p.photoView) }
                        }
                    }
                }
            }

            override fun onPageScrollStateChanged(state: Int) {
            }
        })

        loadAround(0)
    }

    override fun onStart() {
        super.onStart()
        // 和通用顶栏一样在回前台时重算，但页码与下载键使用图片查看器自己的开关。
        applyRoundLayout()
    }

    /**
     * 圆屏适配下的排版（未开启时保持布局原样）。
     *
     * - 下载键：从「右下角」挪到「底部正中」。圆屏的可见区中间最宽，居中最不容易被圆弧切到。
     * - 页数：从「左下角」挪到顶栏标题的位置，顶替「图片查看」那行文字，时钟仍由通用顶栏排版；
     *   左下角那个标签同时隐藏，免得同一份页数出现两次。
     *
     * 顶栏整条仍然是点击退出（[BaseActivity.setTopbarExit] 挂的是 `R.id.top`，与标题文字无关），
     * 返回键退出也不受影响——只是标题文字从「图片查看」换成了页数。
     *
     * 26.12.02 按用户要求回退 18e1a1ba 的圆屏分支，恢复上述做法；方屏仍保持该提交定下的
     * 「页数在左、下载在右」。
     */
    private fun applyRoundLayout() {
        // onCreate 里缺参数提前 return 时，这个方法仍可能被 onStart 调到
        if (!::titleView.isInitialized || !::imageList.isInitialized) return
        roundLayout = RoundScreenCompat.isImageRoundEnabled(this)
        val card = replyCard != null
        pageCountView.visibility = if (roundLayout || card) View.GONE else View.VISIBLE
        titleView.text = when {
            card -> getString(R.string.reply_card_title)
            roundLayout -> pageLabel(viewPager.currentItem)
            else -> getString(R.string.pagename_image_viewer)
        }
        pageCountView.text = pageLabel(viewPager.currentItem)

        val bar = findViewById<View>(R.id.image_actions)
        val lp = bar.layoutParams as? RelativeLayout.LayoutParams ?: return
        if (card) lp.bottomMargin = ((if (roundLayout) 10 else 1) * resources.displayMetrics.density).toInt()
        if (roundLayout || card) {
            lp.removeRule(RelativeLayout.ALIGN_PARENT_END)
            lp.removeRule(RelativeLayout.ALIGN_PARENT_RIGHT)
            lp.addRule(RelativeLayout.CENTER_HORIZONTAL)
            lp.marginEnd = 0
            lp.rightMargin = 0
        } else {
            lp.removeRule(RelativeLayout.CENTER_HORIZONTAL)
            lp.addRule(RelativeLayout.ALIGN_PARENT_END)
            lp.addRule(RelativeLayout.ALIGN_PARENT_RIGHT)
            lp.marginEnd = downloadEndMarginPx
            lp.rightMargin = downloadEndMarginPx
        }
        bar.layoutParams = lp
    }

    /** 「第 x/N 张」文案；越界的位置按第一张兜底，避免出现「第 0/N 张」。 */
    private fun pageLabel(position: Int): String {
        val index = if (position in imageList.indices) position else 0
        return getString(R.string.text_image_viewer_page_count, index + 1, imageList.size)
    }

    /** 翻页时更新页数：圆屏写到顶栏标题，方屏写到左下角标签。 */
    private fun updatePageLabel(position: Int) {
        if (replyCard != null) return
        if (roundLayout) titleView.text = pageLabel(position)
        else pageCountView.text = pageLabel(position)
    }

    override fun onResume() {
        super.onResume()
        // 从下载页回来（它会自动结束）后重新允许点下载
        downloadLaunched = false
    }

    override fun onPause() {
        doubleTapVerifyGeneration++
        super.onPause()
    }

    override fun onDestroy() {
        // 探测请求必须取消：Glide 的 FutureTarget 若在宿主销毁后才回调，会往死掉的活动里塞 View。
        for (page in pages) {
            page.probeRequest?.let { target ->
                try {
                    Glide.with(this).clear(target)
                } catch (e: Exception) {
                    Logu.d("image-viewer", "clear probe target failed: ${e.message}")
                }
            }
            page.probeRequest = null
            page.bigView?.destroy()
            page.bigView = null
        }
        super.onDestroy()
    }

    /** 加载当前页与左右各一页：已探测过的页（切走又切回）只做「大图重新挂上」。 */
    private fun loadAround(position: Int) {
        for (i in (position - 1)..(position + 1)) {
            if (i !in imageList.indices) continue
            val page = pages[i]
            if (page.probeStarted) {
                if (page.mode == PAGE_BIG) attachTiled(page)
                continue
            }
            page.probeStarted = true
            probePage(page, i)
        }
    }

    /**
     * 探测第 [index] 页的磁盘文件尺寸与格式，决定走分块还是整图。
     *
     * 用 Glide 的 `asFile()` 先拿到 disk cache 里的原图文件（与后面 `into(photoView)` 用的是
     * 同一个 URL、同一份缓存），再在主线程之外用 `inJustDecodeBounds` 只读文件头——不解码像素，
     * 开销是 O(1)。
     */
    private fun probePage(page: ImagePage, index: Int) {
        // 评论 PNG 已在本地，跳过远程请求，仍按原有尺寸策略选择整图或分块。
        replyCard?.let { file ->
            CenterThreadPool.run {
                val bounds = readImageBounds(file)
                CenterThreadPool.runOnUiThread {
                    if (!isFinishing && !isDestroyed) onProbed(page, index, file, bounds)
                }
            }
            return
        }
        val request = try {
            Glide.with(this).asFile()
                .load(GlideUtil.model(GlideUtil.url_zoom(imageList[index])))
                .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                .submit()
        } catch (e: Exception) {
            null
        }
        page.probeRequest = request
        if (request == null) {
            // 连请求都发不出去（网络/磁盘异常）：退回整图路径，让 Glide 自己报错
            attachPhoto(page, index, fallback = false)
            return
        }
        CenterThreadPool.run {
            val file = try {
                request.get()
            } catch (t: Throwable) {
                // 探测都没拿到原图文件（网络不通 / 图源挂了）：后面 attachPhoto 会再失败一次并给出提示（#282）。
                Logu.w("image-viewer", "第 ${index + 1} 页原图探测失败：${t.javaClass.simpleName}: ${t.message}")
                null
            }
            val bounds = if (file != null) readImageBounds(file) else ImageBounds(0, 0, null)
            CenterThreadPool.runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                onProbed(page, index, file, bounds)
            }
        }
    }

    /** 只读文件头拿尺寸与 MIME（`inJustDecodeBounds` 不会分配像素内存）。 */
    private fun readImageBounds(file: File): ImageBounds {
        return try {
            val options = BitmapFactory.Options()
            options.inJustDecodeBounds = true
            BitmapFactory.decodeFile(file.absolutePath, options)
            ImageBounds(options.outWidth, options.outHeight, options.outMimeType)
        } catch (e: Exception) {
            ImageBounds(0, 0, null)
        }
    }

    /** 探测结束：大图 / 长图且格式可分块 → 分块路径；否则（含探测失败）→ 原整图路径。 */
    private fun onProbed(page: ImagePage, index: Int, file: File?, bounds: ImageBounds) {
        if (file == null || !ImageTilePolicy.isTileableMime(bounds.mimeType) ||
            !ImageTilePolicy.shouldTile(bounds.width, bounds.height)
        ) {
            attachPhoto(page, index, fallback = false)
            return
        }
        page.mode = PAGE_BIG
        page.filePath = file.absolutePath
        page.sourceWidth = bounds.width
        page.sourceHeight = bounds.height
        attachTiled(page)
    }

    /** 把该页切到分块路径（幂等：ViewPager 来回翻时重复调用只会重挂已释放的图）。 */
    private fun attachTiled(page: ImagePage) {
        val path = page.filePath ?: return
        val big = page.bigView ?: BigImageView(this).also { created ->
            created.onTilesUnavailable = { reason -> onTilesUnavailable(page, reason) }
            created.onTilesDegraded = { onTilesDegraded(page) }
            page.container.addView(
                created,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
            page.bigView = created
        }
        page.photoView.visibility = View.GONE
        // 长图打开时的基准：默认「按宽填满屏宽」（26.12.12），设置里可以退回整图适配。
        // 每次挂图都读一遍，改了设置再进看图页立刻生效（该 View 是懒创建 + 复用的，不能只在创建时写）。
        big.widthFillBase = SharedPreferencesUtil.getBoolean(
            SettingsKeys.UI_LONG_IMAGE_WIDTH_FILL,
            SettingsKeys.UI_LONG_IMAGE_WIDTH_FILL_DEFAULT
        )
        // 底下那张整图不再需要：清掉它，别让「整图位图 + 分块位图」同时占内存（分块的初衷）。
        // 26.11.09：改成「只清这一页真发起过的那次整图请求，且只清一次」——原来是无条件 clear，
        // 而本方法在 ViewPager 来回翻时会被反复调用（注释已写明它必须幂等），于是同一个 photoView
        // 会被反复 clear。判据与单测见 [ImageViewerClearPolicy]。
        if (ImageViewerClearPolicy.shouldClearPhoto(page.photoLoadStarted, page.photoCleared)) {
            page.photoCleared = true
            try {
                Glide.with(this).clear(page.photoView)
            } catch (e: Exception) {
                Logu.d("image-viewer", "clear photo view failed: ${e.message}")
            }
        }
        if (!big.hasImage()) {
            big.setImageFile(
                path,
                page.sourceWidth,
                page.sourceHeight,
                getString(R.string.image_viewer_port_tile_loading)
            )
        }
    }

    /** 分块路径不可用（文件损坏 / 内存不足且已降到底）：回退整图，并提示一次。 */
    private fun onTilesUnavailable(page: ImagePage, reason: Int) {
        if (page.mode != PAGE_BIG) return
        val index = pages.indexOf(page)
        if (index < 0) return
        page.mode = PAGE_PHOTO
        MsgUtil.showMsg(
            getString(
                if (reason == BigImageView.REASON_OOM) {
                    R.string.image_viewer_port_tile_oom
                } else {
                    R.string.image_viewer_port_tile_failed
                }
            )
        )
        attachPhoto(page, index, fallback = true)
    }

    /** 分块中途自动降了清晰度：只提示一次，别每块都弹。 */
    private fun onTilesDegraded(page: ImagePage) {
        if (page.degradedNotified) return
        page.degradedNotified = true
        MsgUtil.showMsg(getString(R.string.image_viewer_port_tile_degraded))
    }

    /**
     * 回到原整图路径。
     *
     * [fallback] = true 表示「大图分块失败后回退」：此时**不能**再按 `SIZE_ORIGINAL` 解码
     * （那正是会 OOM 的路径），交给 Glide 按 View 尺寸降采样，先显示出来再说；
     * [fallback] = false 是普通小图，保持原来的 `SIZE_ORIGINAL` 行为不变。
     */
    private fun attachPhoto(page: ImagePage, index: Int, fallback: Boolean) {
        page.mode = PAGE_PHOTO
        page.bigView?.let { view ->
            page.container.removeView(view)
            view.destroy()
            page.bigView = null
        }
        page.photoView.visibility = View.VISIBLE
        // 记下「这一页真发起过整图请求」，并复位 clear 标记：新一次请求可以（也才需要）被清一次。
        page.photoLoadStarted = true
        page.photoCleared = false
        try {
            val local = replyCard
            val builder = Glide.with(this).asDrawable()
                .load(local ?: GlideUtil.model(GlideUtil.url_zoom(imageList[index])))
                .transition(GlideUtil.getTransitionOptions())
                .diskCacheStrategy(if (local == null) DiskCacheStrategy.AUTOMATIC else DiskCacheStrategy.NONE)
            if (local != null) builder.skipMemoryCache(true)
            if (!fallback) {
                builder.override(Target.SIZE_ORIGINAL)
            }
            // 反馈 #282：Glide 的失败是**异步回调**，下面的 try/catch 接不到；不挂监听就只剩白屏。
            builder.listener(object : RequestListener<Drawable> {
                override fun onLoadFailed(
                    e: GlideException?,
                    model: Any?,
                    target: Target<Drawable>,
                    isFirstResource: Boolean
                ): Boolean {
                    showFailure(page, index, e)
                    return false
                }

                override fun onResourceReady(
                    resource: Drawable,
                    model: Any,
                    target: Target<Drawable>,
                    dataSource: DataSource,
                    isFirstResource: Boolean
                ): Boolean {
                    hideFailure(page)
                    return false
                }
            })
            builder.into(page.photoView)
        } catch (e: OutOfMemoryError) {
            MsgUtil.showMsg(UiText.of("超出内存，加载失败"))
        } catch (e: Exception) {
            MsgUtil.err(UiText.of("图片查看"), e)
        }
    }

    /**
     * 加载失败：在这一页中央盖一层「点一下重试」的提示（反馈 #282）。
     *
     * 之前这里什么都没有——Glide 的失败在异步回调里，用户只能对着白屏猜。提示是**View 而不是弹窗**：
     * 看图时会在页间来回翻，弹窗会一串串地冒出来，而在图片上盖一行字刚好在这个位置该出现。
     * 文案按图源分两种（[ImageViewerFailureText]），并顺手把 URL 与失败原因写进日志，方便用户报障时对账。
     */
    private fun showFailure(page: ImagePage, index: Int, cause: Throwable?) {
        if (replyCard != null) {
            page.container.post {
                if (!isFinishing && !isDestroyed) {
                    MsgUtil.showMsgLong(getString(R.string.reply_card_missing))
                    finish()
                }
            }
            return
        }
        val url = imageList.getOrNull(index)
        Logu.w(
            "image-viewer",
            "第 ${index + 1}/${imageList.size} 页加载失败：$url，原因 " +
                "${cause?.javaClass?.simpleName ?: "未知"}: ${cause?.message}"
        )
        // 失败回调的线程由 Glide 决定（默认主线程，但被 clear / 生命周期打断时可能不是），统一抛回主线程。
        page.container.post {
            if (isFinishing || isDestroyed) return@post
            val density = resources.displayMetrics.density
            val view = page.failureView ?: TextView(this).apply {
                gravity = Gravity.CENTER
                textSize = FAILURE_TEXT_SIZE_SP
                val pad = (FAILURE_TEXT_PADDING_DP * density).toInt()
                setPadding(pad, pad, pad, pad)
            }
            view.setText(ImageViewerFailureText.resFor(!ImageRequestPolicy.shouldAttachSession(url)))
            view.setOnClickListener { retryPage(page, index) }
            if (page.failureView == null) {
                page.container.addView(
                    view,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER
                    )
                )
                page.failureView = view
            }
            view.visibility = View.VISIBLE
        }
    }

    /** 这一页加载成功（或用户点了重试）后收掉失败提示。 */
    private fun hideFailure(page: ImagePage) {
        page.failureView?.visibility = View.GONE
    }

    /**
     * 用户点了「点一下重试」：把这一页退回**未探测**状态重走一遍完整流程。
     *
     * 只重发一次整图请求是不够的——网络恢复后超大图仍该走分块路径（省内存），所以这里复位
     * 探测标记、交给 [probePage] 重新决定路径；[ImagePage.failureView] 留着复用。
     */
    private fun retryPage(page: ImagePage, index: Int) {
        if (isFinishing || isDestroyed) return
        hideFailure(page)
        Logu.d("image-viewer", "用户点重试：重新加载第 ${index + 1} 页")
        page.mode = PAGE_PENDING
        page.photoLoadStarted = false
        page.photoCleared = false
        page.probeStarted = true
        probePage(page, index)
    }

    /**
     * 对第 [position] 张图做一次双击缩放，触点 ([x], [y]) 作为缩放中心。
     *
     * 分块页交给 [BigImageView.zoomNextAt]（内部复用同一套 [ImageViewerZoomPolicy] 档位）；
     * 其余情况走原来的 PhotoView 逻辑，一个字没改。
     *
     * 缩放动画落地后再校验一次：部分 ROM 上图片刚好在双击动画期间加载完成，PhotoView 的
     * `updateBaseMatrix()` 会把缩放矩阵重置回原比例，观感就是「抖两下、还是原样」（反馈 #14 /
     * #54 的原话）。发现被重置就不再走动画、直接钉到目标倍率，避免反复抖动。
     */
    private fun zoomAt(position: Int, x: Float, y: Float) {
        val page = pages.getOrNull(position) ?: return
        val big = page.bigView
        if (page.mode == PAGE_BIG && big != null && big.hasImage() && big.zoomNextAt(x, y)) {
            return
        }
        if (page.mode != PAGE_PHOTO) return
        val photoView = page.photoView
        val target = ImageViewerZoomPolicy.nextScale(
            photoView.scale,
            photoView.minimumScale,
            photoView.mediumScale,
            photoView.maximumScale
        )
        val generation = ++doubleTapVerifyGeneration
        photoView.setScale(target, x, y, true)
        photoView.postDelayed({
            if (generation == doubleTapVerifyGeneration && photoView.isAttachedToWindow &&
                abs(photoView.scale - target) > ImageViewerZoomPolicy.EPSILON
            ) {
                Logu.d(
                    "image-zoom",
                    "双击缩放被重置（current=${photoView.scale}, target=$target），补钉一次"
                )
                photoView.setScale(target, x, y, false)
            }
        }, ZOOM_VERIFY_DELAY_MS)
    }

    /**
     * 表冠缩放图片（开关由可选功能门面决定，未接入时入口不生效）。
     *
     * 只认「旋转表冠」这一种来源（[RotaryEventPolicy.isRotaryEvent]），其它 generic motion（手写笔悬停、
     * 滚轮鼠标、摇杆）一律交回父类——本页此前没有任何表冠处理，开关关着时走的就是这条 super 路径，
     * 与没有这段代码完全等价。
     *
     * 落地分两条路，与双击 [zoomAt] 同构：分块页交给 [BigImageView.zoomStep]（它自己按
     * [ImageViewerZoomPolicy] 的范围夹倍率），普通页走 PhotoView；表冠没有触点，缩放中心取 view 中心。
     * 到顶/到底时两路都返回 false，事件继续交给父类，不吞掉。
     */
    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        // 先看开关：关着就完全不改变现状（连读其它配置都省了）
        if (!com.RobinNotBad.BiliClient.util.CrownTuning.zoomEnabled(com.RobinNotBad.BiliClient.util.CrownTuning.KIND_IMAGE)) {
            return super.onGenericMotionEvent(event)
        }
        if (!RotaryEventPolicy.isRotaryEvent(event.actionMasked, event.source)) {
            return super.onGenericMotionEvent(event)
        }
        val rawAxis = RotaryEventPolicy.rawScrollRatio(
            event.getAxisValue(MotionEvent.AXIS_SCROLL),
            event.getAxisValue(MotionEvent.AXIS_VSCROLL)
        )
        // 这一格没有滚动量（某些表冠在边界上会报 0）：不消费，交给父类
        if (rawAxis == 0f) return super.onGenericMotionEvent(event)
        val axis = com.RobinNotBad.BiliClient.util.CrownTuning.zoomAxis(rawAxis)
        val step = com.RobinNotBad.BiliClient.util.CrownTuning.zoomStep(com.RobinNotBad.BiliClient.util.CrownTuning.KIND_IMAGE)
        val page = pages.getOrNull(viewPager.currentItem)
            ?: return super.onGenericMotionEvent(event)
        val big = page.bigView
        if (page.mode == PAGE_BIG && big != null && big.hasImage() && big.zoomStep(axis, step)) {
            return true
        }
        if (page.mode != PAGE_PHOTO) return super.onGenericMotionEvent(event)
        return rotaryZoomPhotoView(page.photoView, axis, step)
    }

    /**
     * 把一格表冠落到普通页的 [PhotoView] 上，返回是否真的消费了这次事件。
     *
     * 与双击不同，这里不走动画：表冠是连续小步进，动画会让后一格打断前一格。倍率范围直接用
     * [ImageViewerZoomPolicy.DEFAULT_MIN_SCALE]～[DEFAULT_MAX_SCALE]（即 [PhotoView] 的
     * `setScaleLevels` 那三档所在区间），与双指捏合看到的上下限一致。
     *
     * 落地后照样补一次校验（同 [zoomAt] 的 240ms 校验）：部分 ROM 上图片恰好在缩放期间加载完成，
     * PhotoView 的 `updateBaseMatrix()` 会把矩阵重置回原比例，观感是「转了没反应」。
     */
    private fun rotaryZoomPhotoView(photoView: PhotoView, axis: Float, step: Float): Boolean {
        val target = RotaryZoomPolicy.nextScale(
            photoView.scale,
            axis,
            step,
            ImageViewerZoomPolicy.DEFAULT_MIN_SCALE,
            ImageViewerZoomPolicy.DEFAULT_MAX_SCALE
        )
        // 到顶/到底：倍率没变，不消费（父类也没有缩放逻辑，但语义上这格不属于我们）
        if (abs(target - photoView.scale) <= ImageViewerZoomPolicy.EPSILON) return false
        val centerX = photoView.width / 2f
        val centerY = photoView.height / 2f
        photoView.setScale(target, centerX, centerY, false)
        // 快速连转时只留最后一次校验，避免每格都挂一个 delayed 回调
        rotaryVerifyRunnable?.let { photoView.removeCallbacks(it) }
        val verify = Runnable {
            if (photoView.isAttachedToWindow &&
                abs(photoView.scale - target) > ImageViewerZoomPolicy.EPSILON
            ) {
                Logu.d(
                    "image-zoom",
                    "表冠缩放被重置（current=${photoView.scale}, target=$target），补钉一次"
                )
                photoView.setScale(target, centerX, centerY, false)
            }
        }
        rotaryVerifyRunnable = verify
        photoView.postDelayed(verify, ZOOM_VERIFY_DELAY_MS)
        return true
    }

    private companion object {
        /** 空实现：双击已由 [PhotoViewpager] 统一处理，这里只把 PhotoView 自带的那套挡掉。 */
        val NOOP_DOUBLE_TAP_LISTENER = object : GestureDetector.OnDoubleTapListener {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean = false

            override fun onDoubleTap(e: MotionEvent): Boolean = true

            override fun onDoubleTapEvent(e: MotionEvent): Boolean = false
        }

        /** 缩放动画时长是 200ms（PhotoView 默认），校验点取动画结束后一点点。 */
        const val ZOOM_VERIFY_DELAY_MS = 240L

        /** 失败提示的字号（sp）与内边距（dp）：手表屏小，一行「点一下重试」要放得下又要点得到。 */
        const val FAILURE_TEXT_SIZE_SP = 12f
        const val FAILURE_TEXT_PADDING_DP = 10f
    }
}

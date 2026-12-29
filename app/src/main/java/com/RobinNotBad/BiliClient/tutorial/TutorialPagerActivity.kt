package com.RobinNotBad.BiliClient.tutorial

import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.constraintlayout.utils.widget.ImageFilterView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.constraintlayout.widget.ConstraintSet
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.RobinNotBad.BiliClient.util.view.RoundGeometry
import com.google.android.material.button.MaterialButton
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/**
 * 教程分页展示页（POC）。
 *
 * 与旧 `TutorialActivity` 的区别：
 * 1. 教程内容来自 [Tutorials] 注册表（Kotlin DSL），不再解析 XML；
 * 2. 一篇教程内部分页，左右滑动或**旋转表冠**翻页，顶部显示「当前页/总页数」；
 * 3. 同页多篇教程**串行**展示（一次一篇，点「已阅」后原地切下一篇），不再连续 startActivity 叠栈；
 * 4. 强制判定按 [TutorialKind] 区分：
 *    - GUIDE：翻到最后一页 **且** 停留满 [WAIT_SECONDS] 秒，按钮才可点，返回键无效；
 *    - NOTICE：随时可点「已阅」，返回键等同已读。
 *
 * 入参：`ids`（教程 id 列表，串行顺序）、`index`（从第几个开始）。
 */
class TutorialPagerActivity : BaseActivity() {

    companion object {
        /** GUIDE 的强制停留时长（秒）。 */
        private const val WAIT_SECONDS = 3

        /** 旋冠累积到该幅度翻一页。 */
        private const val ROTARY_STEP = 1f

        private const val EXTRA_IDS = "ids"
        private const val EXTRA_INDEX = "index"

        /**
         * 教程页是否正在前台展示。
         *
         * 页面级滑动提示（HINT）据此避让：教程盖在上面时，提示既不该显示、
         * 更不能写入「已展示」标记，否则用户永远看不到那条提示。
         */
        @JvmStatic
        @Volatile
        var isShowing: Boolean = false
            private set

        /** 启动教程页；[tutorials] 为空时什么都不做。 */
        @JvmStatic
        fun start(context: android.content.Context, tutorials: List<Tutorial>, index: Int = 0) {
            if (tutorials.isEmpty()) return
            val intent = android.content.Intent(context, TutorialPagerActivity::class.java)
                .putStringArrayListExtra(EXTRA_IDS, ArrayList(tutorials.map { it.id }))
                .putExtra(EXTRA_INDEX, index)
            context.startActivity(intent)
        }
    }

    private lateinit var pager: ViewPager2
    private lateinit var titleView: TextView
    private lateinit var progressView: TextView
    private lateinit var closeBtn: MaterialButton
    private lateinit var actionBtn: MaterialButton

    private var queue: List<String> = emptyList()
    private var queueIndex = 0
    private var tutorial: Tutorial? = null

    private var elapsedSeconds = 0
    /** 表冠翻页的累计量：不到 [ROTARY_STEP] 不翻页，避免一格滚轮翻两页。 */
    private var rotaryAccumulated = 0f
    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            elapsedSeconds++
            updateCloseButton()
            if (elapsedSeconds < WAIT_SECONDS) handler.postDelayed(this, 1000L)
        }
    }

    private val pageAdapter = PageAdapter()

    @SuppressLint("MissingInflatedId")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isShowing = true
        setContentView(R.layout.activity_tutorial_pager)

        titleView = findViewById(R.id.text_title)
        progressView = findViewById(R.id.text_progress)
        closeBtn = findViewById(R.id.close_btn)
        actionBtn = findViewById(R.id.action_btn)
        pager = findViewById(R.id.tutorial_pager)

        queue = intent.getStringArrayListExtra(EXTRA_IDS).orEmpty()
        val startIndex = intent.getIntExtra(EXTRA_INDEX, 0)

        pager.adapter = pageAdapter
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                updateProgress()
                updateCloseButton()
            }
        })
        setupRotaryPaging()

        closeBtn.setOnClickListener {
            markRead()
            goNext()
        }
        actionBtn.setOnClickListener { openAction() }
        adaptRoundLayout()

        if (queue.isEmpty()) {
            finish()
            return
        }
        showTutorial(startIndex)
    }

    /**
     * 教程页无 R.id.top 顶栏：圆屏下右上角页码与全宽底栏按钮都会贴弧被切。
     * 顶栏开启时把页码挪到标题下方居中并按弦宽收窄标题；通用圆屏开启时按弦宽内缩底部按钮。
     */
    private fun adaptRoundLayout() {
        val topRound = RoundScreenCompat.isTopbarRoundEnabled(this)
        val roundMode = RoundScreenCompat.isRoundModeEnabled(this)
        if (!topRound && !roundMode) return

        val root = pager.parent as? ConstraintLayout
        if (topRound && root != null) {
            val set = ConstraintSet()
            set.clone(root)
            val titleTop = ToolsUtil.dp2px(12f)
            set.clear(R.id.text_title, ConstraintSet.END)
            set.connect(R.id.text_title, ConstraintSet.START, ConstraintSet.PARENT_ID, ConstraintSet.START)
            set.connect(R.id.text_title, ConstraintSet.END, ConstraintSet.PARENT_ID, ConstraintSet.END)
            set.setMargin(R.id.text_title, ConstraintSet.TOP, titleTop)

            set.clear(R.id.text_progress, ConstraintSet.BOTTOM)
            set.connect(R.id.text_progress, ConstraintSet.TOP, R.id.text_title, ConstraintSet.BOTTOM, ToolsUtil.dp2px(2f))
            set.connect(R.id.text_progress, ConstraintSet.START, ConstraintSet.PARENT_ID, ConstraintSet.START)
            set.connect(R.id.text_progress, ConstraintSet.END, ConstraintSet.PARENT_ID, ConstraintSet.END)
            set.setMargin(R.id.text_progress, ConstraintSet.END, 0)

            set.connect(R.id.tutorial_pager, ConstraintSet.TOP, R.id.text_progress, ConstraintSet.BOTTOM, ToolsUtil.dp2px(4f))
            set.applyTo(root)

            fun syncTitleChord() {
                if (screen_width <= 0 || screen_height <= 0 || titleView.height <= 0) return
                val midY = titleTop + titleView.height / 2f
                val chord = RoundGeometry.ellipseChordWidthPx(screen_width, screen_height, midY)
                val side = if (chord > 0) maxOf(ToolsUtil.dp2px(12f), (screen_width - chord) / 2) else ToolsUtil.dp2px(12f)
                val lp = titleView.layoutParams as? ViewGroup.MarginLayoutParams ?: return
                if (lp.marginStart != side || lp.marginEnd != side) {
                    lp.marginStart = side
                    lp.marginEnd = side
                    lp.leftMargin = side
                    lp.rightMargin = side
                    titleView.layoutParams = lp
                    titleView.post { titleView.requestLayout() }
                }
            }
            titleView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> syncTitleChord() }
            titleView.post { syncTitleChord() }
        }

        if (roundMode) {
            val baseSides = HashMap<Int, Int>(2)
            fun syncButtonChord(btn: MaterialButton) {
                if (btn.visibility != View.VISIBLE || btn.height <= 0) return
                if (screen_width <= 0 || screen_height <= 0) return
                val loc = IntArray(2)
                btn.getLocationOnScreen(loc)
                val midFromBottom = (screen_height - (loc[1] + btn.height / 2f)).coerceAtLeast(0f)
                val chord = RoundGeometry.ellipseChordWidthPx(screen_width, screen_height, midFromBottom)
                val lp = btn.layoutParams as? ViewGroup.MarginLayoutParams ?: return
                val baseSide = baseSides.getOrPut(btn.id) { lp.marginStart }
                val targetSide = if (chord > 0) maxOf(baseSide, (screen_width - chord) / 2) else baseSide
                if (lp.marginStart != targetSide || lp.marginEnd != targetSide) {
                    lp.marginStart = targetSide
                    lp.marginEnd = targetSide
                    lp.leftMargin = targetSide
                    lp.rightMargin = targetSide
                    btn.layoutParams = lp
                    btn.post { btn.requestLayout() }
                }
            }
            listOf(closeBtn, actionBtn).forEach { btn ->
                btn.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> syncButtonChord(btn) }
                btn.post { syncButtonChord(btn) }
            }
        }
    }

    /** 切换到队列里的第 [index] 篇教程（同一个 Activity 内切换，不叠栈）。 */
    private fun showTutorial(index: Int) {
        val id = queue.getOrNull(index)
        val target = if (id == null) null else Tutorials.byId(id)
        if (target == null) {
            finish()
            return
        }
        queueIndex = index
        tutorial = target

        // 版本号变大导致教程重新弹出时，不额外加「（已更新）」后缀：
        // 表盘标题本来就窄，加了会把标题挤断，用户要的是内容不是提示语。
        titleView.text = target.title
        elapsedSeconds = 0
        handler.removeCallbacks(ticker)

        pageAdapter.notifyDataSetChanged()
        pager.setCurrentItem(0, false)
        updateProgress()
        updateCloseButton()

        val action = target.action
        if (action != null) {
            actionBtn.text = action.label
            actionBtn.visibility = View.VISIBLE
        } else {
            actionBtn.visibility = View.GONE
        }

        if (target.isMandatory) {
            handler.postDelayed(ticker, 1000L)
        }
    }

    /** 点「已阅」或 NOTICE 返回后：还有下一篇就原地切，否则关闭。 */
    private fun goNext() {
        val next = queueIndex + 1
        if (next < queue.size) {
            showTutorial(next)
        } else {
            finish()
        }
    }

    private fun markRead() {
        val target = tutorial ?: return
        TutorialStore.markRead(target)
    }

    /**
     * 点附加按钮：先记已读，再打开目标页。
     * 只对 NOTICE 生效——GUIDE 必须读完，不能借按钮跳过。
     * 关闭整个队列（finish），免得用户从设置页返回时又被下一篇教程挡住。
     */
    private fun openAction() {
        val target = tutorial ?: return
        val action = target.action ?: return
        if (target.isMandatory) return
        markRead()
        val intent = android.content.Intent(this, action.target)
        action.extras.forEach { (k, v) -> intent.putExtra(k, v) }
        startActivity(intent)
        finish()
    }

    private fun updateProgress() {
        val target = tutorial ?: return
        // 单页教程不显示页码：1/1 没有意义，还会占掉本就紧张的顶栏空间
        if (target.pageCount <= 1) {
            progressView.visibility = View.GONE
            return
        }
        progressView.visibility = View.VISIBLE
        progressView.text = String.format(
            Locale.getDefault(),
            "%d/%d",
            pager.currentItem + 1,
            target.pageCount
        )
    }

    /**
     * 更新「已阅」按钮的可用状态与文案。
     *
     * GUIDE 需要「翻到最后一页」+「停留满时长」两个条件同时满足；NOTICE 始终可点。
     */
    private fun updateCloseButton() {
        val target = tutorial ?: return
        if (!target.isMandatory) {
            closeBtn.isEnabled = true
            closeBtn.text = getString(R.string.btn_read)
            return
        }

        val readAll = pager.currentItem >= target.pageCount - 1
        val timeUp = elapsedSeconds >= WAIT_SECONDS
        val canClose = readAll && timeUp

        closeBtn.isEnabled = canClose
        closeBtn.text = when {
            canClose -> getString(R.string.btn_read)
            // 还没翻到最后一页：明确告诉用户往哪滑（水平分页，向左滑 = 下一页）
            !readAll -> UiText.of("向左滑动以完成教程")
            else -> UiText.fmt("已阅(%ds)", max(0, WAIT_SECONDS - elapsedSeconds))
        }
    }

    /**
     * 表冠翻页：与 `RotaryScrollView` 同源，是否接管由 `OptionalFeatures.inputEnabled()` 决定。
     *
     * 注意：ViewPager2 内部是 RecyclerView，会自行消费部分滚动事件，
     * 因此这里直接挂在 pager 上；但 pager 没焦点时事件根本到不了它（旋转编码器只沿焦点路径
     * 分发），所以再在 DecorView 上兜一层。`BaseActivity` 也装了 DecorView 监听器，
     * 本页在它之后安装、把「先翻页、翻不动再交给页面级滚动」串起来。
     */
    private fun setupRotaryPaging() {
        pager.setOnGenericMotionListener { _, event -> handleRotaryPaging(event) }
        window?.decorView?.setOnGenericMotionListener { _, event ->
            if (handleRotaryPaging(event)) return@setOnGenericMotionListener true
            if (!com.RobinNotBad.BiliClient.util.RotaryScrollHelper.isRotaryScroll(event) ||
                !com.RobinNotBad.BiliClient.util.RotaryScrollHelper.isRotaryEnabled(this)
            ) return@setOnGenericMotionListener false
            val axis = com.RobinNotBad.BiliClient.util.RotaryScrollHelper.rotaryAxisValue(event)
            val direction = if (axis > 0f) -1 else if (axis < 0f) 1 else return@setOnGenericMotionListener false
            val target = com.RobinNotBad.BiliClient.util.RotaryScrollHelper.findScrollTarget(window.decorView, direction)
                ?: return@setOnGenericMotionListener false
            val multiple = com.RobinNotBad.BiliClient.util.RotaryScrollHelper.scrollMultiplier(
                com.RobinNotBad.BiliClient.util.RotaryScrollHelper.RotaryPage.GENERAL
            )
            val dy = Math.round(
                com.RobinNotBad.BiliClient.util.RotaryScrollHelper.rotaryDeltaPx(event, this, multiple)
            )
            if (dy != 0) com.RobinNotBad.BiliClient.util.RotaryScrollHelper.scrollBy(target, dy)
            true
        }
    }

    /**
     * 处理一次表冠事件，命中则翻页并返回 true。
     */
    private fun handleRotaryPaging(event: MotionEvent): Boolean {
        if (!com.RobinNotBad.BiliClient.util.RotaryScrollHelper.isRotaryEnabled(this) ||
            !com.RobinNotBad.BiliClient.util.RotaryScrollHelper.isRotaryScroll(event)
        ) {
            return false
        }
        val multiple = com.RobinNotBad.BiliClient.util.RotaryScrollHelper.scrollMultiplier(
            com.RobinNotBad.BiliClient.util.RotaryScrollHelper.RotaryPage.GENERAL
        )
        if (multiple <= 0f) return false
        // 与 RotaryScrollView 保持同向：向下滚 = 往后翻
        rotaryAccumulated += -com.RobinNotBad.BiliClient.util.RotaryScrollHelper.rotaryAxisValue(event) * multiple
        if (abs(rotaryAccumulated) >= ROTARY_STEP) {
            val target = tutorial
            val next = pager.currentItem + if (rotaryAccumulated > 0) 1 else -1
            if (target != null && next in 0 until target.pageCount) {
                pager.setCurrentItem(next, true)
            }
            rotaryAccumulated = 0f
        }
        return true
    }

    override fun onBackPressed() {
        val target = tutorial ?: run { super.onBackPressed(); return }
        // GUIDE 不允许跳过：必须翻完并停留满时长后点「已阅」
        if (target.isMandatory) return
        // NOTICE 主动关闭视为已读，避免下次又弹
        markRead()
        goNext()
    }

    /** 教程页自身不参与自动触发，否则会递归弹自己。 */
    override fun tutorialAutoTriggerEnabled(): Boolean = false

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        isShowing = false
        super.onDestroy()
    }

    /** 一页 = 一段富文本 + 一张可选配图。 */
    private inner class PageAdapter : RecyclerView.Adapter<PageAdapter.PageHolder>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_tutorial_page, parent, false)
            return PageHolder(view)
        }

        override fun onBindViewHolder(holder: PageHolder, position: Int) {
            holder.bind(tutorial?.pages?.getOrNull(position), position == itemCount - 1)
        }

        override fun getItemCount(): Int = tutorial?.pageCount ?: 0

        inner class PageHolder(view: View) : RecyclerView.ViewHolder(view) {
            private val content: TextView = view.findViewById(R.id.page_content)
            private val image: ImageFilterView = view.findViewById(R.id.page_image)

            fun bind(page: TutorialPage?, isLastPage: Boolean) {
                val spans = page?.spans.orEmpty()
                content.text = TutorialRenderer.toSpannable(spans)

                // 页内 image() 优先；最后一页若没写页内图片，回退到教程级配图。
                // 旧 TutorialActivity 就是把配图放在正文之后，语义保持一致。
                val pageImage = spans.firstOrNull { it.imageRes != null }?.imageRes
                val imageRes = pageImage ?: if (isLastPage) tutorial?.imageRes else null

                if (imageRes != null) {
                    image.setImageResource(imageRes)
                    image.visibility = View.VISIBLE
                } else {
                    image.visibility = View.GONE
                }
            }
        }
    }
}
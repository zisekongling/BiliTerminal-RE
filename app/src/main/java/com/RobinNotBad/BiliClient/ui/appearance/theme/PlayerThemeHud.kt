package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.app.Activity
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RelativeLayout
import android.widget.SeekBar
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.AppearanceManager
import kotlin.math.atan2
import kotlin.math.hypot

/** All data received from the playing Activity are display values, never a player or a Context for the plugin. */
internal data class HudState(val position: Long, val duration: Long, val playing: Boolean, val ready: Boolean,
                             val title: String, val clock: String, val battery: String, val sourceCid: Long = 0L)

/** Distinguish touch callbacks (including CANCEL) from TalkBack / hardware key actions. */
internal class HudSeekBar(context: android.content.Context) : SeekBar(context) {
    var processingTouch = false
        private set
    override fun onTouchEvent(event: MotionEvent): Boolean {
        processingTouch = true
        return try { super.onTouchEvent(event) } finally { processingTouch = false }
    }
}

internal class PlayerThemeHud private constructor(
    private val activity: Activity,
    private val snapshot: () -> HudState,
    private val execute: (String) -> Unit,
    private val seek: (Long) -> Unit,
    private val available: (String) -> Boolean,
    private val interact: () -> Unit,
    private val useStock: () -> Unit,
    private val controlsV2: PlayerControlsV2?
) {
    private val frame = FrameLayout(activity)
    private val scenes = mutableMapOf<PlayerControlScene, View>()
    private var locked = false
    private var fullscreen = false
    private var remaining = false
    private var held: View? = null
    private val lockedFrame = FrameLayout(activity).apply {
        visibility = View.GONE
        // 锁定层随原生解锁容器位于遮罩之上；原生解锁按钮仍压在其上，读屏焦点也归解锁按钮。
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
    }
    private val bindings = mutableMapOf<PlayerControlScene?, MutableList<Pair<LayoutNode, View>>>()
    private val parked = mutableListOf<Parked>()
    private val holders = mutableListOf<ViewGroup>()
    private val cancelInputs = mutableListOf<() -> Unit>()
    private var foreground = false
    var variantStillCurrent: () -> Boolean = { true }
        private set
    private var dragOwner: View? = null
    private var pendingDial: View? = null
    val handlingInput get() = pendingDial != null || dragOwner != null || held != null
    private var preview: Long? = null
    var expanded = false
        private set
    val shown get() = frame.visibility == View.VISIBLE
    val interacting get() = dragOwner != null || held != null
    private val tick = object : Runnable {
        override fun run() {
            if (foreground && (lockedFrame.isShown || (shown && frame.isShown))) refresh()
            if (foreground && (shown || (locked && scenes.isNotEmpty()))) frame.postDelayed(this, 1000)
        }
    }
    private data class Parked(val parent: ViewGroup, val child: View, val index: Int, val lp: ViewGroup.LayoutParams)

    companion object {
        internal const val STOCK_CONTROL_TAG = "host:player_theme_stock"

        fun create(activity: Activity, snapshot: () -> HudState, execute: (String) -> Unit,
                   seek: (Long) -> Unit, available: (String) -> Boolean, interact: () -> Unit, useStock: () -> Unit,
                   rebind: () -> Unit): PlayerThemeHud? {
            if (!AppThemeStore.hasModuleOverrides(activity.filesDir, ThemeModuleSlot.PLAYER)) return null
            val profile = ScreenProfileFactory.fromContext(activity)
            val store = AppThemeStore.get(activity.filesDir)
            val look = store.playerModuleAppearance(profile,
                appearanceVersion = AppearanceManager.version())
            val multi = PlayerControlScene.NORMAL.target in look.layoutOverrides
            if (!multi && !PlayerHudContract.roundSupported(profile)) return null
            val keys = if (multi) PlayerControlScene.values().map { it.target } else listOf(PlayerHudContract.TARGET)
            val variantSupported: (ScreenProfile) -> Boolean =
                if (multi) { { true } } else PlayerHudContract::roundSupported
            val controlsV2 = look.nativeModules.player
            val hud = PlayerThemeHud(activity, snapshot, execute, seek, available, interact, useStock, controlsV2)
            val viewport = FrameLayout(activity).apply {
                clipChildren = true
                clipToPadding = true
            }
            val insets = profile.safeInsetsPx
            val minInset = look.watchComfort.minRoundInsetPx
            for (container in listOf(hud.frame, hud.lockedFrame)) {
                container.setPadding(maxOf(insets.left, minInset), maxOf(insets.top, minInset),
                    maxOf(insets.right, minInset), maxOf(insets.bottom, minInset))
            }
            val lane = PlayerHudEscapeLane.forDensity(activity.resources.displayMetrics.density, reserve = controlsV2 != null)
            if (controlsV2 != null && !lane.fits(
                    profile.availableWidthPx - hud.frame.paddingLeft - hud.frame.paddingRight,
                    profile.availableHeightPx - hud.frame.paddingTop - hud.frame.paddingBottom)) return null
            var variantChecks: (() -> Boolean)? = null
            for (key in keys) {
                val path = look.layoutOverrides[key] ?: return null
                val owner = look.layoutOwner(key)
                val def = store.registry.get(owner) ?: return null
                val source = ThemeAssetManager.loadLayout(activity.filesDir, owner, path) ?: return null
                val doc = source.forScreen(profile)
                if (PlayerHudContract.validate(doc, key, def).isNotEmpty()) return null
                val values = def.settings.associate { it.id to store.settingsStore.readValidated(owner, it).first }
                val scene = PlayerControlScene.of(key)
                val tree = ThemeLayoutRenderer.inflatePlayerHud(activity,
                    doc.copy(root = PlayerHudContract.configure(doc.root, values, allowSceneActions = multi)), look.copy(themeId = owner)) { n, v -> hud.bind(scene, n, v) } ?: return null
                if (scene != null) hud.scenes[scene] = tree
                // 画面嵌套在宿主容器内：作者节点的 elevation 无法挡住原生逃生入口。
                val parent = if (scene == PlayerControlScene.LOCKED) hud.lockedFrame else viewport
                parent.addView(tree, FrameLayout.LayoutParams(-1, -1))
                if (source.variants.isNotEmpty()) {
                    val chosen = source.variantId(profile)
                    val previous = variantChecks
                    variantChecks = {
                        val now = ScreenProfileFactory.fromContext(activity)
                        variantSupported(now) && chosen == source.variantId(now) &&
                            (previous?.invoke() ?: true)
                    }
                    LayoutVariantWatch.bind(hud.frame, activity, source, profile, variantSupported, rebind)
                }
            }
            variantChecks?.let { hud.variantStillCurrent = it }
            // A higher drawing layer alone would still steal the 0° radial button's tap on a compact watch.
            // For v2 reserve the entire top lane, so scene changes, offsets and author clipChildren=false
            // cannot place a themed touch or drawing target under the host escape.
            hud.frame.clipChildren = true
            hud.frame.addView(viewport, FrameLayout.LayoutParams(-1, -1).apply { topMargin = lane.authorTop })
            val escape = TextView(activity).apply {
                tag = STOCK_CONTROL_TAG
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                setText(R.string.player_theme_hud_stock)
                setTextColor(android.graphics.Color.WHITE)
                setBackgroundColor(0xDC242424.toInt())
                gravity = Gravity.CENTER
                textSize = 11f
                isFocusable = true
                setOnClickListener { useStock() }
            }
            hud.frame.addView(escape, FrameLayout.LayoutParams(lane.buttonWidth, lane.buttonHeight,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = lane.buttonTop })
            return hud
        }
    }

    /** Keep parked control IDs discoverable by stock callbacks. Surface, subtitles, loading, lock and sheet views never move. */
    fun mount(parent: RelativeLayout, stock: List<View>, lockShield: View): Boolean = try {
        val byParent = stock.distinct().mapNotNull { v -> (v.parent as? ViewGroup)?.let { it to v } }
            .groupBy({ it.first }, { it.second })
        for ((group, children) in byParent) {
            val saved = children.map { Parked(group, it, group.indexOfChild(it), it.layoutParams) }
            val hidden = RelativeLayout(activity).apply { visibility = View.GONE }
            group.addView(hidden, ViewGroup.LayoutParams(0, 0))
            holders.add(hidden)
            for (entry in saved) {
                parked.add(entry)
                group.removeView(entry.child)
                hidden.addView(entry.child, entry.lp)
            }
        }
        if (scenes.isNotEmpty()) {
            val root = lockShield.parent as? RelativeLayout ?: error("缺少原生锁定遮罩")
            val holder = root.findViewById<ViewGroup>(R.id.lock_holder) ?: error("缺少原生锁定按钮容器")
            // 必须随 lock_holder 留在 lock_overlay 之上：只调 root 中的 index 会被 applyLeftControlOrder 的 bringToFront 重新盖住。
            // 放在容器最底层，后加入的原生解锁按钮自然压在它上面。
            holder.addView(lockedFrame, 0, FrameLayout.LayoutParams(-1, -1))
        }
        parent.addView(frame, 0, RelativeLayout.LayoutParams(-1, -1))
        refresh()
        true
    } catch (_: Exception) { unmount(); false }

    fun unmount() {
        setForeground(false)
        if (fullscreen) setFullscreen(false)
        (lockedFrame.parent as? ViewGroup)?.removeView(lockedFrame)
        (frame.parent as? ViewGroup)?.removeView(frame)
        holders.forEach { h -> (h.parent as? ViewGroup)?.removeView(h) }
        for ((parent, entries) in parked.groupBy { it.parent }) for (e in entries.sortedBy { it.index }) {
            (e.child.parent as? ViewGroup)?.removeView(e.child)
            parent.addView(e.child, e.index.coerceIn(0, parent.childCount), e.lp)
        }
        parked.clear(); holders.clear()
    }

    fun setShown(yes: Boolean) {
        frame.visibility = if (yes) View.VISIBLE else View.GONE
        if (!yes) { cancel(); expanded = false }
        setForeground(foreground)
    }
    fun setForeground(yes: Boolean) {
        foreground = yes
        if (!yes) { cancel(); if (fullscreen) setFullscreen(false) }
        frame.removeCallbacks(tick)
        if (yes && (shown || (locked && scenes.isNotEmpty()))) tick.run()
    }
    fun setLocked(value: Boolean) {
        if (locked == value) return
        locked = value
        lockedFrame.visibility = if (value && scenes.isNotEmpty()) View.VISIBLE else View.GONE
        if (value) setShown(false) else setForeground(foreground)
    }
    private fun setFullscreen(value: Boolean) {
        fullscreen = value
        if (value) com.RobinNotBad.BiliClient.ui.appearance.ImmersiveMode.hideSystemBars(activity)
        else com.RobinNotBad.BiliClient.ui.appearance.ImmersiveMode.apply(activity)
    }
    fun dismissMore(): Boolean {
        if (!expanded && fullscreen) {
            setFullscreen(false); cancel(); refresh(); interact()
            return true
        }
        if (!expanded) return false
        expanded = false; cancel(); refresh(); interact()
        return true
    }
    fun cancel() {
        cancelInputs.forEach { it() }
        dragOwner = null
        pendingDial = null
        preview = null
    }
    private fun action(n: LayoutNode) {
        val a = n.action ?: return
        if (locked || !foreground || !shown ||
            (a !in PlayerHudContract.actions && (scenes.isEmpty() || a !in PlayerControlScene.extraActions)) ||
            !available(a)) return
        interact()
        when (a) {
            "@player/back" -> if (scenes.isEmpty() || !dismissMore()) execute(a)
            "@player/more" -> { expanded = !expanded; cancel() }
            "@player/fullscreen" -> { expanded = false; cancel(); setFullscreen(!fullscreen) }
            "@player/time_display" -> remaining = !remaining
            else -> execute(a)
        }
        if (frame.parent != null) refresh()
    }

    private fun bind(scene: PlayerControlScene?, n: LayoutNode, v: View) {
        bindings.getOrPut(scene) { mutableListOf() }.add(n to v)
        if (n.action != null) {
            v.isFocusable = true
            v.setOnClickListener { if (v.isShown && v.isEnabled) action(n) }
            v.contentDescription = n.text?.takeIf { it.isNotBlank() } ?: actionLabel(n.action)
        }
        val module = controlsV2?.takeUnless { scene == PlayerControlScene.LOCKED }
        if (v is ThemeRadialLayout && module != null) {
            val controller = PlayerRadialController(v, n, module, scene == PlayerControlScene.MORE, {
                // Only for unsafe AND unusable v1 geometry. An inactive scene must not evict the visible HUD.
                if (frame.parent != null && foreground && !locked && v.isShown) useStock()
            }) { active ->
                if (active) { held = v; interact() }
                else if (held === v) { held = null; if (foreground && shown && !locked) interact() }
            }
            v.playerControls = controller
            cancelInputs += controller::cancel
        }
        // Only the fixed native play button receives the policy. Binding a shortcut to "toggle"
        // does not turn that independent shortcut into a second timer/dial surface.
        if (n.type == "button" && n.action == "@player/toggle" && n.actionSetting == null &&
            (n.gesture == "dialSeek" || (module != null && module.playHold != "inherit"))) {
            wireDial(v, module)
        }
        if (n.gesture == "holdRepeat") wireRepeat(v)
        if (v is HudSeekBar) wireSeek(v)
    }

    /** 只对四个固定步进操作重复；抬手、第二指、遮罩、离开前台均停止，无最后一次多发。 */
    private fun wireRepeat(v: View) {
        val press = PlayerStepPress()
        val slop = ViewConfiguration.get(activity).scaledTouchSlop
        var x = 0f; var y = 0f
        val pulse = object : Runnable {
            override fun run() {
                if (held !== v || !foreground || locked || !v.isShown || !v.isEnabled) {
                    press.cancel()
                    if (held === v) held = null
                    return
                }
                if (press.pulse()) {
                    v.performClick()
                    if (held === v) v.postDelayed(this, 220L)
                }
            }
        }
        fun stop() {
            v.removeCallbacks(pulse); press.cancel(); v.isPressed = false
            if (held === v) held = null
            v.parent?.requestDisallowInterceptTouchEvent(false)
        }
        cancelInputs += ::stop
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    stop(); held = v; press.down(); v.isPressed = true; x = e.x; y = e.y
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    v.postDelayed(pulse, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> if (hypot((e.x - x).toDouble(), (e.y - y).toDouble()) > slop) stop()
                MotionEvent.ACTION_UP -> { val tap = press.up(); stop(); if (tap) v.performClick() }
                MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> stop()
            }
            true
        }
    }

    private fun endDrag(owner: View, commit: Boolean) {
        if (dragOwner !== owner) return
        val target = preview
        dragOwner = null; preview = null
        owner.parent?.requestDisallowInterceptTouchEvent(false)
        if (commit && target != null) seek(target)
        interact()
        refresh()
    }

    private fun wireSeek(v: HudSeekBar) {
        v.max = 1000
        v.contentDescription = activity.getString(R.string.player_theme_hud_seek)
        var cancelled = false
        cancelInputs += { cancelled = true; v.parent?.requestDisallowInterceptTouchEvent(false) }
        v.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_DOWN) cancelled = false
            if (e.actionMasked == MotionEvent.ACTION_CANCEL || e.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
                cancelled = true; endDrag(v, false)
            }
            false
        }
        v.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(bar: SeekBar) {
                if (cancelled) return
                dragOwner = v; preview = null; interact()
                v.parent?.requestDisallowInterceptTouchEvent(true)
            }
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser || !v.isEnabled) return
                val state = snapshot()
                val target = progress.toLong() * state.duration / v.max
                if (dragOwner === v && !cancelled) { preview = target; refresh() }
                else if (!v.processingTouch) seek(target) // keyboard / accessibility without a touch drag
            }
            override fun onStopTrackingTouch(bar: SeekBar) { endDrag(v, !cancelled) }
        })
    }

    private fun wireDial(v: View, module: PlayerControlsV2?) {
        val timer = module?.playHold == "sleep_timer"
        val velocity = module?.takeIf { it.playHold == "velocity_seek" }?.dial
        val router = HudPressRouter(velocity)
        var startCid = 0L
        var startDuration = 0L
        fun active() = !locked && foreground && shown && v.isShown && v.isEnabled
        fun openTimer(): Boolean {
            if (!active() || !available("@player/sleep_timer")) return false
            interact()
            execute("@player/sleep_timer")
            return true
        }
        // Long-click is also reachable from an accessibility service without a simulated touch.
        if (timer) v.setOnLongClickListener { openTimer() }
        if (velocity != null) v.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                if (active() && available("@player/seek_forward")) {
                    info.isScrollable = true
                    info.addAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                    info.addAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                }
            }
            override fun performAccessibilityAction(host: View, action: Int, args: android.os.Bundle?): Boolean {
                val fixed = when (action) {
                    android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> "@player/seek_forward"
                    android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> "@player/seek_back"
                    else -> return super.performAccessibilityAction(host, action, args)
                }
                if (!active() || !available(fixed)) return false
                interact(); execute(fixed); return true
            }
        }
        val screen = IntArray(2)
        var downX = 0f; var downY = 0f
        val slop = ViewConfiguration.get(activity).scaledTouchSlop
        fun angle(x: Float, y: Float): Double? {
            // A v2 dial may live in an inset/asymmetric orbit. Use the center of the same
            // padded container that laid out its children, not the center of the physical screen.
            var parent = v.parent
            while (velocity != null && parent is View && parent !is ThemeRadialLayout) parent = parent.parent
            val orbit = if (velocity != null) (parent as? ThemeRadialLayout ?: frame) else frame
            orbit.getLocationOnScreen(screen)
            val dx = x - screen[0] - (orbit.width + if (velocity != null) orbit.paddingLeft-orbit.paddingRight else 0) / 2f
            val dy = y - screen[1] - (orbit.height + if (velocity != null) orbit.paddingTop-orbit.paddingBottom else 0) / 2f
            return if (hypot(dx.toDouble(), dy.toDouble()) <= slop) null
                else Math.toDegrees(atan2(dx.toDouble(), -dy.toDouble()))
        }
        val arm = Runnable {
            if (!active()) { router.cancel(); return@Runnable }
            if (timer) {
                if (router.consumeHold()) openTimer()
                return@Runnable
            }
            val s = snapshot()
            if (s.ready && (velocity == null || available("@player/seek_forward")) &&
                router.arm(angle(downX, downY), s.position, s.duration, android.os.SystemClock.uptimeMillis())) {
                startCid = s.sourceCid; startDuration = s.duration
                dragOwner = v; preview = s.position; interact()
            } else if (velocity != null) router.consumeHold()
        }
        fun cancelLocal() {
            v.removeCallbacks(arm); v.isPressed = false; router.cancel()
            if (pendingDial === v) pendingDial = null
            v.parent?.requestDisallowInterceptTouchEvent(false)
        }
        cancelInputs += ::cancelLocal
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    cancelLocal(); router.down(); downX = e.rawX; downY = e.rawY; pendingDial = v
                    interact(); v.isPressed = true; v.parent?.requestDisallowInterceptTouchEvent(true)
                    v.postDelayed(arm, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    // Use batched Android samples, not delivery frequency, to compute angular speed.
                    if (velocity != null && router.dragging) for (i in 0 until e.historySize) {
                        val x = e.rawX + e.getHistoricalX(i) - e.x
                        val y = e.rawY + e.getHistoricalY(i) - e.y
                        router.move(angle(x,y), false, e.getHistoricalEventTime(i))
                    }
                    val newPreview = router.move(angle(e.rawX, e.rawY),
                        hypot((e.rawX-downX).toDouble(), (e.rawY-downY).toDouble()) > slop, e.eventTime)
                    if (!router.pending) cancelLocal()
                    else if (router.dragging && newPreview != null) { preview = newPreview; refresh() }
                }
                MotionEvent.ACTION_UP -> {
                    when (val result = router.up(angle(e.rawX, e.rawY), e.eventTime)) {
                        HudPressResult.Toggle -> v.performClick()
                        is HudPressResult.Seek -> {
                            val stillCurrent = velocity == null || (active() && available("@player/seek_forward") &&
                                snapshot().let { it.ready && it.sourceCid == startCid && it.duration == startDuration })
                            preview = result.target
                            endDrag(v, stillCurrent)
                        }
                        HudPressResult.None -> endDrag(v, false)
                    }
                    cancelLocal()
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> { cancelLocal(); endDrag(v, false) }
            }
            true
        }
    }

    private fun format(ms: Long): String {
        val sec = ms.coerceAtLeast(0) / 1000
        return (sec / 60).toString() + ":" + (sec % 60).toString().padStart(2, '0')
    }

    private fun actionLabel(action: String?) = PlayerHudLabels.name(activity, action.orEmpty())

    private fun refresh() {
        val scene = PlayerControlScene.current(locked, expanded, fullscreen)
        for ((id, root) in scenes) {
            val visibility = if (id == scene) View.VISIBLE else View.GONE
            if (root.visibility != visibility) root.visibility = visibility
        }
        val s = snapshot()
        val position = preview ?: s.position
        for ((n, v) in bindings[if (scenes.isEmpty()) null else scene].orEmpty()) {
            val visible = PlayerHudContract.visible(n.visibleWhen, expanded)
            val outsideArc = (v.parent as? ThemeRadialLayout)?.playerControls?.hidden(v) == true
            val visibility = if (!visible) View.GONE else if (outsideArc) View.INVISIBLE else View.VISIBLE
            if (v.visibility != visibility) v.visibility = visibility
            val a = n.action
            if (a != null) v.isEnabled = available(a)
            if (v is SeekBar) {
                v.isEnabled = s.ready && s.duration > 0
                if (dragOwner !== v) v.progress = if (s.duration > 0) (1000L * position / s.duration).coerceIn(0, 1000).toInt() else 0
            } else if (v is TextView) {
                val text = when (n.bind) {
                    "player.timeDisplay" -> if (remaining) "−" + format(s.duration - position) else format(position)
                    "player.elapsed" -> format(position)
                    "player.duration" -> format(s.duration)
                    "player.remaining" -> format(s.duration - position)
                    "player.playLabel" -> activity.getString(if (s.playing) R.string.player_theme_hud_pause else R.string.player_theme_hud_play)
                    "player.title" -> s.title; "player.clock" -> s.clock; "player.battery" -> s.battery
                    "player.actionLabel" -> actionLabel(a)
                    else -> null
                }
                if (text != null && v.text.toString() != text) v.text = text
                if (text != null && a != null) v.contentDescription =
                    if (n.bind == "player.timeDisplay") "${actionLabel(a)}：$text" else text
            }
        }
    }
}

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
                             val title: String, val clock: String, val battery: String)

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
    private val useStock: () -> Unit
) {
    private val frame = FrameLayout(activity)
    private val bindings = mutableListOf<Pair<LayoutNode, View>>()
    private val parked = mutableListOf<Parked>()
    private val holders = mutableListOf<ViewGroup>()
    private val cancelInputs = mutableListOf<() -> Unit>()
    private var foreground = false
    var variantStillCurrent: () -> Boolean = { true }
        private set
    private var dragOwner: View? = null
    private var pendingDial: View? = null
    val handlingInput get() = pendingDial != null || dragOwner != null
    private var preview: Long? = null
    var expanded = false
        private set
    val shown get() = frame.visibility == View.VISIBLE
    val interacting get() = dragOwner != null
    private val tick = object : Runnable {
        override fun run() {
            if (foreground && shown && frame.isShown) refresh()
            if (foreground && shown) frame.postDelayed(this, 1000)
        }
    }
    private data class Parked(val parent: ViewGroup, val child: View, val index: Int, val lp: ViewGroup.LayoutParams)

    companion object {
        fun create(activity: Activity, snapshot: () -> HudState, execute: (String) -> Unit,
                   seek: (Long) -> Unit, available: (String) -> Boolean, interact: () -> Unit, useStock: () -> Unit, rebind: () -> Unit): PlayerThemeHud? {
            if (!AppThemeStore.hasActivePluginOverrides(activity.filesDir)) return null
            val profile = ScreenProfileFactory.fromContext(activity)
            if (!PlayerHudContract.roundSupported(profile)) return null
            val store = AppThemeStore.get(activity.filesDir)
            val look = store.resolveCurrent(AppearanceScope.Page("player.main"), false, profile,
                appearanceVersion = AppearanceManager.version())
            val path = look.layoutOverrides[PlayerHudContract.TARGET] ?: return null
            // The merged blueprint may belong to an ancestor. Resolve the owner, not an identically
            // named file in a child theme. Settings and referenced icons live in the owner's sandbox.
            var def = store.registry.get(look.themeId) ?: return null
            val seen = mutableSetOf<String>()
            while (def.layoutOverrides[PlayerHudContract.TARGET] != path) {
                if (!seen.add(def.manifest.id)) return null
                val parent = def.manifest.extendsThemeId ?: return null
                def = store.registry.get(parent) ?: return null
            }
            val ownerId = def.manifest.id
            val source = ThemeAssetManager.loadLayout(activity.filesDir, ownerId, path) ?: return null
            val doc = source.forScreen(profile)
            if (PlayerHudContract.validate(doc, PlayerHudContract.TARGET, def).isNotEmpty()) return null
            val values = def.settings.associate { it.id to store.settingsStore.readValidated(ownerId, it).first }
            val hud = PlayerThemeHud(activity, snapshot, execute, seek, available, interact, useStock)
            val tree = ThemeLayoutRenderer.inflatePlayerHud(activity,
                doc.copy(root = PlayerHudContract.configure(doc.root, values)), look.copy(themeId = ownerId), hud::bind) ?: return null
            val insets = profile.safeInsetsPx
            hud.frame.setPadding(insets.left, insets.top, insets.right, insets.bottom)
            // The author root may set elevation. Contain its Z inside a sibling so the native escape always wins.
            val viewport = FrameLayout(activity).apply { addView(tree, FrameLayout.LayoutParams(-1, -1)) }
            hud.frame.addView(viewport, FrameLayout.LayoutParams(-1, -1))
            // The host escape is outside the author tree, always layered last. It cannot be removed or rebound.
            val escape = TextView(activity).apply {
                setText(R.string.player_theme_hud_stock)
                setTextColor(android.graphics.Color.WHITE)
                setBackgroundColor(0xDC242424.toInt())
                gravity = Gravity.CENTER
                textSize = 11f
                isFocusable = true
                setOnClickListener { useStock() }
            }
            val d = activity.resources.displayMetrics.density
            hud.frame.addView(escape, FrameLayout.LayoutParams((64*d).toInt(), (30*d).toInt(),
                Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = (4*d).toInt() })
            if (source.variants.isNotEmpty()) {
                val chosen = source.variantId(profile)
                hud.variantStillCurrent = {
                    val now = ScreenProfileFactory.fromContext(activity)
                    PlayerHudContract.roundSupported(now) && chosen == source.variantId(now)
                }
                LayoutVariantWatch.bind(hud.frame, activity, source, profile, PlayerHudContract::roundSupported, rebind)
            }
            return hud
        }
    }

    /** Keep parked control IDs discoverable by stock callbacks. Surface, subtitles, loading, lock and sheet views never move. */
    fun mount(parent: RelativeLayout, stock: List<View>): Boolean = try {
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
        parent.addView(frame, 0, RelativeLayout.LayoutParams(-1, -1))
        refresh()
        true
    } catch (_: Exception) { unmount(); false }

    fun unmount() {
        setForeground(false)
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
        if (!yes) cancel()
        frame.removeCallbacks(tick)
        if (yes && shown) tick.run()
    }
    fun dismissMore(): Boolean {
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
        if (a !in PlayerHudContract.actions || !available(a)) return
        interact()
        if (a == "@player/more") { expanded = !expanded; cancel() } else execute(a)
        if (frame.parent != null) refresh()
    }

    private fun bind(n: LayoutNode, v: View) {
        bindings += n to v
        if (n.action != null) {
            v.isFocusable = true
            v.setOnClickListener { action(n) }
            v.contentDescription = n.text?.takeIf { it.isNotBlank() } ?: actionLabel(n.action)
        }
        if (n.gesture == "dialSeek") wireDial(v)
        if (v is HudSeekBar) wireSeek(v)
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

    private fun wireDial(v: View) {
        val router = HudPressRouter()
        val screen = IntArray(2)
        var downX = 0f; var downY = 0f
        val slop = ViewConfiguration.get(activity).scaledTouchSlop
        fun angle(x: Float, y: Float): Double? {
            frame.getLocationOnScreen(screen)
            val dx = x - screen[0] - frame.width / 2f
            val dy = y - screen[1] - frame.height / 2f
            return if (hypot(dx.toDouble(), dy.toDouble()) <= slop) null
                else Math.toDegrees(atan2(dx.toDouble(), -dy.toDouble()))
        }
        val arm = Runnable {
            val s = snapshot()
            if (s.ready && foreground && frame.isShown && v.isEnabled &&
                router.arm(angle(downX, downY), s.position, s.duration)) {
                dragOwner = v; preview = s.position; interact()
            }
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
                    val newPreview = router.move(angle(e.rawX, e.rawY),
                        hypot((e.rawX-downX).toDouble(), (e.rawY-downY).toDouble()) > slop)
                    if (!router.pending) cancelLocal()
                    else if (router.dragging && newPreview != null) { preview = newPreview; refresh() }
                }
                MotionEvent.ACTION_UP -> {
                    when (val result = router.up(angle(e.rawX, e.rawY))) {
                        HudPressResult.Toggle -> v.performClick()
                        is HudPressResult.Seek -> { preview = result.target; endDrag(v, true) }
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
        val s = snapshot()
        val position = preview ?: s.position
        for ((n, v) in bindings) {
            val visible = PlayerHudContract.visible(n.visibleWhen, expanded)
            val visibility = if (visible) View.VISIBLE else View.GONE
            if (v.visibility != visibility) v.visibility = visibility
            val a = n.action
            if (a != null) v.isEnabled = available(a)
            if (v is SeekBar) {
                v.isEnabled = s.ready && s.duration > 0
                if (dragOwner !== v) v.progress = if (s.duration > 0) (1000L * position / s.duration).coerceIn(0, 1000).toInt() else 0
            } else if (v is TextView) {
                val text = when (n.bind) {
                    "player.elapsed" -> format(position)
                    "player.duration" -> format(s.duration)
                    "player.remaining" -> format(s.duration - position)
                    "player.playLabel" -> activity.getString(if (s.playing) R.string.player_theme_hud_pause else R.string.player_theme_hud_play)
                    "player.title" -> s.title; "player.clock" -> s.clock; "player.battery" -> s.battery
                    "player.actionLabel" -> actionLabel(a)
                    else -> null
                }
                if (text != null && v.text.toString() != text) v.text = text
                if (text != null && a != null) v.contentDescription = text
            }
        }
    }
}

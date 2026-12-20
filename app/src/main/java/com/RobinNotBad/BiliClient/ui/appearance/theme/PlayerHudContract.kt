package com.RobinNotBad.BiliClient.ui.appearance.theme

import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Data-only player HUD. The host owns media, gestures outside the HUD, locks and the escape button. */
object PlayerHudContract {
    const val TARGET = "player.hud"
    const val CAPABILITY = "player.hud_v1"
    val actions = setOf("toggle", "back", "seek_back", "seek_forward", "more", "lock",
        "quality", "danmaku", "speed", "volume_down", "volume_up", "loop")
        .mapTo(linkedSetOf()) { "@player/" + it }
    val textBinds = setOf("player.elapsed", "player.duration", "player.remaining", "player.playLabel",
        "player.clock", "player.battery", "player.title", "player.actionLabel")
    private val id = Regex("[a-z][a-z0-9_]{0,63}")

    /** The map key, not the document's self-asserted target, grants access to player data/actions. */
    fun validate(doc: LayoutDocument, target: String, definition: ThemeDefinition? = null): List<String> {
        val scene = PlayerControlScene.of(target)
        val hud = target == TARGET || scene != null
        val allowed = if (scene == null) actions else actions + PlayerControlScene.extraActions
        val errors = mutableListOf<String>()
        if (hud && (doc.target != target || doc.dslVersion != 2)) errors += "$target 需要匹配的 target 和 dslVersion=2"
        if (doc.target != target && (doc.target == TARGET || doc.target in PlayerControlScene.targets)) errors += "player.hud 布局不得绑定到其他页面"
        if (hud && definition != null && (if (scene == null) CAPABILITY else PlayerControlScene.CAPABILITY) !in definition.manifest.requires) errors += "$target 缺少必需的播放器能力"
        val defs = definition?.settings?.associateBy { it.id }
        fun checkSetting(name: String?, types: Set<ThemeSettingType>, path: String, actionsOnly: Boolean = false) {
            if (name == null) return
            val setting = defs?.get(name)
            if (!id.matches(name) || (defs != null && (setting == null || setting.type !in types ||
                        (actionsOnly && (setting.options.isEmpty() || setting.defaultValue !in allowed ||
                        setting.options.any { it !in allowed }))))) errors += "$path: 设置项无效：$name"
        }
        var nodes = 0
        val required = listOf(mutableSetOf<String>(), mutableSetOf<String>())
        fun visit(n: LayoutNode, path: String, inStates: Set<Int>) {
            nodes++
            val states = inStates.filterTo(mutableSetOf()) {
                n.visibleSetting == null && n.alpha > 0 && visible(n.visibleWhen, it == 1)
            }
            if (hud && (scene == null || n.type == "button") && n.actionSetting == null) n.action?.let { a -> states.forEach { required[it].add(a) } }
            val special = n.type == "seek" || n.action?.startsWith("@player/") == true ||
                n.bind?.startsWith("player.") == true || n.visibleWhen != null || n.actionSetting != null ||
                n.visibleSetting != null || n.orderSetting != null || n.gesture != null
            if (!hud && special) errors += "$path: 播放器能力只允许在 player.hud"
            if (hud) {
                if (n.children.isNotEmpty() && n.type !in setOf("column", "row", "stack", "grid", "radial", "card"))
                    errors += "$path: 叶节点不渲染 children"
                if (n.type == "slot") errors += "$path: HUD 不得移动宿主视图"
                if (n.action != null && n.action !in allowed) errors += "$path: 不允许的播放器动作"
                if (n.bind != null && ((n.bind !in textBinds && !(scene != null && n.bind == "player.timeDisplay")) || n.type !in setOf("text", "button") ||
                        (n.type == "button" && n.svgAsset != null))) errors += "$path: 只允许将播放器文本绑定到文本控件"
                if (scene == PlayerControlScene.LOCKED && (n.action != null || n.actionSetting != null ||
                        n.gesture != null || n.type in setOf("seek", "button"))) errors += "$path: 锁定画面只允许展示"
                if (scene != null && n.visibleWhen != null) errors += "$path: 独立画面不使用 visibleWhen"
                if (n.visibleWhen !in setOf(null, "expanded", "collapsed")) errors += "$path: 非法 visibleWhen"
                if (n.type == "seek" && (n.children.isNotEmpty() || n.action != null || n.actionSetting != null)) errors += "$path: seek 是独立交互控件"
                if (n.gesture != null && !(n.type == "button" && n.actionSetting == null &&
                        ((n.gesture == "dialSeek" && n.action == "@player/toggle") ||
                        (scene != null && n.gesture == "holdRepeat" && n.action in PlayerControlScene.repeatActions))))
                    errors += "$path: 手势与固定动作不匹配"
                checkSetting(n.actionSetting, setOf(ThemeSettingType.SINGLE_CHOICE), path, true)
                checkSetting(n.visibleSetting, setOf(ThemeSettingType.SWITCH), path)
                checkSetting(n.orderSetting, setOf(ThemeSettingType.NUMBER, ThemeSettingType.SLIDER), path)
            }
            n.children.forEachIndexed { i, child -> visit(child, "$path.children[$i]", states) }
        }
        visit(doc.root, "root", setOf(0, 1))
        if (scene != null && nodes > PlayerControlScene.NODE_LIMIT) errors += "$target 每个画面最多 40 个节点"
        if (hud && scene != PlayerControlScene.LOCKED && required.any { !it.containsAll(setOf("@player/back", "@player/toggle")) })
            errors += "HUD 在收起及展开态均须保留固定的返回与播放按钮"
        return errors
    }

    /** One immutable render tree for the current per-theme settings, shared by both panel states. */
    fun configure(n: LayoutNode, settings: Map<String, String>, allowSceneActions: Boolean = false): LayoutNode = n.copy(
        action = n.actionSetting?.let(settings::get)?.takeIf { it in actions || (allowSceneActions && it in PlayerControlScene.extraActions) } ?: n.action,
        children = n.children.filter { it.visibleSetting?.let(settings::get) != "false" }
            .sortedBy { it.orderSetting?.let(settings::get)?.toFloatOrNull() ?: 0f }
            .map { configure(it, settings, allowSceneActions) }
    )

    fun visible(rule: String?, expanded: Boolean) = when (rule) {
        "expanded" -> expanded
        "collapsed" -> !expanded
        else -> true
    }

    fun shouldReload(installedRevision: Int, currentRevision: Int, prefersStock: Boolean, locked: Boolean) =
        installedRevision >= 0 && installedRevision != currentRevision && !prefersStock && !locked

    fun roundSupported(screen: ScreenProfile): Boolean =
        screen.shape == ScreenShape.ROUND || (screen.apiLevel < 23 &&
            screen.shape == ScreenShape.SQUARE && screen.roundAdaptEnabled)

    fun clampedSeek(position: Long, duration: Long, prepared: Boolean, locked: Boolean): Long? =
        if (prepared && !locked && duration > 0) position.coerceIn(0L, duration) else null
}

/** Polar centers measured clockwise from twelve o'clock. Full circles don't double-place endpoints. */
object RadialGeometry {
    fun center(i: Int, count: Int, w: Int, h: Int, childDiagonal: Double, radius: Float,
               start: Float, sweep: Float): Pair<Int, Int> {
        val divisor = if (kotlin.math.abs(sweep) >= 360f) count else (count - 1)
        val deg = start + if (divisor > 0) sweep * i / divisor else 0f
        val r = ((min(w, h) - childDiagonal) * 0.5).coerceAtLeast(0.0) * radius
        val a = Math.toRadians(deg.toDouble())
        return (w * 0.5 + sin(a) * r).roundToInt() to (h * 0.5 - cos(a) * r).roundToInt()
    }
}

/** Drag preview is inert. Only release commits; cancellation consumes the pending target. */
class PlayerDial {
    private var last: Double? = null
    private var initial = 0L
    private var duration = 0L
    private var travelled = 0.0
    var preview: Long? = null
        private set
    fun begin(angle: Double, position: Long, durationMs: Long) {
        cancel()
        if (durationMs <= 0 || !angle.isFinite()) return
        initial = position.coerceIn(0L, durationMs)
        duration = durationMs
        last = angle
        preview = initial
    }
    fun move(angle: Double): Long? {
        val old = last ?: return null
        if (!angle.isFinite()) return preview
        val delta = ((angle - old + 540.0) % 360.0) - 180.0
        travelled += delta
        last = angle
        // A full turn = one minute, independent of event frequency and video length.
        preview = (initial + (travelled * (60_000.0 / 360.0)).toLong()).coerceIn(0L, duration)
        return preview
    }
    fun release(): Long? = preview.also { cancel() }
    fun cancel() { last = null; preview = null; travelled = 0.0 }
}

/** All three terminal outcomes are exclusive. The View only dispatches what up() releases. */
sealed class HudPressResult {
    object None : HudPressResult()
    object Toggle : HudPressResult()
    data class Seek(val target: Long) : HudPressResult()
}

class HudPressRouter(velocityCurve: PlayerControlsV2.Dial? = null) {
    private val velocity = velocityCurve?.let(::VelocityPlayerDial)
    private enum class Phase { IDLE, TAP, DIAL, CONSUMED }
    private var phase = Phase.IDLE
    private var origin = 0L
    private var length = 0L
    private val dial = PlayerDial()
    val pending get() = phase != Phase.IDLE
    val dragging get() = phase == Phase.DIAL
    fun down() { cancel(); phase = Phase.TAP }
    /** Consume before opening a dialog; stale callbacks and the following UP cannot toggle playback. */
    fun consumeHold(): Boolean {
        if (phase != Phase.TAP) return false
        phase = Phase.CONSUMED
        return true
    }
    fun arm(angle: Double?, position: Long, duration: Long, time: Long = 0L): Boolean {
        if (phase != Phase.TAP || duration <= 0) return false
        origin = position; length = duration; phase = Phase.DIAL
        if (velocity != null) velocity.begin(angle, time, origin, length) else if (angle != null) dial.begin(angle, origin, length)
        return true
    }
    fun move(angle: Double?, outsideSlop: Boolean, time: Long = 0L): Long? {
        if (phase == Phase.TAP && outsideSlop) cancel()
        if (phase != Phase.DIAL) return null
        if (velocity != null) return velocity.step(angle, time)
        if (angle == null) return dial.preview
        if (dial.preview == null) dial.begin(angle, origin, length) else dial.move(angle)
        return dial.preview
    }
    fun up(angle: Double?, time: Long = 0L): HudPressResult {
        val out = when (phase) {
            Phase.TAP -> HudPressResult.Toggle
            Phase.DIAL -> {
                val target = move(angle, false, time)
                target?.takeIf { it != origin }?.let { HudPressResult.Seek(it) } ?: HudPressResult.None
            }
            Phase.IDLE, Phase.CONSUMED -> HudPressResult.None
        }
        cancel()
        return out
    }
    fun cancel() { phase = Phase.IDLE; dial.cancel(); velocity?.cancel() }
}

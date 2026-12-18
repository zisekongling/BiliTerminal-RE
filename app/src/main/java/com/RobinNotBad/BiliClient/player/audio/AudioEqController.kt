package com.RobinNotBad.BiliClient.player.audio

internal interface EqDevice {
    val hasControl: Boolean
    val enabled: Boolean
    fun setEnabled(value: Boolean): Boolean
    fun layout(): AudioEqLayout?
    fun readBand(index: Int): Int
    fun writeBand(index: Int, mb: Int)
    fun close()
}

/** 仅主线程调用。无硬件音效、失去控制权或输出路由变化时，本地系统调用均可能失败。 */
internal class AudioEqController(private val open: (Int) -> EqDevice = ::AndroidEqDevice) {
    private var device: EqDevice? = null
    private var sessionId = 0
    var applied = AudioEqPreset.ORIGINAL
        private set

    fun editor(id: Int, saved: AudioEqCurve): AudioEqEditorState? {
        if (id <= 0 || sessionId != id) release()
        if (id <= 0) return null
        var probe: EqDevice? = null
        return try {
            val d = device ?: open(id).also { probe = it }
            if (!d.hasControl) {
                if (d === device) release()
                return null
            }
            val layout = d.layout()?.takeIf { it.usable() } ?: return null
            val values = if (device != null && d.enabled)
                layout.frequenciesHz.indices.map { layout.clamp(d.readBand(it)) }
            else List(layout.frequenciesHz.size) { 0 }
            AudioEqEditorState(id, layout, values, saved)
        } catch (_: Exception) { null }
        catch (_: LinkageError) { null }
        finally { quietly { probe?.close() } } // 原声探测只读能力，不启用或改写音效
    }

    fun apply(id: Int, preset: AudioEqPreset, custom: AudioEqCurve, expected: AudioEqLayout? = null): Boolean {
        if (sessionId != id || preset == AudioEqPreset.ORIGINAL || id <= 0) release()
        if (preset == AudioEqPreset.ORIGINAL) return true
        if (id <= 0 || (preset == AudioEqPreset.CUSTOM && custom.isEmpty)) return false

        val owned = device
        var candidate: EqDevice? = null
        var rollback: (() -> Unit)? = null
        var success = false
        try {
            val d = owned ?: open(id).also { candidate = it }
            if (!d.hasControl) {
                if (d === owned) release()
                return false
            }
            val layout = d.layout()?.takeIf { it.usable() } ?: return false
            if (expected != null && expected != layout) return false // 拔出设备或同一会话更换输出路由
            val before = layout.frequenciesHz.indices.map(d::readBand)
            val wasEnabled = d.enabled
            rollback = {
                check(d.hasControl)
                before.forEachIndexed(d::writeBand)
                check(d.setEnabled(wasEnabled))
            }
            val levels = if (preset == AudioEqPreset.CUSTOM) custom.levels(layout) else
                layout.frequenciesHz.map { preset.bandLevelForHz(it, layout.lowMb.toShort(), layout.highMb.toShort()).toInt() }
            levels.forEachIndexed(d::writeBand)
            if (!d.setEnabled(true) || !d.enabled || !d.hasControl) return false
            device = d
            sessionId = id
            applied = preset
            success = true
            return true
        } catch (_: Exception) { return false }
        catch (_: LinkageError) { return false }
        finally {
            if (!success) {
                if (rollback != null && !quietly(rollback) && owned != null) release()
                quietly { candidate?.close() }
            }
        }
    }

    fun release() {
        val d = device
        device = null
        sessionId = 0
        applied = AudioEqPreset.ORIGINAL
        if (d != null) {
            quietly { if (d.hasControl) d.setEnabled(false) }
            quietly { d.close() }
        }
    }

    private inline fun quietly(f: () -> Unit): Boolean = try { f(); true }
        catch (_: Exception) { false } catch (_: LinkageError) { false }
}

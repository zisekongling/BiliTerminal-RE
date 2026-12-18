package com.RobinNotBad.BiliClient.ui.appearance.theme

/** 只识别“强脉冲、回稳、第二个强脉冲”，持续转腕或一次碰撞不算摇动。时间来自传感器单调时钟。 */
internal class NoticeShake {
    private var firstMs: Long? = null
    private var settled = false

    fun sample(ms: Long, x: Float, y: Float, z: Float): Boolean {
        val strength2 = x * x + y * y + z * z
        if (!strength2.isFinite()) return false
        val first = firstMs
        if (first != null && (ms < first || ms - first > 800)) {
            firstMs = null; settled = false
        }
        if (strength2 < 14f * 14f) {
            if (firstMs != null) settled = true
            return false
        }
        if (strength2 < 24f * 24f) return false
        val t = firstMs
        if (t == null) {
            firstMs = ms; settled = false
        } else if (settled) {
            settled = false
            if (ms - t in 120L..800L) {
                firstMs = null
                return true
            }
        }
        return false
    }
}

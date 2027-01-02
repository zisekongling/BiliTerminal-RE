package com.RobinNotBad.BiliClient.player

import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import com.RobinNotBad.BiliClient.util.Logu

/**
 * 可用的渲染目标，用于把 IjkMediaPlayer 挂到具体 surface 上。
 */
sealed class SurfaceTarget {
    /** SurfaceView 的 holder，对应 `IjkMediaPlayer.setDisplay(SurfaceHolder)`。 */
    class Holder(val holder: SurfaceHolder) : SurfaceTarget()

    /** TextureView 的 Surface，对应 `IjkMediaPlayer.setSurface(Surface)`。 */
    class Texture(val surface: Surface) : SurfaceTarget()
}

/**
 * Surface 就绪分发器：**事件驱动**，取代原来"每 200ms 轮询一次 surface 是否就绪"的 `Timer`。
 *
 * 原实现（`PlayerActivity.setDisplay()`）有两处实实在在的代价：
 *  1. 每次调用都要新建一个 `java.util.Timer` 线程 —— 而 `setDisplay()` 在首播、切清晰度、
 *     切分页、切听视频模式时都会走，手表端线程创建/销毁的开销不可忽略；
 *  2. surface 尚未就绪时要等满一个轮询周期（最长 200ms）才会调 `prepareAsync`，
 *     **直接拖慢首帧**。
 *
 * 本类改用 `TextureView.SurfaceTextureListener` / `SurfaceHolder.Callback`：surface 已就绪时
 * **同步立即**回调（不经过任何延时），未就绪时等回调，全程不创建线程。
 *
 * 两个"就绪"回调的语义必须区分清楚：
 *  - [onReadyForPrepare]：调用方 [await] 过，说明正等着开播，需要**挂载 surface 并开始 prepare**；
 *  - [onSurfaceReattached]：surface 在非等待状态下重建（例如退到后台再回来），
 *    播放器已经 prepare 过了，只需把 surface **重新挂上**，绝不能再 prepare 一次。
 *
 * 线程约定：所有回调与 [await] 都保证在主线程执行（[await] 若在子线程调用会自动投递到主线程），
 * 因为 View 状态只能在主线程读写 —— 而 `PlayerActivity.setDisplay()` 确实会从后台线程被调用。
 */
class PlayerSurfaceBinder(
    private val onReadyForPrepare: (SurfaceTarget) -> Unit,
    private val onSurfaceReattached: (SurfaceTarget) -> Unit,
    private val onSurfaceLost: () -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    private var textureView: TextureView? = null
    private var surfaceView: SurfaceView? = null

    /** 是否正在等 surface 就绪（即调用过 [await] 且当时未就绪）。只在主线程读写。 */
    private var awaiting = false

    /**
     * 当前 Surface 是否存活（由系统生命周期回调直接维护，只在主线程读写）。
     * 避免部分 ROM 在 `surfaceDestroyed` 刚触发后短期内 `holder.surface.isValid` 仍为 true，
     * 导致重建播放器走 `await()` 时误拿到垂死的旧 Surface。
     */
    private var surfaceAlive = false

    /** 每生成一块新的可用 Surface +1（surfaceCreated / onSurfaceTextureAvailable；bind 时已可用也计一次）。主线程读写。 */
    var surfaceGeneration: Long = 0L
        private set

    /** 每发生一次真实的 Surface 销毁 +1（surfaceDestroyed / onSurfaceTextureDestroyed）；[release] 清理不计。 */
    var lossGeneration: Long = 0L
        private set

    /** 最近一次成功 attach 的（播放器代际, Surface 代际, 当时 lossGeneration）快照。 */
    private var attachedPlayerGeneration: Long = -1L
    private var attachedSurfaceGeneration: Long = -1L
    private var attachedLossGeneration: Long = -1L
    // 回调和播放看门狗都在主线程；不复制像素、不分配对象、不为统计唤醒另一个线程。
    private var textureSerial = 0L
    internal val presentedTextureSerial: Long get() = if (surfaceAlive && textureView != null) textureSerial else -1L

    /**
     * 从 TextureView 的 SurfaceTexture 包出来的 Surface。
     * `Surface(st)` 是 native 句柄的包装，不会因为 Java 对象被 GC 而归还：原来
     * `currentTarget()` 与 `onSurfaceTextureAvailable` 每次调用都新建一个、旧的无处释放，
     * 反复 `await()`/`isReady()` 就会持续泄漏。这里按 SurfaceTexture 实例缓存，换纹理或解绑时才 release。
     */
    private var textureSurface: Surface? = null
    private var textureSurfaceToken: SurfaceTexture? = null

    private val textureListener = object : TextureView.SurfaceTextureListener {
        override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
            surfaceAlive = true
            surfaceGeneration++
            deliver(SurfaceTarget.Texture(obtainTextureSurface(st)))
        }

        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
            Logu.v("surfacetexture", "sizechanged")
        }

        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
            // 纹理即将销毁：先标记失活并让播放器松手，再放掉我们自己包出来的 Surface。
            // 返回 true 表示由框架释放 SurfaceTexture 本身
            surfaceAlive = false
            lossGeneration++
            onSurfaceLost()
            releaseTextureSurface()
            return true
        }

        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
            if (surfaceAlive && st === textureSurfaceToken) textureSerial++
        }
    }

    private val surfaceCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) {
            surfaceAlive = true
            surfaceGeneration++
            deliver(SurfaceTarget.Holder(holder))
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

        override fun surfaceDestroyed(holder: SurfaceHolder) {
            Logu.v("surface", "Holder没了")
            surfaceAlive = false
            lossGeneration++
            onSurfaceLost()
        }
    }

    /** 绑定 TextureView（取代手工设置 `surfaceTextureListener`）。 */
    fun bindTextureView(view: TextureView) {
        textureView = view
        surfaceAlive = view.isAvailable && view.surfaceTexture != null
        if (surfaceAlive) surfaceGeneration++
        view.surfaceTextureListener = textureListener
    }

    /** 绑定 SurfaceView（取代手工 `holder.addCallback`）。 */
    fun bindSurfaceView(view: SurfaceView) {
        surfaceView = view
        surfaceAlive = view.holder.surface?.isValid == true
        if (surfaceAlive) surfaceGeneration++
        view.holder.addCallback(surfaceCallback)
    }

    /**
     * 请求在 surface 就绪时回调 [onReadyForPrepare]。
     * surface 当前已就绪则**同步立即**回调；否则登记等待，由 surface 回调触发。
     */
    fun await() {
        if (Looper.myLooper() == Looper.getMainLooper()) awaitOnMain()
        else mainHandler.post { awaitOnMain() }
    }

    /** 取消等待就绪（例如纯音频模式下不依赖 Surface，直接开播时调用）。 */
    fun cancelAwait() {
        awaiting = false
    }

    /** 当前 surface 是否可用。 */
    fun isReady(): Boolean = currentTarget() != null

    /** attach 成功后记录：这块 Surface 属于哪个播放器代际（主线程调用）。 */
    fun noteAttached(playerGeneration: Long) {
        attachedPlayerGeneration = playerGeneration
        attachedSurfaceGeneration = surfaceGeneration
        attachedLossGeneration = lossGeneration
    }

    /** 该播放器代际 attach 之后是否发生过真实掉面（`release` 清理不算）。 */
    fun hasRealLossFor(playerGeneration: Long): Boolean =
        playerGeneration == attachedPlayerGeneration && lossGeneration > attachedLossGeneration

    /** 真实掉面时生成票据；未 attach 过、代际不符或没有真实掉面时返回 null。 */
    fun captureSurfaceLossTicket(playerGeneration: Long, play: Boolean): SurfaceLossTicket? =
        if (hasRealLossFor(playerGeneration)) {
            SurfaceLossTicket(playerGeneration, attachedSurfaceGeneration, play)
        } else {
            null
        }

    /** 当前是否有可用 Surface，且代际晚于票据记录的那一代（掉面前那块）。 */
    fun isUsableFor(knownSurfaceGeneration: Long?): Boolean =
        surfaceAlive && currentTarget() != null &&
            (knownSurfaceGeneration == null || surfaceGeneration > knownSurfaceGeneration)

    /** 解绑并停止回调，供 `onDestroy` 调用。 */
    fun release() {
        awaiting = false
        surfaceAlive = false
        // release() 是页面销毁时的清理，不是真实掉面：不计 lossGeneration，也不允许再开票据。
        attachedPlayerGeneration = -1L
        attachedSurfaceGeneration = -1L
        attachedLossGeneration = -1L
        textureView?.surfaceTextureListener = null
        surfaceView?.holder?.removeCallback(surfaceCallback)
        mainHandler.removeCallbacksAndMessages(null)
        // 先让播放器松手再释放，避免 Surface 被释放时播放器还拿着它
        onSurfaceLost()
        releaseTextureSurface()
        textureView = null
        surfaceView = null
    }

    private fun awaitOnMain() {
        val target = currentTarget()
        if (target != null) {
            awaiting = false
            onReadyForPrepare(target)
        } else {
            awaiting = true
        }
    }

    /** surface 变为可用时的统一出口，保证回调线程与语义一致。 */
    private fun deliver(target: SurfaceTarget) {
        if (awaiting) {
            awaiting = false
            onReadyForPrepare(target)
        } else {
            onSurfaceReattached(target)
        }
    }

    /** 取当前可用的渲染目标；不可用或已失活返回 null。只在主线程调用。 */
    private fun currentTarget(): SurfaceTarget? {
        if (!surfaceAlive) return null
        textureView?.let { view ->
            val st = view.surfaceTexture
            return if (view.isAvailable && st != null) SurfaceTarget.Texture(obtainTextureSurface(st)) else null
        }
        surfaceView?.let { view ->
            val holder = view.holder
            if (holder.surface?.isValid == true) return SurfaceTarget.Holder(holder)
        }
        return null
    }

    /** 取（必要时新建）SurfaceTexture 对应的 Surface；同一个 SurfaceTexture 只建一个。 */
    private fun obtainTextureSurface(st: SurfaceTexture): Surface {
        val existing = textureSurface
        if (existing != null && textureSurfaceToken === st) return existing
        existing?.release()
        val surface = Surface(st)
        textureSurface = surface
        textureSurfaceToken = st
        return surface
    }

    private fun releaseTextureSurface() {
        textureSurface?.release()
        textureSurface = null
        textureSurfaceToken = null
    }
}

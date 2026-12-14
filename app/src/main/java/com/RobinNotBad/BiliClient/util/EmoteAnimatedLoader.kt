package com.RobinNotBad.BiliClient.util

import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.annotation.RequiresApi
import java.io.File

/**
 * 把一张**动图文件**解成可播放的 Drawable（API 28+）。
 *
 * 为什么不用 Glide 解：26.11.18 那批线上崩溃（"Cannot recycle a resource while it is still acquired"）
 * 的根因是「Glide 的 Engine 资源被本类长期持有、acquired 只增不减」（详见 [EmoteUtil] 顶部注释）。
 * 动图如果走 Glide 的 asDrawable/GifDrawable，等于把这条老路原样走回来——GifDrawable 同样是
 * 池化资源，同样要求调用方严格执行 clear 时机。所以这里只让 Glide 负责**下载**（asFile，拿到的是
 * 磁盘缓存里的原始文件），解码与动画全部交给系统 ImageDecoder / AnimatedImageDrawable：
 * 这两个类自己持有资源、自己按需解码帧，与 Glide 的引用计数毫无关系，不存在「谁忘了 clear」。
 *
 * 整个类只在 SDK >= 28 时被调用（调用方先过 [EmoteAnimationPolicy.shouldAnimate]），
 * 所以类体里可以直接写 API 28 的类型，低版本设备根本走不到这里。
 */
@RequiresApi(Build.VERSION_CODES.P)
object EmoteAnimatedLoader {
    /**
     * @param file Glide 磁盘缓存里的原始表情文件
     * @return 动图包装；文件不是动图、解码失败、或这张图动不了时返回 null，由调用方回退静态位图
     */
    @JvmStatic
    fun load(file: File?): Drawable? {
        if (file == null || !file.isFile || file.length() <= 0) return null
        return try {
            val source = ImageDecoder.createSource(file)
            val decoded = ImageDecoder.decodeDrawable(source)
            // ImageDecoder 解静态图得到的也会是 BitmapDrawable；这里只接动图，静态图留给原有位图路径
            if (decoded is AnimatedImageDrawable) EmoteAnimDrawable(decoded) else null
        } catch (t: Throwable) {
            // 文件被 Glide 的磁盘清理删掉、格式损坏、解码 OOM：都只影响这一个表情，回退静态
            null
        }
    }
}

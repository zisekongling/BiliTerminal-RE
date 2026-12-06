package com.RobinNotBad.BiliClient.player

/**
 * Android 4.x 的纹理最近邻采样对策（「画面发糊」）。
 *
 * 4.4 的 hwui 画纹理层时，若画布变换只是平移、且图层尺寸正好等于目标矩形，就硬编码用
 * GL_NEAREST 采样；按变换自动挑线性过滤是 5.0 才有的行为。手表把 720P 视频缩到三百来像素，
 * 最近邻采样等于丢像素，观感就是糊。
 *
 * 对策：给纹理内容加一个万分之一（1.0001）的缩放。变换不再是「纯平移」，hwui 就会走到
 * 需要过滤的分支；代价是四边各裁掉约 0.005%（300 px 宽约 0.015 px），肉眼不可见。
 *
 * 只在「开关打开 + 用 TextureView + 5.0 以下」时生效：5.0 起系统本来就会做线性过滤，
 * 再叠一层偏置纯属白裁边；SurfaceView 走的是 SurfaceFlinger 合成，不经过这条路径。
 */
object TextureFilterPolicy {

    /** 偏置倍数：小到看不出裁边，又足以让 hwui 认为变换不是纯平移。 */
    const val BIAS_SCALE = 1.0001f

    /** 从这个 SDK 起系统自己会按变换选线性过滤，不需要偏置。 */
    const val FIRST_FILTERING_SDK = 21

    /**
     * 开关的默认值：4.x 默认打开（这台机器一定受影响），5.0 及以上默认关闭。
     *
     * 设置页的开关初始状态和三处读取都走这里，避免「设置页显示关、播放器按开跑」这种不一致。
     * 用户手动改过之后以存下来的值为准。
     */
    @JvmStatic
    fun defaultEnabled(sdkInt: Int): Boolean = sdkInt < FIRST_FILTERING_SDK

    /** 是否需要加偏置。[useTextureView] 为假（SurfaceView 路径）时一律不需要。 */
    @JvmStatic
    fun isNeeded(enabled: Boolean, sdkInt: Int, useTextureView: Boolean): Boolean =
        enabled && useTextureView && sdkInt < FIRST_FILTERING_SDK

    /**
     * 直接写进变换矩阵的倍数；不需要时返回 1f，调用方据此走「不做变换」的分支。
     */
    @JvmStatic
    fun scaleFactor(enabled: Boolean, sdkInt: Int, useTextureView: Boolean): Float =
        if (isNeeded(enabled, sdkInt, useTextureView)) BIAS_SCALE else 1f
}

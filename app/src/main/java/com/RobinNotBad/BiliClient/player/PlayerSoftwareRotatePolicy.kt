package com.RobinNotBad.BiliClient.player

/**
 * 软件旋屏与「显示方式」的配套判据（纯函数，有单测）。
 *
 * 软件旋屏转的是根布局（见 PlayerActivity.applySoftwareRotationLayout），只有 TextureView 会跟着父容器一起转；
 * 用 SurfaceView 时画面由系统合成器单独贴上去，转了也看不到效果。所以「旋屏兼容方案」真要用起来，
 * 前提是显示方式为纹理视图——以前点了旋转只弹一句提示，用户既不知道去哪改、也没法当场补救。
 */
object PlayerSoftwareRotatePolicy {
    /**
     * 需要替用户把「显示方式」改成纹理视图吗？
     *
     * @param enabled 旋屏兼容方案开关（settings 里的 dev_player_rotate_software）
     * @param useTextureView 当前显示方式是否已经是纹理视图
     * @return 只有「开关开着 + 还是表面视图」才为 true；开关没开时不碰用户的显示方式设置
     */
    @JvmStatic
    fun needsTextureViewSwitch(enabled: Boolean, useTextureView: Boolean): Boolean =
        enabled && !useTextureView
}

package com.RobinNotBad.BiliClient.util

/**
 * 视频详情页「加载完自动跳到所属番剧详情页」的判据（控制台反馈 #515）。
 *
 * ## 为什么需要它
 *
 * 用户原话：「我在B站观看视频时 有些视频点进去会自动关联/跳转到所属的番剧详情页 这就导致我不能单独看一个视频的数据
 * 比如评论等 终端貌似也会自动跳转（或者说有什么关闭该功能的按钮） 希望您可以做一个控制是否跳转的开关」。
 *
 * 改动前 `VideoInfoFragment` 只要解析出 `epid != -1` 就跳走并 finish 自己，用户根本看不到这个视频自己的
 * 评论与数据。开关默认**开**（与改动前完全一致，老用户升级后行为不变）；关掉后停在视频自己的详情页，
 * 需要时再从详情页的「所属番剧」入口过去。
 *
 * ## 口径
 *
 * - 「不是番剧」的哨兵值是 [EPID_NONE]：由 `VideoInfoApi.getInfoByJson` 在 `redirect_url` 不是番剧链接
 *   （else 分支）或解析抛异常（catch 分支）时写入。
 * - 判据只有一条：开关开着 **且** epid 不是哨兵值。`epid == 0`（没走过那段解析的实例）沿用改动前的
 *   口径照跳不误——这里刻意不替它补判据，免得顺手改了老行为。
 * - 默认值与读取只在这里写一次，设置页与详情页都读它，免得出现「设置页显示开着、详情页却按关处理」。
 */
object BangumiAutoJumpPolicy {

    /** 默认开：与改动前完全一致，老用户升级后照样自动跳。 */
    const val DEFAULT_ENABLED = true

    /** 「这个视频不关联番剧」的哨兵值，见 `api/VideoInfoApi.java` 的 `getInfoByJson`。 */
    const val EPID_NONE = -1L

    /** 开关当前值（设置 → 实验室 →「视频自动跳番剧详情」）。 */
    fun isEnabled(): Boolean =
        SharedPreferencesUtil.getBoolean(SettingsKeys.DETAIL_AUTO_JUMP_BANGUMI, DEFAULT_ENABLED)

    /**
     * 详情页加载完要不要自动跳到番剧详情页。
     *
     * 纯函数、不读资源与存档，调用点把 [switchEnabled] 传进来（详情页现读 [isEnabled]），
     * 这样单测不用 Context 就能钉住口径。
     *
     * @param epid 视频解析出来的番剧 epid；[EPID_NONE] 表示不关联番剧
     * @param switchEnabled 「视频自动跳番剧详情」开关的当前值
     */
    @JvmStatic
    fun shouldAutoJumpToBangumi(epid: Long, switchEnabled: Boolean): Boolean =
        switchEnabled && epid != EPID_NONE
}

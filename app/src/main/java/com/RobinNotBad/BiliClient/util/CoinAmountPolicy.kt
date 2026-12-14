package com.RobinNotBad.BiliClient.util

/**
 * 投币数量弹窗要给出哪些选项（反馈 #308「投币前先让我选投几个」）。
 *
 * 为什么单独抽成纯函数：这次能投几枚完全由服务端给的 `stats.coin_limit` 决定
 * （api/VideoInfoApi.java:171 里转载稿件恒为 1、普通稿件为 2），再减去本地已知投过的
 * `stats.coined`。真机上很难把「已经投过一次、再点投币」这种中间状态摆出来，
 * 所以判定放这里由 JVM 单测盯住。
 *
 * 弹窗形态跟着结果走：
 * - 两个选项 → 并排两个按钮（左「投 1 枚」/ 右「投 2 枚」）；
 * - 一个选项 → 只留一个按钮，独占整行（转载稿件就是这一档）；
 * - 空 → 不弹窗，直接提示已达上限。
 */
object CoinAmountPolicy {

    /** 单次可投的最大枚数（B 站规则：普通稿件最多 2 枚）。 */
    const val MAX_COIN = 2

    /**
     * @param coinLimit 服务端给的本次可投上限；非法值按 0 处理（不弹窗，好过弹一个必然失败的窗）
     * @param coined 已经投过的枚数
     * @return 升序的候选枚数，空表示一枚也投不了
     */
    fun options(coinLimit: Int, coined: Int): List<Int> {
        val limit = coinLimit.coerceIn(0, MAX_COIN)
        val remain = (limit - coined).coerceAtLeast(0)
        return when (remain) {
            0 -> emptyList()
            1 -> listOf(1)
            else -> listOf(1, 2)
        }
    }
}

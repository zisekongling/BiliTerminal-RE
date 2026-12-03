package com.RobinNotBad.BiliClient.util

/**
 * 扫码登录页二维码的缩放档位（大 / 中 / 小）。
 *
 * 这里只回答两件事：有哪些档位、点一下之后到哪一档。具体尺寸和提示文案由页面自己绑资源，
 * 所以这个类不碰 android.*，可以直接在 JVM 单测里跑。
 *
 * 单独抽出来的原因：页面原先给每个档位各配一条提示文案，循环顺序和文案各写一份，
 * 两份一岔就成了「点下去二维码明明变大了，提示却说切换为小二维码」（控制台反馈 #362）。
 * 现在提示只能取自 [next] 那一档自己的文案，顺序只有这一个来源。
 */
enum class QrZoomLevel {
    SMALL,
    MEDIUM,
    LARGE;

    /**
     * 点一下之后到达的档位：大 → 中 → 小 → 大。
     *
     * 页面点二维码时先取 [next] 换档，提示文案也取自 [next]，所以提示说的档位
     * 一定是用户点完之后真正看到的那一档。
     */
    val next: QrZoomLevel
        get() = when (this) {
            LARGE -> MEDIUM
            MEDIUM -> SMALL
            SMALL -> LARGE
        }
}

package com.RobinNotBad.BiliClient.player

import master.flame.danmaku.danmaku.model.BaseDanmaku
import master.flame.danmaku.danmaku.model.DanmakuTimer
import master.flame.danmaku.danmaku.model.IDanmakus
import master.flame.danmaku.danmaku.model.IDisplayer
import master.flame.danmaku.danmaku.model.android.DanmakuContext
import master.flame.danmaku.danmaku.model.android.Danmakus
import master.flame.danmaku.danmaku.parser.BaseDanmakuParser

/**
 * 弹幕云屏蔽的**解析层**实现（26.12.12）。
 *
 * 与 [DanmakuBlockWordParser] 同构、同理由：首窗口的弹幕交给
 * `BiliProtobufDanmakuParser` / `BiliDanmukuParser` 解析，结果直接进 `DrawTask` 的时间轴，
 * "先 prepare 再遍历删"等价于在渲染线程上改一个正被遍历的集合。所以在 `parse()` 里就地过滤。
 *
 * 与 [DanmakuBlockWordParser] 的差别只有一处：这里**只按规则过滤**
 * （关键词 / 正则 / 用户），不按智能等级过滤——`BaseDanmaku` 没有 weight 字段，
 * 等级过滤放在 `DanmakuManager.appendSegmentInternal`（那里拿的是带 weight 的 `DanmakuElem`）。
 * 两条路径各管一段，语义互补，不会互相重复。
 *
 * 包装顺序固定为「先强制滚动 → 再屏蔽词 → 最后云屏蔽」：
 * 越靠后的过滤器处理的条目越少，把最贵的（正则）放最后。
 */
internal class DanmakuCloudFilterParser(
    private val delegate: BaseDanmakuParser,
    private val cloudFilter: DanmakuCloudFilterPolicy.Snapshot
) : BaseDanmakuParser() {

    override fun setConfig(config: DanmakuContext?): BaseDanmakuParser {
        delegate.setConfig(config)
        return super.setConfig(config)
    }

    override fun setDisplayer(disp: IDisplayer): BaseDanmakuParser {
        delegate.setDisplayer(disp)
        return super.setDisplayer(disp)
    }

    override fun setTimer(timer: DanmakuTimer?): BaseDanmakuParser {
        delegate.setTimer(timer)
        return super.setTimer(timer)
    }

    override fun release() {
        delegate.release()
        super.release()
    }

    override fun parse(): IDanmakus {
        // 走公开的 getDanmakus()：protected parse() 不允许跨实例调用（同 ForceScrollParser 的说明）
        val parsed: IDanmakus = delegate.danmakus ?: return Danmakus()
        val filtered = Danmakus()
        val iterator = parsed.iterator()
        while (iterator.hasNext()) {
            val danmaku: BaseDanmaku = iterator.next() ?: continue
            // 解析层拿不到 weight，按 WEIGHT_UNKNOWN 传入 —— 等级过滤不在这一层生效
            if (!cloudFilter.shouldDrop(
                    danmaku.text,
                    danmaku.userHash,
                    DanmakuCloudFilterPolicy.WEIGHT_UNKNOWN
                )
            ) {
                filtered.addItem(danmaku)
            }
        }
        return filtered
    }
}

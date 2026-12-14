package com.RobinNotBad.BiliClient.model

/**
 * 社区小黑屋（封禁公示）的一条记录。
 *
 * 字段口径来自 bilibili-API 公开快照 `docs/blackroom/banlist.md`「获取封禁用户公示列表」一节：
 * `data` 数组里每个对象就是一条公示，列表与详情（`x/credit/blocked/info`）返回的是同一套字段。
 *
 * @property id 封禁公示 id，详情页靠它拉裁决正文；没有它这一条就没法点进去
 * @property uid 被封禁用户的 mid（公示里恒有值）
 * @property name 用户名（接口字段 `uname`）
 * @property face 头像 url
 * @property originTitle 来源标题（被处罚的那条评论 / 弹幕 / 稿件标题）
 * @property originUrl 来源 url
 * @property originType 来源类型：1 评论 / 2 弹幕 / 3 私信 / 4 标签 / 5 个人资料 / 6 投稿 / 8 专栏 / 10 动态 / 11 相簿
 * @property originTypeName 来源名
 * @property originContent 裁决正文（接口字段 `originContentModify`，是 HTML，展示前要转纯文本）
 * @property punishTitle 公示标题（一句话说清处罚事由）
 * @property punishTime 处罚时间，**秒级**时间戳
 * @property punishType 处理手段：2 封禁 / 3 永久封禁
 * @property punishTypeName 处理手段名
 * @property blockedDays 封禁天数；永久封禁为 0
 * @property blockedForever 是否永久封禁
 * @property reasonTypeName 封禁原因类型名称
 * @property ctime 创建时间，**秒级**时间戳
 * @property commentSum 该条公示的评论数
 */
data class BlockedUser(
    val id: Long = 0,
    val uid: Long = 0,
    val name: String = "",
    val face: String = "",
    val originTitle: String = "",
    val originUrl: String = "",
    val originType: Int = 0,
    val originTypeName: String = "",
    val originContent: String = "",
    val punishTitle: String = "",
    val punishTime: Long = 0,
    val punishType: Int = 0,
    val punishTypeName: String = "",
    val blockedDays: Int = 0,
    val blockedForever: Boolean = false,
    val reasonTypeName: String = "",
    val ctime: Long = 0,
    val commentSum: Int = 0
)

package com.RobinNotBad.BiliClient.util

/**
 * B 站 avid 与 bvid 的离线双向换算（纯函数，零 Android 依赖，可直接 JVM 单测）。
 *
 * 算法依据本仓库公开文档快照 `bilibili-API/docs/misc/bvid_desc.md` 的
 * 「§av->bv算法」与「§bv->av算法」两节实现。
 *
 * 用途：下载或刷新本地缓存的 SponsorBlock 片段标记时，缓存元数据（`.video_meta.json`）与
 * 下载任务表（`DownloadSection`）里只有 `aid` / `cid`，用纯算换出 `bvid` 可以省掉一次
 * 额外的稿件详情请求，避免在批量更新或下载多 P 时触发风控或增加延迟。
 */
object BvidCodec {

    private const val XOR_CODE = 23442827791579L
    private const val MASK_CODE = 2251799813685247L
    private const val MAX_AID = 1L shl 51
    private const val BASE = 58L
    private const val TABLE = "FcwAPNKTMug3GV5Lj7EJnHpWsx4tb8haYeviqBz6rkCy12mUSDQX9RdoZf"
    private const val BVID_LENGTH = 12

    /**
     * `aid` → `bvid`（形如 `BV1xxxxxxxxx`）。
     *
     * 非法 `aid`（<= 0 或超出 `2^51 - 1`）返回空串，绝不产出无效编号。
     */
    @JvmStatic
    fun av2bv(aid: Long): String {
        if (aid <= 0L || aid >= MAX_AID) return ""
        val bytes = charArrayOf('B', 'V', '1', '0', '0', '0', '0', '0', '0', '0', '0', '0')
        var bvIndex = bytes.size - 1
        var tmp = (MAX_AID or aid) xor XOR_CODE
        while (tmp > 0L && bvIndex >= 3) {
            bytes[bvIndex] = TABLE[(tmp % BASE).toInt()]
            tmp /= BASE
            bvIndex--
        }
        val t1 = bytes[3]
        bytes[3] = bytes[9]
        bytes[9] = t1
        val t2 = bytes[4]
        bytes[4] = bytes[7]
        bytes[7] = t2
        return String(bytes)
    }

    /**
     * `bvid` → `aid`。格式不合法（长度不对、非 `BV1` 开头或含码表外字符）返回 0。
     */
    @JvmStatic
    fun bv2av(bvid: String?): Long {
        if (bvid == null || bvid.length != BVID_LENGTH) return 0L
        if (!bvid.startsWith("BV1")) return 0L
        val chars = bvid.toCharArray()
        val t1 = chars[3]
        chars[3] = chars[9]
        chars[9] = t1
        val t2 = chars[4]
        chars[4] = chars[7]
        chars[7] = t2
        var tmp = 0L
        for (i in 3 until BVID_LENGTH) {
            val idx = TABLE.indexOf(chars[i])
            if (idx < 0) return 0L
            tmp = tmp * BASE + idx
        }
        return (tmp and MASK_CODE) xor XOR_CODE
    }
}

package com.RobinNotBad.BiliClient.util

/**
 * 发行版（Release）更新信息的纯解析逻辑（无 Android 依赖，可直接 JVM 单测）。
 *
 * Gitee 与 GitHub 的 Release JSON 在 `tag_name` / `body` / `assets[].name` /
 * `assets[].browser_download_url` 这几个字段上形状一致，所以两边共用一份解析。
 *
 * 版本号以 tag 为主，Release 说明末尾的元数据只用于 `forceUpdate` 和无法识别的 tag 兜底：
 * 1. tag 可解析时严格按 `docs/version-channels.md` 推算：`26.12.15` → `26121500`、
 *    `26.12.15.1` → `26121501`、`26.11.17-beta.1` → `26111711`、`26.11.08-exp.1` → `26110821`；
 * 2. 新通道方案（26.11.08）之前的旧 tag 仍按老口径 `YYMMDD × 10` 推算（`26.10.02` → `2610020`）；
 * 3. tag 完全无法解析时才采用 CI 写入的元数据
 *    `<!-- update: versionCode=26121501 versionName=26.12.15.1 forceUpdate=false -->`。
 *
 * 曾经出现过 Gitee 发行版说明把 `versionCode` / `versionName` 写反的事故；tag 是发行版的稳定标识，
 * 因此即使元数据合法但与 tag 不一致，也以 tag 推算结果为准，避免把新版本静默判成“没有更新”。
 */
object UpdateRelease {

    /** 一个发行版附件（只用得到名字与下载直链）。 */
    data class ReleaseAsset(val name: String, val url: String)

    /** 从发行版里解析出的版本信息。 */
    data class Meta(val versionCode: Int, val versionName: String?, val forceUpdate: Boolean)

    /** 与 CI 写入格式严格对应，见 `.github/workflows/build-release.yml` 的「计算发行 tag 与发布说明」。 */
    private val META_REGEX = Regex("<!--\\s*update:\\s*(.*?)\\s*-->")

    /** `YY.MM.DD` / `YY.MM.DD.N` / `YY.MM.DD-beta.N` / `YY.MM.DD-exp.N`。 */
    private val TAG_REGEX = Regex(
        "^(\\d{1,2})\\.(\\d{1,2})\\.(\\d{1,2})(?:\\.(\\d+))?(?:-(beta|exp)\\.(\\d+))?$"
    )

    /** 新三通道编码从 26.11.08 开始生效，此前是 `YYMMDD × 10` 的旧编码。 */
    private const val NEW_SCHEME_FROM_YYMMDD = 261108

    /**
     * 解析 Release 说明里的元数据；tag 可解析时版本号与版本名一律以 tag 为准。
     *
     * @param body Release 说明（可能为 null）
     * @param tag  发行 tag，如 `26.10.02`
     */
    fun parseMeta(body: String?, tag: String?): Meta {
        val tokens = HashMap<String, String>()
        val match = META_REGEX.find(body.orEmpty())
        if (match != null) {
            for (piece in match.groupValues[1].split(' ', '\t', '\n', '\r')) {
                val kv = piece.split('=', limit = 2)
                if (kv.size == 2 && kv[0].isNotBlank()) {
                    tokens[kv[0].trim()] = kv[1].trim()
                }
            }
        }

        val tagCode = deriveVersionCode(tag)
        val codeFromMeta = tokens["versionCode"]?.toIntOrNull()?.takeIf { it > 0 }
        val versionCode = if (tagCode > 0) tagCode else codeFromMeta ?: 0
        val versionName = if (tagCode > 0) {
            tag?.trim()
        } else {
            tokens["versionName"]?.takeIf { it.isNotBlank() } ?: tag
        }
        val forceUpdate = tokens["forceUpdate"]?.lowercase() == "true"
        return Meta(versionCode, versionName, forceUpdate)
    }

    /** 去掉元数据注释，得到干净的发布说明（给更新弹窗展示用）。 */
    fun stripMeta(body: String?): String = META_REGEX.replace(body.orEmpty(), "").trim()

    /**
     * 按 tag 推算 versionCode，口径见 `docs/version-channels.md` §2。
     *
     * - 新方案：`YYMMDD × 100 + 渠道码 × 10 + 当日序号`，stable 无后缀或 `.N`，beta / exp 为 `-beta.N` / `-exp.N`；
     * - 旧方案（26.11.08 之前）：`YYMMDD × 10`，沿用历史兜底口径；
     * - 允许前缀 `v`、允许省略前导零；格式不符、日期非法或序号越界时返回 0
     *   （调用方据此报错，而不是当成“没有更新”）。
     */
    fun deriveVersionCode(tag: String?): Int {
        val cleaned = tag.orEmpty().trim().removePrefix("v").removePrefix("V")
        val match = TAG_REGEX.matchEntire(cleaned) ?: return 0
        val year = match.groupValues[1].toIntOrNull() ?: return 0
        val month = match.groupValues[2].toIntOrNull() ?: return 0
        val day = match.groupValues[3].toIntOrNull() ?: return 0
        if (year !in 0..99 || month !in 1..12 || day !in 1..31) return 0
        val yymmdd = year * 10000 + month * 100 + day
        if (yymmdd < NEW_SCHEME_FROM_YYMMDD) return yymmdd * 10

        val stableSeqRaw = match.groupValues[4]
        val channel = match.groupValues[5]
        val channelSeqRaw = match.groupValues[6]
        // 同日重发序号（.N）和渠道后缀（-beta.N / -exp.N）不可能同时出现，同时出现说明 tag 不合法。
        if (stableSeqRaw.isNotEmpty() && channel.isNotEmpty()) return 0

        val base = yymmdd * 100
        if (channel.isEmpty()) {
            val stableSeq = if (stableSeqRaw.isEmpty()) 0 else stableSeqRaw.toIntOrNull() ?: return 0
            if (stableSeq !in 0..9) return 0
            return base + stableSeq
        }

        val channelCode = when (channel) {
            "beta" -> 1
            "exp" -> 2
            else -> return 0
        }
        val channelSeq = channelSeqRaw.toIntOrNull() ?: return 0
        if (channelSeq !in 1..9) return 0
        return base + channelCode * 10 + channelSeq
    }

    /**
     * 按设备 ABI 选要下载的 APK 直链。
     *
     * 发版产物是 `splits.abi` 打出来的分包 + universal：
     * `app-arm64-v8a-release.apk` / `app-armeabi-v7a-release.apk` / `app-x86-release.apk` /
     * `app-universal-release.apk`。按 [supportedAbis] 的**设备优先顺序**取第一个命中的分包，
     * 都没有再用 universal；**连 universal 都没有就返回 null**，让调用方去用另一个更新源
     * （Gitee 传不上去时可能只剩部分分包，那时必须回落到 GitHub，而不是随便抓一个包装上去）。
     *
     * 注意 Gitee 会往发行版里塞 `{tag}.zip` / `{tag}.tar.gz` 两个**源码归档**（不是我们上传的），
     * 所以这里一律按精确文件名匹配，绝不能用"第一个附件"这种写法。
     *
     * [namePrefix] 区分两个发行渠道（26.10.11 起）：普通版是 `app`（文件名保持历史写法，
     * **老客户端也认**），共存版是 `app-coexist`。共存版如果按普通版的名字取包，装的时候
     * `ApkVerifier` 会因包名不符拒绝——表现为"永远检查得到更新、永远装不上"。CI 侧对应
     * `.github/workflows/build-release.yml` 里的改名步骤。
     */
    fun pickApkUrl(
        assets: List<ReleaseAsset>,
        supportedAbis: List<String>,
        namePrefix: String = "app"
    ): String? {
        val byName = HashMap<String, String>()
        for (a in assets) byName[a.name] = a.url

        for (abi in supportedAbis) {
            val candidate = when (abi.lowercase()) {
                "arm64-v8a" -> "$namePrefix-arm64-v8a-release.apk"
                "armeabi-v7a", "armeabi" -> "$namePrefix-armeabi-v7a-release.apk"
                "x86", "x86_64" -> "$namePrefix-x86-release.apk"
                else -> null
            } ?: continue
            byName[candidate]?.let { return it }
        }
        return byName["$namePrefix-universal-release.apk"]
    }

    /** 当前渠道的 APK 文件名前缀（CI 产出的附件名要与它一致）。 */
    fun apkNamePrefix(coexist: Boolean): String = if (coexist) "app-coexist" else "app"
}

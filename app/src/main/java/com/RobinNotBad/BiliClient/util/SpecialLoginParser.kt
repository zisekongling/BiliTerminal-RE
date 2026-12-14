package com.RobinNotBad.BiliClient.util

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.Locale

/**
 * 「特殊登录」登录信息的纯解析 / 校验逻辑，与 UI 无关，便于 JVM 单测。
 *
 * 支持三类输入，都是为了「换设备搬登录态」这一个目的：
 *
 * 1. **单账号**（旧格式，继续兼容）：
 *    `{"cookies":"...","refresh_token":"...","access_key":"..."}`
 * 2. **多账号**（本机导出的全部账号）：
 *    `{"format":"rebili.accounts","version":1,"accounts":[{...},{...}]}`
 *    也接受裸数组 `[{...},{...}]`，方便用户手工增删。
 * 3. **直接粘贴的 Cookie**（不是 JSON）：整段请求头（`Cookie: ...`）、
 *    `SESSDATA=...; bili_jct=...` 串、URL 编码串（`a=1&b=2`）、Netscape cookies.txt 都认。
 *    这类输入没有 refresh_token，**只能用到自然过期**（见 [Result.Success.pastedOnly]）。
 *
 * 单条记录的校验规则（任一不满足即整体失败，宁可拒绝也不写半截登录态）：
 * 1. 必须带 `cookies` 且非空；
 * 2. `refresh_token` 与 `access_key` **至少要有一样**（只有 refresh_token 能续期；只有 access_key 也能直接用，
 *    30 天到期后需重新登录；两样都缺的账号过期就废了，不收）；
 * 3. `cookies` 里必须能解析出 `DedeUserID`（否则连登录的是谁都不知道）；
 * 4. 记录里若带 `mid`，必须与 `DedeUserID` 一致——两条粘串了、数组整体挪了一位，
 *    都靠这条拦住，不然就会把 A 的 Cookie 和 B 的 mid 拼成一个"混合账号"。
 *
 * 多账号会按 mid 去重：同一 mid 只保留**最后**一条（视作更新的那份）。重复条目留着不管，
 * 切号时可能拿到其中旧的一条，表现就是「切过去又掉登录」。
 */
object SpecialLoginParser {

    /** 多账号导出格式标识。导入时看到 `accounts` 字段就当多账号处理，不看这个值也能进。 */
    const val EXPORT_FORMAT = "rebili.accounts"

    /** 多账号导出格式版本号，当前只有 1。 */
    const val EXPORT_VERSION = 1

    sealed class Result {
        data class Success(
            val cookies: String,
            val refreshToken: String,
            /** 可选字段，缺失时为 null */
            val accessKey: String?,
            val mid: Long,
            /** 导出文件里带的昵称，可能为空 */
            val name: String = "",
            /** 导出文件里头像地址，可能为空 */
            val avatar: String = "",
            /**
             * 这条记录是从「直接粘贴的 Cookie」解析出来的：没有续期凭证，
             * 只能用到 SESSDATA 自然过期。UI 要据此换一句提示，别让用户以为它和扫码登录一样能续。
             */
            val pastedOnly: Boolean = false,
        ) : Result()

        data class Failure(val message: String) : Result()
    }

    /** [parseAny] 的结果：单账号、多账号、失败三种。 */
    sealed class ParseResult {
        data class Single(val account: Result.Success) : ParseResult()

        /** [deduped] 是被合并掉的重复条目数量，用于给用户一句真实的提示。 */
        data class Batch(val accounts: List<Result.Success>, val deduped: Int) : ParseResult()

        data class Failure(val message: String) : ParseResult()
    }

    /**
     * 只按「单账号」解析。多账号数据在这里会失败（没有 cookies 字段），
     * 需要两种都认时用 [parseAny]。
     */
    fun parse(raw: String?): Result {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return Result.Failure(UiText.of("没有读取到登录信息，剪贴板是空的"))

        val json = try {
            JSONObject(text)
        } catch (e: JSONException) {
            // 不是 JSON 不等于「输入有误」：用户最常见的动作是从浏览器直接复制整段 Cookie，
            // 那本来就不是 JSON。这里交给 Cookie 文本解析器再试一次，失败时由它给出具体缺什么。
            return parseCookieText(text)
        }

        return parseObject(json, "登录信息")
    }

    /**
     * 统一入口：单账号 / 多账号 / 裸数组三种输入都认。
     *
     * 判断顺序有意固定：先看是不是裸数组，再看有没有 `accounts` 字段，最后才当单账号——
     * 导出的多账号 JSON 里没有 `cookies` 字段，按单账号解析必然失败，顺序弄反就等于不支持批量导入。
     */
    fun parseAny(raw: String?): ParseResult {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return ParseResult.Failure(UiText.of("没有读取到登录信息，剪贴板是空的"))

        if (text.startsWith("[")) {
            val array = try {
                JSONArray(text)
            } catch (e: JSONException) {
                return toParseResult(parseCookieText(text))
            }
            return parseAccounts(array)
        }

        val json = try {
            JSONObject(text)
        } catch (e: JSONException) {
            // 与 [parse] 同理：粘一整段 Cookie 是正常用法，按 Cookie 文本再解析一次。
            return toParseResult(parseCookieText(text))
        }

        if (json.has("accounts")) {
            val array = json.optJSONArray("accounts")
                ?: return ParseResult.Failure(UiText.of("多账号登录信息里的 accounts 字段不是数组"))
            return parseAccounts(array)
        }

        return when (val single = parseObject(json, "登录信息")) {
            is Result.Success -> ParseResult.Single(single)
            is Result.Failure -> ParseResult.Failure(single.message)
        }
    }

    private fun parseAccounts(array: JSONArray): ParseResult {
        if (array.length() == 0) return ParseResult.Failure(UiText.of("多账号登录信息里没有任何账号"))

        // LinkedHashMap 保留导出顺序，同时也天然完成按 mid 去重
        val byMid = LinkedHashMap<Long, Result.Success>()
        var deduped = 0
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i)
                ?: return ParseResult.Failure(UiText.of("第 ${i + 1} 个账号不是 JSON 对象"))
            when (val parsed = parseObject(item, "第 ${i + 1} 个账号")) {
                is Result.Failure -> return ParseResult.Failure(parsed.message)
                is Result.Success -> if (byMid.put(parsed.mid, parsed) != null) deduped++
            }
        }
        if (byMid.isEmpty()) return ParseResult.Failure(UiText.of("多账号登录信息里没有任何可用的账号"))
        return ParseResult.Batch(byMid.values.toList(), deduped)
    }

    /**
     * 取字符串字段，「缺失」和「JSON null」都归一成空串。
     *
     * org.json 的 optString 对 JSON null 会返回**字符串 "null"**，直接当值用就会把字面量
     * "null" 存成 Cookie / refresh_token——看起来有值，实际每次请求都鉴权失败，还很难查。
     */
    private fun JSONObject.stringOrEmpty(key: String): String {
        if (!has(key) || isNull(key)) return ""
        val value = optString(key, "").trim()
        return if (value == "null") "" else value
    }

    /**
     * 校验单条记录。[where] 只用于拼错误提示（"登录信息"/"第 2 个账号"）。
     */
    private fun parseObject(json: JSONObject, where: String): Result {
        if (!json.has("cookies")) return Result.Failure(UiText.of(where + "缺少 cookies 字段"))
        val cookies = json.stringOrEmpty("cookies")
        if (cookies.isEmpty()) return Result.Failure(UiText.of(where + "的 cookies 是空的"))

        val refreshToken = json.stringOrEmpty("refresh_token")
        // JSON null 在部分 org.json 版本里 optString 会给出字符串 "null"，必须显式排除，
        // 否则会把 "null" 当成 access_key 存进去，请求全部鉴权失败
        val accessKey = json.stringOrEmpty("access_key").ifEmpty { null }
        // 续期凭证至少要有一样：只有 refresh_token 能续（Web 扫码 / 账密 / 短信登录），
        // 只有 access_key 也能用（App 端 token，30 天内直接可用、到期需重新登录）。
        // 两样都缺就没法在 Cookie 过期后自救，导入进来只是一个「几天后必掉」的账号。
        if (refreshToken.isEmpty() && accessKey == null) {
            return Result.Failure(UiText.of(where + "既没有 refresh_token 也没有 access_key，过期后无法续期"))
        }

        val mid = NetWorkUtil.getInfoFromCookie("DedeUserID", cookies).toLongOrNull()
            ?: return Result.Failure(UiText.of(where + "的 Cookie 中缺少用户 ID（DedeUserID），请检查复制的内容是否完整"))

        if (json.has("mid")) {
            val declared = json.optLong("mid", -1L)
            if (declared != mid) {
                return Result.Failure(UiText.of(where + "的 mid 与 Cookie 里的用户 ID 不一致，数据可能串行了"))
            }
        }

        return Result.Success(
            cookies = cookies,
            refreshToken = refreshToken,
            accessKey = accessKey,
            mid = mid,
            name = json.stringOrEmpty("name"),
            avatar = json.stringOrEmpty("avatar"),
        )
    }

    // ==================== 非 JSON 输入：直接粘贴的 Cookie ====================
    //
    // 用户手上有的东西通常不是本机导出的 JSON，而是从浏览器里复制的一整段 Cookie：
    // 可能是「开发者工具 → 请求头」里的 `Cookie: ...`，可能是 `a=1; b=2`，
    // 可能是 URL 里的 `a=1&b=2`，也可能是 curl 用的 cookies.txt。这几种都不该被判成
    // 「不是合法的 JSON」再让用户自己想办法。下面这条分支把它们统一折成一份 Cookie 串。

    /**
     * 认得的 Cookie 键：小写键 → 规范写法。
     *
     * 用白名单而不是「见到 `a=b` 就收」：粘贴内容里混着大量噪声——请求头里的
     * `path` / `domain` / `expires` / `HttpOnly`、curl 命令里的 `-H` / `--compressed`、
     * 以及 `Referer: https://...` 这种值里带冒号的头。照单全收会把它们塞进 Cookie 串，
     * 轻则请求变脏，重则把某个同名键覆盖成垃圾值。
     */
    private val COOKIE_KEY_CANON: Map<String, String> = listOf(
        "SESSDATA", "bili_jct", "DedeUserID", "DedeUserID__ckMd5", "sid",
        "buvid3", "buvid4", "bili_ticket", "bili_ticket_expires", "buvid_fp", "buvid_fp_plain",
        "rpd", "b_nut", "b_lsid", "_uuid", "CURRENT_FNVAL", "CURRENT_QUALITY",
        "fingerprint", "fingerprint3", "home_fee", "header_style", "theme_style",
        "i-wanna-go-back", "i-wanna-go-feeds", "enable_web_push", "LIVE_BUVID", "PVID",
        "bsource", "share_source", "share_medium", "share_session_id", "bsp_il",
        "isGhost", "os", "platform", "msource",
    ).associateBy { it.lowercase(Locale.ROOT) }

    /** 输出顺序：登录必需的四个键排最前，其余按粘贴顺序接在后面。 */
    private val COOKIE_KEY_ORDER = listOf("SESSDATA", "bili_jct", "DedeUserID", "DedeUserID__ckMd5")

    /**
     * 「键 = 值」的宽容匹配。
     *
     * - 键：字母或下划线开头，中间允许点与横线（`bili_ticket_expires`、`i-wanna-go-back`）；
     * - 分隔：`=` 或 `:`（含中文全角冒号），两侧允许空白——浏览器复制出来的常是 `SESSDATA: xxx`；
     * - 值：双引号 / 单引号包裹的整段，或到下一个分隔符为止。
     *
     * 值里**不能**吃掉 `; & ,` 与空白、中文标点：少了这些边界，`a=1&b=2` 会整串并成一个值，
     * `SESSDATA=abc; bili_jct=x` 也一样。`=` 本身不在排除集里，所以带 `=` 填充的 base64 值能整段留住。
     */
    private val KV_REGEX = Regex(
        // 键本身也要进捕获组：下面按 groupValues[1]=键、[2..4]=三种值形态取值，
        // 少了这一层括号，取到的第 1 组就是「值」，键永远对不上白名单。
        "([_A-Za-z][A-Za-z0-9_.\\-]{0,48})\\s*[=:：]\\s*(?:\"([^\"]*)\"|'([^']*)'|([^;,\\s&，；。、]+))"
    )

    /** 请求头标签（`Cookie: a=1; b=2` / `Set-Cookie: ...`）：先摘掉，免得把 Cookie 键当成标签的值。 */
    private val HEADER_LABEL_REGEX = Regex("(?i)\\b(?:set-cookie|cookie)\\s*[：:]\\s*")

    private fun toParseResult(result: Result): ParseResult = when (result) {
        is Result.Success -> ParseResult.Single(result)
        is Result.Failure -> ParseResult.Failure(result.message)
    }

    /**
     * 把一段 Cookie 文本折成单条登录记录。
     *
     * 判据只有两条：**SESSDATA**（登录态本体）与 **DedeUserID**（这份 Cookie 属于谁）。
     * `bili_jct` 缺失不拦——它可以从 Cookie 串里取、也可以由 B 站响应重新下发，
     * 拦下来只会让「只复制了半段」的用户连登录都进不去。
     */
    private fun parseCookieText(text: String): Result {
        val found = extractCookies(text)
        if (found.isEmpty()) {
            return Result.Failure(UiText.of("没有从这段内容里识别出 Cookie，请确认复制的是完整的 Cookie 或请求头"))
        }
        if (found["SESSDATA"].isNullOrEmpty()) {
            return Result.Failure(UiText.of("这段内容里没有 SESSDATA，无法确认登录态"))
        }
        val midRaw = found["DedeUserID"].orEmpty()
        if (midRaw.isEmpty()) {
            return Result.Failure(UiText.of("这段内容里没有 DedeUserID，无法确认是哪个账号"))
        }
        val mid = midRaw.toLongOrNull()
            ?: return Result.Failure(UiText.of("这段内容里的 DedeUserID 不是有效的用户 ID，无法确认是哪个账号"))
        if (mid <= 0L) {
            return Result.Failure(UiText.of("这段内容里的 DedeUserID 不是有效的用户 ID，无法确认是哪个账号"))
        }
        return Result.Success(
            cookies = joinCookies(found),
            refreshToken = "",
            accessKey = null,
            mid = mid,
            pastedOnly = true,
        )
    }

    /** 从任意文本里抠出「规范键 → 值」；白名单外的键、空值一律丢弃。 */
    private fun extractCookies(text: String): LinkedHashMap<String, String> {
        val found = LinkedHashMap<String, String>()

        fun put(rawName: String, rawValue: String) {
            val canonical = COOKIE_KEY_CANON[rawName.trim().lowercase(Locale.ROOT)] ?: return
            val value = rawValue.trim().trim('"', '\'', ' ', ';', ',', '，', '。', '；', '、', '）', ')')
            if (value.isEmpty()) return
            found[canonical] = value
        }

        // Netscape cookies.txt：域名、是否含子域、路径、是否只走 https、过期时间、键、值，制表符分隔。
        // 这种文件的每一行都没有 `=` 或 `:`，键值正则匹配不到，所以先按列取一遍。
        for (line in text.lineSequence()) {
            if (line.isBlank() || line.startsWith("#")) continue
            val fields = line.split('\t')
            if (fields.size < 7) continue
            put(fields[5], fields[6])
        }

        // 整段请求头 / `a=1; b=2` / `a=1&b=2` 都走这一条正则。
        for (match in KV_REGEX.findAll(HEADER_LABEL_REGEX.replace(text, " "))) {
            val value = match.groupValues[2]
                .ifEmpty { match.groupValues[3] }
                .ifEmpty { match.groupValues[4] }
            put(match.groupValues[1], value)
        }
        return found
    }

    /** 拼回 Cookie 请求头格式：`键=值; 键=值`。 */
    private fun joinCookies(found: Map<String, String>): String {
        val sb = StringBuilder()
        for (key in COOKIE_KEY_ORDER) {
            val value = found[key] ?: continue
            if (sb.isNotEmpty()) sb.append("; ")
            sb.append(key).append('=').append(value)
        }
        for ((key, value) in found) {
            if (COOKIE_KEY_ORDER.contains(key)) continue
            if (sb.isNotEmpty()) sb.append("; ")
            sb.append(key).append('=').append(value)
        }
        return sb.toString()
    }
}

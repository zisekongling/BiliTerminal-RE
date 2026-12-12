package com.RobinNotBad.BiliClient.api;

import android.util.Log;

import com.RobinNotBad.BiliClient.R;

import com.RobinNotBad.BiliClient.BiliTerminal;

//关注api
//2023-08-27

import com.RobinNotBad.BiliClient.model.FollowTag;
import com.RobinNotBad.BiliClient.model.UserInfo;
import com.RobinNotBad.BiliClient.util.NetWorkUtil;
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;


public class FollowApi {

    // ==================== 互关标记（批次 1，社交与信息） ====================

    /**
     * 纯函数：列表主体是不是当前登录的账号。
     *
     * <p>「互关」只有在对**自己的**关注/粉丝/分组列表里才等价于「他和我互相关注」；
     * 看别人的列表时，`attribute == 6` 表达的是「那个人与这一条互关」，对当前用户没有意义。
     */
    public static boolean isSelfList(long listOwnerMid, long currentMid) {
        return listOwnerMid > 0 && currentMid > 0 && listOwnerMid == currentMid;
    }

    /**
     * 纯函数：这一条是否该标「互关」。
     *
     * <p>B 站 `x/relation/*` 列表项的 `attribute`：1 已关注 / 2 被关注 / 6 互相关注。
     * 必须同时满足「自己的列表」与「attribute == 6」两个条件，缺一不可。
     */
    public static boolean isMutualFollow(boolean selfList, int attribute) {
        return selfList && attribute == 6;
    }

    /**
     * 纯函数：这一条是否该标「特别关注」。
     *
     * <p>B 站 `x/relation/*` 列表项的 `special`：1 表示「**列表主体**特别关注了这一条」。
     * 与互关同一口径：只有查看自己的关注/粉丝列表时才等价于「我特别关注了 TA」；
     * 看别人的列表时它表示「那个人特别关注了 TA」，对当前用户没有意义，不能标。
     *
     * <p>注意别把 `attribute` 的 128 当成特别关注——那是「已拉黑」（见 bilibili-API
     * `docs/user/relation.md` §关系列表对象），特别关注只看 `special` 字段。
     */
    public static boolean isSpecialFollow(boolean selfList, int special) {
        return selfList && special == 1;
    }

    /**
     * 纯函数：`attribute` 是否表示「**我**关注了 TA」。
     *
     * <p>口径见 bilibili-API 公开快照 `docs/user/relation.md` §关系列表对象：
     * `0` 未关注、`2` 已关注、`6` 已互粉、`128` 已拉黑（拉黑会同时解除关注）。
     * 所以只有 2 / 6 算「我已关注」，128 也要落到 false——粉丝列表里那些「关注了我、
     * 我还没回关」的人正是 `0`，靠这一条才分得清谁该显示「回关」。
     */
    public static boolean isFollowingAttribute(int attribute) {
        return attribute == 2 || attribute == 6;
    }

    /** 当前登录账号的 mid（未登录为 0）。抽出来只为让上面的纯函数不碰 SharedPreferences。 */
    private static long currentLoginMid() {
        return SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0);
    }

    /**
     * 关注 / 粉丝明细每页条数（`ps`）。
     *
     * <p>两个列表接口都用它；「新增粉丝」的本地统计也要靠它判断「这一页是不是满的」——
     * 不满就说明已经到底，不用再翻下一页。
     */
    public static final int RELATION_PAGE_SIZE = 20;

    public static int getFollowingList(long mid, int page, List<UserInfo> userList) throws IOException, JSONException {
        String url = "https://api.bilibili.com/x/relation/followings?vmid=" + mid + "&pn=" + page + "&ps=" + RELATION_PAGE_SIZE + "&order=desc&order_type=attention";
        JSONObject callback = NetWorkUtil.getJson(url);
        if (callback.optInt("code", -1) != 0)
            throw new JSONException(callback.optInt("code", -1) + "：" + callback.optString("message", "未知API错误"));
        JSONObject data = callback.getJSONObject("data");
        JSONArray list = data.getJSONArray("list");
        if (list.length() == 0) return 1;
        appendRelationUsers(list, isSelfList(mid, currentLoginMid()), userList);
        return 0;
    }

    public static int getFollowerList(long mid, int page, List<UserInfo> userList) throws IOException, JSONException {
        String url = "https://api.bilibili.com/x/relation/followers?vmid=" + mid + "&pn=" + page + "&ps=" + RELATION_PAGE_SIZE + "&order=desc&order_type=attention";
        JSONObject callback = NetWorkUtil.getJson(url);
        if (callback.optInt("code", -1) != 0)
            throw new JSONException(callback.optInt("code", -1) + "：" + callback.optString("message", "未知API错误"));
        JSONObject data = callback.getJSONObject("data");
        JSONArray list = data.getJSONArray("list");
        if (list.length() == 0) return 1;
        appendRelationUsers(list, isSelfList(mid, currentLoginMid()), userList);
        return 0;
    }

    /**
     * 查询自己的黑名单明细（`GET x/relation/blacks`，26.12.12 新增）。
     *
     * <p>参数与关注 / 粉丝明细同一套（`pn` 从 1 开始、`ps` 上限 50），返回的 `list`
     * 也是同一个「关系列表对象」，所以解析直接复用 [appendRelationUsers]。
     * 黑名单里每个人 `attribute` 恒为 128，因此 `followed` 恒为 false、两枚徽章都不会亮。
     *
     * <p>接口出处：bilibili-API 公开快照 `docs/user/relation.md`「查询黑名单明细」一节。
     *
     * @return 0 还有下一页；1 已经到底（空列表，或这一页不满一页）
     */
    public static int getBlackList(int page, List<UserInfo> userList) throws IOException, JSONException {
        String url = "https://api.bilibili.com/x/relation/blacks?pn=" + page + "&ps=" + RELATION_PAGE_SIZE;
        JSONObject callback = NetWorkUtil.getJson(url);
        int code = callback.optInt("code", -1);
        if (code != 0)
            throw new JSONException(code + "：" + callback.optString("message", "未知API错误"));
        JSONObject data = callback.optJSONObject("data");
        JSONArray list = data == null ? null : data.optJSONArray("list");
        if (list == null || list.length() == 0) return 1;
        // 「这一页不满」也算到底：服务端不保证有 has_more，靠条数判断最稳
        int added = appendRelationUsers(list, true, userList);
        return added == 0 || list.length() < RELATION_PAGE_SIZE ? 1 : 0;
    }

    /**
     * 把 `x/relation/followings` / `x/relation/followers` / `x/relation/followings/search`
     * 三处共用的 `list` 数组解析进 {@code userList}。
     *
     * <p>抽出来只为**一份口径**：`attribute`（1 已关注 / 2 被关注 / 6 互关）与 `special`
     * （特别关注）这两个判定，三个接口完全一致；26.12.05 加关注搜索时发现原本两份代码是逐字抄的，
     * 于是合并成一份，避免以后只改一处、列表与搜索结果徽章对不上。
     *
     * <p>**纯解析**：不联网、不读写存档——{@code selfList}（列表主体是不是当前登录账号）
     * 由调用方算好传进来，所以 JVM 单测可以直接喂 JSON（见 `FollowApiSearchTest`）。
     *
     * @return 实际加入的条数
     */
    public static int appendRelationUsers(JSONArray list, boolean selfList, List<UserInfo> userList) {
        if (list == null || userList == null) return 0;
        int added = 0;
        for (int i = 0; i < list.length(); i++) {
            JSONObject userInfo = list.optJSONObject(i);
            if (userInfo == null) continue;
            long uid = userInfo.optLong("mid", 0);
            // mid 是这几个接口唯一的硬字段：没有它就点不进主页，跳过而不是塞一行 -1 占位
            if (uid <= 0) continue;
            int attribute = userInfo.optInt("attribute", 0);
            UserInfo user = new UserInfo(uid,
                    userInfo.optString("uname", ""),
                    userInfo.optString("face", ""),
                    userInfo.optString("sign", ""),
                    0, 0, 0, isFollowingAttribute(attribute), "", 0, "",
                    userInfo.optLong("mtime", 0), 0);
            user.mutualFollow = isMutualFollow(selfList, attribute);
            user.specialFollow = isSpecialFollow(selfList, userInfo.optInt("special", 0));
            userList.add(user);
            added++;
        }
        return added;
    }

    // ==================== 关注列表搜索（26.12.05，服务端 keyword） ====================

    /**
     * 服务端「搜索关注明细」接口最多能翻几页。
     *
     * <p>`pn > 5` 直接回 `22007 访问超过 5 页`（bilibili-API 公开快照
     * `docs/user/relation.md` 的「搜索关注明细」一节，根对象表里写明），与关注总数无关。
     */
    public static final int SEARCH_MAX_PAGES = 5;

    /** 「搜索已经翻到头」的错误码：服务端对 `pn > 5` 的回包 */
    public static final int SEARCH_END_CODE = 22007;

    /**
     * 搜索每页条数。
     *
     * <p>接口默认也是 50，这里显式写出来只是因为**翻页上限按「页」算而不是按「条」算**：
     * 每页 20 条的话 5 页只够 100 人，搜「小明」这种常见词很容易凑满 100 人从而漏人；
     * 5 × 50 = 250 人在小屏上一屏屏翻也翻不完，同时少发几次请求。
     */
    public static final int SEARCH_PAGE_SIZE = 50;

    /** 搜索结果最多能看到多少人（页数上限 × 每页条数），用于给用户的提示文案 */
    public static int searchMaxItems() {
        return SEARCH_MAX_PAGES * SEARCH_PAGE_SIZE;
    }

    /** 纯函数：这一页还能不能请求（服务端只接受 pn 1~{@link #SEARCH_MAX_PAGES}） */
    public static boolean isSearchPageAvailable(int page) {
        return page >= 1 && page <= SEARCH_MAX_PAGES;
    }

    /**
     * 纯函数：异常消息（形如 `"22007：访问超过 5 页"`）是不是「已经翻到头」。
     *
     * <p>本地已经用 {@link #SEARCH_MAX_PAGES} 掐过一次，这里兜住服务端口径与本地不一致的情况：
     * 那种时候该当「没有更多了」收尾，而不是弹一句「加载失败」骗用户反复重试。
     */
    public static boolean isSearchEndError(String message) {
        return message != null && message.startsWith(String.valueOf(SEARCH_END_CODE));
    }

    /**
     * 组装搜索关注明细的 URL（纯函数，便于 JVM 单测钉住参数名与编码）。
     *
     * <p>参数名以 bilibili-API 公开快照 `docs/user/relation.md`「搜索关注明细」一节为准：
     * `vmid` / `name` / `ps` / `pn`——关键词参数叫 **`name`**，不是 `keyword`。
     *
     * <p>关键词走 {@link UserInfoApi#encodeKeyword} 而不是裸 `URLEncoder`：后者是表单编码，
     * 空格编成 `+`，而这个接口按 query 解释时 `+` 会被当成字面加号，搜「阿 神」会搜不到；
     * 那个函数同时把 `~ ! ' ( )` 还原成 encodeURIComponent 口径。
     */
    public static String buildFollowSearchUrl(long mid, String keyword, int page) throws IOException {
        return "https://api.bilibili.com/x/relation/followings/search"
                + "?vmid=" + mid
                + "&name=" + UserInfoApi.encodeKeyword(keyword == null ? "" : keyword.trim())
                + "&pn=" + page
                + "&ps=" + SEARCH_PAGE_SIZE;
    }

    /**
     * 按昵称关键词搜索某人的关注列表。
     *
     * <p>与 {@link #getFollowingList} 的差别只在「带不带关键词」：同一个 `list` 结构、同一套
     * 互关 / 特别关注判定（都走 {@link #appendRelationUsers}），所以搜索结果里照样带徽章；
     * 翻页方式也一样（页码递增，回 1 表示到底）。
     *
     * @param page 页码，1 起；服务端只接受 1~{@link #SEARCH_MAX_PAGES}
     * @return 0 表示这页拿到了（列表可能为空）；1 表示这页没有结果、已经到底
     */
    public static int searchFollowings(long mid, String keyword, int page, List<UserInfo> userList) throws IOException, JSONException {
        JSONObject callback = NetWorkUtil.getJson(buildFollowSearchUrl(mid, keyword, page));
        int code = callback.optInt("code", -1);
        if (code != 0)
            throw new JSONException(code + "：" + callback.optString("message", "未知API错误"));
        JSONObject data = callback.optJSONObject("data");
        JSONArray list = data == null ? null : data.optJSONArray("list");
        if (list == null || list.length() == 0) return 1;
        appendRelationUsers(list, isSelfList(mid, currentLoginMid()), userList);
        return 0;
    }

    public static List<FollowTag> getFollowTags() throws IOException, JSONException {
        String url = "https://api.bilibili.com/x/relation/tags";
        JSONObject callback = NetWorkUtil.getJson(url);
        if (callback.optInt("code", -1) != 0)
            throw new JSONException(callback.optInt("code", -1) + "：" + callback.optString("message", "未知API错误"));
        JSONArray data = callback.getJSONArray("data");
        List<FollowTag> tagList = new ArrayList<>();
        for (int i = 0; i < data.length(); i++) {
            JSONObject tag = data.getJSONObject(i);
            int tagid = tag.getInt("tagid");
            String name = tag.getString("name");
            int count = tag.getInt("count");
            tagList.add(new FollowTag(tagid, name, count));
        }
        return tagList;
    }

    public static int getFollowTagUsers(int tagid, int page, List<UserInfo> userList) throws IOException, JSONException {
        String url = "https://api.bilibili.com/x/relation/tag?tagid=" + tagid + "&pn=" + page + "&ps=20";
        JSONObject callback = NetWorkUtil.getJson(url);
        if (callback.optInt("code", -1) != 0)
            throw new JSONException(callback.optInt("code", -1) + "：" + callback.optString("message", "未知API错误"));
        JSONArray data = callback.getJSONArray("data");
        if (data.length() == 0) return 1;
        else {
            List<UserInfo> pageUsers = new ArrayList<>();
            for (int i = 0; i < data.length(); i++) {
                JSONObject userInfo = data.getJSONObject(i);
                String name = userInfo.getString("uname");
                long uid = userInfo.getLong("mid");
                String avatar = userInfo.getString("face");
                String sign = userInfo.getString("sign");
                UserInfo user = new UserInfo(uid, name, avatar, sign, 0, 0, 0, true, "", 0, "", 0);
                // 分组明细接口的 attribute **恒为 0**（bilibili-API docs/user/relation.md 已注明），
                // special 同样恒为 0，所以这个接口问不出「谁和我互关」——当场按 attribute 判
                // 会让分组视图永远不亮徽章。互关统一在下面用批量关系接口补（26.11.08 修）。
                pageUsers.add(user);
            }
            userList.addAll(pageUsers);
            fillMutualFollow(pageUsers);
            return 0;
        }
    }

    // ==================== 分组视图的互关标记（26.11.08） ====================

    /** 批量关系接口一次带多少个 mid（一页 20，留余量；接口本身对成员数量无限制） */
    public static final int RELATION_BATCH_SIZE = 50;

    /**
     * 用批量关系接口给一批用户补「互关」标记。
     *
     * <p>`GET /x/relation/tag`（分组明细）返回的 `attribute` 恒为 0，所以分组视图里
     * 「谁和我互关」只能回来问 `GET /x/relation/relations?fids=`（[关系列表对象] 之外的
     * 那一份「批量查询用户与自己关系」）。一页 20 个 mid 一次请求解决。
     *
     * <p>**接口失败只是这批不标徽章，不抛异常**：徽章是装饰信息，不该让多出来的一个请求
     * 把整个分组页打挂（分组页的主内容——成员列表——已经拿到了）。
     *
     * <p>只补 {@link UserInfo#mutualFollow}，不碰 {@link UserInfo#specialFollow}：
     * 「特别关注」本身就是一个系统分组（tagid = -10），分组视图里再给每个成员标一遍是重复。
     */
    public static void fillMutualFollow(List<UserInfo> users) {
        if (users == null || users.isEmpty()) return;
        for (int from = 0; from < users.size(); from += RELATION_BATCH_SIZE) {
            List<UserInfo> chunk = users.subList(from, Math.min(from + RELATION_BATCH_SIZE, users.size()));
            try {
                JSONObject callback = NetWorkUtil.getJson(relationBatchUrl(chunk));
                if (callback.optInt("code", -1) != 0) continue;
                applyRelationAttributes(chunk, callback.optJSONObject("data"));
            } catch (Exception e) {
                Log.w("FollowApi", "批量查询互关状态失败，本次分组不显示互关徽章", e);
            }
        }
    }

    /**
     * 组装批量关系查询的 URL（纯函数，便于单测钉住 `fids` 的逗号拼法）。
     *
     * <p>跳过 mid <= 0 的项：占位行（如本地构造的 -1）不该被拼进请求。
     */
    public static String relationBatchUrl(List<UserInfo> users) {
        List<Long> fids = new ArrayList<>();
        if (users != null) {
            for (UserInfo user : users) {
                if (user != null && user.mid > 0) fids.add(user.mid);
            }
        }
        return "https://api.bilibili.com/x/relation/relations?fids=" + joinMids(fids);
    }

    /**
     * 把批量关系接口的 `data`（`{用户 mid: 关系属性对象}`）写进用户列表（纯函数，便于 JVM 单测）。
     *
     * <p>单看 `data` 里没有的那一条，一律保持 `mutualFollow = false`：批量接口不回它，
     * 说明它不在「我关注的人」里，本来也不可能是互关。
     *
     * @return 实际命中（拿到 attribute 并写过）的条数
     */
    public static int applyRelationAttributes(List<UserInfo> users, JSONObject data) {
        if (users == null || users.isEmpty() || data == null) return 0;

        Map<Long, Integer> attributes = new HashMap<>();
        Iterator<String> keys = data.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            JSONObject relation = data.optJSONObject(key);
            if (relation == null) continue;
            try {
                attributes.put(Long.parseLong(key), relation.optInt("attribute", 0));
            } catch (NumberFormatException ignored) {
                // 键不是 mid（理论上不会发生）：跳过而不是让整个徽章功能失效
            }
        }

        int applied = 0;
        for (UserInfo user : users) {
            if (user == null) continue;
            Integer attribute = attributes.get(user.mid);
            if (attribute == null) continue;
            // 分组明细只能查自己的分组（接口没有 vmid 参数），所以列表主体恒为当前账号
            user.mutualFollow = isMutualFollow(true, attribute);
            applied++;
        }
        return applied;
    }

    // ==================== 分组增删改（26.10.04 批次 7 的 C21） ====================

    /** 分组名最长 16 字符（服务端限制，超了会回 22103） */
    public static final int TAG_NAME_MAX_LENGTH = 16;

    /**
     * 分组名的本地预校验（不联网）。
     *
     * @return 空串表示通过，否则是要展示给用户的中文提示
     */
    public static String checkTagName(String name) {
        if (name == null) return "分组名不能为空";
        String trimmed = name.trim();
        if (trimmed.isEmpty()) return "分组名不能为空";
        if (trimmed.length() > TAG_NAME_MAX_LENGTH) return "分组名最多 " + TAG_NAME_MAX_LENGTH + " 个字";
        return "";
    }

    /**
     * 创建关注分组。
     *
     * @return 服务端 code（0 成功）
     */
    public static int createFollowTag(String name) throws IOException, JSONException {
        NetWorkUtil.FormData formData = new NetWorkUtil.FormData()
                .put("tag", name == null ? "" : name.trim())
                .put("csrf", NetWorkUtil.currentCsrf());
        return postTag("https://api.bilibili.com/x/relation/tag/create", formData);
    }

    /**
     * 重命名关注分组。
     *
     * @return 服务端 code（0 成功）
     */
    public static int renameFollowTag(int tagid, String name) throws IOException, JSONException {
        NetWorkUtil.FormData formData = new NetWorkUtil.FormData()
                .put("tagid", tagid)
                .put("name", name == null ? "" : name.trim())
                .put("csrf", NetWorkUtil.currentCsrf());
        return postTag("https://api.bilibili.com/x/relation/tag/update", formData);
    }

    /**
     * 删除关注分组（分组里的关注不会被取关，只是回到默认分组）。
     *
     * @return 服务端 code（0 成功）
     */
    public static int deleteFollowTag(int tagid) throws IOException, JSONException {
        NetWorkUtil.FormData formData = new NetWorkUtil.FormData()
                .put("tagid", tagid)
                .put("csrf", NetWorkUtil.currentCsrf());
        return postTag("https://api.bilibili.com/x/relation/tag/del", formData);
    }

    /**
     * 把关注的人从一个分组移动到另一个分组（26.10.04 批次 7 的 C22）。
     *
     * 对应 `POST https://api.bilibili.com/x/relation/tags/moveUsers`，
     * 参数 `beforeTagids`（原分组 id）/ `afterTagids`（新分组 id）/ `fids`（用户 mid 列表，逗号分隔）。
     *
     * 注意：这里是**移动**，不是取关，也不是「复制到多个分组」（那是 tags/addUsers）。
     * 想把人移出分组而不取关，就把 [afterTagid] 传 0（默认分组）。
     *
     * @param beforeTagid 原分组 id（当前所在分组）
     * @param afterTagid  新分组 id；0 表示默认分组
     * @param fids        待移动的用户 mid 列表
     * @return 服务端 code（0 成功）
     */
    public static int moveFollowTagUsers(int beforeTagid, int afterTagid, List<Long> fids) throws IOException, JSONException {
        if (fids == null || fids.isEmpty()) return -400;
        NetWorkUtil.FormData formData = new NetWorkUtil.FormData();
        for (Map.Entry<String, String> entry : moveUsersFields(beforeTagid, afterTagid, fids, NetWorkUtil.currentCsrf()).entrySet()) {
            formData.put(entry.getKey(), entry.getValue());
        }
        return postTag("https://api.bilibili.com/x/relation/tags/moveUsers", formData);
    }

    /**
     * 组装 `tags/moveUsers` 的请求字段（纯函数，便于 JVM 单测）。
     *
     * 抽出来是为了**能断言字段名**：`beforeTagids`/`afterTagids`/`fids` 这三个名字是本接口最容易
     * 写错又最难在真机上发现的坑（服务端对错字段名一律回 -400，看起来像「请求出错」）。
     * 注意接口用的是**复数** `beforeTagids`/`afterTagids`（单分组也传单值）。
     * 抽成 `Map` 而非 `FormData` 是为了不把 `NetWorkUtil`（依赖 Android）拖进单测。
     *
     * @return 字段名 → 字段值（顺序不保证）
     */
    public static Map<String, String> moveUsersFields(int beforeTagid, int afterTagid, List<Long> fids, String csrf) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("beforeTagids", String.valueOf(beforeTagid));
        fields.put("afterTagids", String.valueOf(afterTagid));
        fields.put("fids", joinMids(fids));
        fields.put("csrf", csrf == null ? "" : csrf);
        return fields;
    }

    /**
     * 查询某个用户当前在哪些关注分组里（反馈 #88 的弹窗要标出「已加入」）。
     *
     * 对应 `GET https://api.bilibili.com/x/relation/tag/user?fid=`，
     * 响应 `data` 是「分组 id → 分组名」的对象，且**只在用户不在默认分组时才出现**；
     * 特别关注是 `tagid = -10`（见 {@link #TAG_SPECIAL_FOLLOW}），它和自建分组一样出现在这个响应里，
     * 所以「他是否已经在特别关注里」不用额外请求（反馈 #266）。
     *
     * @return 分组列表（count 恒为 0，这个接口不返回人数）；接口失败抛异常
     */
    public static List<FollowTag> getUserFollowTags(long fid) throws IOException, JSONException {
        String url = "https://api.bilibili.com/x/relation/tag/user?fid=" + fid;
        JSONObject callback = NetWorkUtil.getJson(url);
        if (callback.optInt("code", -1) != 0)
            throw new JSONException(callback.optInt("code", -1) + "：" + callback.optString("message", "未知API错误"));
        List<FollowTag> tagList = new ArrayList<>();
        JSONObject data = callback.optJSONObject("data");
        if (data == null) return tagList;
        Iterator<String> keys = data.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            try {
                tagList.add(new FollowTag(Integer.parseInt(key), data.optString(key, ""), 0));
            } catch (NumberFormatException ignored) {
                // 键不是数字（理论上不会发生）：跳过而不是让整个弹窗失效
            }
        }
        return tagList;
    }

    // ==================== 反馈 #266：长按「已关注」→ 特别关注 ====================

    /**
     * 「特别关注」这个系统分组的 tagid。
     *
     * <p>它**不在** {@link #getFollowTags()} 的返回里（`x/relation/tags` 只回自建分组），
     * 但 {@link #getUserFollowTags(long)} 会把它当普通键回出来，`tags/addUsers` 也接受它
     * （bilibili-API `docs/user/relation.md` 的示例参数就是 `tagids=-10,207542`），
     * 所以「加入特别关注」和「加入自建分组」走的是同一个接口。
     */
    public static final int TAG_SPECIAL_FOLLOW = -10;

    /** 「加入分组」菜单里的一项（反馈 #88 起有，反馈 #266 起多出「特别关注」）。 */
    public static final class JoinGroupEntry {
        /** 要加入的分组 id；{@link #create} 为 true 时无意义（固定 0） */
        public final int tagid;
        /** true 表示这是菜单末尾的「新建分组」动作，不是某个分组 */
        public final boolean create;
        /** 分组原名，用于「已经在「X」分组里了」「已加入「X」」这类提示 */
        public final String name;
        /** 菜单里显示的那一行（可能带「（已加入）」） */
        public final String label;

        public JoinGroupEntry(int tagid, boolean create, String name, String label) {
            this.tagid = tagid;
            this.create = create;
            this.name = name;
            this.label = label;
        }
    }

    /**
     * 组装「加入分组」菜单（纯函数，便于 JVM 单测）。
     *
     * <p>顺序固定为：**特别关注** → 自建分组（按接口返回顺序）→ 新建分组。
     * 菜单条目与返回值一一对应，调用方用点击下标直接取。
     *
     * <p>只收 `tagid > 0` 的自建分组：`x/relation/tags` 理论上不会回 0 / -10，
     * 但真回了一个也不该在菜单里出现第二次（特别关注已经单独占了顶部一行）。
     *
     * @param tags         {@link #getFollowTags()} 的结果
     * @param joinedIds    {@link #getUserFollowTags(long)} 里他已在的分组 id（含 -10 表示已在特别关注）
     * @param specialLabel 「特别关注」这一项的文案
     * @param joinedFormat 「已加入」的格式串，如 `%1$s（已加入）`
     * @param createLabel  「新建分组」这一项的文案
     */
    public static List<JoinGroupEntry> buildJoinGroupMenu(
            List<FollowTag> tags,
            Set<Integer> joinedIds,
            String specialLabel,
            String joinedFormat,
            String createLabel) {
        List<JoinGroupEntry> entries = new ArrayList<>();
        boolean specialJoined = joinedIds != null && joinedIds.contains(TAG_SPECIAL_FOLLOW);
        entries.add(new JoinGroupEntry(TAG_SPECIAL_FOLLOW, false, specialLabel,
                joinGroupLabel(specialLabel, specialJoined, joinedFormat)));
        if (tags != null) {
            for (FollowTag tag : tags) {
                if (tag == null || tag.tagid <= 0) continue;
                boolean joined = joinedIds != null && joinedIds.contains(tag.tagid);
                entries.add(new JoinGroupEntry(tag.tagid, false, tag.name,
                        joinGroupLabel(tag.name, joined, joinedFormat)));
            }
        }
        entries.add(new JoinGroupEntry(0, true, createLabel, createLabel));
        return entries;
    }

    /**
     * 菜单一行的文案：已在分组里的补一句「已加入」（纯函数）。
     *
     * <p>{@code joinedFormat} 为空时退化成直接拼「（已加入）」：调用方漏传不该让菜单变成空白项。
     */
    public static String joinGroupLabel(String name, boolean joined, String joinedFormat) {
        String safeName = name == null ? "" : name;
        if (!joined) return safeName;
        if (joinedFormat == null || joinedFormat.isEmpty()) return safeName + "（已加入）";
        return String.format(joinedFormat, safeName);
    }

    /**
     * 把一个已关注的人**加入**若干关注分组（反馈 #88）。
     *
     * 对应 `POST https://api.bilibili.com/x/relation/tags/addUsers`，参数是
     * `tagids`（逗号分隔的分组 id）与 `fids`（逗号分隔的用户 mid）。
     * 与 {@link #moveFollowTagUsers} 的区别：这里是**追加**，不会把他从原分组里移走，
     * 也不会取消关注——正是「长按已关注 → 加入分组」要的语义。
     *
     * @param tagids 目标分组 id（自建分组用它的正数 id；「特别关注」用 {@link #TAG_SPECIAL_FOLLOW}）
     * @param fid    目标用户 mid
     * @return 服务端 code（0 成功）
     */
    public static int addFollowTagUsers(List<Integer> tagids, long fid) throws IOException, JSONException {
        if (tagids == null || tagids.isEmpty() || fid <= 0) return -400;
        NetWorkUtil.FormData formData = new NetWorkUtil.FormData();
        Map<String, String> fields = addUsersFields(tagids, Collections.singletonList(fid), NetWorkUtil.currentCsrf());
        for (Map.Entry<String, String> entry : fields.entrySet()) {
            formData.put(entry.getKey(), entry.getValue());
        }
        return postTag("https://api.bilibili.com/x/relation/tags/addUsers", formData);
    }

    /**
     * 组装 `tags/addUsers` 的请求字段（纯函数，便于 JVM 单测）。
     *
     * 与 {@link #moveUsersFields} 一样抽出来是为了**钉死字段名**：这里用的是复数
     * `tagids` / `fids`，写错只会在真机上收到一个 -400，看起来完全不像拼写问题。
     *
     * @return 字段名 → 字段值（顺序不保证）
     */
    public static Map<String, String> addUsersFields(List<Integer> tagids, List<Long> fids, String csrf) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("tagids", joinTagIds(tagids));
        fields.put("fids", joinMids(fids));
        fields.put("csrf", csrf == null ? "" : csrf);
        return fields;
    }

    /**
     * 把分组 id 列表拼成接口要的逗号分隔形式（纯函数，便于 JVM 单测）。
     */
    public static String joinTagIds(List<Integer> tagids) {
        if (tagids == null || tagids.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < tagids.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(tagids.get(i));
        }
        return sb.toString();
    }

    /**
     * 把 mid 列表拼成接口要的逗号分隔形式（纯函数，便于 JVM 单测）。
     */
    public static String joinMids(List<Long> fids) {
        if (fids == null || fids.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < fids.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(fids.get(i));
        }
        return sb.toString();
    }

    private static int postTag(String url, NetWorkUtil.FormData formData) throws IOException, JSONException {
        JSONObject result = new JSONObject(Objects.requireNonNull(NetWorkUtil.post(url, formData.toString(), NetWorkUtil.webHeaders).body()).string());
        return result.optInt("code", -1);
    }

    /** 分组增删改的错误码文案（纯函数，供 UI 直接显示） */
    public static String tagErrorMsg(int code) {
        switch (code) {
            case 0:
                return "";
            case -101:
                return ApiErrorText.loginRequired();
            case -111:
                return ApiErrorText.tokenExpired();
            case -400:
                return ApiErrorText.requestIllegal();
            case 22101:
                return "分组名里有不允许的字符";
            case 22102:
                return "分组数量已达上限";
            case 22103:
                return "分组名太长了，最多 " + TAG_NAME_MAX_LENGTH + " 个字";
            case 22104:
                return "这个分组不存在，可能已经被删了";
            case 22105:
                return "你还没有关注这个人";
            case 22106:
                return "已经有同名的分组了";
            default:
                return ApiErrorText.opFailed(code);
        }
    }
}

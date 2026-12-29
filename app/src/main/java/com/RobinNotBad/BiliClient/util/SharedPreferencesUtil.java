package com.RobinNotBad.BiliClient.util;

import android.content.SharedPreferences;

import com.RobinNotBad.BiliClient.BuildConfig;

/**
 * 被 luern0313 创建于 2020/5/4.
 * #以下代码部分来源于腕上哔哩的开源项目，有修改。感谢开源者做出的贡献！
 */
public class SharedPreferencesUtil {
    public static final String LINK_ENABLE = "link_enable";
    public static final String RCMD_API_NEW_PARAM = "rcmd_api_new_param";
    public static final String MENU_SORT = "menu_sort";
    public static final String MENU_ENABLED = "menu_enabled";
    /** 启动时直接进入的菜单页 key（缺省 = 推荐）。 */
    public static final String MENU_START = "menu_start";
    /** 菜单设置页顶部的使用说明是否已被用户长按隐藏。 */
    public static final String MENU_HELP_HIDDEN = "menu_help_hidden";
    /**
     * 用户是否保存过菜单配置（"1"/"0"，缺省=没保存过）。
     * 用来区分「menu_enabled 里没有 exit」是升级前的老数据，还是用户自己关掉了退出项。
     */
    public static final String MENU_EXIT_STATE = "menu_exit_state";
    /**
     * 用户在「菜单设置」里保存过菜单配置时，记下当时「番剧分区」是启用还是关闭（"1"/"0"，缺省=没保存过）。
     * 用来区分「menu_enabled 里没有 bangumi」是老数据（需要回填）还是用户自己关掉了。
     *
     * @see com.RobinNotBad.BiliClient.util.MenuConfig
     */
    public static final String MENU_BANGUMI_STATE = "menu_bangumi_state";
    /**
     * 同 {@link #MENU_BANGUMI_STATE}，管的是「电影分区」（反馈 #291）：区分「menu_enabled 里没有 movie」
     * 是升级前的老数据（需要回填）还是用户自己关掉了。
     *
     * @see com.RobinNotBad.BiliClient.util.MenuConfig
     */
    public static final String MENU_MOVIE_STATE = "menu_movie_state";
    /**
     * 同 {@link #MENU_MOVIE_STATE}，管的是「关注」（反馈 #513）：区分「menu_enabled 里没有 follow」
     * 是升级前的老数据（需要回填到「动态」之后）还是用户自己关掉了。
     *
     * @see com.RobinNotBad.BiliClient.util.MenuConfig
     */
    public static final String MENU_FOLLOW_STATE = "menu_follow_state";
    /**
     * 同 {@link #MENU_MOVIE_STATE}，管的是「听歌」动作项：区分「menu_enabled 里没有 audio」
     * 是升级前的老数据（需要回填到「缓存」之后）还是用户自己关掉了。
     *
     * @see com.RobinNotBad.BiliClient.util.MenuConfig
     */
    public static final String MENU_AUDIO_STATE = "menu_audio_state";
    /**
     * 同 {@link #MENU_MOVIE_STATE}，管的是「短链跳转」（26.12.12）：区分「menu_enabled 里没有 short_link」
     * 是升级前的老数据（需要回填到「设置」之前）还是用户自己关掉了。
     *
     * @see com.RobinNotBad.BiliClient.util.MenuConfig
     */
    public static final String MENU_SHORT_LINK_STATE = "menu_short_link_state";
    /**
     * 同 {@link #MENU_MOVIE_STATE}，管的是「小黑屋」（封禁公示，26.12.12）：区分「menu_enabled 里没有 blackroom」
     * 是升级前的老数据（需要回填到「时间线」之后）还是用户自己关掉了。
     *
     * @see com.RobinNotBad.BiliClient.util.MenuConfig
     */
    public static final String MENU_BLACKROOM_STATE = "menu_blackroom_state";
    /**
     * 可选私有菜单项（如私有功能「扫一扫」）的显隐保存标记键**前缀**，完整键 = 前缀 + 菜单 key。
     * 用户在「菜单设置」里保存过配置时逐项写入 "1"/"0"（缺省 = 没保存过）。
     * 用来区分「menu_enabled 里没有这个可选 key」是新装了私有功能（要回填）还是用户自己关掉的（不要回填）。
     *
     * @see com.RobinNotBad.BiliClient.util.MenuConfig
     */
    public static final String MENU_OPTIONAL_STATE_PREFIX = "menu_optional_state_";
    /**
     * 主菜单底部是否固定显示「更多」按钮（缺省 = 显示）。
     * 这个按钮只负责展开/收起「未启用」的菜单项，与 {@link #MENU_ENABLED} 里的启用状态无关：
     * 未启用的项不进主列表，只在展开区里出现。
     */
    public static final String MENU_MORE_BUTTON = "menu_more_button";
    public static final String SEARCH_CATEGORY_SORT = "search_category_sort";
    public static final String SEARCH_CATEGORY_ARTICLE_SHOW = "search_category_article_show";
    public static final String SEARCH_CATEGORY_USER_SHOW = "search_category_user_show";
    public static final String SEARCH_CATEGORY_LIVE_SHOW = "search_category_live_show";
    public static final String SEARCH_CATEGORY_BANGUMI_SHOW = "search_category_bangumi_show";
    public static final String ASYNC_INFLATE_ENABLE = "async_inflate_enable";
    public static final String LOAD_TRANSITION = "load_transition";
    public static final String SNACKBAR_ENABLE = "snackbar_enable";
    public static final String STRICT_URL_MATCH = "strict_url_match";
    public static final String NO_VIP_COLOR = "no_vip_color";
    public static final String NO_MEDAL = "no_medal";
    public static final String REPLY_MARQUEE_NAME = "reply_marquee_name";
    public static final String NEW_DANMAKU_API = "new_danmaku_api";
    public static final String DYNAMIC_UPDATE_CHECK_ENABLE = "dynamic_update_check_enable";
    public static final String DYNAMIC_UPDATE_NUM = "dynamic_update_num";
    public static final String MESSAGE_UPDATE_CHECK_ENABLE = "message_update_check_enable";
    public static final String MESSAGE_UPDATE_NUM = "message_update_num";
    /**
     * C16：上次检查到的「追番最新集」快照，JSON 形如 {"media_id": new_ep_id, ...}。
     * 由 BangumiUpdateChecker 读写：只在快照里已存在的番剧的 new_ep.id 变化时才算「更新了」，
     * 所以首次检查只会写下快照、不会提醒；拉取失败时绝不清空（否则下下次会把老集当新集报）。
     */
    public static final String BANGUMI_UPDATE_SNAPSHOT = "bangumi_update_snapshot";
    public static final String PRIVATE_MSG_UNREAD_BADGE_ENABLE = "private_msg_unread_badge_enable";
    public static final String PRIVATE_MSG_AUTO_READ_ENABLE = "private_msg_auto_read_enable";
    /**
     * 私信名字跑马灯（反馈 #490，默认开）。关掉后会话列表与聊天页的昵称回落省略号；
     * 它只在这个前缀下起作用，仍受全局「文字跑马灯」（marquee_enable）总开关约束。
     */
    public static final String PRIVATE_MSG_NAME_MARQUEE = "private_msg_name_marquee";
    public static final String FOLLOW_GROUP_MODE = "follow_group_mode";
    public static final String NIGHT_REMINDER_ENABLE = "night_reminder_enable";
    public static final String SEARCH_DEFAULT_CONTENT_ENABLE = "search_default_content_enable";
    public static final String PLAYER_MEDIA_SESSION_ENABLE = "player_media_session_enable";
    public static final String RECENT_UP_DISPLAY_ENABLE = "recent_up_display_enable";
    public static final String AUTO_UPDATE_CHECK_ENABLE = "auto_update_check_enable";
    /**
     * 更新检查的通道：`stable` / `beta` / `exp`（三通道方案，见 `docs/version-channels.md`）。
     * 读写**统一走** `util/UpdateChannel.kt`（`current()` / `save()`），别在调用点手写默认值——
     * 默认值是「没选过就跟着当前这个包的通道走」，写死成 `stable` 会让 beta 包收不到 beta。
     */
    public static final String UPDATE_CHANNEL = "update_channel";
    /**
     * 推荐视频去重开关（默认开启，跨刷新/跨会话按账号记住最近 1000 条已显示视频）。
     * 读取与默认值统一走 `util/recommend/RecommendPrefs.dedupEnabled()` / `DEDUP_DEFAULT`。
     */
    public static final String RECOMMEND_DEDUP_ENABLE = "recommend_dedup_enable";
    /**
     * 隐藏推荐页顶部那张「回到上一批」卡片（26.12.01 用户要求）：**默认 false = 不隐藏**，
     * 与改动前完全一致。只影响这张卡片的显示，存档照旧写 [recommend.RecommendBatchStore]，
     * 所以关掉之后再打开设置还能换回上一批。
     */
    public static final String RECOMMEND_RESTORE_HIDE = "recommend_restore_hide";
    public static final String RECOMMEND_SOURCE = "recommend_source";
    public static final String RECOMMEND_SOURCE_WEB = "recommend_source_web";
    public static final String RECOMMEND_SOURCE_APP = "recommend_source_app";
    public static final String RECOMMEND_SOURCE_BOTH = "recommend_source_both";
    /**
     * 虚拟合集「组合集」（功能一）：把同一文件夹/收藏夹的视频组成一个合集播放列表。
     * 26.11.01 起与 [VIRTUAL_COLLECTION_CLICK_PLAY] 拆成两个独立功能；
     * 默认值与读取统一走 `util/VirtualCollectionPrefs.kt`，别在调用点写死。
     */
    public static final String VIRTUAL_COLLECTION_ENABLE = "virtual_collection_enable";
    /**
     * 虚拟合集「点卡片直接播放」（功能二）：收藏夹里点视频卡片时直接起播，而不是进视频详情页。
     * 默认关闭；默认值与读取统一走 `util/VirtualCollectionPrefs.kt`。
     */
    public static final String VIRTUAL_COLLECTION_CLICK_PLAY = "virtual_collection_click_play";
    public static final String PRIVACY_MODE = "privacy_mode";

    public static String cookies = "cookies";
    public static String mid = "mid";
    public static String csrf = "csrf";
    public static String access_key = "access_key";
    public static String refresh_token = "refresh_token";
    /**
     * 上一次**成功**刷新 APP access_token 的墙上时钟毫秒（26.11.22 掉登录返工）。
     * 由 AppTokenRefreshApi 写、AppTokenRefreshPolicy.isDue 读：每次刷新都会换掉整套凭据，
     * 所以两次例行刷新之间至少留 AppTokenRefreshPolicy.MIN_GAP_MS 的间隔。
     */
    public static String app_token_last_refresh = "app_token_last_refresh_ms";
    /**
     * APP access_token 的到期时刻（墙上时钟毫秒，26.11.26）。
     * 由 AppTokenRefreshApi 用刷新响应里的有效期字段（秒）换算后写入，AppTokenRefreshPolicy.isDue 读：
     * 有到期时间就「快到期才续一次」，没有（老版本升级上来 / 响应没带该字段）时退回固定间隔兜底。
     * 0 表示未知。
     */
    public static String app_token_expires_at = "app_token_expires_at_ms";
    /**
     * 上一次**成功**刷新 Web Cookie 的墙上时钟毫秒（反馈 #419）。
     * 由 CookieRefreshScheduler 在刷新成功后写入，CookieRefreshPolicy.shouldForceRefresh 读：
     * 服务端有时会把凭据有效期压到 5 天（正常 100 天），只等 cookieInfo 的 refresh 标记可能等不到，
     * 所以按「距上次成功刷新多久」设一条硬期限，到点就无视标记强制刷一次。0 表示未知（尚未开始计）。
     */
    public static String cookie_refresh_last_ok = "cookie_refresh_last_ok_ms";
    public static String setup = "setup";
    /**
     * F4：上一次启动时的 versionCode，用于判断「更新后首次启动」。
     * 由 SplashActivity.shouldShowUpdateLogAfterUpgrade() 读写：与当前 versionCode 不一致
     * 且属于版本升级时自动打开更新日志页；首次安装只写回、不弹页。
     */
    public static String last_version = "last_version";
    // 26.10.04 批次 4（E4）：原来这里还有一个 `public static String player = "player";`，
    // 零引用、也不是 final，纯属第三处「player」定义，已删除。
    // 该 key 现在只有唯一来源：SettingsKeys.PLAYER（键名不变，仍是 "player"）。
    public static String padding_horizontal = "padding_horizontal";
    public static String padding_vertical = "padding_vertical";
    public static String cookie_refresh = "cookie_refresh";
    public static String search_history = "search_history";
    public static String cover_play_enabled = "cover_play_enabled";
    public static String tutorial_version = "tutorial_version";
    /** 旧版全局表冠灵敏度键（仅用于与上游 RotaryScrollHelper 兼容迁移）。 */
    public static final String ROTARY_SENSITIVITY = "ui_rotatory_sensitivity";

    public static SharedPreferences sharedPreferences;

    public static SharedPreferences getSharedPreferences() {
        return sharedPreferences;
    }

    /** 迁移现为字符串的设置。只有旧类型才需要复制偏好表以保留原始类型。 */
    public static Object readForStringMigration(String key) {
        SharedPreferences prefs = sharedPreferences;
        if (prefs == null) return null;
        try {
            return prefs.getString(key, null);
        } catch (ClassCastException legacyType) {
            return prefs.getAll().get(key);
        }
    }

    /**
     * 类型保险丝的 Debug 取证：同一个 key 被别的类型写过时记一行，方便现场（用户日志）定位
     * 「谁写错了类型」。只在 Debug 包打日志——Release 保持静默，避免刷屏；也不记值本身。
     *
     * @param expected 读取方期望的类型名，如 "String"
     */
    private static void logTypeFuse(String key, String expected) {
        if (!BuildConfig.DEBUG) return;
        Object actual = sharedPreferences.getAll().get(key);
        Logu.w("SharedPreferencesUtil", "类型不匹配，已回落默认值：key=" + key
                + " 期望=" + expected
                + " 实际=" + (actual == null ? "null" : actual.getClass().getSimpleName())
                + "（写入方与读取方用的不是同一种类型，属调用方 bug）");
    }

    public static String getString(String key, String def) {
        // sharedPreferences 由 Application.onCreate 赋值，静态初始化或早期调用可能早于赋值，
        // 直接解引用会 NPE。未就绪时返回调用方传入的默认值（BiliTerminal.kt 有 getString(key, null)
        // 的调用点，故这里必须原样返回 def，不能擅自把 null 换成空串）。
        if (sharedPreferences == null) return def;
        // 类型保险丝：同一个 key 若被别的类型写过（历史版本、跨模块误用、或用户从备份恢复），
        // 原生 getString 会抛 ClassCastException 直接把整个页面崩掉。这里只保证「不崩、回落默认值」，
        // 写入类型错误仍属调用方 bug，不在这里静默改写数据。
        try {
            return sharedPreferences.getString(key, def);
        } catch (ClassCastException e) {
            logTypeFuse(key, "String");
            return def;
        }
    }

    public static void putString(String key, String value) {
        sharedPreferences.edit().putString(key, value).apply();
    }

    public static int getInt(String key, int def) {
        // 同 getString：sharedPreferences 未就绪时不能解引用，返回默认值（审计 P10）
        if (sharedPreferences == null) return def;
        // 同 getString 的类型保险丝，见该方法注释
        try {
            return sharedPreferences.getInt(key, def);
        } catch (ClassCastException e) {
            logTypeFuse(key, "Int");
            return def;
        }
    }

    public static void putInt(String key, int value) {
        sharedPreferences.edit().putInt(key, value).apply();
    }

    public static long getLong(String key, long def) {
        // 同 getString：sharedPreferences 未就绪时不能解引用，返回默认值（审计 P10）
        if (sharedPreferences == null) return def;
        try {
            return sharedPreferences.getLong(key, def);
        } catch (ClassCastException e) {
            logTypeFuse(key, "Long");
            return def;
        }
    }

    public static void putLong(String key, long value) {
        sharedPreferences.edit().putLong(key, value).apply();
    }

    public static boolean getBoolean(String key, boolean def) {
        // 同 getString：sharedPreferences 未就绪时不能解引用，返回默认值（审计 P10）
        if (sharedPreferences == null) return def;
        try {
            return sharedPreferences.getBoolean(key, def);
        } catch (ClassCastException e) {
            logTypeFuse(key, "Boolean");
            return def;
        }
    }

    public static void putBoolean(String key, boolean value) {
        sharedPreferences.edit().putBoolean(key, value).apply();
    }

    /**
     * 这个键是否被写过（不判断值的类型）。
     *
     * 用途：区分「值是 false」和「还没写过」的布尔记录位。反馈 #417 的列表场景「上次值」
     * 就需要这种区分 —— 没写过时要回落到全局那份，而不是当成 false。
     */
    public static boolean contains(String key) {
        if (sharedPreferences == null) return false;
        return sharedPreferences.contains(key);
    }

    /** 与上游 SharedPreferencesUtil.isSet 对齐，用于区分「未设置」与「显式 false/0」。 */
    public static boolean isSet(String key) {
        return contains(key);
    }

    public static void putFloat(String key, float value) {
        sharedPreferences.edit().putFloat(key, value).apply();
    }

    public static float getFloat(String key, float def) {
        // 同 getString：sharedPreferences 未就绪时不能解引用，返回默认值（审计 P10）
        if (sharedPreferences == null) return def;
        try {
            return sharedPreferences.getFloat(key, def);
        } catch (ClassCastException e) {
            logTypeFuse(key, "Float");
            return def;
        }
    }

    public static void removeValue(String key) {
        sharedPreferences.edit().remove(key).apply();
    }

    /** 读取菜单启用列表（含旧数据迁移回退），供 MenuActivity / SplashActivity / SettingMenuActivity 使用。 */
    public static java.util.List<String> loadMenuEnabled() {
        return MenuConfig.INSTANCE.loadEnabled(
                key -> getString(key, ""),
                key -> {
                    if (sharedPreferences != null && sharedPreferences.contains(key)) {
                        return sharedPreferences.getBoolean(key, false);
                    }
                    return null;
                },
                (key, value) -> { SharedPreferencesUtil.putString(key, value); return kotlin.Unit.INSTANCE; }
        );
    }

    /** 保存菜单启用列表。 */
    public static void saveMenuEnabled(java.util.List<String> enabled) {
        MenuConfig.INSTANCE.saveEnabled(enabled, (key, value) -> { SharedPreferencesUtil.putString(key, value); return kotlin.Unit.INSTANCE; });
    }

    /** 主菜单底部的「更多」按钮是否显示（缺省 = 显示）。 */
    public static boolean loadMenuMoreButton() {
        return getBoolean(MENU_MORE_BUTTON, true);
    }

    /** 保存主菜单底部「更多」按钮的显隐。 */
    public static void saveMenuMoreButton(boolean show) {
        putBoolean(MENU_MORE_BUTTON, show);
    }

    /** 读取启动页 key（缺省=推荐；已存值失效时立即改回默认并写回）。 */
    public static String loadMenuStart(java.util.List<String> enabled) {
        return MenuConfig.INSTANCE.loadStart(
                enabled,
                key -> getString(key, ""),
                (key, value) -> { SharedPreferencesUtil.putString(key, value); return kotlin.Unit.INSTANCE; }
        );
    }

    /** 保存启动页 key。 */
    public static void saveMenuStart(String key) {
        MenuConfig.INSTANCE.saveStart(key, (k, value) -> { SharedPreferencesUtil.putString(k, value); return kotlin.Unit.INSTANCE; });
    }

    /** 读取「我的」页面功能布局（非法或缺失时回退默认并写回），供 MySpaceActivity / MySpaceMoreActivity / SettingMySpaceActivity 使用。 */
    public static MySpaceConfig.Layout loadMySpaceLayout() {
        return MySpaceConfig.INSTANCE.load(
                key -> getString(key, ""),
                (key, value) -> { SharedPreferencesUtil.putString(key, value); return kotlin.Unit.INSTANCE; }
        );
    }

    /** 保存「我的」页面功能布局。 */
    public static void saveMySpaceLayout(MySpaceConfig.Layout layout) {
        MySpaceConfig.INSTANCE.save(layout, (key, value) -> { SharedPreferencesUtil.putString(key, value); return kotlin.Unit.INSTANCE; });
    }

    /**
     * 原子批量写入：多个键值对合并为一次 apply()
     */
    public static void edit(EditorAction operation) {
        SharedPreferences.Editor editor = sharedPreferences.edit();
        operation.run(editor);
        editor.apply();
    }

    /**
     * 批量写操作回调。
     *
     * 为什么不直接用 java.util.function.Consumer：该包是 Java 8 才加进 Android 的（API 24），
     * 本工程 minSdk 21，运行到 21~23 的设备上会在类加载时抛 NoClassDefFoundError。
     * 这里自带一个单方法接口，Kotlin/Java 的 lambda 都能照常做 SAM 转换，调用点无需改动。
     */
    public interface EditorAction {
        void run(SharedPreferences.Editor editor);
    }

    /**
     * 使用commit同步写入（仅在必要时使用，如应用退出前）
     */
    public static void putBooleanSync(String key, boolean value) {
        sharedPreferences.edit().putBoolean(key, value).commit();
    }

    public static void putStringSync(String key, String value) {
        sharedPreferences.edit().putString(key, value).commit();
    }

    public static void putIntSync(String key, int value) {
        sharedPreferences.edit().putInt(key, value).commit();
    }

    public static void putLongSync(String key, long value) {
        sharedPreferences.edit().putLong(key, value).commit();
    }

}

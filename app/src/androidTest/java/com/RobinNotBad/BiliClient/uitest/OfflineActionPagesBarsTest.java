package com.RobinNotBad.BiliClient.uitest;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.Layout;
import android.util.DisplayMetrics;
import android.view.View;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;

import com.RobinNotBad.BiliClient.R;
import com.RobinNotBad.BiliClient.activity.video.BangumiCacheActivity;
import com.RobinNotBad.BiliClient.activity.video.MultiPageCacheActivity;
import com.RobinNotBad.BiliClient.activity.video.local.DeviceVideoListActivity;
import com.RobinNotBad.BiliClient.model.VideoInfo;
import com.RobinNotBad.BiliClient.util.NetWorkUtil;
import com.RobinNotBad.BiliClient.util.SettingsKeys;
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil;

import org.junit.Test;

import java.io.IOException;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

import static org.junit.Assert.assertTrue;

/** 真页面、合成节目资料；不登录、不播放、不入下载队列。 */
public class OfflineActionPagesBarsTest {
    private static final int ROWS = 8;
    private static final long SEASON_ID = 930785001L;
    private static final String[] PREF_KEYS = {
            SettingsKeys.UI_ROUND, SettingsKeys.FONT_SIZE_SCALE, SettingsKeys.TOPBAR_ISLAND
    };
    private final List<String> failures = new ArrayList<>();
    private String state;

    @Test public void multiPageCacheBars() throws Exception {
        profiles("投稿多分P缓存", adapted -> {
            VideoInfo info = new VideoInfo();
            info.aid = 930785002L;
            info.title = "离线分 P 排版验证";
            info.bvid = "";
            for (int i = 1; i <= ROWS; i++) {
                info.pagenames.add("测试分 P " + i);
                info.cids.add(930786000L + i);
            }
            Intent input = new Intent(InstrumentationRegistry.getInstrumentation().getTargetContext(),
                    MultiPageCacheActivity.class).putExtra(MultiPageCacheActivity.EXTRA_VIDEO, (android.os.Parcelable)info);
            try (ActivityScenario<MultiPageCacheActivity> scene = ActivityScenario.launch(input)) {
                ready(scene, a -> list(a).getAdapter() != null
                        && list(a).getAdapter().getItemCount() == ROWS + 2
                        && countMatches(a, R.string.uitext_multipagecache_005, 0, ROWS),
                        "多分 P 合成资料未加载");
                scene.onActivity(a -> verifyCache(a, adapted));
                if (selectLastRow(scene, ROWS + 1, adapted)) {
                    check(waitUntil(scene, a -> countMatches(a, R.string.uitext_multipagecache_005, 1, ROWS)),
                            "点击真实分 P 后底栏计数未更新");
                    scene.onActivity(a -> verifyCache(a, adapted));
                }
            }
        });
    }

    @Test public void bangumiCacheBars() throws Exception {
        // 会员和季详情都由内存拦截器提供；未列出的请求直接失败，绝不 proceed()。
        profiles("番剧缓存", adapted -> {
            Field slot = NetWorkUtil.class.getDeclaredField("INSTANCE");
            slot.setAccessible(true);
            Object old = slot.get(null);
            try {
                slot.set(null, new OkHttpClient.Builder().addInterceptor(chain -> offline(chain.request())).build());
                ArrayList<String> seasons = new ArrayList<>();
                seasons.add("离线测试季");
                Intent input = new Intent(InstrumentationRegistry.getInstrumentation().getTargetContext(),
                        BangumiCacheActivity.class)
                        .putExtra(BangumiCacheActivity.EXTRA_BANGUMI_TITLE, "离线节目排版验证")
                        .putExtra(BangumiCacheActivity.EXTRA_SEASON_IDS, new long[]{SEASON_ID})
                        .putExtra(BangumiCacheActivity.EXTRA_SEASON_TITLES, seasons)
                        .putExtra(BangumiCacheActivity.EXTRA_CURRENT_SEASON_ID, SEASON_ID);
                try (ActivityScenario<BangumiCacheActivity> scene = ActivityScenario.launch(input)) {
                    ready(scene, a -> countMatches(a, R.string.uitext_bangumiinfofragment_029, ROWS),
                            "番剧内存响应未进入真实列表");
                    scene.onActivity(a -> verifyCache(a, adapted));
                    scene.onActivity(a -> {
                        list(a).scrollToPosition(1);
                    });
                    ready(scene, a -> list(a).findViewHolderForAdapterPosition(1) != null,
                            "季条目未绑定");
                    scene.onActivity(a -> {
                        if (list(a).getAdapter().getItemCount() == 2) {
                            RecyclerView.ViewHolder season = list(a).findViewHolderForAdapterPosition(1);
                            if (!season.itemView.performClick()) {
                                throw new IllegalStateException("番剧折叠夹具未打开季列表");
                            }
                        }
                    });
                    ready(scene, a -> list(a).getAdapter().getItemCount() == ROWS + 2,
                            "已加载季的分集未展开");
                    if (selectLastRow(scene, ROWS + 1, adapted)) {
                        check(waitUntil(scene, a -> countMatches(a, R.string.uitext_bangumiinfofragment_029, ROWS - 1)),
                                "取消勾选真实分集后底栏计数未更新");
                        scene.onActivity(a -> verifyCache(a, adapted));
                    }
                }
            } finally {
                slot.set(null, old);
            }
        });
    }

    @Test public void deviceVideoBars() throws Exception {
        profiles("本机视频", adapted -> {
            try (ActivityScenario<DeviceVideoListActivity> scene = ActivityScenario.launch(DeviceVideoListActivity.class)) {
                ready(scene, a -> {
                    TextView empty = view(a, R.id.empty, TextView.class);
                    RecyclerView rv = list(a);
                    return (empty.isShown() && empty.getText().length() > 0
                            && !a.getString(R.string.device_video_loading).contentEquals(empty.getText()))
                            || (rv.isShown() && rv.getAdapter() != null && rv.getAdapter().getItemCount() > 0);
                }, "本机媒体扫描未结束");
                scene.onActivity(a -> {
                    DisplayMetrics display = metrics(a);
                    verifyTop(a, display, adapted);
                    TextView picker = view(a, R.id.btnPick, TextView.class);
                    verifyLabel(picker, display, adapted, false, "选片");
                    hit(picker, display, adapted, "选片");
                    RectF available = contentArea(a, picker);
                    View hint = view(a, R.id.limited_hint, View.class);
                    if (hint.isShown()) available.top = Math.max(available.top, bounds(hint).bottom);
                    TextView empty = view(a, R.id.empty, TextView.class);
                    if (empty.isShown()) {
                        // MediaStore 没有用户视频是合法状态。底栏「选片」仍要可读可达；
                        // 多行空态不套单行规则，也不要求凭空造一张视频卡。
                        if (a.getString(R.string.device_video_failed).contentEquals(empty.getText())) {
                            throw new IllegalStateException("测试环境的 MediaStore 读取失败，不能当作空媒体库通过");
                        }
                        verifyLabel(empty, display, false, true, "无媒体时的说明");
                        check(containsVertical(available, bounds(empty)), "空态说明被顶部或选片按钮遮住");
                    } else {
                        RecyclerView rv = list(a);
                        // 非空测试机上依然只读，不点击任何媒体。
                        check(rv.getAdapter() != null && rv.getAdapter().getItemCount() > 0,
                                "非空态没有媒体条目");
                        check(containsVertical(available, bounds(rv)), "媒体列表的可视区伸入顶栏或选片按钮");
                    }
                });
            }
        });
    }

    private static Response offline(Request req) throws IOException {
        String json;
        if ("api.bilibili.com".equals(req.url().host())
                && "/x/vip/privilege/my".equals(req.url().encodedPath())) {
            json = "{\"code\":0,\"data\":{\"is_vip\":false}}";
        } else if ("api.bilibili.com".equals(req.url().host())
                && "/pgc/view/web/season".equals(req.url().encodedPath())
                && String.valueOf(SEASON_ID).equals(req.url().queryParameter("season_id"))) {
            StringBuilder b = new StringBuilder("{\"code\":0,\"result\":{\"type\":1,\"episodes\":[");
            for (int i = 1; i <= ROWS; i++) {
                if (i > 1) b.append(',');
                b.append("{\"id\":").append(930787000L + i)
                        .append(",\"aid\":").append(930788000L + i)
                        .append(",\"cid\":").append(930789000L + i)
                        .append(",\"cover\":\"\",\"badge\":\"\",\"title\":\"").append(i)
                        .append("\",\"long_title\":\"离线测试集 ").append(i).append("\"}");
            }
            json = b.append("]}}").toString();
        } else {
            throw new IOException("离线番剧夹具拒绝未登记请求");
        }
        return new Response.Builder().request(req).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(ResponseBody.create(MediaType.parse("application/json"), json)).build();
    }

    private static Bundle args() {
        return InstrumentationRegistry.getArguments();
    }

    private interface Run { void run(boolean adapted) throws Exception; }

    private void profiles(String page, Run run) throws Exception {
        Bundle args = args();
        String shape = args.getString("watchShape", "");
        if ((!shape.equals("round") && !shape.equals("square"))
                || !args.getString("cleanTestDevice", "").equals("yes")
                || Integer.parseInt(args.getString("watchWidthDp", "0")) <= 0
                || Integer.parseInt(args.getString("watchDpi", "0")) <= 0) {
            throw new IllegalArgumentException("缺手表档位或 cleanTestDevice=yes");
        }
        SharedPreferences prefs = SharedPreferencesUtil.getSharedPreferences();
        Map<String, ?> old = prefs.getAll();
        try {
            for (float font : new float[]{0.5f, 1f, 2f}) {
                // 圆形关闭适配是对照组，只校验矩形窗口；不要求故意关闭的圆形裁边补偿仍生效。
                for (int mode = 0; mode <= (shape.equals("round") ? 1 : 0); mode++) {
                    boolean adapted = mode == 1;
                    state = page + "/" + shape + "/适配=" + adapted + "/字号=" + font;
                    if (!prefs.edit().putBoolean(SettingsKeys.UI_ROUND, adapted)
                            .putFloat(SettingsKeys.FONT_SIZE_SCALE, font)
                            .putBoolean(SettingsKeys.TOPBAR_ISLAND, false).commit()) {
                        throw new IllegalStateException("测试偏好设置未写入");
                    }
                    run.run(adapted);
                }
            }
        } finally {
            SharedPreferences.Editor editor = prefs.edit();
            for (String key : PREF_KEYS) {
                Object value = old.get(key);
                if (value instanceof Boolean) editor.putBoolean(key, (Boolean) value);
                else if (value instanceof Float) editor.putFloat(key, (Float) value);
                else editor.remove(key);
            }
            if (!editor.commit()) throw new IllegalStateException("测试偏好设置未恢复");
        }
        assertTrue(failures.toString(), failures.isEmpty());
    }

    private void verifyCache(Activity a, boolean adapted) {
        DisplayMetrics display = metrics(a);
        verifyTop(a, display, adapted);
        View dock = view(a, R.id.cache_bottom_bar, View.class);
        TextView count = view(a, R.id.text_selected, TextView.class);
        TextView start = view(a, R.id.btn_start, TextView.class);
        WatchBarMetrics.checkCompact(dock, adapted, "番剧/多P缓存", state, failures);
        verifyLabel(count, display, adapted, false, "底栏选中计数");
        verifyLabel(start, display, adapted, false, "开始缓存");
        hit(start, display, adapted, "开始缓存");
        RectF available = contentArea(a, dock);
        check(available.height() > 0, "固定顶底栏把内容区压没");
        check(containsVertical(available, bounds(list(a))), "列表窗口延伸进固定栏");
    }

    private void verifyTop(Activity a, DisplayMetrics dm, boolean adapted) {
        RectF title = verifyLabel(view(a, R.id.pageName, TextView.class), dm, adapted, true, "页名");
        RectF clock = verifyLabel(view(a, R.id.timeText, TextView.class), dm, adapted, false, "时钟");
        if (title != null && clock != null) check(!RectF.intersects(title, clock), "页名与时钟重叠");
    }

    private static DisplayMetrics metrics(Activity a) {
        Bundle args = args();
        DisplayMetrics dm = new DisplayMetrics();
        a.getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        boolean round = "round".equals(args.getString("watchShape", ""));
        if (Math.round(dm.widthPixels / dm.density) != Integer.parseInt(args.getString("watchWidthDp", "0"))
                || dm.densityDpi != Integer.parseInt(args.getString("watchDpi", "0"))
                || (Build.VERSION.SDK_INT >= 23 && a.getResources().getConfiguration().isScreenRound() != round)) {
            throw new IllegalStateException("手表形状、像素密度或逻辑宽度与档位不符");
        }
        optionalInt(args, "watchWidthPx", dm.widthPixels);
        optionalInt(args, "watchHeightPx", dm.heightPixels);
        optionalInt(args, "watchResourceWidthDp", a.getResources().getConfiguration().screenWidthDp);
        String font = args.getString("watchSystemFontScale");
        if (font != null && Math.abs(android.provider.Settings.System.getFloat(
                a.getContentResolver(), android.provider.Settings.System.FONT_SCALE, 1f) - Float.parseFloat(font)) > 0.001f) {
            throw new IllegalStateException("系统字号与运行档位不符");
        }
        return dm;
    }

    private static void optionalInt(Bundle args, String key, int value) {
        if (args.containsKey(key) && value != Integer.parseInt(args.getString(key))) {
            throw new IllegalStateException(key + " 实际 " + value + " 与配置不符");
        }
    }

    private interface Ready<A extends Activity> { boolean test(A a); }

    private static <A extends Activity> void ready(ActivityScenario<A> scene, Ready<A> probe, String why) {
        if (!waitUntil(scene, probe)) throw new IllegalStateException("夹具未进入可验证状态：" + why);
    }

    private static <A extends Activity> boolean waitUntil(ActivityScenario<A> scene, Ready<A> probe) {
        long until = SystemClock.uptimeMillis() + 10000;
        while (SystemClock.uptimeMillis() < until) {
            AtomicBoolean result = new AtomicBoolean();
            scene.onActivity(a -> result.set(probe.test(a) && !a.getWindow().getDecorView().isLayoutRequested()));
            if (result.get()) {
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                return true;
            }
            SystemClock.sleep(45);
        }
        return false;
    }

    private <A extends Activity> boolean selectLastRow(ActivityScenario<A> scene, int index, boolean adapted) {
        scene.onActivity(a -> {
            RecyclerView.LayoutManager lm = list(a).getLayoutManager();
            if (!(lm instanceof LinearLayoutManager)) throw new IllegalStateException("列表滚动夹具需适配新 LayoutManager");
            ((LinearLayoutManager) lm).scrollToPositionWithOffset(index, 0);
        });
        waitUntil(scene, a -> !list(a).isLayoutRequested()
                && (list(a).getHeight() <= 0 || list(a).getLayoutManager().findViewByPosition(index) != null));
        AtomicBoolean clicked = new AtomicBoolean();
        scene.onActivity(a -> {
            RecyclerView.LayoutManager lm = list(a).getLayoutManager();
            View row = lm.findViewByPosition(index);
            RectF available = contentArea(a, view(a, R.id.cache_bottom_bar, View.class));
            if (row == null) {
                check(false, "滚到末尾后仍找不到可见数据行，内容区=" + available);
                return;
            }
            // 仅在明确滚动定位后断言；不把自然滚动时露出半行当缺陷。
            if (row.getHeight() <= unoccludedRootSpan(a)) {
                check(containsVertical(available, bounds(row)), "滚到最后一行仍被顶栏或底栏遮挡");
            }
            if (hit(row, metrics(a), adapted, "最后一行")) {
                clicked.set(row.performClick()); // 只切换勾选，不点击底栏的开始缓存。
                check(clicked.get(), "条目没有响应选择");
            }
        });
        return clicked.get();
    }

    private static int unoccludedRootSpan(Activity a) {
        View root = view(a, android.R.id.content, View.class);
        return root.getHeight() - root.getPaddingTop() - root.getPaddingBottom();
    }

    private static RecyclerView list(Activity a) {
        return view(a, R.id.recyclerView, RecyclerView.class);
    }

    private static boolean countMatches(Activity a, int format, Object... args) {
        return a.getString(format, args).contentEquals(view(a, R.id.text_selected, TextView.class).getText());
    }

    private static <V extends View> V view(Activity a, int id, Class<V> kind) {
        View v = a.findViewById(id);
        if (!kind.isInstance(v)) throw new IllegalStateException("夹具找不到预期控件 #" + id);
        return kind.cast(v);
    }

    private static RectF contentArea(Activity a, View bottom) {
        RectF root = bounds(view(a, android.R.id.content, View.class));
        RectF top = bounds(view(a, R.id.top, View.class));
        RectF dock = bounds(bottom);
        return new RectF(root.left, Math.max(root.top, top.bottom), root.right, Math.min(root.bottom, dock.top));
    }

    private static boolean containsVertical(RectF outer, RectF inner) {
        return inner.height() > 0 && outer.top <= inner.top + 1 && outer.bottom >= inner.bottom - 1;
    }

    private static RectF bounds(View v) {
        int[] xy = new int[2];
        v.getLocationOnScreen(xy);
        return new RectF(xy[0], xy[1], xy[0] + v.getWidth(), xy[1] + v.getHeight());
    }

    private RectF verifyLabel(TextView view, DisplayMetrics dm, boolean rounded, boolean ellipsisOkay, String label) {
        Layout layout = view.getLayout();
        Rect visible = new Rect();
        if (!view.isShown() || view.getText().length() == 0 || layout == null || layout.getLineCount() == 0
                || !view.getLocalVisibleRect(visible)
                || android.graphics.Color.alpha(view.getCurrentTextColor()) == 0) {
            check(false, label + "的文字不可见");
            return null;
        }
        RectF v = bounds(view);
        visible.offset((int)v.left, (int)v.top);
        RectF all = new RectF();
        float x = v.left + view.getCompoundPaddingLeft() - view.getScrollX();
        float y = v.top + view.getTotalPaddingTop() - view.getScrollY();
        for (int i = 0; i < layout.getLineCount(); i++) {
            if (!ellipsisOkay) check(layout.getEllipsisCount(i) == 0, label + "文案被省略");
            String lineText = layout.getText().subSequence(layout.getLineStart(i), layout.getLineEnd(i)).toString().trim();
            if (lineText.isEmpty()) continue;
            Rect ink = new Rect();
            // 用墨迹高度，不把字体自身上下留白误判为可见字被裁切。
            layout.getPaint().getTextBounds(lineText, 0, lineText.length(), ink);
            float baseline = y + layout.getLineBaseline(i);
            RectF line = new RectF(x + layout.getLineLeft(i), baseline + ink.top,
                    x + layout.getLineRight(i), baseline + ink.bottom);
            if (line.width() <= 0) continue; // 空行不是可见文案。
            check(line.left >= visible.left - 1 && line.right <= visible.right + 1
                            && line.top >= visible.top - 1 && line.bottom <= visible.bottom + 1
                            && WatchShape.box(line.left, line.top, line.right, line.bottom,
                            dm.widthPixels, dm.heightPixels, rounded), label + "文字被裁切 " + line);
            all.union(line);
        }
        check(!all.isEmpty(), label + "没有可见文字");
        return all.isEmpty() ? null : all;
    }

    private boolean hit(View v, DisplayMetrics dm, boolean adapted, String name) {
        Rect visible = new Rect();
        RectF outer = bounds(v);
        boolean ok = v.isShown() && v.isEnabled() && v.isClickable() && v.getLocalVisibleRect(visible)
                && visible.contains(v.getWidth() / 2, v.getHeight() / 2)
                && WatchShape.point(outer.centerX(), outer.centerY(), dm.widthPixels, dm.heightPixels, adapted);
        check(ok, name + "的点击中心不可达");
        return ok;
    }

    private void check(boolean condition, String why) {
        if (!condition) failures.add(state + "：" + why);
    }
}

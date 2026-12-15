package com.RobinNotBad.BiliClient.uitest;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.Layout;
import android.util.DisplayMetrics;
import android.view.View;
import android.widget.TextView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.viewpager.widget.ViewPager;
import com.RobinNotBad.BiliClient.BuildConfig;
import com.RobinNotBad.BiliClient.R;
import com.RobinNotBad.BiliClient.activity.ImageViewerActivity;
import com.RobinNotBad.BiliClient.activity.disguise.BluetoothDisguiseActivity;
import com.RobinNotBad.BiliClient.activity.settings.SettingPlayerUiActivity;
import com.RobinNotBad.BiliClient.activity.settings.UpdateActivity;
import com.RobinNotBad.BiliClient.adapter.SettingsAdapter;
import com.RobinNotBad.BiliClient.player.PlayerUiLayout;
import com.RobinNotBad.BiliClient.util.DisguiseSilencer;
import com.RobinNotBad.BiliClient.util.SettingsKeys;
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import static org.junit.Assert.assertTrue;

/** 这些是真实页面的专用场景：有意浮在图片上的控件、模态卡片等不套用列表页的留白口径。 */
public final class OtherSurfacesBarsTest {
    private final List<String> failures = new ArrayList<>();
    private String state;

    @Test public void imageViewerBars() throws Exception {
        checkCleanDevice();
        List<File> files = new ArrayList<>();
        try {
            for (int color : new int[]{0xffbe6070, 0xff208769}) {
                File file = new File(InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir(),
                        "watch-ui-image-" + UUID.randomUUID() + ".png");
                files.add(file);
                Bitmap image = Bitmap.createBitmap(40, 52, Bitmap.Config.ARGB_8888);
                try (FileOutputStream output = new FileOutputStream(file)) {
                    image.eraseColor(color);
                    if (!image.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                        throw new IOException("测试图片写入失败");
                    }
                } finally {
                    image.recycle();
                }
            }
            forProfiles("图片查看", p -> {
                ArrayList<String> paths = new ArrayList<>();
                for (File file : files) paths.add(file.getAbsolutePath());
                Intent intent = intent(ImageViewerActivity.class).putStringArrayListExtra("imageList", paths);
                try (ActivityScenario<ImageViewerActivity> scene = ActivityScenario.launch(intent)) {
                    await(scene, a -> stable(a, R.id.top, R.id.viewPager), "图片布局未就绪");
                    imagePage(scene, p, 0);
                    scene.onActivity(a -> ((ViewPager)mustView(a, R.id.viewPager)).setCurrentItem(1, false));
                    await(scene, a -> stable(a, R.id.viewPager)
                            && ((ViewPager)mustView(a, R.id.viewPager)).getCurrentItem() == 1, "翻页未完成");
                    imagePage(scene, p, 1);
                }
            });
        } finally {
            for (File file : files) {
                if (file.exists() && !file.delete()) throw new IOException("测试图片清理失败：" + file.getName());
            }
        }
    }

    private void imagePage(ActivityScenario<ImageViewerActivity> scene, Profile p, int page) {
        scene.onActivity(a -> {
            DisplayMetrics pixels = actual(a, p);
            View top = wanted(a, R.id.top);
            View image = wanted(a, R.id.viewPager);
            View download = wanted(a, R.id.btn_download);
            RectF downloadBox = action(download, pixels, p.adapted, "下载图标");
            check(download != null && download.getContentDescription() != null
                    && download.getContentDescription().length() > 0, "下载图标没有无障碍名称");
            RectF clock = label(wanted(a, R.id.timeText), pixels, p.adapted, false, "时钟");
            RectF heading = label(wanted(a, R.id.pageName), pixels, p.adapted, !p.adapted, "顶栏标题");
            noOverlap(heading, clock, "顶栏标题遮挡时钟");
            String expected = a.getString(R.string.text_image_viewer_page_count, page + 1, 2);
            View pageCount = wanted(a, R.id.text_page);
            if (p.adapted) {
                check(expected.contentEquals(textOf(wanted(a, R.id.pageName))), "翻页后顶栏没有正确页码：" + expected);
                check(visible(pageCount).isEmpty(), "圆屏适配时底部重复显示页码");
            } else {
                check(expected.contentEquals(textOf(pageCount)), "翻页后底部没有正确页码：" + expected);
                RectF counter = label(pageCount, pixels, false, false, "页码");
                noOverlap(counter, downloadBox, "底部页码遮挡下载图标");
            }
            check(!visible(image).isEmpty(), "图片区域不见了");
            noOverlap(visible(top), downloadBox, "顶栏遮挡下载控件");
            // 图片背景铺到下载按钮下面是有意设计，不把这一层叠加作为遮挡失败。
        });
    }

    @Test public void playerSettingsPanelBars() throws Exception {
        forProfiles("播放器设置", p -> {
            SharedPreferences prefs = SharedPreferencesUtil.getSharedPreferences();
            put(prefs.edit().remove(PlayerUiLayout.KEY));
            try (ActivityScenario<SettingPlayerUiActivity> scene =
                         ActivityScenario.launch(SettingPlayerUiActivity.class)) {
                await(scene, a -> stable(a, R.id.top, R.id.contentList) && adapterReady(a, R.id.contentList),
                        "异步加载的设置列表未就绪");
                AtomicInteger slot = new AtomicInteger(RecyclerView.NO_POSITION);
                scene.onActivity(a -> {
                    DisplayMetrics dm = actual(a, p);
                    check(visible(wanted(a, R.id.cardPanel)).isEmpty(), "未打开设置卡片时出现底部面板");
                    RectF heading = label(wanted(a, R.id.pageName), dm, p.adapted, true, "顶栏标题");
                    View full = wanted(a, R.id.btnFull);
                    action(full, dm, p.adapted, "完整设置");
                    noOverlap(heading, label(full, dm, p.adapted, false, "完整设置"), "顶栏标题挡住完整设置");
                    RecyclerView list = (RecyclerView)mustView(a, R.id.contentList);
                    RecyclerView.Adapter<?> adapter = list.getAdapter();
                    if (adapter == null) throw new IllegalStateException("没有真实设置列表适配器");
                    for (int i = 0; i < adapter.getItemCount(); ++i) {
                        if (adapter.getItemViewType(i) == SettingsAdapter.TYPE_NAV) {
                            slot.set(i);
                            break;
                        }
                    }
                    if (slot.get() == RecyclerView.NO_POSITION) throw new IllegalStateException("默认布局无配置行");
                    RecyclerView.LayoutManager manager = list.getLayoutManager();
                    if (manager instanceof LinearLayoutManager) {
                        ((LinearLayoutManager)manager).scrollToPositionWithOffset(slot.get(), 0);
                    } else {
                        list.scrollToPosition(slot.get());
                    }
                });
                await(scene, a -> ((RecyclerView)mustView(a, R.id.contentList))
                        .findViewHolderForAdapterPosition(slot.get()) != null, "无法将真实配置行滚入列表");
                scene.onActivity(a -> {
                    RecyclerView list = (RecyclerView)mustView(a, R.id.contentList);
                    RecyclerView.ViewHolder holder = list.findViewHolderForAdapterPosition(slot.get());
                    // 默认布局首个导航行是「锁定」配置；核对文案后才打开，绝不执行面板内的修改。
                    String target = a.getString(R.string.setting_player_btn_lock);
                    if (holder == null || !target.contentEquals(textOf(holder.itemView.findViewById(R.id.nav_title)))
                            || !holder.itemView.performClick()) {
                        throw new IllegalStateException("无法从「锁定」设置项打开配置面板");
                    }
                });
                await(scene, a -> {
                    View panel = a.findViewById(R.id.cardPanel);
                    return panel != null && panel.isShown() && panel.getHeight() > 0
                            && Math.abs(panel.getTranslationY()) < 1
                            && stable(a, R.id.top, R.id.cardPanel) && adapterReady(a, R.id.cardList);
                }, "设置面板未完成展开");
                AtomicBoolean clicked = new AtomicBoolean();
                scene.onActivity(a -> {
                    DisplayMetrics dm = actual(a, p);
                    View top = wanted(a, R.id.top);
                    View panel = wanted(a, R.id.cardPanel);
                    noOverlap(visible(top), visible(panel), "展开的设置卡片压到顶栏");
                    RectF title = label(wanted(a, R.id.cardTitle), dm, p.adapted, true, "设置卡片标题");
                    View close = wanted(a, R.id.cardClose);
                    action(close, dm, p.adapted, "关闭卡片");
                    noOverlap(title, label(close, dm, p.adapted, false, "关闭卡片"), "面板标题遮挡关闭按钮");
                    View items = wanted(a, R.id.cardList);
                    check(!visible(items).isEmpty(), "打开设置面板后没有可浏览的选项区域");
                    // 此处是预期的可滚动模态区域，不强制显示整张设置卡片或所有选项。
                    if (close != null && close.isClickable()) {
                        clicked.set(close.performClick());
                        check(clicked.get(), "关闭面板的控制未响应");
                    }
                });
                // 若按钮本身缺失，保留上面的布局断言，不把缺失按钮伪装成等动画的环境问题。
                if (clicked.get()) {
                    await(scene, a -> visible(a.findViewById(R.id.cardPanel)).isEmpty(), "关闭动画未完成");
                }
            }
        });
    }

    @Test public void updateOfferBars() throws Exception {
        // 共存版 showUpdateInfo 会启动商店网络探查。本 fixture 只能由现有 Standard CI 跑。
        if (BuildConfig.COEXIST) throw new IllegalStateException("更新页 UI 夹具只支持 Standard 测试包");
        forProfiles("更新页", p -> {
            for (boolean forced : new boolean[]{false, true}) {
                Intent intent = intent(UpdateActivity.class)
                        .putExtra("has_config", true).putExtra("version_code", BuildConfig.VERSION_CODE + 1)
                        .putExtra("version_name", "UI-FIXTURE")
                        .putExtra("description", "用于界面测试的离线更新说明。\n" + repeatDescription())
                        .putExtra("download_url", "").putExtra("force_update", forced);
                try (ActivityScenario<UpdateActivity> scene = ActivityScenario.launch(intent)) {
                    await(scene, a -> stable(a, R.id.top, R.id.button_container), "更新说明布局未就绪");
                    scene.onActivity(a -> update(a, p, forced, false));
                    if (!forced) {
                        // 「已是最新」走生产的渲染入口，不走在线版本查询。
                        scene.onActivity(a -> {
                            try {
                                java.lang.reflect.Method latest = UpdateActivity.class.getDeclaredMethod("showLatestInfo");
                                latest.setAccessible(true);
                                latest.invoke(a);
                            } catch (ReflectiveOperationException e) {
                                throw new IllegalStateException("离线已是最新场景未能调用真实渲染入口", e);
                            }
                        });
                        await(scene, a -> stable(a, R.id.top, R.id.button_container), "已是最新布局未就绪");
                        scene.onActivity(a -> update(a, p, false, true));
                    }
                }
            }
        });
    }

    private static String repeatDescription() {
        StringBuilder lines = new StringBuilder();
        for (int i = 1; i <= 12; ++i) lines.append("测试说明第 ").append(i).append(" 行。\n");
        return lines.toString();
    }

    private void update(UpdateActivity a, Profile p, boolean forced, boolean latest) {
        DisplayMetrics dm = actual(a, p);
        RectF title = label(wanted(a, R.id.pageName), dm, p.adapted, true, "顶栏标题");
        RectF clock = label(wanted(a, R.id.timeText), dm, p.adapted, false, "时钟");
        noOverlap(title, clock, "更新页标题遮挡时钟");
        View cancel = wanted(a, R.id.cancel_btn);
        action(cancel, dm, p.adapted, "返回或退出");
        RectF cancelInk = label(cancel, dm, p.adapted, false, "返回或退出");
        View download = wanted(a, R.id.download_btn);
        View save = wanted(a, R.id.save_btn);
        if (latest) {
            check(visible(download).isEmpty() && visible(save).isEmpty(), "没有更新时仍露出下载或保存");
        } else {
            action(download, dm, p.adapted, "下载更新");
            noOverlap(cancelInk, label(download, dm, p.adapted, false, "下载更新"), "退出动作遮挡下载文字");
            if (forced) check(visible(save).isEmpty(), "强制更新提供了不该显示的只保存入口");
            else {
                action(save, dm, p.adapted, "保存更新");
                label(save, dm, p.adapted, false, "保存更新");
            }
        }
        View footer = wanted(a, R.id.button_container);
        RectF scroll = visible(wanted(a, R.id.desc_scroll));
        check(!scroll.isEmpty(), "上下栏展示后更新说明没有可滚动区域");
        noOverlap(visible(wanted(a, R.id.top)), visible(footer), "更新页顶底栏相互覆盖");
        noOverlap(scroll, visible(footer), "底部操作盖住更新说明的滚动区域");
    }

    @Test public void bluetoothDisguiseBars() throws Exception {
        forProfiles("蓝牙假提示", p -> {
            SharedPreferences prefs = SharedPreferencesUtil.getSharedPreferences();
            if (DisguiseSilencer.isActive()
                    || prefs.getInt(DisguiseSilencer.KEY_SAVED_VOLUME, DisguiseSilencer.NO_VOLUME) >= 0) {
                throw new IllegalStateException("测试机有遗留的伪装静音状态，拒绝启动以免影响音量");
            }
            put(prefs.edit().putBoolean(SettingsKeys.DISGUISE_SILENT_ENABLED, false));
            try (ActivityScenario<BluetoothDisguiseActivity> scene =
                         ActivityScenario.launch(BluetoothDisguiseActivity.class)) {
                await(scene, a -> stable(a, R.id.disguise_bt_root, R.id.disguise_bt_body), "提示卡片未就绪");
                scene.onActivity(a -> {
                    DisplayMetrics dm = actual(a, p);
                    RectF heading = label(wanted(a, R.id.disguise_bt_title), dm, p.adapted, false, "提示标题");
                    RectF body = label(wanted(a, R.id.disguise_bt_body), dm, p.adapted, false, "提示正文");
                    View retry = wanted(a, R.id.disguise_bt_retry);
                    View cancel = wanted(a, R.id.disguise_bt_cancel);
                    action(retry, dm, p.adapted, "重试");
                    action(cancel, dm, p.adapted, "取消");
                    RectF retryInk = label(retry, dm, p.adapted, false, "重试");
                    RectF cancelInk = label(cancel, dm, p.adapted, false, "取消");
                    noOverlap(heading, body, "提示标题遮挡正文");
                    noOverlap(body, retryInk, "重试遮住提示正文");
                    noOverlap(body, cancelInk, "取消遮住提示正文");
                    noOverlap(retryInk, cancelInk, "两个操作文案重叠");
                });
            }
        });
    }

    private static Intent intent(Class<? extends Activity> type) {
        return new Intent(InstrumentationRegistry.getInstrumentation().getTargetContext(), type);
    }

    private static void checkCleanDevice() {
        if (!"yes".equals(InstrumentationRegistry.getArguments().getString("cleanTestDevice"))) {
            throw new IllegalArgumentException("只允许在无账号、无缓存的测试机运行，请提供 cleanTestDevice=yes");
        }
    }

    private interface Case { void run(Profile profile) throws Exception; }
    private interface Condition<A extends Activity> { boolean ready(A activity); }

    private void forProfiles(String page, Case test) throws Exception {
        checkCleanDevice();
        Bundle args = InstrumentationRegistry.getArguments();
        String shape = args.getString("watchShape", "");
        if (!"round".equals(shape) && !"square".equals(shape)) {
            throw new IllegalArgumentException("需要 watchShape=round 或 square");
        }
        SharedPreferences prefs = SharedPreferencesUtil.getSharedPreferences();
        Map<String, ?> old = prefs.getAll();
        try {
            for (boolean adapted : "round".equals(shape) ? new boolean[]{false, true} : new boolean[]{false}) {
                for (float scale : new float[]{0.5f, 1f, 2f}) {
                    Profile profile = new Profile(args, adapted);
                    state = page + " / " + shape + " / 圆适配=" + adapted + " / 字号=" + scale;
                    put(prefs.edit().putBoolean(SettingsKeys.UI_ROUND, adapted)
                            .putFloat(SettingsKeys.FONT_SIZE_SCALE, scale)
                            .putBoolean(SettingsKeys.TOPBAR_ISLAND, false));
                    test.run(profile);
                }
            }
        } finally {
            restore(prefs, old, SettingsKeys.UI_ROUND, SettingsKeys.FONT_SIZE_SCALE, SettingsKeys.TOPBAR_ISLAND,
                    SettingsKeys.DISGUISE_SILENT_ENABLED, PlayerUiLayout.KEY, "update_last_new_version");
        }
        assertTrue(failures.toString(), failures.isEmpty());
    }

    private static void put(SharedPreferences.Editor editor) {
        if (!editor.commit()) throw new IllegalStateException("测试首选项写入失败");
    }

    private static void restore(SharedPreferences prefs, Map<String, ?> old, String... keys) {
        SharedPreferences.Editor editor = prefs.edit();
        for (String key : keys) {
            Object value = old.get(key);
            if (value == null) editor.remove(key);
            else if (value instanceof Boolean) editor.putBoolean(key, (Boolean)value);
            else if (value instanceof Float) editor.putFloat(key, (Float)value);
            else if (value instanceof String) editor.putString(key, (String)value);
            else if (value instanceof Integer) editor.putInt(key, (Integer)value);
            else throw new IllegalStateException("无法还原测试设置：" + key);
        }
        put(editor);
    }

    private static final class Profile {
        final boolean adapted, round;
        final int width, height, widthDp, dpi;
        final Float systemScale;
        Profile(Bundle args, boolean adapted) {
            this.adapted = adapted;
            this.round = "round".equals(args.getString("watchShape"));
            this.widthDp = Integer.parseInt(args.getString("watchWidthDp", "0"));
            this.dpi = Integer.parseInt(args.getString("watchDpi", "0"));
            this.width = Integer.parseInt(args.getString("watchWidthPx", "0"));
            this.height = Integer.parseInt(args.getString("watchHeightPx", "0"));
            String font = args.getString("watchSystemFontScale");
            this.systemScale = font == null ? null : Float.parseFloat(font);
            if (widthDp <= 0 || dpi <= 0) throw new IllegalArgumentException("缺少测试表盘宽度或 DPI");
        }
    }

    private static DisplayMetrics actual(Activity a, Profile p) {
        DisplayMetrics dm = new DisplayMetrics();
        a.getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        if ((p.width > 0 && dm.widthPixels != p.width) || (p.height > 0 && dm.heightPixels != p.height)
                || dm.densityDpi != p.dpi || Math.round(dm.widthPixels * 160f / dm.densityDpi) != p.widthDp
                || (Build.VERSION.SDK_INT >= 23 && a.getResources().getConfiguration().isScreenRound() != p.round)) {
            throw new IllegalStateException("实际表盘与配置不符：" + dm);
        }
        if (p.systemScale != null && Math.abs(p.systemScale - Settings.System.getFloat(
                a.getContentResolver(), Settings.System.FONT_SCALE, 1f)) > 0.005f) {
            throw new IllegalStateException("系统字号档未生效");
        }
        return dm;
    }

    private static <A extends Activity> void await(ActivityScenario<A> scene, Condition<A> condition, String problem) {
        long end = SystemClock.uptimeMillis() + 5000;
        AtomicBoolean ready = new AtomicBoolean();
        while (SystemClock.uptimeMillis() < end) {
            scene.onActivity(a -> ready.set(condition.ready(a)));
            if (ready.get()) return;
            SystemClock.sleep(30);
        }
        throw new IllegalStateException(problem);
    }

    private static boolean adapterReady(Activity a, int id) {
        RecyclerView v = a.findViewById(id);
        return v != null && v.getAdapter() != null && v.getAdapter().getItemCount() > 0;
    }

    private static boolean stable(Activity a, int... ids) {
        View decor = a.getWindow().getDecorView();
        if (!decor.isLaidOut() || decor.isLayoutRequested()) return false;
        for (int id : ids) {
            View v = a.findViewById(id);
            if (v == null || v.isLayoutRequested()) return false;
        }
        return true;
    }

    private View wanted(Activity a, int id) {
        View v = a.findViewById(id);
        check(v != null, "缺少界面控件：" + a.getResources().getResourceEntryName(id));
        return v;
    }

    private static View mustView(Activity a, int id) {
        View v = a.findViewById(id);
        if (v == null) throw new IllegalStateException("夹具依赖的宿主控件不存在：" + id);
        return v;
    }

    private static CharSequence textOf(View v) {
        return v instanceof TextView ? ((TextView)v).getText() : "";
    }

    private static RectF visible(View v) {
        if (v == null || !v.isShown() || v.getWidth() <= 0 || v.getHeight() <= 0) return new RectF();
        for (View current = v; current != null; current = current.getParent() instanceof View
                ? (View)current.getParent() : null) {
            if (current.getAlpha() <= 0.01f) return new RectF();
        }
        Rect local = new Rect();
        if (!v.getLocalVisibleRect(local)) return new RectF();
        int[] origin = new int[2];
        v.getLocationOnScreen(origin);
        local.offset(origin[0], origin[1]);
        return new RectF(local);
    }

    private RectF action(View v, DisplayMetrics dm, boolean round, String label) {
        RectF clip = visible(v);
        check(v != null && !clip.isEmpty() && v.isClickable() && v.isEnabled()
                && WatchShape.point(clip.centerX(), clip.centerY(), dm.widthPixels, dm.heightPixels, round),
                label + "无可点的可见区域");
        return clip;
    }

    private RectF label(View v, DisplayMetrics dm, boolean round, boolean allowEllipsis, String name) {
        RectF visible = visible(v), union = new RectF();
        if (!(v instanceof TextView) || visible.isEmpty()) {
            check(false, name + "未显示");
            return union;
        }
        TextView text = (TextView)v;
        Layout layout = text.getLayout();
        if (layout == null || layout.getLineCount() == 0 || text.getText().length() == 0
                || android.graphics.Color.alpha(text.getCurrentTextColor()) == 0) {
            check(false, name + "没有排出可见文字");
            return union;
        }

        int[] xy = new int[2];
        text.getLocationOnScreen(xy);
        float x = xy[0] + text.getCompoundPaddingLeft() - text.getScrollX();
        float y = xy[1] + text.getTotalPaddingTop() - text.getScrollY();
        for (int i = 0; i < layout.getLineCount(); i++) {
            int count = layout.getEllipsisCount(i);
            check(allowEllipsis || count == 0, name + "文案被省略");
            int start = layout.getLineStart(i), end = layout.getLineVisibleEnd(i);
            CharSequence complete = layout.getText();
            if (end > complete.length() || start >= end) continue;
            String line = complete.subSequence(start, end).toString();
            if (count > 0) {
                int leading = Math.min(line.length(), layout.getEllipsisStart(i));
                int trailing = Math.min(line.length(), leading + count);
                line = line.substring(0, leading) + "…" + line.substring(trailing);
            }
            if (line.trim().isEmpty()) continue;
            // 只约束文字笔画，不把 includeFontPadding、圆形屏幕裁掉的背景或行间留白判成缺陷。
            Rect ink = new Rect();
            text.getPaint().getTextBounds(line, 0, line.length(), ink);
            if (ink.isEmpty()) continue;
            float baseline = y + layout.getLineBaseline(i);
            float left = x + layout.getLineLeft(i);
            RectF lineInk = new RectF(left + ink.left, baseline + ink.top, left + ink.right, baseline + ink.bottom);
            check(lineInk.left >= visible.left - 1 && lineInk.top >= visible.top - 1
                            && lineInk.right <= visible.right + 1 && lineInk.bottom <= visible.bottom + 1
                            && WatchShape.box(lineInk.left, lineInk.top, lineInk.right, lineInk.bottom,
                            dm.widthPixels, dm.heightPixels, round),
                    name + "的文字笔画被裁切 " + lineInk + " 可见区域 " + visible);
            union.union(lineInk);
        }
        check(!union.isEmpty(), name + "没有实际可见文案");
        return union;
    }

    private void noOverlap(RectF a, RectF b, String message) {
        if (a.isEmpty() || b.isEmpty()) return;
        RectF overlap = new RectF(a);
        if (overlap.intersect(b)) check(overlap.width() <= 1 || overlap.height() <= 1, message + "：" + overlap);
    }

    private void check(boolean pass, String error) {
        if (!pass) failures.add(state + "：" + error);
    }
}

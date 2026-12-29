package com.RobinNotBad.BiliClient.uitest;

import android.app.Activity;
import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.RectF;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.text.Layout;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import com.RobinNotBad.BiliClient.R;
import com.RobinNotBad.BiliClient.activity.user.favorite.FavoriteVideoListActivity;
import com.RobinNotBad.BiliClient.activity.video.local.DownloadListActivity;
import com.RobinNotBad.BiliClient.activity.video.local.LocalListActivity;
import com.RobinNotBad.BiliClient.model.VideoCard;
import com.RobinNotBad.BiliClient.util.FileUtil;
import com.RobinNotBad.BiliClient.util.SettingsKeys;
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil;
import com.RobinNotBad.BiliClient.util.view.TopbarActions;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import static org.junit.Assert.assertTrue;

/** 仅在干净测试设备运行；不同形状和分辨率由设备矩阵提供，不伪造 Configuration。 */
public class WatchBarsTest {
    private static final String TAG = "WatchBarsTest";
    private static final String LONG_TITLE = "下载列表测试：这是一条应允许省略的很长手表页面标题";
    private final Instrumentation inst = InstrumentationRegistry.getInstrumentation();
    private final List<String> failures = new ArrayList<>();
    private String fixture;

    @Test public void downloadBars() throws IOException { runPage("downloads"); }
    @Test public void cacheBars() throws IOException { runPage("cache"); }
    @Test public void favoriteBars() throws IOException { runPage("favorite"); }

    private void runPage(String page) throws IOException {
        Bundle args = InstrumentationRegistry.getArguments();
        String shape = args.getString("watchShape", "");
        if (!"round".equals(shape) && !"square".equals(shape)) {
            throw new IllegalArgumentException("测试配置错误：需要 watchShape=round 或 square");
        }
        int expectedDp = Integer.parseInt(args.getString("watchWidthDp", "0"));
        int expectedDpi = Integer.parseInt(args.getString("watchDpi", "0"));
        if (expectedDp <= 0 || expectedDpi <= 0) {
            throw new IllegalArgumentException("测试配置错误：需填写 watchWidthDp 与 watchDpi");
        }
        if (!"yes".equals(args.getString("cleanTestDevice"))) {
            throw new IllegalArgumentException("只可在无账号、无用户缓存的测试设备上运行；请传 cleanTestDevice=yes");
        }
        boolean roundDevice = "round".equals(shape);
        boolean tight = roundDevice || expectedDp < 260;
        float systemScale = Float.parseFloat(args.getString("watchSystemFontScale", "1.0"));
        float previousOff = 0f, previousOn = 0f;
        float previousScale = 0f;
        SharedPreferences prefs = SharedPreferencesUtil.getSharedPreferences();
        Map<String, ?> old = prefs.getAll();
        File seed = null;
        File media = null;
        try {
            if ("cache".equals(page)) {
                // 测试夹具只授基础存储权限而不授 MANAGE_EXTERNAL_STORAGE，
                // 置已关闭标记隔离缓存顶层权限横幅，避免其挤占视频卡视口（不弱化权限检测本身）。
                if (!prefs.edit().putBoolean(SettingsKeys.CACHE_ALL_FILES_BANNER_DISMISSED, true).commit()) {
                    throw new IllegalStateException("测试设置写入失败：cache_all_files_banner_dismissed");
                }
                File root = FileUtil.resolveVideoDownloadDir(inst.getTargetContext());
                if (root == null || !root.isDirectory()) throw new IOException("测试缓存目录不可用");
                seed = new File(root, "WatchUiFixture-" + java.util.UUID.randomUUID());
                if (!seed.mkdir()) throw new IOException("无法创建测试夹");
                media = new File(seed, "video.mp4");
                try (FileOutputStream output = new FileOutputStream(media)) { output.write(0); }
            }
            for (float scale : new float[]{0.5f, 1f, 2f}) {
                boolean prevCapped = tight && previousScale > 0f && (systemScale * previousScale) >= 1.25f - 0.01f;
                applyWatchSettings(prefs, false, scale);
                if ("downloads".equals(page)) {
                    float off = render(shape, expectedDp, expectedDpi, false, scale);
                    if (prevCapped) {
                        check(Math.abs(off - previousOff) <= 1.5f,
                                "触顶 1.25x 封顶后，普通适配时钟字号未保持稳定：prev=" + previousOff + " cur=" + off);
                    } else {
                        check(off > previousOff, "增大应用字号后，普通适配时钟字号没有增加");
                    }
                    previousOff = off;
                    if (roundDevice) {
                        applyWatchSettings(prefs, true, scale);
                        float on = render(shape, expectedDp, expectedDpi, true, scale);
                        if (prevCapped) {
                            check(Math.abs(on - previousOn) <= 1.5f,
                                    "触顶 1.25x 封顶后，圆屏时钟字号未保持稳定：prev=" + previousOn + " cur=" + on);
                        } else {
                            check(on > previousOn, "增大应用字号后，圆屏时钟字号没有增加");
                        }
                        previousOn = on;
                        check(Math.abs(off - on) <= 0.5f, "同机、同设置下圆屏适配改变了时钟字号");
                    }
                    previousScale = scale;
                } else {
                    if (seed != null) cacheExpanded(seed.getName(), shape, expectedDp, expectedDpi, false, scale);
                    else favoriteFolders(shape, expectedDp, expectedDpi, false, scale);
                    if (roundDevice) {
                        applyWatchSettings(prefs, true, scale);
                        if (seed != null) cacheExpanded(seed.getName(), shape, expectedDp, expectedDpi, true, scale);
                        else favoriteFolders(shape, expectedDp, expectedDpi, true, scale);
                    }
                }
            }
        } finally {
            SharedPreferences.Editor restore = prefs.edit();
            for (String key : new String[]{
                    SettingsKeys.UI_ROUND,
                    SettingsKeys.FONT_SIZE_SCALE,
                    SettingsKeys.TOPBAR_ISLAND,
                    SettingsKeys.CACHE_ALL_FILES_BANNER_DISMISSED
            }) {
                Object previous = old.get(key);
                if (previous instanceof Boolean) restore.putBoolean(key, (Boolean) previous);
                else if (previous instanceof Float) restore.putFloat(key, (Float) previous);
                else restore.remove(key);
            }
            boolean restored = restore.commit();
            if ((media != null && media.exists() && !media.delete()) || (seed != null && !seed.delete())) {
                throw new IOException("测试夹未能自动清除：" + seed);
            }
            if (!restored) throw new IllegalStateException("测试设置恢复失败");
        }
        assertTrue(failures.toString(), failures.isEmpty());
    }

    private static void applyWatchSettings(SharedPreferences prefs, boolean adapted, float scale) {
        if (!prefs.edit().putBoolean(SettingsKeys.UI_ROUND, adapted)
                .putFloat(SettingsKeys.FONT_SIZE_SCALE, scale)
                .putBoolean(SettingsKeys.TOPBAR_ISLAND, false).commit()) {
            throw new IllegalStateException("测试设置写入失败");
        }
    }

    private float render(String shape, int expectedDp, int expectedDpi,
                         boolean adapted, float scale) throws IOException {
        fixture = "downloads-" + shape + "-" + expectedDp + "dp-" + expectedDpi + "dpi-round-" + adapted + "-font-" + scale;
        try (ActivityScenario<DownloadListActivity> scenario = ActivityScenario.launch(DownloadListActivity.class)) {
            scenario.onActivity(a -> {
                TextView title = requireView(a, R.id.pageName);
                title.setText(LONG_TITLE);
                // 离线空列表会隐藏入口；这里只用现有监听器设置多选状态，不断言入口可点，也不执行删除。
                if (!requireView(a, R.id.multiEntrySelect).performClick()) {
                    throw new IllegalStateException("测试准备失败：未能进入下载多选");
                }
            });
            AtomicReference<Float> measured = new AtomicReference<>();
            boolean stable = false;
            long end = android.os.SystemClock.uptimeMillis() + 5000;
            String previous = null;
            int matches = 0;
            while (android.os.SystemClock.uptimeMillis() < end) {
                AtomicReference<String> frame = new AtomicReference<>();
                scenario.onActivity(a -> {
                    View top = requireView(a, R.id.top), bar = requireView(a, R.id.manageBar);
                    if (!top.isLayoutRequested() && !bar.isLayoutRequested() && top.getWidth() > 0 && bar.getWidth() > 0) {
                        frame.set(signature(a));
                    }
                });
                String current = frame.get();
                matches = current != null && current.equals(previous) ? matches + 1 : 0;
                if (matches >= 2) { stable = true; break; }
                previous = current;
                Thread.sleep(32L);
            }
            if (!stable) throw new IllegalStateException("测试环境未稳定：" + fixture);
            scenario.onActivity(a -> measured.set(measure(a, shape, expectedDp, expectedDpi, adapted)));
            screenshot();
            return measured.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("测试等待中断", e);
        }
    }

    /** 进真实收藏夹页，用合成卡片替换数据层，绝不登录或访问别人的收藏夹。 */
    private void favoriteFolders(String shape, int dp, int dpi, boolean adapted, float scale) throws IOException {
        final String profile = "favorite-" + shape + "-" + dp + "dp-" + dpi + "dpi-round-" + adapted + "-font-" + scale;
        fixture = profile + "-expanded";
        Intent intent = new Intent(inst.getTargetContext(), FavoriteVideoListActivity.class)
                .putExtra("name", "默认收藏夹").putExtra("readOnly", true);
        // 不传 mediaId：实际页面不会发收藏夹详情或列表请求。等空请求退出再装夹具。
        try (ActivityScenario<FavoriteVideoListActivity> scene = ActivityScenario.launch(intent)) {
            awaitFavorite(scene, a -> !a.getSwipeRefreshLayout().isRefreshing(), "离线首屏未结束");
            scene.onActivity(WatchBarsTest::seedFavorite);
            awaitFavorite(scene, a -> favoriteReady(a), "视频卡没有完成布局");
            scene.onActivity(a -> measureFavorite(a, checkedMetrics(a, shape, dp, dpi), adapted, false, scale));
            screenshot();
            verifyFavoriteMenu(scene);

            // 翻到列表中部模拟下滚，待工具条动画结束后将第二张卡滚入可视区。
            // 不要求滚动过程的边缘卡片完整，也不把“能看一条标题”当作完整卡片。
            fixture = profile + "-settled";
            scene.onActivity(a -> a.getRecyclerView().scrollBy(0, requireView(a, R.id.recyclerView).getHeight()));
            inst.waitForIdleSync();
            android.os.SystemClock.sleep(360);
            scene.onActivity(a -> {
                RecyclerView list = a.getRecyclerView();
                if (!(list.getLayoutManager() instanceof LinearLayoutManager)) {
                    throw new IllegalStateException("收藏夹测试暂不能确定该布局管理器的滚动定位");
                }
                ((LinearLayoutManager)list.getLayoutManager()).scrollToPositionWithOffset(1, 0);
            });
            awaitFavorite(scene, a -> favoriteReady(a), "滚动定位之后没有完成布局");
            scene.onActivity(a -> measureFavorite(a, checkedMetrics(a, shape, dp, dpi), adapted, true, scale));
            screenshot();
            verifyFavoriteMenu(scene);
            if ("square".equals(shape) && !adapted) verifyFavoriteTopbarActions(scene);
        }
    }

    private void verifyFavoriteTopbarActions(ActivityScenario<FavoriteVideoListActivity> scene) {
        scene.onActivity(a -> {
            TextView title = requireView(a, R.id.pageName);
            title.setText(LONG_TITLE);
            requireView(a, R.id.btn_share).setVisibility(View.VISIBLE);
            TopbarActions.INSTANCE.layoutTopbar(a);
            FrameLayout slot = requireView(a, R.id.topbarAction);
            TextView action = new TextView(a);
            action.setText("示例");
            slot.addView(action);
            TopbarActions.INSTANCE.showActionSlot(a);
        });
        awaitFavorite(scene, a -> !requireView(a, R.id.top).isLayoutRequested()
                && requireView(a, R.id.topbarAction).getWidth() > 0, "动作位没有完成布局");
        scene.onActivity(a -> {
            View title = requireView(a, R.id.pageName), share = requireView(a, R.id.btn_share);
            View slot = requireView(a, R.id.topbarAction), clock = requireView(a, R.id.timeText);
            check(title.getWidth() > 0 && share.getWidth() > 0 && title.getRight() <= share.getLeft()
                    && share.getRight() <= slot.getLeft() && slot.getRight() <= clock.getLeft(),
                    "方屏顶栏必须依次放下标题、分享、动作位、时钟");
        });
    }

    private static void seedFavorite(FavoriteVideoListActivity a) {
        List<VideoCard> cards = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            VideoCard card = new VideoCard("离线收藏夹测试：示例视频 " + (i + 1), "测试作者",
                    "86.0万", "", 100L + i, "");
            card.duration = 180;
            cards.add(card);
        }
        a.setBottom(true);
        try {
            // 用现有数据绑定入口，不自己写 RecyclerView 或视频卡样式。
            Method showList = FavoriteVideoListActivity.class.getDeclaredMethod("showList", List.class);
            showList.setAccessible(true);
            showList.invoke(a, cards);
            // 只有按钮挂载需要正 ID；在同一主线程调用内恢复，不点分享或安排请求。
            Field id = FavoriteVideoListActivity.class.getDeclaredField("mediaId");
            Method share = FavoriteVideoListActivity.class.getDeclaredMethod("setupShareButton");
            id.setAccessible(true);
            share.setAccessible(true);
            long previous = id.getLong(a);
            id.setLong(a, 1);
            try {
                share.invoke(a);
            } finally {
                id.setLong(a, previous);
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("收藏夹离线夹具不再匹配生产绑定入口", e);
        }
        a.hideEmptyView();
    }

    // 不使用 API 24+ 的 java.util.function；项目仍支持老 Android。
    private interface FavoriteCondition {
        boolean ready(FavoriteVideoListActivity a);
    }

    private void awaitFavorite(ActivityScenario<FavoriteVideoListActivity> scene,
                               FavoriteCondition predicate, String error) {
        long deadline = android.os.SystemClock.uptimeMillis() + 4000;
        while (android.os.SystemClock.uptimeMillis() < deadline) {
            AtomicReference<Boolean> ready = new AtomicReference<>();
            scene.onActivity(a -> ready.set(predicate.ready(a)));
            if (Boolean.TRUE.equals(ready.get())) return;
            android.os.SystemClock.sleep(40);
        }
        throw new IllegalStateException("收藏夹测试准备失败：" + error + "，" + fixture);
    }

    private static boolean favoriteReady(FavoriteVideoListActivity a) {
        RecyclerView list = a.getRecyclerView();
        return list.isLaidOut() && !list.isLayoutRequested()
                && list.getAdapter() != null && list.getAdapter().getItemCount() > 1;
    }

    private void measureFavorite(FavoriteVideoListActivity a, DisplayMetrics dm, boolean adapted,
                                 boolean settled, float scale) {
        View top = requireView(a, R.id.top);
        TextView title = requireView(a, R.id.pageName);
        TextView clock = requireView(a, R.id.timeText);
        TextView share = requireView(a, R.id.btn_share);
        RectF titleLine = text(a, title, dm, adapted, true);
        RectF clockLine = text(a, clock, dm, adapted, false);
        RectF shareLine = text(a, share, dm, adapted, false);
        check(!RectF.intersects(titleLine, clockLine) && !RectF.intersects(titleLine, shareLine)
                && !RectF.intersects(clockLine, shareLine), "收藏夹标题、时钟、分享相互遮挡");

        RecyclerView list = a.getRecyclerView();
        RectF viewport = box(list);
        float contentTop = Math.max(viewport.top + list.getPaddingTop(), box(top).bottom);
        float contentBottom = viewport.bottom - list.getPaddingBottom();
        measureFavoriteFooter(a, dm, adapted, viewport);
        for (int id : new int[]{R.id.loadMoreTip, R.id.multiEntryBar}) {
            View footer = requireView(a, id);
            RectF footerBox = box(footer);
            if (footer.isShown() && footer.getHeight() > 0 && footerBox.top >= viewport.top) {
                contentBottom = Math.min(contentBottom, footerBox.top);
            }
        }

        View card = list.getLayoutManager().findViewByPosition(settled ? 1 : 0);
        float usable = contentBottom - contentTop;
        if (card == null || card.getHeight() <= 0) {
            check(false, "收藏夹卡片无法进入可视区：可用高度 " + usable + "px");
            return;
        }
        check(usable >= card.getHeight() - 1, "收藏夹可视区放不下一张完整视频卡：余 "
                + usable + "px，卡片 " + card.getHeight() + "px");
        Rect clip = new Rect();
        RectF cardBox = box(card);
        if (settled && usable >= card.getHeight() - 1) {
            check(card.getLocalVisibleRect(clip) && clip.top <= 1 && clip.bottom >= card.getHeight() - 1
                            && cardBox.top >= contentTop - 1 && cardBox.bottom <= contentBottom + 1,
                    "收藏夹定位后视频卡被顶栏或底部裁切：卡片 " + cardBox
                            + "，可视区 y=" + contentTop + "…" + contentBottom);
        }
        Log.i(TAG, fixture + " favoritesViewportPx=" + viewport + " cardPx=" + cardBox
                + " usablePx=" + usable + " title=" + titleLine + " clock=" + clockLine + " share=" + shareLine);
    }

    private static String[] favoriteFooterActions(Activity a) {
        return new String[]{a.getString(R.string.uitext_favoritevideolistactivity_009),
                a.getString(R.string.audio_entry_listen_all)};
    }

    private static boolean hasInlineLabel(View candidate) {
        if (!(candidate instanceof TextView) || !candidate.isShown()
                || candidate.getWidth() <= 0 || candidate.getHeight() <= 0) return false;
        for (View v = candidate; v != null; v = v.getParent() instanceof View ? (View)v.getParent() : null) {
            if (v.getAlpha() <= 0.01f) return false;
        }
        TextView text = (TextView) candidate;
        return android.graphics.Color.alpha(text.getCurrentTextColor()) > 0;
    }

    private void measureFavoriteFooter(FavoriteVideoListActivity a, DisplayMetrics dm, boolean adapted, RectF viewport) {
        View footer = requireView(a, R.id.multiEntryBar);
        View loading = requireView(a, R.id.loadMoreTip);
        View content = requireView(a, android.R.id.content);
        WatchBarMetrics.checkCompact(footer, adapted, "收藏夹", fixture, failures);
        int inline = 0;
        int largestLine = 0;
        for (String action : favoriteFooterActions(a)) {
            View candidate = findExactText(footer, action);
            if (!hasInlineLabel(candidate)) continue;
            inline++;
            RectF line = text(a, (TextView)candidate, dm, adapted, false);
            largestLine = Math.max(largestLine, (int)Math.ceil(line.height()));
        }
        check(inline > 0, "收藏夹底栏文案消失：至少一项原操作应直接可见，不可只剩省略号");

        // 底栏高度是页面的资源与可达性选择，不以常数断言。日志保留实测值；
        // 是否占位过多，由展开/定位后的有效可视区能否容纳一张内容卡来判定。
        float reserved = box(content).bottom - content.getPaddingBottom() - viewport.bottom;
        Log.i(TAG, fixture + " favoriteFooterPx=" + box(footer) + " reservedPx=" + reserved
                + " loadingShown=" + loading.isShown() + " inlineLabels=" + inline
                + " tallestTextPx=" + largestLine);

    }

    private void verifyFavoriteMenu(ActivityScenario<FavoriteVideoListActivity> scene) {
        Set<String> missing = new LinkedHashSet<>();
        AtomicReference<View> overflow = new AtomicReference<>();
        scene.onActivity(a -> {
            View footer = requireView(a, R.id.multiEntryBar);
            for (String action : favoriteFooterActions(a)) {
                if (!hasInlineLabel(findExactText(footer, action))) missing.add(action);
            }
            for (String marker : new String[]{"⋯", "…", "...", "更多"}) {
                View candidate = findExactText(footer, marker);
                if (hasInlineLabel(candidate) && candidate.isClickable()) {
                    overflow.set(candidate);
                    break;
                }
            }
        });
        if (missing.isEmpty()) return;
        if (overflow.get() == null) {
            check(false, "收藏夹底栏原操作不见且没有可用“更多”：" + missing);
            return;
        }
        int startWindow = activeWindowId();
        scene.onActivity(a -> check(overflow.get().performClick(), "收藏夹底栏“更多”无法打开"));
        boolean opened = false;
        long end = android.os.SystemClock.uptimeMillis() + 1800;
        while (!missing.isEmpty() && android.os.SystemClock.uptimeMillis() < end) {
            AccessibilityNodeInfo root = inst.getUiAutomation().getRootInActiveWindow();
            if (root != null) {
                try {
                    // 不把原页面上的同名文字误认成弹出菜单里可用的操作。
                    if (root.getWindowId() != startWindow) {
                        opened = true;
                        java.util.Iterator<String> keys = missing.iterator();
                        while (keys.hasNext()) {
                            String label = keys.next();
                            boolean found = false;
                            for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByText(label)) {
                                found |= node.isVisibleToUser() && label.equals(String.valueOf(node.getText()));
                                node.recycle();
                            }
                            if (found) keys.remove();
                        }
                    }
                } finally {
                    root.recycle();
                }
            }
            if (!missing.isEmpty()) android.os.SystemClock.sleep(40);
        }
        check(missing.isEmpty(), "收藏夹底栏“更多”找不到原操作：" + missing);
        if (opened) inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
    }

    private int activeWindowId() {
        AccessibilityNodeInfo root = inst.getUiAutomation().getRootInActiveWindow();
        if (root == null) return -1;
        try {
            return root.getWindowId();
        } finally {
            root.recycle();
        }
    }

    private void cacheExpanded(String fixtureTitle, String shape, int dp, int dpi,
                               boolean adapted, float scale) throws IOException {
        fixture = "cache-expanded-" + shape + "-" + dp + "dp-" + dpi + "dpi-round-" + adapted + "-font-" + scale;
        try (ActivityScenario<LocalListActivity> scenario = ActivityScenario.launch(LocalListActivity.class)) {
            AtomicReference<Boolean> aligned = new AtomicReference<>(false);
            AtomicReference<Boolean> measured = new AtomicReference<>(false);
            AtomicReference<View> overflow = new AtomicReference<>();
            List<String> tucked = new ArrayList<>();
            long end = android.os.SystemClock.uptimeMillis() + 8000;
            while (!measured.get() && android.os.SystemClock.uptimeMillis() < end) {
                scenario.onActivity(a -> {
                    RecyclerView list = requireView(a, R.id.recyclerView);
                    View bar = requireView(a, R.id.multiSelectBar);
                    View title = findExactText(list, fixtureTitle);
                    if (title == null) {
                        if (list.getAdapter() != null && list.getAdapter().getItemCount() > 0 && !aligned.get()) {
                            list.scrollToPosition(list.getAdapter().getItemCount() - 1);
                        }
                        return;
                    }
                    View card = title;
                    while (card.getId() != R.id.cardView && card.getParent() instanceof View && card != list) {
                        card = (View) card.getParent();
                    }
                    if (card.getId() != R.id.cardView || card.getParent() != list) {
                        throw new IllegalStateException("测试夹未绑定到预期的真实视频卡片");
                    }
                    if (!aligned.get()) {
                        int pos = list.getChildAdapterPosition(card);
                        if (pos < 0 || !(list.getLayoutManager() instanceof LinearLayoutManager)) return;
                        ((LinearLayoutManager) list.getLayoutManager()).scrollToPositionWithOffset(pos, 0);
                        aligned.set(true);
                        return;
                    }
                    if (list.isLayoutRequested() || card.isLayoutRequested()) return;
                    WatchBarMetrics.checkCompact(bar, adapted, "缓存多选", fixture, failures);
                    View top = requireView(a, R.id.top);
                    RectF viewport = box(list);
                    RectF cardBox = box(card), topBox = box(top), bottomBox = box(bar);
                    Rect visible = new Rect();
                    boolean hasVisible = card.getLocalVisibleRect(visible);
                    int usablePx = Math.round(Math.min(viewport.bottom - list.getPaddingBottom(), bottomBox.top)
                            - Math.max(viewport.top + list.getPaddingTop(), topBox.bottom));
                    check(top.isShown() && bar.isShown() && bar.getHeight() > 0 && bottomBox.top > viewport.top,
                            "未同时显示展开的顶栏和真实缓存底栏");
                    check(usablePx >= card.getHeight(), "全展开后列表放不下一整张卡：余 "
                            + usablePx + "px，卡片 " + card.getHeight() + "px");
                    check(hasVisible && card.getHeight() > 0 && visible.top <= 1
                                    && visible.bottom >= card.getHeight() - 1
                                    && !RectF.intersects(cardBox, topBox) && !RectF.intersects(cardBox, bottomBox),
                            "真实视频卡被遮挡或垂直裁切：" + cardBox + " top=" + topBox + " bottom=" + bottomBox);
                    DisplayMetrics metrics = checkedMetrics(a, shape, dp, dpi);
                    // #854：紧凑缓存操作栏不足 12dp 时仍然是固定栏，不能撤掉物理圆屏的底部安全距。
                    // 否则所有动作（含更多）会被左右求弦压成 0 宽。
                    if (adapted) {
                        int bottomInset = a.findViewById(android.R.id.content).getPaddingBottom();
                        int expected = (int) (metrics.heightPixels
                                * com.RobinNotBad.BiliClient.util.view.RoundInsets.ROUND_EXTRA_BOTTOM_RATIO);
                        check(bottomInset >= expected, "可见缓存底栏丢失圆屏底部安全距：" + bottomInset + " < " + expected);
                    }
                    int visibleActions = 0;
                    if (bar instanceof android.view.ViewGroup) {
                        android.view.ViewGroup group = (android.view.ViewGroup) bar;
                        for (int i = 0; i < group.getChildCount(); i++) {
                            View child = group.getChildAt(i);
                            if (!(child instanceof TextView) || !child.isShown() || !child.isClickable()) continue;
                            TextView button = (TextView) child;
                            if (adapted && child.getWidth() == 0) {
                                tucked.add(button.getText().toString());
                                continue; // 验证菜单可达，不测被收起的行内矩形。
                            }
                            if ("\u22ef".contentEquals(button.getText())) overflow.set(button);
                            visibleActions++;
                            RectF target = box(child);
                            check(!target.isEmpty() && WatchShape.point(target.centerX(), target.centerY(),
                                    metrics.widthPixels, metrics.heightPixels, adapted),
                                    "缓存底栏展开后有不可达按钮：" + ((TextView) child).getText());
                            text(a, (TextView) child, metrics, adapted, false);
                        }
                    }
                    check(visibleActions > 0, "展开的缓存底栏没有任何可操作按钮");
                    Log.i(TAG, fixture + " listViewportPx=" + viewport + " cardPx=" + cardBox
                            + " topPx=" + topBox + " bottomPx=" + bottomBox + " usablePx=" + usablePx);
                    measured.set(true);
                });
                if (!measured.get()) android.os.SystemClock.sleep(40);
            }
            if (!measured.get()) {
                throw new IllegalStateException("测试准备失败：离线缓存卡未绑定或布局未稳定：" + fixture);
            }
            screenshot();
            if (!tucked.isEmpty()) {
                View more = overflow.get();
                check(more != null && more.getWidth() > 0, "找不到“更多”按钮： " + tucked);
                if (more != null && more.getWidth() > 0) {
                    scenario.onActivity(a -> check(more.performClick(), "Overflow click failed"));
                    boolean found = false;
                    long deadline = android.os.SystemClock.uptimeMillis() + 3000;
                    while (!found && android.os.SystemClock.uptimeMillis() < deadline) {
                        android.view.accessibility.AccessibilityNodeInfo root = inst.getUiAutomation().getRootInActiveWindow();
                        if (root != null) {
                            for (String label : tucked) {
                                if (label.isEmpty()) continue;
                                for (android.view.accessibility.AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByText(label)) {
                                    found |= node.isVisibleToUser() && label.equals(String.valueOf(node.getText()));
                                    node.recycle();
                                }
                            }
                            root.recycle();
                        }
                        if (!found) android.os.SystemClock.sleep(50);
                    }
                    check(found, "No collapsed action was visible in the overflow menu: " + tucked);
                }
            }
        }
    }

    private static View findExactText(View parent, String text) {
        ArrayList<View> found = new ArrayList<>();
        parent.findViewsWithText(found, text, View.FIND_VIEWS_WITH_TEXT);
        for (View view : found) {
            if (view instanceof TextView && text.contentEquals(((TextView) view).getText())) return view;
        }
        return null;
    }

    private String signature(DownloadListActivity a) {
        StringBuilder out = new StringBuilder();
        for (int id : new int[]{R.id.top, R.id.timeText, R.id.pageName, R.id.manageBar,
                R.id.manageToggle, R.id.manageSelectAll, R.id.manageDelete}) {
            out.append(box(requireView(a, id))).append('/');
        }
        return out.toString();
    }

    private DisplayMetrics checkedMetrics(Activity a, String shape, int expectedDp, int expectedDpi) {
        DisplayMetrics dm = new DisplayMetrics();
        a.getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        boolean round = "round".equals(shape);
        Bundle args = InstrumentationRegistry.getArguments();
        String widthPx = args.getString("watchWidthPx");
        String heightPx = args.getString("watchHeightPx");
        if ((widthPx != null && dm.widthPixels != Integer.parseInt(widthPx))
                || (heightPx != null && dm.heightPixels != Integer.parseInt(heightPx))) {
            throw new IllegalStateException("显示像素宽高不符：" + fixture
                    + " 预期 " + widthPx + "×" + heightPx + "，实际 " + dm.widthPixels + "×" + dm.heightPixels);
        }
        int actualDp = Math.round(dm.widthPixels / dm.density);
        if (actualDp != expectedDp || dm.densityDpi != expectedDpi
                || (round && Math.abs(dm.widthPixels - dm.heightPixels) > 1)) {
            throw new IllegalStateException("设备配置不符：" + fixture + " 实际 " + dm.widthPixels + "×" + dm.heightPixels + "px / " + actualDp + "dp / " + dm.densityDpi + "dpi");
        }
        if (Build.VERSION.SDK_INT >= 23 && round != a.getResources().getConfiguration().isScreenRound()) {
            throw new IllegalStateException("设备屏幕形状不符：" + fixture);
        }
        String systemScale = args.getString("watchSystemFontScale");
        float actualScale = android.provider.Settings.System.getFloat(
                a.getContentResolver(), android.provider.Settings.System.FONT_SCALE, 1f);
        if (systemScale != null && Math.abs(actualScale - Float.parseFloat(systemScale)) > 0.001f) {
            throw new IllegalStateException("系统字号档未生效：" + fixture + " 当前 " + actualScale);
        }
        String resourceWidth = args.getString("watchResourceWidthDp");
        if (resourceWidth != null && a.getResources().getConfiguration().screenWidthDp != Integer.parseInt(resourceWidth)) {
            throw new IllegalStateException("应用实际资源宽度不符：" + fixture + " 实际 "
                    + a.getResources().getConfiguration().screenWidthDp + "dp");
        }
        return dm;
    }

    private float measure(DownloadListActivity a, String shape, int expectedDp, int expectedDpi, boolean adapted) {
        DisplayMetrics dm = checkedMetrics(a, shape, expectedDp, expectedDpi);
        View top = requireView(a, R.id.top), bottom = requireView(a, R.id.manageBar);
        TextView title = requireView(a, R.id.pageName), clock = requireView(a, R.id.timeText);
        check(top.isShown() && bottom.isShown(), "顶栏或下载多选操作栏未显示");
        WatchBarMetrics.checkCompact(bottom, adapted, "下载多选", fixture, failures);
        RectF t = text(a, title, dm, adapted, true), c = text(a, clock, dm, adapted, false);
        check(!RectF.intersects(t, c), "标题与时钟文字重叠：" + t + " / " + c);
        View action = a.findViewById(R.id.topbarAction);
        if (action != null && action.isShown() && action.getWidth() > 0) {
            check(!RectF.intersects(t, box(action)) && !RectF.intersects(c, box(action)), "右侧操作与标题或时钟重叠");
        }
        List<RectF> hit = new ArrayList<>();
        for (int id : new int[]{R.id.manageToggle, R.id.manageSelectAll, R.id.manageDelete}) {
            TextView v = requireView(a, id);
            RectF bounds = box(v);
            check(v.isClickable() && v.isEnabled(), name(a, v) + " 缺少可点击状态");
            Rect visible = new Rect();
            int[] offset = new int[2];
            boolean hasVisible = v.getLocalVisibleRect(visible);
            v.getLocationOnScreen(offset);
            visible.offset(offset[0], offset[1]);
            check(hasVisible && visible.contains((int)bounds.centerX(), (int)bounds.centerY())
                    && WatchShape.point(bounds.centerX(), bounds.centerY(), dm.widthPixels, dm.heightPixels, adapted),
                    name(a, v) + " 点击中心被裁");
            for (RectF other : hit) check(!RectF.intersects(bounds, other), name(a, v) + " 点击区重叠");
            hit.add(bounds);
            text(a, v, dm, adapted, false);
            Log.i(TAG, fixture + " " + name(a, v) + " boundsPx=" + bounds + " visiblePx=" + visible + " textPx=" + v.getTextSize());
        }
        Log.i(TAG, fixture + " resourceWidthDp=" + a.getResources().getConfiguration().screenWidthDp + " fontScale=" + a.getResources().getConfiguration().fontScale
                + " topPx=" + box(top) + " bottomPx=" + box(bottom) + " clockPx=" + clock.getTextSize() + " titlePx=" + title.getTextSize()
                + " clockText=" + c + " titleText=" + t);
        return clock.getTextSize();
    }

    private RectF text(Activity a, TextView v, DisplayMetrics dm, boolean circle, boolean ellipsisAllowed) {
        Layout l = v.getLayout();
        RectF outer = box(v);
        String id = name(a, v);
        if (!v.isShown() || outer.isEmpty() || l == null || l.getLineCount() != 1 || v.getText().length() == 0) {
            check(false, id + " 未显示为有效单行文字，bounds=" + outer);
            return new RectF();
        }
        check(ellipsisAllowed || l.getEllipsisCount(0) == 0, id + " 关键文案被省略");
        // 取 Android 的文本行框，而非整个 TextView；圆边允许 1px 舍入误差。
        float x = outer.left + v.getCompoundPaddingLeft() - v.getScrollX();
        float y = outer.top + v.getTotalPaddingTop() - v.getScrollY();
        RectF line = new RectF(x + l.getLineLeft(0), y + l.getLineTop(0),
                x + l.getLineRight(0), y + l.getLineBottom(0));
        Rect visible = new Rect();
        boolean hasVisible = v.getLocalVisibleRect(visible);
        if (hasVisible) visible.offset((int)outer.left, (int)outer.top);
        check(hasVisible && line.width() > 0 && line.left >= visible.left - 1 && line.right <= visible.right + 1
                && line.top >= visible.top - 1 && line.bottom <= visible.bottom + 1
                && WatchShape.box(line.left, line.top, line.right, line.bottom, dm.widthPixels, dm.heightPixels, circle),
                id + " 文字被屏幕或父布局裁切：line=" + line + " visible=" + visible);
        return line;
    }

    private void screenshot() throws IOException {
        Bitmap image = inst.getUiAutomation().takeScreenshot();
        if (image == null) throw new IOException("截图不可用：" + fixture);
        try {
            File folder = new File(inst.getTargetContext().getFilesDir(), "watch-ui");
            if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("无法创建截图目录");
            try (FileOutputStream file = new FileOutputStream(new File(folder, fixture + ".png"))) {
                if (!image.compress(Bitmap.CompressFormat.PNG, 100, file)) throw new IOException("截图保存失败");
            }
        } finally {
            image.recycle();
        }
    }

    private void check(boolean condition, String reason) {
        if (!condition) failures.add(fixture + "：" + reason);
    }
    private static String name(Activity a, View v) {
        try {
            return a.getResources().getResourceEntryName(v.getId());
        } catch (android.content.res.Resources.NotFoundException ignored) {
            // The overflow action is generated at runtime and has no resource entry.
            CharSequence label = v.getContentDescription();
            if (label == null || label.length() == 0) {
                label = v instanceof TextView ? ((TextView) v).getText() : null;
            }
            return (label == null || label.length() == 0 ? v.getClass().getSimpleName() : label.toString())
                    + "#0x" + Integer.toHexString(v.getId());
        }
    }
    private static <T extends View> T requireView(Activity a, int id) {
        T view = a.findViewById(id);
        if (view == null) throw new AssertionError("页面缺少约定控件 " + a.getResources().getResourceEntryName(id));
        return view;
    }
    private static RectF box(View view) {
        int[] xy = new int[2];
        view.getLocationOnScreen(xy);
        return new RectF(xy[0], xy[1], xy[0] + view.getWidth(), xy[1] + view.getHeight());
    }
}

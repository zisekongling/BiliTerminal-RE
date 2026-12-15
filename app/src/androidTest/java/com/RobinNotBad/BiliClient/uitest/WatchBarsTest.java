package com.RobinNotBad.BiliClient.uitest;

import android.app.Activity;
import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.RectF;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.text.Layout;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.View;
import android.widget.TextView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import com.RobinNotBad.BiliClient.R;
import com.RobinNotBad.BiliClient.activity.video.local.DownloadListActivity;
import com.RobinNotBad.BiliClient.activity.video.local.LocalListActivity;
import com.RobinNotBad.BiliClient.util.FileUtil;
import com.RobinNotBad.BiliClient.util.SettingsKeys;
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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

    @Test public void watchTopSelectionAndExpandedCacheBars() throws IOException {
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
        float previousOff = 0f, previousOn = 0f;
        SharedPreferences prefs = SharedPreferencesUtil.getSharedPreferences();
        Map<String, ?> old = prefs.getAll();
        File root = FileUtil.resolveVideoDownloadDir(inst.getTargetContext());
        if (root == null || !root.isDirectory()) throw new IOException("测试缓存目录不可用");
        File seed = new File(root, "WatchUiFixture-" + java.util.UUID.randomUUID());
        if (!seed.mkdir()) throw new IOException("无法创建测试夹");
        File media = new File(seed, "video.mp4");
        try {
            // 仅让缓存扫描生成真实卡片；不是可播放样本，不触发播放。
            try (FileOutputStream output = new FileOutputStream(media)) { output.write(0); }
            for (float scale : new float[]{0.5f, 1f, 2f}) {
                float off = render(prefs, shape, expectedDp, expectedDpi, false, scale);
                check(off > previousOff, "增大应用字号后，普通适配时钟字号没有增加");
                previousOff = off;
                cacheExpanded(seed.getName(), shape, expectedDp, expectedDpi, false, scale);
                if (roundDevice) {
                    float on = render(prefs, shape, expectedDp, expectedDpi, true, scale);
                    check(on > previousOn, "增大应用字号后，圆屏时钟字号没有增加");
                    previousOn = on;
                    check(Math.abs(off - on) <= 0.5f, "同机、同设置开关圆屏适配时钟字号不同：" + off + " → " + on + "px");
                    cacheExpanded(seed.getName(), shape, expectedDp, expectedDpi, true, scale);
                }
            }
        } finally {
            SharedPreferences.Editor restore = prefs.edit();
            for (String key : new String[]{SettingsKeys.UI_ROUND, SettingsKeys.FONT_SIZE_SCALE, SettingsKeys.TOPBAR_ISLAND}) {
                Object previous = old.get(key);
                if (previous instanceof Boolean) restore.putBoolean(key, (Boolean) previous);
                else if (previous instanceof Float) restore.putFloat(key, (Float) previous);
                else restore.remove(key);
            }
            boolean restored = restore.commit();
            boolean removed = (!media.exists() || media.delete());
            if (!removed || !seed.delete()) throw new IOException("测试夹未能自动清除：" + seed.getName());
            if (!restored) throw new IllegalStateException("测试设置恢复失败");
        }
        assertTrue(failures.toString(), failures.isEmpty());
    }

    private float render(SharedPreferences prefs, String shape, int expectedDp, int expectedDpi,
                         boolean adapted, float scale) throws IOException {
        fixture = "downloads-" + shape + "-" + expectedDp + "dp-" + expectedDpi + "dpi-round-" + adapted + "-font-" + scale;
        if (!prefs.edit().putBoolean(SettingsKeys.UI_ROUND, adapted)
                .putFloat(SettingsKeys.FONT_SIZE_SCALE, scale)
                .putBoolean(SettingsKeys.TOPBAR_ISLAND, false).commit()) {
            throw new IllegalStateException("测试设置写入失败");
        }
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

    private void cacheExpanded(String fixtureTitle, String shape, int dp, int dpi,
                               boolean adapted, float scale) throws IOException {
        fixture = "cache-expanded-" + shape + "-" + dp + "dp-" + dpi + "dpi-round-" + adapted + "-font-" + scale;
        try (ActivityScenario<LocalListActivity> scenario = ActivityScenario.launch(LocalListActivity.class)) {
            AtomicReference<Boolean> aligned = new AtomicReference<>(false);
            AtomicReference<Boolean> measured = new AtomicReference<>(false);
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
                    DisplayMetrics metrics = new DisplayMetrics();
                    a.getWindowManager().getDefaultDisplay().getRealMetrics(metrics);
                    int visibleActions = 0;
                    if (bar instanceof android.view.ViewGroup) {
                        android.view.ViewGroup group = (android.view.ViewGroup) bar;
                        for (int i = 0; i < group.getChildCount(); i++) {
                            View child = group.getChildAt(i);
                            if (!(child instanceof TextView) || !child.isShown() || !child.isClickable()) continue;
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

    private float measure(DownloadListActivity a, String shape, int expectedDp, int expectedDpi, boolean adapted) {
        DisplayMetrics dm = new DisplayMetrics();
        a.getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        boolean round = "round".equals(shape);
        String pixels = InstrumentationRegistry.getArguments().getString("watchWidthPx");
        if (pixels != null && dm.widthPixels != Integer.parseInt(pixels)) {
            throw new IllegalStateException("物理像素不符：" + fixture + " 实际 " + dm.widthPixels);
        }
        int actualDp = Math.round(dm.widthPixels / dm.density);
        if (actualDp != expectedDp || dm.densityDpi != expectedDpi
                || Math.abs(dm.widthPixels - dm.heightPixels) > 1) {
            throw new IllegalStateException("设备配置不符：" + fixture + " 实际 " + dm.widthPixels + "×" + dm.heightPixels + "px / " + actualDp + "dp / " + dm.densityDpi + "dpi");
        }
        if (Build.VERSION.SDK_INT >= 23 && round != a.getResources().getConfiguration().isScreenRound()) {
            throw new IllegalStateException("设备屏幕形状不符：" + fixture);
        }
        String resourceWidth = InstrumentationRegistry.getArguments().getString("watchResourceWidthDp");
        if (resourceWidth != null && a.getResources().getConfiguration().screenWidthDp != Integer.parseInt(resourceWidth)) {
            throw new IllegalStateException("应用实际资源宽度不符：" + fixture + " 实际 "
                    + a.getResources().getConfiguration().screenWidthDp + "dp");
        }
        View top = requireView(a, R.id.top), bottom = requireView(a, R.id.manageBar);
        TextView title = requireView(a, R.id.pageName), clock = requireView(a, R.id.timeText);
        check(top.isShown() && bottom.isShown(), "顶栏或下载多选操作栏未显示");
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
        visible.offset((int)outer.left, (int)outer.top);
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
        return a.getResources().getResourceEntryName(v.getId());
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

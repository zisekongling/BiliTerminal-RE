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
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import com.RobinNotBad.BiliClient.R;
import com.RobinNotBad.BiliClient.activity.video.local.LocalFolderActivity;
import com.RobinNotBad.BiliClient.activity.video.local.LocalFolderListActivity;
import com.RobinNotBad.BiliClient.util.FileUtil;
import com.RobinNotBad.BiliClient.util.CacheChangeSignal;
import com.RobinNotBad.BiliClient.util.SettingsKeys;
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertTrue;

/** 真实的文件夹列表（可排序／多选）和夹内列表，不访问账号、不播放或删除缓存。 */
public class LocalFolderBarsTest {
    private final ArrayList<String> problems = new ArrayList<>();
    private static final String[] KEYS = {
            SettingsKeys.UI_ROUND, SettingsKeys.FONT_SIZE_SCALE, SettingsKeys.TOPBAR_ISLAND
    };
    private Bundle args;
    private String phase;

    @Test public void folderListBars() throws Exception { exercise(false); }
    @Test public void folderContentsBars() throws Exception { exercise(true); }

    private void exercise(boolean contents) throws Exception {
        args = InstrumentationRegistry.getArguments();
        String shape = args.getString("watchShape", "");
        if (!"yes".equals(args.getString("cleanTestDevice"))
                || (!"round".equals(shape) && !"square".equals(shape))) {
            throw new IllegalArgumentException("需要干净测试设备和明确屏形");
        }
        SharedPreferences prefs = SharedPreferencesUtil.getSharedPreferences();
        Map<String, ?> old = prefs.getAll();
        try (Seed seed = new Seed()) {
            for (float scale : new float[]{0.5f, 1f, 2f}) {
                for (boolean adapted : "round".equals(shape) ? new boolean[]{false, true} : new boolean[]{false}) {
                    if (!prefs.edit().putBoolean(KEYS[0], adapted).putFloat(KEYS[1], scale)
                            .putBoolean(KEYS[2], false).commit()) throw new IOException("测试设置写入失败");
                    Intent intent = new Intent(InstrumentationRegistry.getInstrumentation().getTargetContext(),
                            contents ? LocalFolderActivity.class : LocalFolderListActivity.class);
                    if (contents) intent.putExtra(LocalFolderActivity.EXTRA_FOLDER_NAME, seed.folder);
                    int footer = contents ? R.id.multiSelectBar : R.id.manageBar;
                    int toggle = contents ? R.id.btnMultiSelect : R.id.manageToggle;
                    int exit = contents ? R.id.btnMultiExit : R.id.manageToggle;
                    try (ActivityScenario<Activity> scene = ActivityScenario.launch(intent)) {
                        String mode = (contents ? "夹内" : "文件夹列表") + " 圆屏适配=" + adapted + " 字号=" + scale;
                        phase = mode + " 常态";
                        await(scene, a -> findRow(a, contents ? seed.title : seed.folder) != null);
                        final boolean[] entered = {false};
                        scene.onActivity(a -> {
                            DisplayMetrics dm = metrics(a);
                            checkPage(a, footer, toggle, contents ? seed.title : seed.folder, dm, adapted);
                            TextView view = a.findViewById(toggle);
                            // 只点明确处于常态的非破坏性入口，不点批量操作或列表卡片。
                            if (view != null && view.isShown() && view.isClickable()
                                    && android.text.TextUtils.equals(a.getText(R.string.uitext_favoritevideolistactivity_009), view.getText())) {
                                entered[0] = view.performClick();
                            }
                        });
                        check(entered[0], "无法进入多选");
                        if (!entered[0]) continue;
                        phase = mode + " 多选";
                        int selectAll = contents ? R.id.btnMultiSelectAll : R.id.manageSelectAll;
                        await(scene, a -> {
                            View v = a.findViewById(selectAll);
                            return v != null && v.isShown() && !v.isLayoutRequested() && !a.findViewById(footer).isLayoutRequested();
                        });
                        scene.onActivity(a -> checkPage(a, footer, exit, contents ? seed.title : seed.folder, metrics(a), adapted));
                    }
                }
            }
        } finally {
            SharedPreferences.Editor editor = prefs.edit();
            for (String key : KEYS) {
                Object value = old.get(key);
                if (value instanceof Boolean) editor.putBoolean(key, (Boolean)value);
                else if (value instanceof Float) editor.putFloat(key, (Float)value);
                else editor.remove(key);
            }
            if (!editor.commit()) throw new IOException("测试设置恢复失败");
        }
        assertTrue(problems.toString(), problems.isEmpty());
    }

    private interface Ready { boolean test(Activity activity); }

    private void await(ActivityScenario<Activity> scene, Ready ready) {
        int stable = 0;
        String previous = "";
        String latest = "";
        long end = SystemClock.uptimeMillis() + 10000;
        while (SystemClock.uptimeMillis() < end) {
            boolean[] ok = {false};
            String[] geometry = {""};
            scene.onActivity(a -> {
                RecyclerView list = a.findViewById(R.id.recyclerView);
                ok[0] = ready.test(a);
                geometry[0] = bounds(list) + " adapter=" + (list.getAdapter() == null ? "-" : list.getAdapter().getItemCount())
                        + " children=" + list.getChildCount() + " pending=" + list.isLayoutRequested();
            });
            latest = geometry[0];
            stable = ok[0] && latest.equals(previous) ? stable + 1 : 0;
            previous = latest;
            if (stable == 3) return;
            SystemClock.sleep(40);
        }
        throw new IllegalStateException(phase + "：测试数据或布局未就绪：" + latest);
    }

    private DisplayMetrics metrics(Activity a) {
        DisplayMetrics dm = new DisplayMetrics();
        a.getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        if (dm.densityDpi != Integer.parseInt(args.getString("watchDpi", "0"))
                || Math.round(dm.widthPixels / dm.density) != Integer.parseInt(args.getString("watchWidthDp", "0"))
                || (Build.VERSION.SDK_INT >= 23 && a.getResources().getConfiguration().isScreenRound()
                    != "round".equals(args.getString("watchShape")))) {
            throw new IllegalStateException("测试设备形状或密度不符");
        }
        String w = args.getString("watchWidthPx"), h = args.getString("watchHeightPx");
        if ((w != null && dm.widthPixels != Integer.parseInt(w)) || (h != null && dm.heightPixels != Integer.parseInt(h))) {
            throw new IllegalStateException("测试设备像素宽高不符");
        }
        String requestedFont = args.getString("watchSystemFontScale");
        float actualFont = android.provider.Settings.System.getFloat(a.getContentResolver(),
                android.provider.Settings.System.FONT_SCALE, 1f);
        if (requestedFont != null && Math.abs(actualFont - Float.parseFloat(requestedFont)) > 0.001f) {
            throw new IllegalStateException("测试设备的系统字号与档位不符");
        }
        return dm;
    }

    private void checkPage(Activity a, int footer, int action, String item, DisplayMetrics dm, boolean circle) {
        View top = a.findViewById(R.id.top);
        View bar = a.findViewById(footer);
        RecyclerView list = a.findViewById(R.id.recyclerView);
        TextView title = a.findViewById(R.id.pageName), clock = a.findViewById(R.id.timeText);
        TextView primary = a.findViewById(action);
        RectF t = label(title, dm, circle, true);
        RectF c = label(clock, dm, circle, false);
        check(!RectF.intersects(t, c), "标题和时钟重叠");
        check(bar.isShown() && bar.getHeight() > 0, "没有显示可操作的底栏");
        WatchBarMetrics.checkCompact(bar, circle, "文件夹", phase, problems);
        RectF p = label(primary, dm, circle, false);
        check(primary != null && primary.isClickable() && primary.isEnabled() && !p.isEmpty(),
                "当前状态的多选或退出操作不可达");
        if (primary != null) {
            RectF control = bounds(primary);
            Rect hit = new Rect();
            boolean hasHit = primary.getLocalVisibleRect(hit);
            hit.offset((int)control.left, (int)control.top);
            check(hasHit && hit.contains((int)control.centerX(), (int)control.centerY())
                            && WatchShape.point(control.centerX(), control.centerY(), dm.widthPixels, dm.heightPixels, circle),
                    "主操作的点击中心不可达");
        }

        View row = findRow(a, item);
        if (row == null || row.getHeight() == 0) {
            throw new IllegalStateException("没有绑定测试夹或视频");
        }
        RectF area = bounds(list), topBounds = bounds(top), bottom = bounds(bar);
        float start = Math.max(topBounds.bottom, area.top + (list.getClipToPadding() ? list.getPaddingTop() : 0));
        float end = Math.min(bottom.top, area.bottom - (list.getClipToPadding() ? list.getPaddingBottom() : 0));
        // 只衡量能否容纳已测量的行，不要求静止时恰好对齐，也不设固定 dp 高度。
        check(end - start >= row.getHeight() - 1,
                "顶底栏展开后实际可用 " + (end - start) + "px，小于行高 " + row.getHeight() + "px");
    }

    private RectF label(TextView v, DisplayMetrics dm, boolean circle, boolean ellipsize) {
        if (v == null || !v.isShown() || v.getWidth() <= 0 || v.getAlpha() <= 0.01f || v.getText().length() == 0
                || v.getLayout() == null || v.getLayout().getLineCount() == 0) {
            check(false, "标题、时钟或主要操作没有可见文案");
            return new RectF();
        }
        Layout layout = v.getLayout();
        Rect visible = new Rect();
        boolean visibleOnScreen = v.getLocalVisibleRect(visible);
        RectF box = bounds(v);
        visible.offset((int)box.left, (int)box.top);
        float x = box.left + v.getCompoundPaddingLeft() - v.getScrollX();
        float y = box.top + v.getTotalPaddingTop() - v.getScrollY();
        RectF all = new RectF();
        for (int i = 0; i < layout.getLineCount(); i++) {
            RectF line = new RectF(x + layout.getLineLeft(i), y + layout.getLineTop(i),
                    x + layout.getLineRight(i), y + layout.getLineBottom(i));
            if (line.isEmpty()) continue;
            check(ellipsize || layout.getEllipsisCount(i) == 0, "关键操作或时钟被省略：" + v.getText());
            check(visibleOnScreen && line.left >= visible.left - 1 && line.top >= visible.top - 1
                            && line.right <= visible.right + 1 && line.bottom <= visible.bottom + 1
                            && WatchShape.box(line.left, line.top, line.right, line.bottom, dm.widthPixels, dm.heightPixels, circle),
                    "文字被裁切：" + v.getText());
            all.union(line);
        }
        check(!all.isEmpty(), "文案为空白：" + v.getText());
        return all;
    }

    private static View findRow(Activity a, String expected) {
        RecyclerView list = a.findViewById(R.id.recyclerView);
        for (int i = 0; i < list.getChildCount(); i++) {
            View child = list.getChildAt(i);
            ArrayList<View> hits = new ArrayList<>();
            child.findViewsWithText(hits, expected, View.FIND_VIEWS_WITH_TEXT);
            if (!hits.isEmpty()) return child;
        }
        return null;
    }

    private static RectF bounds(View v) {
        int[] xy = new int[2];
        v.getLocationOnScreen(xy);
        return new RectF(xy[0], xy[1], xy[0] + v.getWidth(), xy[1] + v.getHeight());
    }

    private void check(boolean ok, String detail) { if (!ok) problems.add(phase + "：" + detail); }

    private static final class Seed implements AutoCloseable {
        final String folder = "测试夹-" + UUID.randomUUID().toString().substring(0, 8);
        final String title = folder + "-视频";
        final File dir, media, meta, videoMeta;
        private boolean ownsMeta, ownsDir;

        Seed() throws Exception {
            File root = FileUtil.resolveVideoDownloadDir(InstrumentationRegistry.getInstrumentation().getTargetContext());
            File indexRoot = FileUtil.getVideoDownloadPath();
            if (root == null || !root.equals(indexRoot) || !root.isDirectory()) {
                throw new IllegalStateException("缓存根和文件夹索引根不一致，不能安全注入夹具");
            }
            meta = new File(root, ".folders_info.json");
            dir = new File(root, title);
            media = new File(dir, "video.mp4");
            videoMeta = new File(dir, ".video_meta.json");
            try {
                ownsMeta = meta.createNewFile();
                if (!ownsMeta) throw new IOException("已有文件夹索引；拒绝覆盖");
                ownsDir = dir.mkdir();
                if (!ownsDir) throw new IOException("无法创建夹具目录");
                try (FileOutputStream out = new FileOutputStream(media)) { out.write(0); }
                try (FileOutputStream out = new FileOutputStream(videoMeta)) {
                    out.write(new JSONObject().put("title", title).put("folderName", folder)
                            .toString().getBytes(Charset.forName("UTF-8")));
                }
                JSONObject record = new JSONObject().put("name", folder)
                        .put("videoTitles", new JSONArray().put(title));
                try (FileOutputStream out = new FileOutputStream(meta)) {
                    out.write(new JSONArray().put(record).toString().getBytes(Charset.forName("UTF-8")));
                }
                CacheChangeSignal.markChanged();
            } catch (Exception e) {
                try { close(); } catch (IOException cleanup) { e.addSuppressed(cleanup); }
                throw e;
            }
        }

        @Override public void close() throws IOException {
            boolean mediaGone = !ownsDir || !media.exists() || media.delete();
            boolean videoMetaGone = !ownsDir || !videoMeta.exists() || videoMeta.delete();
            boolean folderGone = !ownsDir || dir.delete();
            boolean indexGone = !ownsMeta || meta.delete();
            if (ownsMeta || ownsDir) CacheChangeSignal.markChanged();
            if (!mediaGone || !videoMetaGone || !folderGone || !indexGone) throw new IOException("夹具未能清理");
        }
    }
}

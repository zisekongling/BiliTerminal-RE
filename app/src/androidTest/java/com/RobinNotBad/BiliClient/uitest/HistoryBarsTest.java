package com.RobinNotBad.BiliClient.uitest;

import android.app.Instrumentation;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.View;
import android.widget.TextView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import com.RobinNotBad.BiliClient.R;
import com.RobinNotBad.BiliClient.activity.user.HistoryActivity;
import com.RobinNotBad.BiliClient.adapter.video.HistoryVideoCardAdapter;
import com.RobinNotBad.BiliClient.model.VideoCard;
import com.RobinNotBad.BiliClient.util.NetWorkUtil;
import com.RobinNotBad.BiliClient.util.SettingsKeys;
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import okhttp3.OkHttpClient;
import org.junit.Test;
import static org.junit.Assert.assertTrue;

/** 只验证本地合成列表的页面布局；禁止拉取/删除真实账号的历史。 */
public class HistoryBarsTest {
    @Test public void historyBars() throws Exception {
        Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        Bundle args = InstrumentationRegistry.getArguments();
        if (!"yes".equals(args.getString("cleanTestDevice"))) throw new IllegalStateException("需要干净设备");
        String shape = args.getString("watchShape", "");
        if (!"round".equals(shape) && !"square".equals(shape)) throw new IllegalStateException("缺少屏形");
        Field transport = NetWorkUtil.class.getDeclaredField("INSTANCE");
        transport.setAccessible(true);
        Object original = transport.get(null);
        // 拦在 socket 层之前：页面自己的首屏请求失败后再绑定离线条目。
        OkHttpClient offline = new OkHttpClient.Builder().addInterceptor(chain -> {
            throw new IOException("历史页面离线 UI 夹具");
        }).build();
        SharedPreferences prefs = SharedPreferencesUtil.getSharedPreferences();
        Object oldRound = prefs.getAll().get(SettingsKeys.UI_ROUND);
        Object oldFont = prefs.getAll().get(SettingsKeys.FONT_SIZE_SCALE);
        Object oldIsland = prefs.getAll().get(SettingsKeys.TOPBAR_ISLAND);
        List<String> errors = new ArrayList<>();
        transport.set(null, offline);
        try {
            for (boolean adapted : ("round".equals(shape) ? new boolean[]{false, true} : new boolean[]{false})) {
                for (float size : new float[]{0.5f, 1f, 2f}) {
                    String mode = "历史记录 / " + adapted + " / " + size;
                    if (!prefs.edit().putBoolean(SettingsKeys.UI_ROUND, adapted)
                            .putFloat(SettingsKeys.FONT_SIZE_SCALE, size).putBoolean(SettingsKeys.TOPBAR_ISLAND, false)
                            .commit()) throw new IllegalStateException("写入夹具设置失败");
                    try (ActivityScenario<HistoryActivity> scene = ActivityScenario.launch(HistoryActivity.class)) {
                        await(scene, false);
                        scene.onActivity(HistoryBarsTest::provideCards);
                        await(scene, true);
                        scene.onActivity(a -> measure(a, args, adapted, mode, errors));
                    }
                }
            }
        } finally {
            transport.set(null, original);
            SharedPreferences.Editor restore = prefs.edit();
            restore(restore, SettingsKeys.UI_ROUND, oldRound);
            restore(restore, SettingsKeys.FONT_SIZE_SCALE, oldFont);
            restore(restore, SettingsKeys.TOPBAR_ISLAND, oldIsland);
            if (!restore.commit()) throw new IllegalStateException("恢复夹具设置失败");
        }
        assertTrue(errors.toString(), errors.isEmpty());
    }

    private static void restore(SharedPreferences.Editor prefs, String key, Object previous) {
        if (previous instanceof Boolean) prefs.putBoolean(key, (Boolean) previous);
        else if (previous instanceof Float) prefs.putFloat(key, (Float) previous);
        else prefs.remove(key);
    }

    private static void await(ActivityScenario<HistoryActivity> scene, boolean seeded) {
        long end = SystemClock.uptimeMillis() + 5000;
        while (SystemClock.uptimeMillis() < end) {
            AtomicBoolean ready = new AtomicBoolean();
            scene.onActivity(a -> {
                RecyclerView list = a.getRecyclerView();
                ready.set(!a.getSwipeRefreshLayout().isRefreshing()
                        && (!seeded || (list.getAdapter() != null && !list.isLayoutRequested())));
            });
            if (ready.get()) return;
            SystemClock.sleep(40);
        }
        throw new IllegalStateException("历史记录夹具没有完成首屏布局");
    }

    @SuppressWarnings("unchecked")
    private static void provideCards(HistoryActivity a) {
        try {
            Field records = HistoryActivity.class.getDeclaredField("allHistory");
            Field visible = HistoryActivity.class.getDeclaredField("videoList");
            Field activeAdapter = HistoryActivity.class.getDeclaredField("videoCardAdapter");
            Method filter = HistoryActivity.class.getDeclaredMethod("applyHistoryFilter");
            records.setAccessible(true);
            visible.setAccessible(true);
            activeAdapter.setAccessible(true);
            filter.setAccessible(true);
            ArrayList<VideoCard> all = (ArrayList<VideoCard>) records.get(a);
            ArrayList<VideoCard> cards = (ArrayList<VideoCard>) visible.get(a);
            for (int i = 0; i < 6; i++) {
                VideoCard row = new VideoCard("离线历史记录 " + (i + 1), "测试作者", "看到 1:23", "", i + 1, "");
                row.duration = 180;
                row.progress = 83;
                row.viewAt = 1735000000L;
                all.add(row);
            }
            HistoryVideoCardAdapter adapter = new HistoryVideoCardAdapter(a, cards);
            activeAdapter.set(a, adapter);
            a.setBottom(true);
            a.setAdapter(adapter);
            filter.invoke(a);
            if (a.getRecyclerView().getLayoutManager() instanceof LinearLayoutManager) {
                ((LinearLayoutManager)a.getRecyclerView().getLayoutManager()).scrollToPositionWithOffset(0, 0);
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("历史夹具挂点已变化", e);
        }
    }

    private static void measure(HistoryActivity a, Bundle args, boolean adapted, String mode, List<String> errors) {
        DisplayMetrics dm = new DisplayMetrics();
        a.getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        boolean physicalRound = "round".equals(args.getString("watchShape", ""));
        if (dm.widthPixels != Integer.parseInt(args.getString("watchWidthPx"))
                || dm.heightPixels != Integer.parseInt(args.getString("watchHeightPx"))
                || dm.densityDpi != Integer.parseInt(args.getString("watchDpi"))
                || (android.os.Build.VERSION.SDK_INT >= 23 && physicalRound != a.getResources().getConfiguration().isScreenRound())) {
            throw new IllegalStateException("历史测试设备屏形、像素或密度不符");
        }
        View top = a.findViewById(R.id.top);
        View bottom = a.findViewById(R.id.multiEntryBar);
        TextView action = a.findViewById(R.id.multiEntrySelect);
        WatchBarMetrics.checkCompact(bottom, adapted, "历史记录", mode, errors);
        RecyclerView list = a.getRecyclerView();
        Rect visible = new Rect();
        boolean has = action.getLocalVisibleRect(visible);
        int[] xy = new int[2];
        action.getLocationOnScreen(xy);
        int x = action.getWidth() / 2, y = action.getHeight() / 2;
        boolean text = action.getLayout() != null && action.getText().length() > 0
                && action.getLayout().getLineCount() > 0 && action.getLayout().getEllipsisCount(0) == 0;
        if (!top.isShown() || !bottom.isShown() || !action.isShown() || !action.isClickable() || !has
                || !text || !visible.contains(x, y)
                || !WatchShape.point(x + xy[0], y + xy[1], dm.widthPixels, dm.heightPixels, adapted)) {
            errors.add(mode + "：有历史记录时多选文案或入口不可用");
        }
        View item = list.getLayoutManager().findViewByPosition(0);
        if (item == null || item.getHeight() <= 0) {
            errors.add(mode + "：已绑定历史记录，定位到首项后无可测卡片");
        } else {
            int available = Math.min(lower(list) - list.getPaddingBottom(), upper(bottom))
                    - Math.max(upper(list) + list.getPaddingTop(), lower(top));
            if (available + 1 < item.getHeight()) {
                errors.add(mode + "：顶底栏展开后可视区 " + available + "px，无法容纳 " + item.getHeight() + "px 的历史卡片");
            }
        }
    }

    private static int upper(View view) {
        int[] pos = new int[2];
        view.getLocationOnScreen(pos);
        return pos[1];
    }

    private static int lower(View view) { return upper(view) + view.getHeight(); }
}

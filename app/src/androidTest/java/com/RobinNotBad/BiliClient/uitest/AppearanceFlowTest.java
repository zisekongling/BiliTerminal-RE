package com.RobinNotBad.BiliClient.uitest;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.widget.TextView;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;
import com.RobinNotBad.BiliClient.R;
import com.RobinNotBad.BiliClient.activity.ListChooseActivity;
import com.RobinNotBad.BiliClient.activity.settings.SettingGroupActivity;
import com.RobinNotBad.BiliClient.activity.video.local.DownloadListActivity;
import com.RobinNotBad.BiliClient.ui.appearance.AppearanceManager;
import com.RobinNotBad.BiliClient.util.SettingsKeys;
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil;
import com.google.android.material.card.MaterialCardView;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import static org.junit.Assert.*;

/** 从真实设置行进入选项页，再检查回显、复用和返回栈。仅在隔离设备上执行。 */
public class AppearanceFlowTest {
    private final Instrumentation inst = InstrumentationRegistry.getInstrumentation();
    private static final String STROKE = SettingsKeys.UI_CARD_STROKE;
    private static final String SPACING = SettingsKeys.UI_TEXT_LINE_SPACING;
    private static final String VERSION = AppearanceManager.PREF_KEY_VERSION;

    private void ui(Runnable action) {
        AtomicReference<Throwable> error = new AtomicReference<>();
        inst.runOnMainSync(() -> {
            try { action.run(); }
            catch (Throwable e) { error.set(e); }
        });
        if (error.get() != null) throw new AssertionError(error.get());
        inst.waitForIdleSync();
    }

    private Activity resumed(Class<?> type, Activity previous) throws Exception {
        AtomicReference<Activity> current = new AtomicReference<>();
        long end = SystemClock.uptimeMillis() + 10000;
        while (SystemClock.uptimeMillis() < end) {
            ui(() -> {
                for (Activity a : ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)) {
                    if (type.isInstance(a) && a != previous && !a.isFinishing()
                            && a.getWindow().getDecorView().getWidth() > 0) current.set(a);
                }
            });
            if (current.get() != null) return current.get();
            Thread.sleep(40);
        }
        throw new AssertionError("未恢复目标页 " + type.getSimpleName());
    }

    private View row(Activity a, int position) throws Exception {
        RecyclerView list = a.findViewById(R.id.recyclerView);
        ui(() -> list.scrollToPosition(position));
        AtomicReference<View> result = new AtomicReference<>();
        long end = SystemClock.uptimeMillis() + 4000;
        while (SystemClock.uptimeMillis() < end) {
            ui(() -> {
                RecyclerView.ViewHolder holder = list.findViewHolderForAdapterPosition(position);
                if (holder != null && holder.itemView.isShown() && holder.itemView.getWidth() > 0)
                    result.set(holder.itemView);
            });
            if (result.get() != null) return result.get();
            Thread.sleep(40);
        }
        throw new AssertionError("设置行未加载 " + position);
    }

    private Activity choose(Activity page, int position, String key, String value) throws Exception {
        View item = row(page, position);
        int version = AppearanceManager.INSTANCE.version();
        ui(() -> assertTrue(item.performClick()));
        Activity picker = resumed(ListChooseActivity.class, null);
        ArrayList<String> options = picker.getIntent().getStringArrayListExtra("values");
        assertNotNull(options);
        int index = options.indexOf(value);
        assertTrue(key, index >= 0);
        View choice = row(picker, index);
        long start = SystemClock.elapsedRealtime();
        ui(() -> assertTrue(choice.performClick()));
        Activity next = resumed(SettingGroupActivity.class, page);
        View rebound = row(next, position);
        assertEquals(value, SharedPreferencesUtil.getString(key, ""));
        assertEquals(version + 1, AppearanceManager.INSTANCE.version());
        String expected = picker.getIntent().getStringArrayListExtra("items").get(index);
        ui(() -> assertEquals(expected, ((TextView) rebound.findViewById(R.id.setting_list_choose_value))
                .getText().toString()));
        Log.i("AppearanceFlow", key + "=" + value + " 点击至回显毫秒=" + (SystemClock.elapsedRealtime() - start));
        return next;
    }

    private Activity open(Activity parent) throws Exception {
        ui(() -> parent.startActivity(new Intent(parent, SettingGroupActivity.class)
                .putExtra("group_type", "theme").putExtra("group_title", "主题")));
        return resumed(SettingGroupActivity.class, null);
    }

    @Test public void densityAndPadding() throws Exception {
        assertEquals("yes", InstrumentationRegistry.getArguments().getString("cleanTestDevice"));
        SharedPreferences prefs = SharedPreferencesUtil.getSharedPreferences();
        Map<String, ?> old = prefs.getAll();
        String[] keys = {SettingsKeys.DENSITY, SettingsKeys.PADDING_H, SettingsKeys.PADDING_TOP,
                SettingsKeys.PADDING_BOTTOM};
        try {
            assertTrue(prefs.edit().putInt(keys[0], 240).putInt(keys[1], 5)
                    .putInt(keys[2], 7).putInt(keys[3], 9).commit());
            try (ActivityScenario<DownloadListActivity> scene = ActivityScenario.launch(DownloadListActivity.class)) {
                scene.onActivity(a -> {
                    assertEquals(240, a.getResources().getDisplayMetrics().densityDpi);
                    View title = a.findViewById(R.id.pageName);
                    int[] xy = new int[2];
                    title.getLocationInWindow(xy);
                    Log.i("AppearanceFlow", "240dpi 标题位置=" + xy[0] + "," + xy[1]);
                });
            }
        } finally {
            SharedPreferences.Editor edit = prefs.edit();
            for (String k : keys) {
                if (old.containsKey(k)) edit.putInt(k, (Integer) old.get(k));
                else edit.remove(k);
            }
            assertTrue(edit.commit());
            for (String k : keys) assertEquals(old.get(k), prefs.getAll().get(k));
        }
    }

    @Test public void changeAndRestore() throws Exception {
        assertEquals("yes", InstrumentationRegistry.getArguments().getString("cleanTestDevice"));
        SharedPreferences prefs = SharedPreferencesUtil.getSharedPreferences();
        Map<String, ?> old = prefs.getAll();
        assertEquals("theme", prefs.getString(STROKE, "theme"));
        assertEquals("standard", prefs.getString(SPACING, "standard"));
        try (ActivityScenario<DownloadListActivity> scene = ActivityScenario.launch(DownloadListActivity.class)) {
            Activity downloads = resumed(DownloadListActivity.class, null);
            Activity settings = open(downloads);
            settings = choose(settings, 5, STROKE, "bold");
            settings = choose(settings, 6, SPACING, "compact");
            RecyclerView list = settings.findViewById(R.id.recyclerView);
            ArrayList<View> recycled = new ArrayList<>();
            ui(() -> {
                list.setItemViewCacheSize(0);
                list.setRecyclerListener(holder -> recycled.add(holder.itemView));
            });
            View first = row(settings, 0);
            row(settings, 6);
            View again = row(settings, 0);
            ui(() -> {
                assertEquals(Math.round(2 * again.getResources().getDisplayMetrics().density),
                        ((MaterialCardView) again).getStrokeWidth());
                assertEquals(0.92f, ((TextView) again.findViewById(R.id.setting_list_choose_name))
                        .getLineSpacingMultiplier(), 0.001f);
                Log.i("AppearanceFlow", "滚回首行同一实例=" + (first == again)
                        + " 回收次数=" + recycled.size() + " 首行复用=" + recycled.contains(again));
            });
            ui(settings::finish);
            Activity returned = resumed(DownloadListActivity.class, downloads);
            ui(() -> assertEquals(0.92f, ((TextView) returned.findViewById(R.id.pageName))
                    .getLineSpacingMultiplier(), 0.001f));
            settings = choose(open(returned), 6, SPACING, "standard");
            settings = choose(settings, 5, STROKE, "theme");
            ui(settings::finish);
            Activity restored = resumed(DownloadListActivity.class, returned);
            ui(() -> assertEquals(1f, ((TextView) restored.findViewById(R.id.pageName))
                    .getLineSpacingMultiplier(), 0.001f));
        } finally {
            SharedPreferences.Editor edit = prefs.edit();
            for (String key : new String[]{STROKE, SPACING, VERSION}) {
                Object v = old.get(key);
                if (v == null) edit.remove(key);
                else if (v instanceof Integer) edit.putInt(key, (Integer) v);
                else edit.putString(key, (String) v);
            }
            assertTrue(edit.commit());
            for (String key : new String[]{STROKE, SPACING, VERSION})
                assertEquals(old.get(key), prefs.getAll().get(key));
        }
    }
}

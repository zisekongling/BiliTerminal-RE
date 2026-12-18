package com.RobinNotBad.BiliClient.uitest;

import android.annotation.TargetApi;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.widget.CompoundButton;
import androidx.lifecycle.Lifecycle;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;
import com.RobinNotBad.BiliClient.R;
import com.RobinNotBad.BiliClient.activity.settings.SettingPrefActivity;
import com.RobinNotBad.BiliClient.adapter.SettingsAdapter;
import com.RobinNotBad.BiliClient.model.SettingSection;
import com.RobinNotBad.BiliClient.util.SettingsKeys;
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;
import static org.junit.Assert.*;

/** 从实际设置行切换，检查窗口主题跟着变、返回键不被捆绑；不把按键当作 ROM 手势的替身。 */
@SdkSuppress(minSdkVersion = 21)
public class RightSwipeBackSettingsTest {
    private static final String GESTURE = SettingsKeys.BLOCK_RIGHT_SWIPE_BACK;
    private final Instrumentation inst = InstrumentationRegistry.getInstrumentation();

    @TargetApi(29)
    private static boolean hasExpectedRequest(View decor, boolean blocked) {
        WindowInsets insets = decor.getRootWindowInsets();
        if (insets == null || decor.getWidth() == 0 || decor.getHeight() == 0) return false;
        android.graphics.Insets fixed = insets.getMandatorySystemGestureInsets();
        int limit = Math.round(200 * decor.getResources().getDisplayMetrics().density);
        int right = Math.min(insets.getSystemGestureInsets().left,
                Math.min(decor.getWidth() / 2, decor.getWidth() - fixed.right));
        int available = decor.getHeight() - fixed.top - fixed.bottom;
        if (!blocked || available <= 0 || right <= fixed.left) return decor.getSystemGestureExclusionRects().isEmpty();
        // 只看本页的 DecorView 请求，不把“请求已提交”当作 ROM 保证执行。
        int height = Math.min(available, limit);
        int y = fixed.top + (available - height) / 2;
        return decor.getSystemGestureExclusionRects().contains(new android.graphics.Rect(fixed.left, y, right, y + height));
    }

    private void checkRow(ActivityScenario<SettingPrefActivity> scene, boolean blocked, boolean click) {
        long until = SystemClock.elapsedRealtime() + 5000;
        AtomicBoolean found = new AtomicBoolean();
        while (!found.get() && SystemClock.elapsedRealtime() < until) {
            inst.waitForIdleSync();
            scene.onActivity(a -> {
                TypedValue value = new TypedValue();
                assertTrue(a.getTheme().resolveAttribute(android.R.attr.windowSwipeToDismiss, value, true));
                if ((value.data == 0) != blocked) return;  // 等待按新选项重建的窗口
                if (Build.VERSION.SDK_INT >= 29 && !hasExpectedRequest(a.getWindow().getDecorView(), blocked)) return;
                RecyclerView rv = a.findViewById(R.id.recyclerView);
                SettingsAdapter adapter = (SettingsAdapter) rv.getAdapter();
                if (adapter == null) return;
                int i = 0;
                for (SettingSection row : adapter.getList()) {
                    if (GESTURE.equals(row.id)) {
                        RecyclerView.ViewHolder holder = rv.findViewHolderForAdapterPosition(i);
                        if (holder == null) { rv.scrollToPosition(i); return; }
                        CompoundButton button = holder.itemView.findViewById(R.id.setting_switch);
                        assertEquals(a.getString(R.string.setting_block_right_swipe_back), button.getText().toString());
                        assertEquals(blocked, button.isChecked());
                        if (click) button.performClick();
                        found.set(true);
                        return;
                    }
                    ++i;
                }
            });
            if (!found.get()) SystemClock.sleep(30);
        }
        assertTrue("未找到对应状态的右滑开关", found.get());
    }

    @Test public void realSwitchDoesNotDisableBack() {
        assertEquals("yes", InstrumentationRegistry.getArguments().getString("cleanTestDevice"));
        SharedPreferences prefs = SharedPreferencesUtil.getSharedPreferences();
        boolean hadGesture = prefs.contains(GESTURE), oldGesture = prefs.getBoolean(GESTURE, false);
        String back = SettingsKeys.BACK_DISABLE;
        boolean hadBack = prefs.contains(back), oldBack = prefs.getBoolean(back, false);
        try {
            assertTrue(prefs.edit().remove(GESTURE).remove(back).commit());
            Context c = inst.getTargetContext();
            Intent i = new Intent(c, SettingPrefActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra("highlight", c.getString(R.string.setting_block_right_swipe_back));
            try (ActivityScenario<SettingPrefActivity> scene = ActivityScenario.launch(i)) {
                checkRow(scene, false, true);
                checkRow(scene, true, true);
                checkRow(scene, false, true);
                checkRow(scene, true, false);
                assertTrue(prefs.getBoolean(GESTURE, false));
                assertFalse("手势开关不得改写禁用返回键", prefs.contains(back));
                inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
                long until = SystemClock.elapsedRealtime() + 5000;
                while (scene.getState() != Lifecycle.State.DESTROYED && SystemClock.elapsedRealtime() < until)
                    SystemClock.sleep(30);
                assertEquals(Lifecycle.State.DESTROYED, scene.getState());
            }
        } finally {
            SharedPreferences.Editor e = prefs.edit();
            if (hadGesture) e.putBoolean(GESTURE, oldGesture); else e.remove(GESTURE);
            if (hadBack) e.putBoolean(back, oldBack); else e.remove(back);
            assertTrue(e.commit());
        }
    }
}

package com.RobinNotBad.BiliClient.uitest;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import com.RobinNotBad.BiliClient.R;
import com.RobinNotBad.BiliClient.activity.settings.SettingGroupActivity;
import com.RobinNotBad.BiliClient.activity.video.local.DownloadListActivity;
import com.RobinNotBad.BiliClient.ui.appearance.ColorMode;
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme;
import com.RobinNotBad.BiliClient.util.SettingsKeys;
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil;
import com.google.android.material.card.MaterialCardView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

/** 只对隔离的公开版测试设备采样。记录旧版实际值，不以本次读数判定设计正确。 */
public class AppearanceBaselineTest {
    private final Instrumentation inst = InstrumentationRegistry.getInstrumentation();
    private static final String[] KEYS = {
        SettingsKeys.UI_STYLE, SettingsKeys.UI_GLASS_COMPONENTS, SettingsKeys.UI_COLOR_MODE,
        SettingsKeys.UI_CARD_STROKE, SettingsKeys.UI_TEXT_LINE_SPACING, SettingsKeys.UI_ROUND
    };

    @Test public void sample() throws Exception {
        assertEquals("仅限空白测试设备", "yes",
                InstrumentationRegistry.getArguments().getString("cleanTestDevice"));
        SharedPreferences prefs = SharedPreferencesUtil.getSharedPreferences();
        Map<String, ?> before = prefs.getAll();
        File dir = new File(inst.getTargetContext().getFilesDir(), "appearance-" + System.currentTimeMillis());
        assertTrue(dir.mkdir());
        try {
            for (String id : new String[]{"default", "classic", "energy", "glass", "override", "light", "restore"}) {
                boolean energy = id.equals("energy") || id.equals("glass") || id.equals("override");
                boolean custom = id.equals("override");
                assertTrue(prefs.edit()
                        .putString(KEYS[0], energy ? "energy" : id.equals("classic") ? "classic" : "m3")
                        .putBoolean(KEYS[1], id.equals("glass") || custom)
                        .putString(KEYS[2], id.equals("light") ? "light" : "dark")
                        .putString(KEYS[3], custom ? "bold" : "theme")
                        .putString(KEYS[4], custom ? "compact" : "standard")
                        .putBoolean(KEYS[5], round()).commit());
                applyMode();
                capture(new Intent(inst.getTargetContext(), DownloadListActivity.class), dir, id + "-downloads", false);
                capture(new Intent(inst.getTargetContext(), SettingGroupActivity.class)
                        .putExtra("group_type", "visual").putExtra("group_title", "外观"), dir, id + "-settings", true);
            }
        } finally {
            SharedPreferences.Editor edit = prefs.edit();
            for (String key : KEYS) {
                Object old = before.get(key);
                if (old == null) edit.remove(key);
                else if (old instanceof Boolean) edit.putBoolean(key, (Boolean) old);
                else edit.putString(key, (String) old);
            }
            assertTrue(edit.commit());
            applyMode();
            for (String key : KEYS) assertEquals(key, before.get(key), prefs.getAll().get(key));
        }
        System.out.println("采样目录 " + dir.getName());
    }

    private boolean round() {
        return android.os.Build.VERSION.SDK_INT >= 23 &&
                inst.getTargetContext().getResources().getConfiguration().isScreenRound();
    }

    private void applyMode() {
        inst.runOnMainSync(() -> {
            ColorScheme.INSTANCE.invalidateCache();
            ColorMode.INSTANCE.applyGlobal();
        });
        inst.waitForIdleSync();
    }

    private static MaterialCardView card(View v) {
        if (!v.isShown()) return null;
        if (v instanceof MaterialCardView && v.findViewById(R.id.setting_switch) != null)
            return (MaterialCardView) v;
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) v;
            for (int i = 0; i < group.getChildCount(); i++) {
                MaterialCardView found = card(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private static String bounds(View v) {
        int[] xy = new int[2];
        v.getLocationInWindow(xy);
        return xy[0] + "," + xy[1] + "," + v.getWidth() + "," + v.getHeight();
    }

    private String read(Activity a, boolean settings) {
        TextView title = a.findViewById(R.id.pageName);
        View root = a.getWindow().getDecorView();
        MaterialCardView c = settings ? card(root) : null;
        if (title == null || title.getWidth() == 0 || root.isLayoutRequested()
                || (settings && (c == null || c.getWidth() == 0))) return null;
        try {
            TypedValue size = new TypedValue();
            android.util.DisplayMetrics dm = a.getResources().getDisplayMetrics();
            android.content.res.Configuration cfg = a.getResources().getConfiguration();
            JSONObject row = new JSONObject().put("api", android.os.Build.VERSION.SDK_INT)
                    .put("model", android.os.Build.MODEL).put("round", round()).put("dpi", dm.densityDpi)
                    .put("widthDp", cfg.screenWidthDp).put("heightDp", cfg.screenHeightDp)
                    .put("fontScale", cfg.fontScale).put("locale", cfg.locale.toString())
                    .put("night", cfg.uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                    .put("window", bounds(root)).put("title", bounds(title))
                    .put("titlePx", title.getTextSize()).put("titleColor", title.getCurrentTextColor())
                    .put("lineSpacing", title.getLineSpacingMultiplier());
            Map<String, ?> prefs = SharedPreferencesUtil.getSharedPreferences().getAll();
            for (String key : KEYS) row.put(key, prefs.get(key));
            row.put("scheme", ColorScheme.INSTANCE.getCurrentThemeName());
            if (a.getTheme().resolveAttribute(R.attr.reBiliTextSizePageTitle, size, true)
                    && size.type == TypedValue.TYPE_DIMENSION) row.put("declaredPx", size.getDimension(dm));
            if (c != null) {
                TextView sw = c.findViewById(R.id.setting_switch);
                row.put("card", bounds(c)).put("radiusPx", c.getRadius()).put("strokePx", c.getStrokeWidth())
                        .put("cardColor", c.getCardBackgroundColor().getDefaultColor())
                        .put("switch", sw.getClass().getSimpleName()).put("switchSpacing", sw.getLineSpacingMultiplier());
            }
            return row.toString();
        } catch (org.json.JSONException e) {
            throw new AssertionError(e);
        }
    }

    private void capture(Intent intent, File dir, String id, boolean settings) throws Exception {
        try (ActivityScenario<Activity> scene = ActivityScenario.launch(intent)) {
            long end = SystemClock.uptimeMillis() + 6000;
            String last = null;
            while (SystemClock.uptimeMillis() < end) {
                AtomicReference<String> row = new AtomicReference<>();
                scene.onActivity(a -> row.set(read(a, settings)));
                if (last != null && last.equals(row.get())) {
                    try (FileOutputStream data = new FileOutputStream(new File(dir, id + ".json"))) {
                        data.write(last.getBytes("UTF-8"));
                    }
                    Bitmap image = inst.getUiAutomation().takeScreenshot();
                    assertNotNull(image);
                    try (FileOutputStream png = new FileOutputStream(new File(dir, id + ".png"))) {
                        assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, png));
                    } finally {
                        image.recycle();
                    }
                    return;
                }
                last = row.get();
                Thread.sleep(80);
            }
            fail("控件未稳定或缺失 " + id);
        }
    }
}

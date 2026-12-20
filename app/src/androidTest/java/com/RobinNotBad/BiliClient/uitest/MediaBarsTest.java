package com.RobinNotBad.BiliClient.uitest;

import android.content.SharedPreferences;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.View;
import android.widget.TextView;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.viewpager2.widget.ViewPager2;
import com.RobinNotBad.BiliClient.R;
import com.RobinNotBad.BiliClient.activity.player.AudioPlayerActivity;
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity;
import com.RobinNotBad.BiliClient.util.SettingsKeys;
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;
import static org.junit.Assert.assertTrue;

/** 听歌主控台的真实空队列状态；不启动播放、不改队列、不触发网络动作。 */
public class MediaBarsTest {
    @Test public void audioConsoleBars() {
        Bundle args = InstrumentationRegistry.getArguments();
        String shape = args.getString("watchShape", "");
        if (!"yes".equals(args.getString("cleanTestDevice"))
                || (!"round".equals(shape) && !"square".equals(shape))) {
            throw new IllegalArgumentException("听歌页只在已注明屏形的干净测试设备运行");
        }
        boolean roundDevice = "round".equals(shape);
        SharedPreferences prefs = SharedPreferencesUtil.getSharedPreferences();
        Map<String, ?> original = prefs.getAll();
        List<String> problems = new ArrayList<>();
        try {
            for (boolean adapted : roundDevice ? new boolean[]{false, true} : new boolean[]{false}) {
                for (float font : new float[]{0.5f, 1f, 2f}) {
                    if (!prefs.edit().putBoolean(SettingsKeys.UI_ROUND, adapted)
                            .putFloat(SettingsKeys.FONT_SIZE_SCALE, font).commit()) {
                        throw new IllegalStateException("听歌页测试设置写入失败");
                    }
                    String fixture = "听歌主控台（适配=" + adapted + "，字号=" + font + "）";
                    try (ActivityScenario<AudioPlayerActivity> scene = ActivityScenario.launch(AudioPlayerActivity.class)) {
                        // 空队列默认在队列页。切到真实主控台，不点任何播放、点赞或计时按钮。
                        scene.onActivity(a -> ((ViewPager2) a.findViewById(R.id.audio_pager)).setCurrentItem(1, false));
                        long until = SystemClock.uptimeMillis() + 4000;
                        AtomicBoolean ready = new AtomicBoolean();
                        while (!ready.get() && SystemClock.uptimeMillis() < until) {
                            scene.onActivity(a -> {
                                ViewPager2 pager = a.findViewById(R.id.audio_pager);
                                View host = pager.getChildAt(0);
                                RecyclerView.ViewHolder console = host instanceof RecyclerView
                                        ? ((RecyclerView)host).findViewHolderForAdapterPosition(1) : null;
                                ready.set(pager.getCurrentItem() == 1 && pager.getScrollState() == ViewPager2.SCROLL_STATE_IDLE
                                        && console != null && console.itemView.getWidth() > 0 && !pager.isLayoutRequested());
                            });
                            if (!ready.get()) SystemClock.sleep(40);
                        }
                        if (!ready.get()) throw new IllegalStateException("听歌页主控台夹具未完成布局：" + fixture);
                        scene.onActivity(a -> measure(a, args, roundDevice, adapted, fixture, problems));
                    }
                }
            }
        } finally {
            SharedPreferences.Editor restore = prefs.edit();
            for (String key : new String[]{SettingsKeys.UI_ROUND, SettingsKeys.FONT_SIZE_SCALE}) {
                Object value = original.get(key);
                if (value instanceof Boolean) restore.putBoolean(key, (Boolean)value);
                else if (value instanceof Float) restore.putFloat(key, (Float)value);
                else restore.remove(key);
            }
            if (!restore.commit()) throw new IllegalStateException("听歌页测试设置恢复失败");
        }
        assertTrue(problems.toString(), problems.isEmpty());
    }

    /** 老版播放器：用独立的本地无声合成视频，等待原生准备，再检查实际展开的控件。 */
    @Test public void localPlayerBars() throws IOException, ReflectiveOperationException {
        Bundle args = InstrumentationRegistry.getArguments();
        String shape = args.getString("watchShape", "");
        if (!"yes".equals(args.getString("cleanTestDevice"))
                || (!"round".equals(shape) && !"square".equals(shape))) {
            throw new IllegalArgumentException("本地播放器只在干净测试设备运行");
        }
        boolean roundDevice = "round".equals(shape);
        SharedPreferences prefs = SharedPreferencesUtil.getSharedPreferences();
        Map<String, ?> original = prefs.getAll();
        Field prepared = PlayerActivity.class.getDeclaredField("isPrepared");
        prepared.setAccessible(true);
        Field hide = PlayerActivity.class.getDeclaredField("hidecon");
        hide.setAccessible(true);
        Method show = PlayerActivity.class.getDeclaredMethod("showcon");
        show.setAccessible(true);
        List<String> problems = new ArrayList<>();
        File dir = new File(InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir(),
                "watch-player-" + java.util.UUID.randomUUID());
        if (!dir.mkdir()) throw new IOException("无法创建本地播放夹具目录");
        File file = new File(dir, "video.mp4");
        try {
            try (InputStream input = InstrumentationRegistry.getInstrumentation().getContext()
                         .getAssets().open("fixture_watch_bars_silent.mp4");
                 FileOutputStream output = new FileOutputStream(file)) {
                byte[] bytes = new byte[4096];
                for (int count; (count = input.read(bytes)) != -1;) output.write(bytes, 0, count);
            }
            for (boolean adapted : roundDevice ? new boolean[]{false, true} : new boolean[]{false}) {
                for (float font : new float[]{0.5f, 1f, 2f}) {
                    if (!prefs.edit().putBoolean(SettingsKeys.UI_ROUND, adapted)
                            .putFloat(SettingsKeys.FONT_SIZE_SCALE, font)
                            .putBoolean(SettingsKeys.PLAYER_UI_NEW, false)
                            .putBoolean(SettingsKeys.PLAYER_UI_STATUS_WHEN_HIDDEN, font != 0.5f)
                            .putBoolean(SettingsKeys.PLAYER_UI_SHOW_CLOCK, font != 2f)
                            .putBoolean(SettingsKeys.PLAYER_UI_SHOW_BATTERY, true)
                            .putString(SettingsKeys.PLAYER_UI_STATUS_SCALE, font == 1f ? "100" : font < 1f ? "75" : "150")
                            .putBoolean(SettingsKeys.PLAYER_SPEAKER_WARN, false)
                            .putString(SettingsKeys.PLAYER_DEFAULT_ORIENTATION,
                                    SettingsKeys.PLAYER_DEFAULT_ORIENTATION_PORTRAIT).commit()) {
                        throw new IllegalStateException("播放器测试设置写入失败");
                    }
                    Intent launch = new Intent(InstrumentationRegistry.getInstrumentation().getTargetContext(),
                            PlayerActivity.class).putExtra("url", file.getAbsolutePath())
                            .putExtra("title", "离线测试").putExtra("external_read_only", true);
                    String fixture = "本地播放器（适配=" + adapted + "，字号=" + font + "）";
                    try (ActivityScenario<PlayerActivity> scene = ActivityScenario.launch(launch)) {
                        AtomicBoolean ready = new AtomicBoolean();
                        long until = SystemClock.uptimeMillis() + 9000;
                        while (!ready.get() && SystemClock.uptimeMillis() < until) {
                            scene.onActivity(a -> {
                                try { ready.set(prepared.getBoolean(a)); }
                                catch (IllegalAccessException e) { throw new IllegalStateException(e); }
                            });
                            if (!ready.get()) SystemClock.sleep(50);
                        }
                        if (!ready.get()) throw new IllegalStateException("本地视频未完成原生准备：" + fixture);
                        scene.onActivity(a -> {
                            try { show.invoke(a); }
                            catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
                        });
                        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                        scene.onActivity(a -> {
                            DisplayMetrics dm = new DisplayMetrics();
                            a.getWindowManager().getDefaultDisplay().getRealMetrics(dm);
                            verify(args, "watchWidthPx", dm.widthPixels);
                            verify(args, "watchHeightPx", dm.heightPixels);
                            verify(args, "watchDpi", dm.densityDpi);
                            if (Build.VERSION.SDK_INT >= 23
                                    && a.getResources().getConfiguration().isScreenRound() != roundDevice) {
                                throw new IllegalStateException("播放器设备屏形不符");
                            }
                            View top = a.findViewById(R.id.top);
                            View seek = a.findViewById(R.id.videoprogress);
                            TextView title = a.findViewById(R.id.text_title);
                            if (top == null || !top.isShown() || title == null || !title.isShown()
                                    || title.getWidth() <= 0 || title.getText().length() == 0) {
                                problems.add(fixture + "：展开后顶栏标题不可见");
                            }
                            if (seek == null || !seek.isShown() || seek.getWidth() <= 0 || seek.getHeight() <= 0
                                    || !visibleIn(seek, new Rect(seek.getWidth()/2, seek.getHeight()/2,
                                            seek.getWidth()/2 + 1, seek.getHeight()/2 + 1), dm, adapted)) {
                                problems.add(fixture + "：展开后底部进度条不可达");
                            }
                            // #642：用真实本地播放页的显隐入口，覆盖默认隐藏、只留电量、缩放和恢复。
                            View strip = a.findViewById(R.id.clock_layout);
                            TextView clock = a.findViewById(R.id.clock);
                            View battery = a.findViewById(R.id.battery);
                            float scale = font == 1f ? 1f : font < 1f ? 0.75f : 1.5f;
                            float sp = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP,
                                    8f * scale, clock.getResources().getDisplayMetrics());
                            int iconWidth = Math.round(16f * scale * battery.getResources().getDisplayMetrics().density);
                            if (Math.abs(clock.getTextSize() - sp) > 0.1f || battery.getLayoutParams().width != iconWidth) {
                                problems.add(fixture + "：时钟或电池图标没有按选项缩放");
                            }
                            try {
                                ((Runnable) hide.get(a)).run();
                                if (top.isShown() || seek.isShown() || a.findViewById(R.id.right_control).isShown()
                                        || !a.findViewById(R.id.control_layout).isShown()
                                        || strip.isShown() != (font != 0.5f) || clock.isShown() != (font == 1f)) {
                                    problems.add(fixture + "：控制栏收起后时钟/电量或手势层显隐错误");
                                }
                                View host = (View) strip.getParent();
                                if (font != 0.5f && (host == top || host.isClickable() || host.isFocusable())) {
                                    problems.add(fixture + "：信息层占用了控制栏的返回/播放手势");
                                }
                                show.invoke(a);
                                if (strip.getParent() != top || a.findViewById(R.id.clock) != clock) {
                                    problems.add(fixture + "：控件未还原或创建了第二个时钟");
                                }
                            } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
                        });
                    }
                }
            }
        } finally {
            SharedPreferences.Editor restore = prefs.edit();
            for (String key : new String[]{SettingsKeys.UI_ROUND, SettingsKeys.FONT_SIZE_SCALE,
                    SettingsKeys.PLAYER_UI_NEW, SettingsKeys.PLAYER_SPEAKER_WARN, SettingsKeys.PLAYER_DEFAULT_ORIENTATION,
                    SettingsKeys.PLAYER_UI_STATUS_WHEN_HIDDEN, SettingsKeys.PLAYER_UI_STATUS_SCALE,
                    SettingsKeys.PLAYER_UI_SHOW_CLOCK, SettingsKeys.PLAYER_UI_SHOW_BATTERY}) {
                Object value = original.get(key);
                if (value instanceof Boolean) restore.putBoolean(key, (Boolean)value);
                else if (value instanceof Float) restore.putFloat(key, (Float)value);
                else if (value instanceof String) restore.putString(key, (String)value);
                else restore.remove(key);
            }
            if (!restore.commit()) throw new IllegalStateException("播放器测试设置恢复失败");
            if ((file.exists() && !file.delete()) || !dir.delete()) throw new IOException("无法清理独立播放夹具");
        }
        assertTrue(problems.toString(), problems.isEmpty());
    }

    private static void measure(AudioPlayerActivity a, Bundle args, boolean roundDevice,
                                boolean adapted, String fixture, List<String> problems) {
        DisplayMetrics dm = new DisplayMetrics();
        a.getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        verify(args, "watchWidthPx", dm.widthPixels);
        verify(args, "watchHeightPx", dm.heightPixels);
        verify(args, "watchWidthDp", Math.round(dm.widthPixels / dm.density));
        verify(args, "watchDpi", dm.densityDpi);
        if (Build.VERSION.SDK_INT >= 23 && a.getResources().getConfiguration().isScreenRound() != roundDevice) {
            throw new IllegalStateException("听歌页设备屏形不符");
        }
        String systemFont = args.getString("watchSystemFontScale");
        if (systemFont != null && Math.abs(Float.parseFloat(systemFont) - Settings.System.getFloat(
                a.getContentResolver(), Settings.System.FONT_SCALE, 1f)) > 0.001f) {
            throw new IllegalStateException("听歌页系统字号不符");
        }

        View top = a.findViewById(adapted ? R.id.audio_round_top_bar : R.id.audio_square_top_bar);
        TextView clock = top == null ? null : top.findViewById(R.id.audio_clock);
        Rect clockInk = new Rect();
        if (clock == null || !clock.isShown() || clock.getLayout() == null || clock.getText().length() == 0) {
            problems.add(fixture + "：顶栏时钟没显示");
        } else {
            // 时钟用真实文字墨迹的近似 bounds，不拿整个可点顶栏去判圆角裁切。
            String value = clock.getText().toString();
            clock.getPaint().getTextBounds(value, 0, value.length(), clockInk);
            int x = clock.getCompoundPaddingLeft() + Math.round(clock.getLayout().getLineLeft(0)) - clock.getScrollX();
            int y = clock.getBaseline() - clock.getScrollY();
            clockInk.offset(x, y);
            if (!visibleIn(clock, clockInk, dm, adapted)) problems.add(fixture + "：顶栏时钟裁切");
        }
        // 只检查空队列仍应可用的操作；不把依赖歌单状态的点赞/进度算作缺失。
        for (int id : new int[]{R.id.audio_btn_mode, R.id.audio_btn_sleep, R.id.audio_btn_more}) {
            View button = a.findViewById(id);
            String name = a.getResources().getResourceEntryName(id);
            if (button == null || !button.isShown() || !button.isEnabled() || !button.isClickable()
                    || button.getWidth() <= 0 || button.getHeight() <= 0
                    || button.getContentDescription() == null || button.getContentDescription().length() == 0) {
                problems.add(fixture + "：底栏操作未显示或不可用 " + name);
                continue;
            }
            Rect center = new Rect(button.getWidth() / 2, button.getHeight() / 2,
                    button.getWidth() / 2 + 1, button.getHeight() / 2 + 1);
            if (!visibleIn(button, center, dm, adapted)) problems.add(fixture + "：底栏操作中心被裁 " + name);
        }
    }

    private static boolean visibleIn(View view, Rect area, DisplayMetrics dm, boolean round) {
        Rect clip = new Rect();
        if (area.isEmpty() || !view.getLocalVisibleRect(clip) || !clip.contains(area)) return false;
        int[] p = new int[2];
        view.getLocationOnScreen(p);
        return WatchShape.box(p[0] + area.left, p[1] + area.top, p[0] + area.right,
                p[1] + area.bottom, dm.widthPixels, dm.heightPixels, round);
    }

    private static void verify(Bundle args, String key, int actual) {
        String value = args.getString(key);
        if (value != null && Integer.parseInt(value) != actual) {
            throw new IllegalStateException("听歌页测试配置不同：" + key + " 实际 " + actual);
        }
    }
}

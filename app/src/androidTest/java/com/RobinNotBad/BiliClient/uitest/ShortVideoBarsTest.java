package com.RobinNotBad.BiliClient.uitest;

import android.app.Instrumentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.TextView;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.lifecycle.ActivityLifecycleCallback;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitor;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;
import com.RobinNotBad.BiliClient.R;
import com.RobinNotBad.BiliClient.activity.video.ShortVideoFeedFragment;
import com.RobinNotBad.BiliClient.activity.video.ShortVideoFeedSource;
import com.RobinNotBad.BiliClient.activity.video.ShortVideoPagerAdapter;
import com.RobinNotBad.BiliClient.activity.video.ShortVideoPlayerActivity;
import com.RobinNotBad.BiliClient.model.ShortVideoItem;
import com.RobinNotBad.BiliClient.player.DashPlaybackProxy;
import com.RobinNotBad.BiliClient.player.FeedMediaRelay;
import com.RobinNotBad.BiliClient.player.PlayerUiSwitch;
import com.RobinNotBad.BiliClient.util.NetWorkUtil;
import com.RobinNotBad.BiliClient.util.SettingsKeys;
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import kotlin.Unit;
import kotlin.jvm.functions.Function1;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.junit.Test;
import static org.junit.Assert.assertTrue;

/** 先注入离线数据源，再走真实短视频页面、解码与控制层。 */
public class ShortVideoBarsTest {
    private static final String TITLE = "离线试播";
    private static final String FIXTURE_URL = "https://upos-sz-mirror.bilivideo.com/watch-ui-fixture.mp4";
    private final Instrumentation inst = InstrumentationRegistry.getInstrumentation();

    @Test public void shortVideoBars() throws Exception {
        exercise(false, false);
    }

    /** 仅由独立 CI 实验 APK 调用。不能把生产总闸关闭误判为新版通过。 */
    @Test public void shortVideoExperimentalBars() throws Exception {
        exercise(true, true);
    }

    private void exercise(boolean experimental, boolean newUi) throws Exception {
        Bundle args = InstrumentationRegistry.getArguments();
        String shape = args.getString("watchShape", "");
        if (!"yes".equals(args.getString("cleanTestDevice")) || !("round".equals(shape) || "square".equals(shape))) {
            throw new IllegalStateException("需要指定圆屏/方屏和干净的测试设备");
        }
        if (experimental && !PlayerUiSwitch.EXPERIMENT_ENABLED) {
            throw new IllegalStateException("新版需要启用实验总闸的专用测试包");
        }
        SharedPreferences prefs = SharedPreferencesUtil.getSharedPreferences();
        if (prefs.getLong(SharedPreferencesUtil.mid, 0L) != 0L
                || !prefs.getString(SharedPreferencesUtil.cookies, "").isEmpty()) {
            throw new IllegalStateException("禁止在已登录的设备上使用离线短视频夹具");
        }
        String[] keys = {SettingsKeys.UI_ROUND, SettingsKeys.FONT_SIZE_SCALE,
                SettingsKeys.PLAYER_UI_NEW, SettingsKeys.PLAYER_SPEAKER_WARN};
        Map<String, ?> previous = prefs.getAll();
        List<String> errors = new ArrayList<>();
        // 两个网络客户端均拒绝发网；条目的 aid=0 也不会进入观看上报。
        Field primary = field(NetWorkUtil.class, "INSTANCE");
        Field isolated = field(NetWorkUtil.class, "isolatedClient");
        Object priorPrimary = primary.get(null);
        Object priorIsolated = isolated.get(null);
        OkHttpClient blocked = new OkHttpClient.Builder().addInterceptor(chain -> {
            throw new IOException("离线短视频测试拒绝联网");
        }).build();
        byte[] mediaBytes = readAssetBytes("fixture_watch_bars_silent.mp4");
        OkHttpClient fixtureClient = new OkHttpClient.Builder()
                .addInterceptor(chain -> serveLocalFixture(chain.request(), mediaBytes))
                .build();
        try {
            primary.set(null, blocked);
            isolated.set(null, blocked);
            for (boolean adapted : "round".equals(shape) ? new boolean[]{false, true} : new boolean[]{false}) {
                for (float scale : new float[]{0.5f, 1f, 2f}) {
                    if (!prefs.edit().putBoolean(keys[0], adapted).putFloat(keys[1], scale)
                            .putBoolean(keys[2], newUi).putBoolean(keys[3], false).commit()) {
                        throw new IllegalStateException("短视频夹具设置写入失败");
                    }
                    if (PlayerUiSwitch.INSTANCE.isNewUiEnabled() != newUi) {
                        throw new IllegalStateException("APK 的播放器总闸不符合该测试场景");
                    }
                    String label = (newUi ? "实验新版" : "短视频旧版") + "/" + shape
                            + "/适配=" + adapted + "/字号=" + scale;
                    runViewer(args, adapted, newUi, label, fixtureClient, errors);
                }
            }
        } finally {
            primary.set(null, priorPrimary);
            isolated.set(null, priorIsolated);
            SharedPreferences.Editor reset = prefs.edit();
            for (String key : keys) {
                Object old = previous.get(key);
                if (old instanceof Boolean) reset.putBoolean(key, (Boolean)old);
                else if (old instanceof Float) reset.putFloat(key, (Float)old);
                else reset.remove(key);
            }
            if (!reset.commit()) throw new IOException("短视频离线夹具未能清理");
        }
        assertTrue(errors.toString(), errors.isEmpty());
    }

    private byte[] readAssetBytes(String assetName) throws IOException {
        try (InputStream input = inst.getContext().getAssets().open(assetName);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            for (int n; (n = input.read(buf)) >= 0;) output.write(buf, 0, n);
            return output.toByteArray();
        }
    }

    private static Response serveLocalFixture(Request req, byte[] mediaBytes) throws IOException {
        if (!FIXTURE_URL.equals(req.url().toString())) {
            throw new IOException("离线短视频测试拒绝非夹具请求：" + req.url().host());
        }
        int total = mediaBytes.length;
        String range = req.header("Range");
        if (range != null && range.startsWith("bytes=")) {
            String spec = range.substring("bytes=".length());
            int dash = spec.indexOf('-');
            if (dash >= 0) {
                String startPart = spec.substring(0, dash).trim();
                String endPart = spec.substring(dash + 1).trim();
                int start = startPart.isEmpty() ? 0 : Integer.parseInt(startPart);
                int end = endPart.isEmpty() ? total - 1 : Math.min(total - 1, Integer.parseInt(endPart));
                if (start >= 0 && start <= end && start < total) {
                    byte[] slice = Arrays.copyOfRange(mediaBytes, start, end + 1);
                    return new Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(206)
                            .message("Partial Content")
                            .header("Accept-Ranges", "bytes")
                            .header("Content-Range", "bytes " + start + "-" + end + "/" + total)
                            .body(ResponseBody.create(MediaType.parse("video/mp4"), slice))
                            .build();
                }
            }
        }
        return new Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .header("Accept-Ranges", "bytes")
                .body(ResponseBody.create(MediaType.parse("video/mp4"), mediaBytes))
                .build();
    }

    // VmHWM 是进程启动以来的 RSS 峰值，单次首帧另记 PSS，二者不混用。
    private static String peakRss() {
        try (java.io.BufferedReader input = new java.io.BufferedReader(new java.io.FileReader("/proc/self/status"))) {
            String line;
            while ((line = input.readLine()) != null) {
                if (line.startsWith("VmHWM:")) return line.substring(6).trim();
            }
        } catch (IOException | SecurityException ignored) {
            // 部分设备限制读取 procfs。
        }
        return "unknown";
    }

    private void runViewer(Bundle args, boolean adapted, boolean newUi, String label,
                           OkHttpClient fixtureClient, List<String> errors) throws Exception {
        Field defaultSource = field(ShortVideoFeedFragment.class, "defaultSource");
        Field chosenSource = field(ShortVideoFeedFragment.class, "feedSource");
        Field firstFrame = field(ShortVideoFeedFragment.class, "firstFrameOut");
        Field relayField = field(ShortVideoPagerAdapter.PageHolder.class, "feedRelay");
        AtomicReference<ShortVideoFeedFragment> fragment = new AtomicReference<>();
        AtomicReference<RuntimeException> installError = new AtomicReference<>();
        AtomicReference<ShortVideoPagerAdapter.PageHolder> holder = new AtomicReference<>();
        LocalFeed feed = new LocalFeed(new ShortVideoItem(0L, "", 0L, TITLE, "", 4L,
                "离线作者", "", 0L, "", "", 0L, "", FIXTURE_URL, "", null, null, 0,
                Collections.singletonList(FIXTURE_URL)));
        ActivityLifecycleCallback registration = (activity, stage) -> {
            if (!(activity instanceof ShortVideoPlayerActivity) || stage != Stage.PRE_ON_CREATE) return;
            ((ShortVideoPlayerActivity)activity).getSupportFragmentManager()
                    .registerFragmentLifecycleCallbacks(new FragmentManager.FragmentLifecycleCallbacks() {
                        @Override public void onFragmentPreAttached(FragmentManager manager, Fragment f, Context context) {
                            if (!(f instanceof ShortVideoFeedFragment)) return;
                            try {
                                defaultSource.set(f, feed);
                                chosenSource.set(f, feed);
                                fragment.set((ShortVideoFeedFragment)f);
                            } catch (IllegalAccessException e) {
                                installError.set(new IllegalStateException("新版或旧版的数据夹具安装失败", e));
                            }
                        }

                        @Override public void onFragmentViewCreated(FragmentManager manager, Fragment f,
                                                                      View view, Bundle savedInstanceState) {
                            if (!(f instanceof ShortVideoFeedFragment)) return;
                            ViewPager2 pager = view.findViewById(R.id.viewPager);
                            if (pager == null || !(pager.getChildAt(0) instanceof RecyclerView)) return;
                            RecyclerView rv = (RecyclerView) pager.getChildAt(0);
                            java.util.Set<RecyclerView.ViewHolder> patched =
                                    Collections.newSetFromMap(new java.util.IdentityHashMap<>());
                            rv.addOnChildAttachStateChangeListener(new RecyclerView.OnChildAttachStateChangeListener() {
                                @Override public void onChildViewAttachedToWindow(View child) {
                                    RecyclerView.ViewHolder vh = rv.getChildViewHolder(child);
                                    if (!(vh instanceof ShortVideoPagerAdapter.PageHolder) || !patched.add(vh)) return;
                                    try {
                                        FeedMediaRelay offlineRelay = new FeedMediaRelay((urls, cookie) ->
                                                new DashPlaybackProxy(urls, Collections.emptyList(), 4000L,
                                                        cookie, null, true, fixtureClient, 0L, null));
                                        relayField.set(vh, offlineRelay);
                                        holder.set((ShortVideoPagerAdapter.PageHolder) vh);
                                    } catch (IllegalAccessException e) {
                                        installError.set(new IllegalStateException("离线转发器夹具安装失败", e));
                                    }
                                }

                                @Override public void onChildViewDetachedFromWindow(View child) {}
                            });
                        }
                    }, false);
        };
        ActivityLifecycleMonitor monitor = ActivityLifecycleMonitorRegistry.getInstance();
        inst.runOnMainSync(() -> monitor.addLifecycleCallback(registration));
        long started = SystemClock.elapsedRealtime();
        try (ActivityScenario<ShortVideoPlayerActivity> scene = ActivityScenario.launch(ShortVideoPlayerActivity.class)) {
            if (!waitFor(scene, a -> {
                if (installError.get() != null) throw installError.get();
                ShortVideoFeedFragment f = fragment.get();
                View item = a.findViewById(newUi ? R.id.shortVideoRoot : R.id.pageRoot);
                try {
                    return f != null && firstFrame.getBoolean(f) && item != null && item.isLaidOut();
                } catch (IllegalAccessException e) {
                    throw new IllegalStateException(e);
                }
            }, 9000)) {
                throw new IllegalStateException(label + "：未观察到离线首帧或指定版式，不能判为 UI 失败");
            }
            long firstFrameMs = SystemClock.elapsedRealtime() - started;
            android.app.ActivityManager am = (android.app.ActivityManager)
                    inst.getTargetContext().getSystemService(android.content.Context.ACTIVITY_SERVICE);
            android.util.Log.i("ShortVideoBars", label + " lowRam=" + am.isLowRamDevice()
                    + " firstFrameMs=" + firstFrameMs + " pssKiB=" + android.os.Debug.getPss()
                    + " processPeakRss=" + peakRss());
            // 同一条视频退后台再回来，复用原生播放器并恢复播放。
            if (!waitFor(scene, a -> holder.get() != null && holder.get().isPlaying(), 2000)) {
                throw new AssertionError(label + "：首帧后未进入播放态");
            }
            Field bridge = field(ShortVideoPagerAdapter.PageHolder.class, "playerBridge");
            Field player = field(com.RobinNotBad.BiliClient.player.IjkPlayerBridge.class, "mediaPlayer");
            Object originalPlayer = player.get(bridge.get(holder.get()));
            scene.moveToState(androidx.lifecycle.Lifecycle.State.CREATED);
            scene.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED);
            if (!waitFor(scene, a -> holder.get().isPlaying(), 2500) || originalPlayer == null
                    || player.get(bridge.get(holder.get())) != originalPlayer) {
                errors.add(label + "：后台恢复时播放器被重建或未续播");
            }
            int bar = newUi ? R.id.shortNewControls : R.id.bottom_control;
            scene.onActivity(a -> verifyDevice(a, args));
            if (!waitFor(scene, a -> shown(a, bar), 100)) tapVideo(scene, newUi);
            if (!waitFor(scene, a -> shown(a, bar), 1600)) {
                errors.add(label + "：轻点视频无法打开控制条");
                return;
            }
            float[] menuPoint = new float[2];
            float[] playPoint = new float[2];
            scene.onActivity(a -> {
                measure(a, adapted, newUi, label, errors);
                View top = a.findViewById(R.id.top);
                if (top == null) throw new AssertionError("没有顶栏");
                int[] origin = new int[2];
                if (!newUi) {
                    View play = a.findViewById(R.id.button_video);
                    play.getLocationInWindow(origin);
                    playPoint[0] = origin[0] + play.getWidth() / 2f;
                    playPoint[1] = origin[1] + play.getHeight() / 2f;
                }
                top.getLocationInWindow(origin);
                menuPoint[0] = origin[0] + top.getWidth() / 2f;
                menuPoint[1] = origin[1] + top.getHeight() / 2f;
            });
            tapVideo(scene, newUi);
            if (!waitFor(scene, a -> !shown(a, bar) && !shown(a, R.id.top), 1600)) {
                errors.add(label + "：播放区轻点后顶栏或底栏没有收起");
                return;
            }
            if (newUi) {
                tapVideo(scene, true);
            } else {
                SystemClock.sleep(ViewConfiguration.getDoubleTapTimeout() + 60L);
                dispatchTap(scene, playPoint);

            }
            if (!waitFor(scene, a -> shown(a, bar) && shown(a, R.id.top), 1600)) {
                errors.add(label + "：顶栏或底栏收起后无法再打开");
                return;
            }
            if (!newUi) {
                scene.onActivity(a -> {
                    if (!holder.get().isPlaying()) errors.add(label + "：隐藏播放键仍能暂停视频");
                });
                SystemClock.sleep(ViewConfiguration.getDoubleTapTimeout() + 60L);
                dispatchTap(scene, playPoint);
                if (!waitFor(scene, a -> !holder.get().isPlaying(), 1200)) errors.add(label + "：展开后无法暂停");
                SystemClock.sleep(ViewConfiguration.getDoubleTapTimeout() + 60L);
                dispatchTap(scene, playPoint);
                if (!waitFor(scene, a -> holder.get().isPlaying(), 1200)) errors.add(label + "：展开后无法继续");
            }
            tapVideo(scene, newUi);
            if (!waitFor(scene, a -> !shown(a, bar) && !shown(a, R.id.top), 1600)) {
                errors.add(label + "：第二次收起失败");
                return;
            }
            // 截获真实菜单回调，避免离开离线测试页。
            int[] opened = {0};
            AtomicReference<Runnable> original = new AtomicReference<>();
            scene.onActivity(a -> {
                original.set(a.menuClick);
                a.menuClick = () -> opened[0]++;
            });
            try {
                SystemClock.sleep(ViewConfiguration.getDoubleTapTimeout() + 60L);
                dispatchTap(scene, menuPoint);
                if (!waitFor(scene, a -> opened[0] == 1, 1600)) {
                    errors.add(label + "：隐藏顶栏点击未打开菜单");
                }
                scene.onActivity(a -> {
                    if (opened[0] != 1) {
                        errors.add(label + "：隐藏顶栏点击未准确触发菜单");
                    } else if (!newUi && shown(a, bar)) {
                        errors.add(label + "：隐藏顶栏点击误触其他控件");
                    } else if (newUi && (shown(a, R.id.shortNewMoreLayer) || shown(a, R.id.shortNewPanel))) {
                        // 新版顶栏回菜单会先 pause()，ShortVideoOverlayState 约定暂停必须展开 shortNewControls；
                        // 这里只允许控制层显露，仍严禁误触更多层或详情/评论面板。
                        errors.add(label + "：隐藏顶栏点击误触其他控件");
                    }
                });
            } finally {
                scene.onActivity(a -> a.menuClick = original.get());
            }
        } finally {
            inst.runOnMainSync(() -> monitor.removeLifecycleCallback(registration));
        }
    }

    private interface Condition { boolean ready(ShortVideoPlayerActivity a); }

    private static boolean waitFor(ActivityScenario<ShortVideoPlayerActivity> scene, Condition condition,
                                   long timeoutMs) {
        long stop = SystemClock.uptimeMillis() + timeoutMs;
        while (SystemClock.uptimeMillis() < stop) {
            boolean[] state = {false};
            scene.onActivity(a -> state[0] = condition.ready(a));
            if (state[0]) return true;
            SystemClock.sleep(40);
        }
        return false;
    }

    private static Field field(Class<?> owner, String name) throws NoSuchFieldException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static boolean shown(ShortVideoPlayerActivity a, int id) {
        View v = a.findViewById(id);
        return v != null && v.isShown() && v.getWidth() > 0 && v.getHeight() > 0;
    }

    private void tapVideo(ActivityScenario<ShortVideoPlayerActivity> scene, boolean newUi) {
        // 等过双击窗口后，通过 Activity 窗口分发独立的单击，不绕过页面中的覆盖层。
        SystemClock.sleep(ViewConfiguration.getDoubleTapTimeout() + 60L);
        float[] at = new float[2];
        scene.onActivity(a -> {
            View item = a.findViewById(newUi ? R.id.shortVideoRoot : R.id.pageRoot);
            Rect visible = new Rect();
            if (item == null || !item.getLocalVisibleRect(visible)) {
                throw new IllegalStateException("离线短视频播放区没有可点击的可见区域");
            }
            int[] origin = new int[2];
            item.getLocationInWindow(origin);
            at[0] = origin[0] + visible.left + visible.width() * 0.26f;
            at[1] = origin[1] + visible.top + visible.height() * 0.43f;
        });
        dispatchTap(scene, at);
    }

    private void dispatchTap(ActivityScenario<ShortVideoPlayerActivity> scene, float[] at) {
        long now = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, at[0], at[1], 0);
        down.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try {
            scene.onActivity(a -> a.dispatchTouchEvent(down));
        } finally {
            down.recycle();
        }
        SystemClock.sleep(40);
        MotionEvent up = MotionEvent.obtain(now, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, at[0], at[1], 0);
        up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try {
            scene.onActivity(a -> a.dispatchTouchEvent(up));
        } finally {
            up.recycle();
        }
    }

    private static void verifyDevice(ShortVideoPlayerActivity a, Bundle args) {
        DisplayMetrics dm = new DisplayMetrics();
        a.getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        String scale = args.getString("watchSystemFontScale");
        if (dm.widthPixels != Integer.parseInt(args.getString("watchWidthPx", "0"))
                || dm.heightPixels != Integer.parseInt(args.getString("watchHeightPx", "0"))
                || dm.densityDpi != Integer.parseInt(args.getString("watchDpi", "0"))
                || (Build.VERSION.SDK_INT >= 23 && a.getResources().getConfiguration().isScreenRound()
                    != "round".equals(args.getString("watchShape")))
                || (scale != null && Math.abs(Float.parseFloat(scale) -
                    android.provider.Settings.System.getFloat(a.getContentResolver(),
                        android.provider.Settings.System.FONT_SCALE, 1f)) > 0.001f)) {
            throw new IllegalStateException("短视频模拟器的屏形、分辨率、密度或字号档不符");
        }
    }

    private static void measure(ShortVideoPlayerActivity a, boolean adapted, boolean newUi, String label,
                                List<String> errors) {
        DisplayMetrics dm = new DisplayMetrics();
        a.getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        TextView title = a.findViewById(R.id.text_title);
        View top = a.findViewById(R.id.top);
        View seek = a.findViewById(R.id.videoprogress);
        View main = a.findViewById(newUi ? R.id.shortNewBack : R.id.button_video);
        View secondary = a.findViewById(newUi ? R.id.shortNewMore : R.id.button_speed);
        if (top == null || !top.isShown() || title == null || !TITLE.contentEquals(title.getText())
                || !visibleCenter(title, dm, adapted)) {
            errors.add(label + "：展开后顶栏或当前视频标题不可见");
        }
        if (newUi && adapted) {
            View arc = findViewByClass(a.findViewById(R.id.shortVideoRoot),
                    "com.RobinNotBad.BiliClient.ui.shortvideo.ShortVideoArcProgressView");
            if (arc == null || !arc.isShown() || arc.getWidth() <= 0 || arc.getHeight() <= 0) {
                errors.add(label + "：新版圆屏展开后弧形进度条不可见");
            }
        } else {
            if (!visibleCenter(seek, dm, adapted) || !seek.isEnabled()) {
                errors.add(label + "：展开后底部进度条的触点不可达");
            }
            // 比较真正可见的控件，不拿铺满整屏的覆盖层外框当作遮挡。
            Rect heading = new Rect(), progress = new Rect();
            if (title != null && seek != null && title.getGlobalVisibleRect(heading)
                    && seek.getGlobalVisibleRect(progress) && Rect.intersects(heading, progress)) {
                errors.add(label + "：标题和进度条的可交互区域相交");
            }
        }
        if (!visibleCenter(main, dm, adapted) || !main.isClickable()
                || !visibleCenter(secondary, dm, adapted) || !secondary.isClickable()) {
            errors.add(label + "：展开后播放/倍速或返回/更多的控制中心不可达");
        }
        if (newUi && !visibleText(title, dm, adapted)) {
            errors.add(label + "：新版短标题在当前字号下被裁切");
        }
        if (newUi && !visibleText(a.findViewById(R.id.shortNewClock), dm, adapted)) {
            errors.add(label + "：新版展开后时钟不可见");
        }
    }

    private static View findViewByClass(View root, String className) {
        if (root == null) return null;
        if (className.equals(root.getClass().getName())) return root;
        if (root instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View hit = findViewByClass(group.getChildAt(i), className);
                if (hit != null) return hit;
            }
        }
        return null;
    }

    // 使用真实字体的行宽和上下沿，排除 TextView 的空白和内边距。
    private static boolean visibleText(TextView view, DisplayMetrics dm, boolean adapted) {
        if (!visibleCenter(view, dm, adapted) || view.length() == 0) return false;
        android.text.Layout line = view.getLayout();
        if (line == null || line.getLineCount() != 1 || line.getEllipsisCount(0) != 0) return false;
        int[] pos = new int[2];
        view.getLocationOnScreen(pos);
        float x = view.getCompoundPaddingLeft() - view.getScrollX();
        float left = x + line.getLineLeft(0), right = x + line.getLineRight(0);
        android.graphics.Paint.FontMetrics metrics = view.getPaint().getFontMetrics();
        float top = view.getBaseline() + metrics.ascent, bottom = view.getBaseline() + metrics.descent;
        Rect visible = new Rect();
        return view.getLocalVisibleRect(visible) && left >= visible.left - 1 && right <= visible.right + 1
                && top >= visible.top - 1 && bottom <= visible.bottom + 1
                && WatchShape.box(pos[0] + left, pos[1] + top, pos[0] + right, pos[1] + bottom,
                        dm.widthPixels, dm.heightPixels, adapted);
    }

    private static boolean visibleCenter(View view, DisplayMetrics dm, boolean adapted) {
        if (view == null || !view.isShown() || view.getWidth() == 0 || view.getHeight() == 0) return false;
        Rect local = new Rect();
        int x = view.getWidth() / 2, y = view.getHeight() / 2;
        if (!view.getLocalVisibleRect(local) || !local.contains(x, y)) return false;
        int[] point = new int[2];
        view.getLocationOnScreen(point);
        int radius = view.isClickable() ? Math.max(1, Math.round(4 * dm.density)) : 1;
        return local.contains(x - radius, y - radius, x + radius, y + radius)
                && WatchShape.box(point[0] + x - radius, point[1] + y - radius,
                        point[0] + x + radius, point[1] + y + radius, dm.widthPixels, dm.heightPixels, adapted);
    }

    private static final class LocalFeed implements ShortVideoFeedSource {
        private final ShortVideoItem item;
        private volatile boolean loaded;
        private volatile boolean closed;
        private Function1<? super List<ShortVideoItem>, Unit> items;
        private Function1<? super String, Unit> failure;
        private Function1<? super List<ShortVideoItem>, Unit> related;

        LocalFeed(ShortVideoItem item) { this.item = item; }
        @Override public boolean getSupportsRelated() { return false; }
        @Override public Function1<List<ShortVideoItem>, Unit> getOnItemsLoaded() { return cast(items); }
        @Override public void setOnItemsLoaded(Function1<? super List<ShortVideoItem>, Unit> value) { items = value; }
        @Override public Function1<String, Unit> getOnLoadError() { return cast(failure); }
        @Override public void setOnLoadError(Function1<? super String, Unit> value) { failure = value; }
        @Override public Function1<List<ShortVideoItem>, Unit> getOnRelatedLoaded() { return cast(related); }
        @Override public void setOnRelatedLoaded(Function1<? super List<ShortVideoItem>, Unit> value) { related = value; }
        @Override public int getItemCount() { return loaded && !closed ? 1 : 0; }
        @Override public ShortVideoItem getItem(int index) { return getItemCount() == 1 && index == 0 ? item : null; }
        @Override public void loadInitial() {
            new Handler(Looper.getMainLooper()).post(() -> {
                if (loaded || closed) return;
                loaded = true;
                if (items != null) items.invoke(Collections.singletonList(item));
            });
        }
        @Override public void loadMore() {}
        @Override public void loadRelated(long aid) {}
        @Override public void onSwipeToIndex(int index) {}
        @Override public void preloadVideoUrl(int index) {}
        @Override public void onPlaybackStarted() {}
        @Override public ShortVideoItem resolvePlayable(ShortVideoItem requested, int quality) {
            return requested != null && requested.getAid() == item.getAid() ? item : null;
        }
        @Override public boolean isExhausted() { return true; }
        @Override public void release() { closed = true; items = null; related = null; failure = null; }

        @SuppressWarnings("unchecked")
        private static <T> Function1<T, Unit> cast(Function1<? super T, Unit> fn) {
            return (Function1<T, Unit>)fn;
        }
    }
}

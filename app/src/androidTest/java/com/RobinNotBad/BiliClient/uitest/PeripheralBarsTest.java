package com.RobinNotBad.BiliClient.uitest;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.os.Build;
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
import com.RobinNotBad.BiliClient.activity.message.PrivateMsgActivity;
import com.RobinNotBad.BiliClient.activity.settings.BackgroundImagesActivity;
import com.RobinNotBad.BiliClient.adapter.message.PrivateMsgAdapter;
import com.RobinNotBad.BiliClient.model.PrivateMessage;
import com.RobinNotBad.BiliClient.util.NetWorkUtil;
import com.RobinNotBad.BiliClient.util.SettingsKeys;
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import okhttp3.OkHttpClient;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.assertTrue;

public final class PeripheralBarsTest {
    @Test public void backgroundEmptyBars() throws Exception { testPage(false); }
    @Test public void chatComposerBars() throws Exception { testPage(true); }

    private void testPage(boolean messages) throws Exception {
        Bundle args = InstrumentationRegistry.getArguments();
        String shape = args.getString("watchShape", "");
        if (!"yes".equals(args.getString("cleanTestDevice"))
                || (!"round".equals(shape) && !"square".equals(shape))) throw new IllegalStateException("无干净设备或屏形");
        SharedPreferences prefs = SharedPreferencesUtil.getSharedPreferences();
        Map<String, ?> before = prefs.getAll();
        Field transport = messages ? NetWorkUtil.class.getDeclaredField("INSTANCE") : null;
        if (transport != null) transport.setAccessible(true);
        Object savedClient = transport == null ? null : transport.get(null);
        if (transport != null) {
            transport.set(null, new OkHttpClient.Builder().addInterceptor(chain -> {
                throw new IOException("消息页 UI 测试禁止联网");
            }).build());
        }
        List<String> errors = new ArrayList<>();
        try {
            for (boolean adapted : "round".equals(shape) ? new boolean[]{false, true} : new boolean[]{false}) {
                for (float size : new float[]{0.5f, 1f, 2f}) {
                    if (!prefs.edit().putBoolean(SettingsKeys.UI_ROUND, adapted)
                            .putFloat(SettingsKeys.FONT_SIZE_SCALE, size).putBoolean(SettingsKeys.TOPBAR_ISLAND, false)
                            .commit()) throw new IllegalStateException("无法设置测试字号");
                    String label = (messages ? "私信" : "背景管理") + " / " + adapted + " / " + size;
                    if (messages) checkChat(args, adapted, label, errors);
                    else try (ActivityScenario<BackgroundImagesActivity> scene = ActivityScenario.launch(BackgroundImagesActivity.class)) {
                        waitForView(scene, R.id.btn_add);
                        scene.onActivity(a -> checkAction(a, args, adapted, R.id.btn_add, label, errors));
                    }
                }
            }
        } finally {
            if (transport != null) transport.set(null, savedClient);
            SharedPreferences.Editor restore = prefs.edit();
            for (String key : new String[]{SettingsKeys.UI_ROUND, SettingsKeys.FONT_SIZE_SCALE, SettingsKeys.TOPBAR_ISLAND}) {
                Object old = before.get(key);
                if (old instanceof Boolean) restore.putBoolean(key, (boolean)old);
                else if (old instanceof Float) restore.putFloat(key, (float)old);
                else restore.remove(key);
            }
            if (!restore.commit()) throw new IllegalStateException("无法还原测试字号");
        }
        assertTrue(errors.toString(), errors.isEmpty());
    }

    private static void checkChat(Bundle args, boolean adapted, String label, List<String> errors) {
        Intent intent = new Intent(InstrumentationRegistry.getInstrumentation().getTargetContext(),
                PrivateMsgActivity.class).putExtra("uid", 1L).putExtra("session_name", "离线会话");
        // 不提供 max_seqno；不读真实对话、不写入、不点发送。网络层已切到 fail-closed。
        try (ActivityScenario<PrivateMsgActivity> scene = ActivityScenario.launch(intent)) {
            waitForView(scene, R.id.write_msg_btn);
            scene.onActivity(a -> {
                RecyclerView list = a.findViewById(R.id.msg_view);
                List<PrivateMessage> local = new ArrayList<>();
                for (int i = 1; i <= 6; i++) {
                    local.add(new PrivateMessage(1L, PrivateMessage.TYPE_TEXT,
                            new JSONObject(java.util.Collections.singletonMap("content", "合成消息 " + i)),
                            1735000000L + 10 * i, "测试联系人", i, i));
                }
                LinearLayoutManager manager = new LinearLayoutManager(a);
                manager.setStackFromEnd(true);
                list.setLayoutManager(manager);
                list.setAdapter(new PrivateMsgAdapter(local, new JSONArray(), a));
                list.scrollToPosition(local.size() - 1);
            });
            waitForView(scene, R.id.msg_view);
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scene.onActivity(a -> {
                checkAction(a, args, adapted, R.id.write_msg_btn, label, errors);
                RecyclerView list = a.findViewById(R.id.msg_view);
                View footer = a.findViewById(R.id.write_msg_btn);
                View latest = list.getLayoutManager().findViewByPosition(list.getAdapter().getItemCount() - 1);
                if (latest == null || rect(latest).bottom > rect(footer).top + 1) {
                    errors.add(label + "：定位到会话末尾后，末条消息被输入栏遮住");
                }
            });
        }
    }

    private static <A extends Activity> void waitForView(ActivityScenario<A> scene, int id) {
        long end = SystemClock.uptimeMillis() + 5000;
        while (SystemClock.uptimeMillis() < end) {
            AtomicBoolean ready = new AtomicBoolean();
            scene.onActivity(a -> {
                View view = a.findViewById(id);
                TextView title = a.findViewById(R.id.pageName);
                TextView clock = a.findViewById(R.id.timeText);
                boolean targetReady = view != null && view.isShown()
                        && view.isLaidOut() && !view.isLayoutRequested()
                        && view.getWidth() > 0 && view.getHeight() > 0
                        && (!(view instanceof TextView) || isTextReady((TextView) view));
                ready.set(targetReady && isTextReady(title) && isTextReady(clock));
            });
            if (ready.get()) return;
            SystemClock.sleep(40);
        }
        throw new IllegalStateException("实际页面夹具没进入目标状态：" + id);
    }

    private static boolean isTextReady(TextView view) {
        return view != null
                && view.isShown()
                && view.isLaidOut()
                && !view.isLayoutRequested()
                && view.getText().length() > 0
                && view.getLayout() != null
                && view.getLayout().getLineCount() > 0;
    }

    private static void checkAction(Activity a, Bundle args, boolean adapted, int id, String label, List<String> errors) {
        DisplayMetrics dm = new DisplayMetrics();
        a.getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        if (dm.widthPixels != Integer.parseInt(args.getString("watchWidthPx")) ||
                dm.heightPixels != Integer.parseInt(args.getString("watchHeightPx")) ||
                dm.densityDpi != Integer.parseInt(args.getString("watchDpi")) ||
                (Build.VERSION.SDK_INT >= 23 &&
                 a.getResources().getConfiguration().isScreenRound() != "round".equals(args.getString("watchShape")))) {
            throw new IllegalStateException("实际设备屏幕条件不符");
        }
        TextView title = a.findViewById(R.id.pageName);
        TextView clock = a.findViewById(R.id.timeText);
        TextView button = a.findViewById(id);
        if (title == null || clock == null || !title.isShown() || !clock.isShown() ||
                title.getText().length() == 0 || clock.getText().length() == 0) {
            errors.add(label + "：顶栏标题或时钟未显示");
        }
        Rect visible = new Rect();
        Rect full = rect(button);
        int x = button.getWidth() / 2, y = button.getHeight() / 2;
        if (!button.isShown() || !button.isEnabled() || !button.isClickable() || !button.getLocalVisibleRect(visible)
                || !visible.contains(x, y) || !WatchShape.point(full.left + x, full.top + y, dm.widthPixels, dm.heightPixels, adapted)
                || button.getText().length() == 0 || button.getLayout() == null || button.getLayout().getLineCount() <= 0
                || button.getLayout().getEllipsisCount(0) > 0) {
            errors.add(label + "：底部主操作文案或可点击中心不可用");
        }
    }

    private static Rect rect(View view) {
        int[] xy = new int[2];
        view.getLocationOnScreen(xy);
        return new Rect(xy[0], xy[1], xy[0] + view.getWidth(), xy[1] + view.getHeight());
    }
}

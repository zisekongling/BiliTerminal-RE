package com.RobinNotBad.BiliClient.uitest;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.MotionEvent;

import androidx.lifecycle.Lifecycle;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;

import com.RobinNotBad.BiliClient.R;
import com.RobinNotBad.BiliClient.activity.message.PrivateMsgActivity;
import com.RobinNotBad.BiliClient.util.NetWorkUtil;
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil;

import org.junit.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.io.IOException;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okhttp3.Protocol;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** #965：只在干净测试设备运行；所有网络响应均在内存构造，不往任何用户发消息。 */
public class PrivateChatResultDeviceTest {
    static final class Fixture implements AutoCloseable {
        final Field slot;
        final Object previous;
        final CountDownLatch started = new CountDownLatch(1), release = new CountDownLatch(1);
        final List<Long> cursors = java.util.Collections.synchronizedList(new ArrayList<>());
        Fixture() throws Exception {
            slot = NetWorkUtil.class.getDeclaredField("INSTANCE");
            slot.setAccessible(true);
            previous = slot.get(null);
            slot.set(null, new OkHttpClient.Builder().addInterceptor(chain -> reply(chain.request())).build());
        }
        Response reply(Request req) throws IOException {
            String json = "{\"code\":0}";
            if (req.url().encodedPath().endsWith("/fetch_session_msgs")) {
                long begin = Long.parseLong(req.url().queryParameter("begin_seqno"));
                long end = Long.parseLong(req.url().queryParameter("end_seqno"));
                cursors.add(begin);
                String rows;
                if (begin == 11) {
                    started.countDown();
                    try {
                        if (!release.await(15, TimeUnit.SECONDS)) throw new IOException("等候夹具超时");
                    } catch (InterruptedException e) { throw new IOException(e); }
                    rows = row(13) + "," + row(12);
                } else if (end == 10) rows = row(9) + "," + row(8);
                else if (begin == 0) rows = row(11) + "," + row(10);
                else rows = "";
                json = "{\"code\":0,\"data\":{\"has_more\":1,\"messages\":[" + rows + "]}}";
            }
            return new Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(ResponseBody.create(MediaType.parse("application/json"), json)).build();
        }
        static String row(long id) {
            return "{\"sender_uid\":0,\"msg_type\":5,\"content\":\"{}\",\"timestamp\":1,\"msg_source\":0,\"msg_key\":"
                + id + ",\"msg_seqno\":" + id + "}";
        }
        public void close() throws Exception { release.countDown(); slot.set(null, previous); }
    }

    static final class Notifications extends RecyclerView.AdapterDataObserver {
        final RecyclerView.Adapter<?> adapter;
        final List<String> events = new ArrayList<>();
        Notifications(RecyclerView.Adapter<?> adapter) { this.adapter = adapter; }
        @Override public void onItemRangeInserted(int start, int count) {
            events.add("insert:" + start + ":" + count + "/" + adapter.getItemCount());
        }
        @Override public void onItemRangeChanged(int start, int count) {
            events.add("change:" + start + ":" + count + "/" + adapter.getItemCount());
        }
    }

    static RecyclerView.Adapter<?> adapter(PrivateMsgActivity a) {
        RecyclerView rv = a.findViewById(R.id.msg_view);
        return rv == null ? null : rv.getAdapter();
    }
    static int writeRequestCode(PrivateMsgActivity a) {
        Bundle state = new Bundle();
        a.getActivityResultRegistry().onSaveInstanceState(state);
        List<String> keys = state.getStringArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_KEYS");
        int i = keys.indexOf("activity_rq#0");
        assertTrue("发送结果回调未注册", i >= 0);
        return state.getIntegerArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_RCS").get(i);
    }
    static void waitCount(ActivityScenario<PrivateMsgActivity> scene, int n) {
        long stop = SystemClock.elapsedRealtime() + 10000;
        while (SystemClock.elapsedRealtime() < stop) {
            boolean[] ok = {false};
            scene.onActivity(a -> ok[0] = adapter(a) != null && adapter(a).getItemCount() == n);
            if (ok[0]) return;
            SystemClock.sleep(30);
        }
        fail("等不到 " + n + " 条离线私信");
    }
    static void expectCleanDevice() {
        assumeTrue("需要无登录态的隔离测试设备",
            "yes".equals(InstrumentationRegistry.getArguments().getString("cleanTestDevice"))
            && SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L) == 0);
    }
    static Intent conversation() {
        return new Intent(InstrumentationRegistry.getInstrumentation().getTargetContext(), PrivateMsgActivity.class)
            .putExtra("uid", 965000L).putExtra(PrivateMsgActivity.EXTRA_SESSION_NAME, "离线会话");
    }
    @Test public void olderPageCanArriveWhileNewPageIsLoading() throws Exception {
        expectCleanDevice();
        try (Fixture f = new Fixture(); ActivityScenario<PrivateMsgActivity> scene = ActivityScenario.launch(conversation())) {
            waitCount(scene, 2);
            Notifications[] observer = new Notifications[1];
            scene.onActivity(a -> {
                observer[0] = new Notifications(adapter(a));
                adapter(a).registerAdapterDataObserver(observer[0]);
                a.findViewById(R.id.refresh_btn).performClick();
            });
            assertTrue(f.started.await(5, TimeUnit.SECONDS));
            scene.onActivity(a -> {
                RecyclerView rv = a.findViewById(R.id.msg_view);
                rv.scrollToPosition(0);
                long down = SystemClock.uptimeMillis();
                int[] actions = {MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE,
                    MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP};
                for (int i = 0; i < actions.length; i++) {
                    MotionEvent e = MotionEvent.obtain(down, down + 20L * i,
                        actions[i], rv.getWidth() / 2f, 20f + i * 24f, 0);
                    try { rv.dispatchTouchEvent(e); } finally { e.recycle(); }
                }
            });
            waitCount(scene, 4);
            f.release.countDown();
            waitCount(scene, 6);
            scene.onActivity(a -> assertEquals(java.util.Arrays.asList("insert:0:2/4", "insert:4:2/6"), observer[0].events));
        }
    }
    @Test public void queuedResultTargetsRestoredPageAndOnlyAppendsOnce() throws Exception {
        expectCleanDevice();
        try (Fixture f = new Fixture(); ActivityScenario<PrivateMsgActivity> scene = ActivityScenario.launch(conversation())) {
            waitCount(scene, 2);
            scene.recreate();
            waitCount(scene, 2);
            Notifications[] observer = new Notifications[1];
            scene.onActivity(a -> {
                observer[0] = new Notifications(adapter(a));
                adapter(a).registerAdapterDataObserver(observer[0]);
            });
            // 停止期间收回合成结果，重新 START 时由真正的 launcher 回调交给恢复的页。
            scene.moveToState(Lifecycle.State.CREATED);
            scene.onActivity(a -> assertTrue(a.getActivityResultRegistry().dispatchResult(writeRequestCode(a), Activity.RESULT_OK, null)));
            scene.moveToState(Lifecycle.State.RESUMED);
            assertTrue(f.started.await(5, TimeUnit.SECONDS));
            // 发送结果正在加载时又点刷新，两次不得以同一游标追加同一页。
            scene.onActivity(a -> a.findViewById(R.id.refresh_btn).performClick());
            f.release.countDown();
            waitCount(scene, 4);
            long stop = SystemClock.elapsedRealtime() + 5000;
            while (!f.cursors.contains(13L) && SystemClock.elapsedRealtime() < stop) SystemClock.sleep(20);
            assertEquals(java.util.Arrays.asList(0L, 0L, 11L, 13L), new ArrayList<>(f.cursors));
            scene.onActivity(a -> assertEquals(java.util.Collections.singletonList("insert:2:2/4"), observer[0].events));
        }
    }
}

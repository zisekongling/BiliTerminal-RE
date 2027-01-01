package com.RobinNotBad.BiliClient.util;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.arch.core.executor.ArchTaskExecutor;
import androidx.arch.core.executor.TaskExecutor;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;
import androidx.test.platform.app.InstrumentationRegistry;
import com.RobinNotBad.BiliClient.api.LikeCoinFavApi;
import com.RobinNotBad.BiliClient.model.VideoInfo;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.*;

/** 只在隔离测试进程运行；固定夹具取代整个 HTTP 传输，不读取真实互动关系，不发网络请求。 */
public class DetailAccountIsolationTest {
    private static final long AID = 101;
    private static final String BV = "BV_fixture_101";
    private final BlockingQueue<Runnable> main = new LinkedBlockingQueue<>();
    private final AtomicInteger views = new AtomicInteger(), writes = new AtomicInteger();
    private final CountDownLatch started = new CountDownLatch(1), release = new CountDownLatch(1);
    private volatile boolean delay;
    private SharedPreferences previousPrefs;
    private Object previousClient, previousCached;
    private java.util.ArrayList<String> previousHeaders;
    private TerminalContext terminal;

    private static Field field(String name) throws Exception {
        Field f = NetWorkUtil.class.getDeclaredField(name); f.setAccessible(true); return f;
    }

    protected Context testContext() {
        return InstrumentationRegistry.getInstrumentation().getTargetContext();
    }

    @Before public void prepare() throws Exception {
        previousPrefs = SharedPreferencesUtil.sharedPreferences;
        previousCached = field("cachedCookies").get(null);
        previousHeaders = NetWorkUtil.webHeaders;
        previousClient = field("INSTANCE").get(null);
        SharedPreferencesUtil.sharedPreferences = testContext().getSharedPreferences("synthetic-detail-account", 0);
        SharedPreferencesUtil.sharedPreferences.edit().clear().commit();
        field("INSTANCE").set(null, new OkHttpClient.Builder().addInterceptor(chain -> {
            Request req = chain.request();
            String path = req.url().encodedPath();
            String payload;
            if (req.method().equals("POST")) {
                writes.incrementAndGet();
                payload = "{\"code\":0}";
            } else if (path.endsWith("/view")) {
                views.incrementAndGet();
                payload = "{\"code\":0,\"data\":{\"title\":\"test\",\"aid\":101,\"bvid\":\"BV_fixture_101\",\"pic\":\"\",\"pubdate\":1,\"desc\":\"\",\"duration\":2,\"stat\":{\"view\":1,\"like\":1,\"coin\":1,\"reply\":0,\"danmaku\":0,\"favorite\":1}}}";
            } else if (path.endsWith("/relation")) {
                boolean a = "bili_jct=fakeA".equals(req.header("Cookie"));
                if (delay && a) {
                    started.countDown();
                    try {
                        if (!release.await(8, TimeUnit.SECONDS)) throw new IOException("fixture timeout");
                    } catch (InterruptedException e) { throw new IOException(e); }
                }
                payload = "{\"code\":0,\"data\":{\"like\":"+a+",\"favorite\":"+a+",\"coin\":"+(a?1:0)+"}}";
            } else throw new AssertionError("Unexpected fixture path: " + path);
            return new Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200)
                    .message("fixture").body(ResponseBody.create(MediaType.parse("application/json"), payload)).build();
        }).build());
        ArchTaskExecutor.getInstance().setDelegate(new TaskExecutor() {
            @Override public void executeOnDiskIO(Runnable r) { new Thread(r).start(); }
            @Override public void postToMainThread(Runnable r) { main.add(r); }
            @Override public boolean isMainThread() { return true; }
        });
        // 每例使用独立缓存实例；否则未修复版本上，一个用例就可能掩盖下一个用例的首次加载。
        java.lang.reflect.Constructor<TerminalContext> ctor = TerminalContext.class.getDeclaredConstructor();
        ctor.setAccessible(true);
        terminal = ctor.newInstance();
        account(1);
    }

    @After public void restore() throws Exception {
        release.countDown();
        NetWorkUtil.bumpAccountGeneration();
        ArchTaskExecutor.getInstance().setDelegate(null);
        field("INSTANCE").set(null, previousClient);
        field("cachedCookies").set(null, previousCached);
        NetWorkUtil.webHeaders = previousHeaders;
        SharedPreferencesUtil.sharedPreferences = previousPrefs;
    }

    private void account(long id) {
        SharedPreferencesUtil.sharedPreferences.edit().putLong("mid", id).commit();
        NetWorkUtil.applyAccountCookies(id == 0 ? "" : id == 1 ? "bili_jct=fakeA" : "bili_jct=fakeB");
    }

    private <T> Result<T> await(LiveData<Result<T>> data) throws Exception {
        java.util.concurrent.atomic.AtomicReference<Result<T>> value = new java.util.concurrent.atomic.AtomicReference<>();
        Observer<Result<T>> observer = value::set;
        data.observeForever(observer);
        try {
            long stop = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
            while (value.get() == null && System.nanoTime() < stop) {
                Runnable next = main.poll(100, TimeUnit.MILLISECONDS);
                if (next != null) next.run();
            }
            assertNotNull("no LiveData delivery", value.get());
            return value.get();
        } finally { data.removeObserver(observer); }
    }

    private VideoInfo details(boolean av) throws Exception {
        return await(terminal.getVideoInfoByAidOrBvId(av ? AID : -1, av ? null : BV)).getOrThrow();
    }

    private static void icons(VideoInfo v, boolean on) {
        assertEquals(on, v.stats.liked); assertEquals(on, v.stats.favoured); assertEquals(on ? 1 : 0, v.stats.coined);
    }

    @Test public void dualKeysSwitchLogoutAndReentry() throws Exception {
        VideoInfo a = details(true); icons(a, true);
        assertSame(a, details(false)); assertEquals(1, views.get());
        account(2);
        VideoInfo b = details(false); icons(b, false); assertNotSame(a,b);
        assertSame(b, details(true)); assertEquals(2, views.get());
        account(0); icons(details(true), false); assertEquals(3, views.get());
        account(1); VideoInfo newA = details(false); icons(newA,true);
        assertNotSame(a,newA); assertEquals(4, views.get());
    }

    @Test public void delayedOldRelationCannotReachUiOrReplaceCache() throws Exception {
        delay = true;
        LiveData<Result<VideoInfo>> late = terminal.getVideoInfoByAidOrBvId(AID, null);
        assertTrue(started.await(8, TimeUnit.SECONDS));
        account(2); VideoInfo b = details(false); icons(b,false);
        release.countDown(); assertFalse(await(late).isSuccess());
        assertSame(b, details(true)); assertEquals(2, views.get());
    }

    @Test public void pendingMainDeliveryAndReactivatedCacheHitExpire() throws Exception {
        LiveData<Result<VideoInfo>> pending = terminal.getVideoInfoByAidOrBvId(AID, null);
        Runnable posted = main.poll(8, TimeUnit.SECONDS); assertNotNull(posted);
        account(2); posted.run(); assertFalse(await(pending).isSuccess());
        VideoInfo b = details(false);
        LiveData<Result<VideoInfo>> hit = terminal.getVideoInfoByAidOrBvId(AID, null);
        assertSame(b, await(hit).getOrThrow());
        account(1); assertFalse(await(hit).isSuccess());
    }

    @Test public void builtFormKeepsItsInitiatorAndNewGenerationIsIndependent() throws Exception {
        long old = NetWorkUtil.getAccountGeneration();
        Request request = NetWorkUtil.accountFormRequest("https://example.invalid/test", "aid=101", old);
        account(2);
        assertEquals("bili_jct=fakeA", request.header("Cookie"));
        okio.Buffer bytes = new okio.Buffer();
        request.body().writeTo(bytes);
        assertEquals("aid=101&csrf=fakeA", bytes.readUtf8());
        assertEquals(Long.valueOf(old), request.tag(Long.class));
        Request b = NetWorkUtil.accountFormRequest("https://example.invalid/test", "aid=101", NetWorkUtil.getAccountGeneration());
        assertEquals("bili_jct=fakeB", b.header("Cookie"));
        assertEquals(0, writes.get());
    }

    @Test public void rebindingSameThreeButtonsReplacesAllActiveDrawables() throws Exception {
        VideoInfo a = details(true);
        account(2);
        VideoInfo b = details(false);
        java.util.concurrent.FutureTask<Void> bindOnMain = new java.util.concurrent.FutureTask<>(() -> {
            checkRebind(testContext(), a, b);
            return null;
        });
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) bindOnMain.run();
        else InstrumentationRegistry.getInstrumentation().runOnMainSync(bindOnMain);
        bindOnMain.get(8, TimeUnit.SECONDS);
    }

    private static void checkRebind(Context ctx, VideoInfo a, VideoInfo b) throws Exception {
        Class<?> ui = com.RobinNotBad.BiliClient.activity.video.info.VideoInfoFragment.class;
        Object fragment = ui.getConstructor().newInstance();
        String[] fields = {"like", "coin", "fav"};
        android.widget.ImageView[] buttons = new android.widget.ImageView[3];
        for (int i = 0; i < fields.length; i++) {
            Field field = ui.getDeclaredField(fields[i]); field.setAccessible(true);
            buttons[i] = new android.widget.ImageView(ctx); field.set(fragment, buttons[i]);
        }
        java.lang.reflect.Method bind = ui.getDeclaredMethod("renderRelationIcons", VideoInfo.class);
        bind.setAccessible(true);
        bind.invoke(fragment, a);
        android.graphics.drawable.Drawable[] active = {buttons[0].getDrawable(), buttons[1].getDrawable(), buttons[2].getDrawable()};
        bind.invoke(fragment, b);
        for (int i = 0; i < buttons.length; i++) {
            assertNotNull(active[i]); assertNotNull(buttons[i].getDrawable());
            assertNotSame(fields[i], active[i], buttons[i].getDrawable());
        }
    }

    @Test public void obsoleteMutationCannotWriteInvalidateOrPostAfterABA() throws Exception {
        long g = NetWorkUtil.getAccountGeneration();
        VideoInfo a = details(true);
        account(2); account(1);
        VideoInfo aAgain = details(false);
        terminal.refreshCachedVideo(a,g);
        terminal.invalidateCachedVideo(AID,BV,g);
        assertSame(aAgain, details(true)); assertSame(aAgain, details(false));
        try { LikeCoinFavApi.coin(AID,1,g); fail("old generation"); } catch (IOException expected) { }
        assertEquals(0,writes.get()); assertEquals(2,views.get());
    }
}

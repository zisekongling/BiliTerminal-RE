package com.RobinNotBad.BiliClient.util;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.text.TextUtils;

import androidx.annotation.Nullable;
import androidx.collection.LruCache;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.RobinNotBad.BiliClient.activity.article.OpusInfoActivity;
import com.RobinNotBad.BiliClient.activity.live.LiveInfoActivity;
import com.RobinNotBad.BiliClient.activity.video.info.VideoInfoActivity;
import com.RobinNotBad.BiliClient.api.ArticleApi;
import com.RobinNotBad.BiliClient.api.DynamicApi;
import com.RobinNotBad.BiliClient.api.LiveApi;
import com.RobinNotBad.BiliClient.api.OpusApi;
import com.RobinNotBad.BiliClient.api.ReplyApi;
import com.RobinNotBad.BiliClient.api.UserInfoApi;
import com.RobinNotBad.BiliClient.api.VideoInfoApi;
import com.RobinNotBad.BiliClient.model.ArticleInfo;
import com.RobinNotBad.BiliClient.model.ContentType;
import com.RobinNotBad.BiliClient.model.Dynamic;
import com.RobinNotBad.BiliClient.model.LiveInfo;
import com.RobinNotBad.BiliClient.model.LivePlayInfo;
import com.RobinNotBad.BiliClient.model.LiveRoom;
import com.RobinNotBad.BiliClient.model.Opus;
import com.RobinNotBad.BiliClient.model.Reply;
import com.RobinNotBad.BiliClient.model.UserInfo;
import com.RobinNotBad.BiliClient.model.VideoInfo;
import com.RobinNotBad.BiliClient.player.audio.AudioEntry;

import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * @author silent碎月
 * @date 2024/11/03
 * 哔哩终端的中央上下文，所有不方便传的
 * 希望在任何地方都能拿得到，不想再额外建工具类的话
 * 扔这里就好，这里是屎山的集中地
 * 所有的工具类，也可以往这里扔一个实现
 */
public class TerminalContext {

    //要转发的东西的数据源
    private Object forwardContent;
    /**
     * 详情页以及对应数据对象的存储， 每进入一个页面，例如动态，动态点击进入视频， 视频下面有个专栏
     * 然后再返回，此时的逻辑就是像栈一样。
     */
    private static final class Scope {
        final long generation;
        final LruCache<String, Object> cache = new LruCache<>(20);
        Scope(long generation) { this.generation = generation; }
        boolean current() { return generation == NetWorkUtil.getAccountGeneration(); }
    }

    // 同一代保留双键 LRU；切换或退出时绝不把旧请求的结果写进新容器。
    private TerminalContext() { }

    private Scope active;
    private synchronized Scope scope() {
        long generation = NetWorkUtil.getAccountGeneration();
        if (active == null || active.generation != generation) active = new Scope(generation);
        return active;
    }

    // ------------------------转发功能数据源上下文 start-------------------------------
    public void setForwardContent(Object forwardContent) {
        this.forwardContent = forwardContent;
    }

    public Object getForwardContent() {
        return forwardContent;
    }
    //-------------------------转发功能数据源上下文 end ----------------------------------

    // --------------------------详情页跳转功能 start  ----------------------------------
    /** 音频区曲目：统一交给听歌服务起播。 */
    public void enterAudioPage(Context context, long sid) {
        AudioEntry.open(context, sid);
    }

    // 视频详情页跳转
    public void enterVideoDetailPage(Context context, long aid) {
        enterVideoDetailPage(context, aid, null, "video", -1);
    }

    public void enterVideoDetailPage(Context context, String bvid) {
        enterVideoDetailPage(context, -1, bvid, "video", -1);
    }

    public void enterVideoDetailPage(Context context, long aid, String bvid) {
        enterVideoDetailPage(context, aid, bvid, null, -1);
    }

    public void enterVideoDetailPage(Context context, long aid, String bvid, String type) {
        enterVideoDetailPage(context, aid, bvid, type, -1);
    }

    public void enterVideoDetailPage(Context context, long aid, String bvid, String type, long seekReply) {
        //创建intent并填充信息
        Intent intent = new Intent(context, VideoInfoActivity.class);
        intent.putExtra("aid", aid);
        if (!TextUtils.isEmpty(bvid)) {
            intent.putExtra("bvid", bvid);
        }
        if (type != null) {
            intent.putExtra("type", type);
        }
        intent.putExtra("seekReply", seekReply);
        //启动activity
        startActivitySafely(context, intent);
    }

    private Result<VideoInfo> fetchVideoInfoByAid(long aid, Scope owner) {
        VideoInfo videoInfo;
        try {
            Logu.v("aid");
            videoInfo = VideoInfoApi.getVideoInfo(aid);
            if (videoInfo != null) {
                if (owner != null) {
                    cacheVideo(owner, videoInfo);
                }
                return Result.success(videoInfo);
            }
        } catch (Exception e) {
            return Result.failure(e);
        }
        return Result.failure(new IllegalTerminalStateException("video object is null"));
    }

    private Result<VideoInfo> fetchVideoInfoByBvId(String bvid, Scope owner) {
        VideoInfo videoInfo;
        try {
            Logu.v("bvid");
            videoInfo = VideoInfoApi.getVideoInfo(bvid);
            if (videoInfo != null) {
                if (owner != null) {
                    cacheVideo(owner, videoInfo);
                }
                return Result.success(videoInfo);
            }
        } catch (Exception e) {
            return Result.failure(e);
        }
        return Result.failure(new IllegalTerminalStateException("video object is null"));
    }

    private Result<VideoInfo> fetchVideoInfoByAidOrBvId(long aid, String bvid, Scope owner) {
        if (aid > 0) {
            return fetchVideoInfoByAid(aid, owner);
        } else {
            return fetchVideoInfoByBvId(bvid, owner);
        }
    }

    /**
     * 写入视频缓存。同时按 aid 与 bvid 两个键写入：读取端是按入口参数选键的
     * （aid 入口查 aid 键、bvid 入口查 bvid 键），只写其中一个会让另一条路径永远 miss，
     * 每次进详情页都要重新请求。
     */
    private void cacheVideo(Scope owner, VideoInfo videoInfo) {
        String prefix = ContentType.Video.getTypeCode() + "_";
        owner.cache.put(prefix + videoInfo.aid, videoInfo);
        if (!TextUtils.isEmpty(videoInfo.bvid)) {
            owner.cache.put(prefix + videoInfo.bvid, videoInfo);
        }
    }

    /**
     * 投币、三连等状态变更后写回缓存，避免退出详情页再进时从 LRU 读到旧 stats。
     */
    public void refreshCachedVideo(VideoInfo v, long generation) {
        Scope owner = scope();
        if (v != null && owner.generation == generation) cacheVideo(owner, v);
    }

    /** 收藏写请求未确认或晚于返回时，只使本稿双键缓存失效，下次进入重新查服务端。 */
    public void invalidateCachedVideo(long aid, @Nullable String bvid, long generation) {
        Scope owner = scope();
        if (generation != owner.generation) return;
        if (aid <= 0) return;
        String prefix = ContentType.Video.getTypeCode() + "_";
        Object previous = owner.cache.remove(prefix + aid);
        if (TextUtils.isEmpty(bvid) && previous instanceof VideoInfo) bvid = ((VideoInfo) previous).bvid;
        if (!TextUtils.isEmpty(bvid)) owner.cache.remove(prefix + bvid);
    }

    //专栏详情页跳转
    public void enterArticleDetailPage(Context context, long cvid) {
        enterArticleDetailPage(context, cvid, -1);
    }

    public void enterArticleDetailPage(Context context, long cvid, long seekReply) {
        Intent intent = new Intent(context, OpusInfoActivity.class);
        intent.putExtra("id", cvid);
        intent.putExtra("seekReply", seekReply);
        startActivitySafely(context, intent);
    }

    //文章详情页跳转
    public void enterOpusDetailPage(Context context, long id) {
        enterOpusDetailPage(context, id, -1);
    }

    public void enterOpusDetailPage(Context context, long id, long seekReply) {
        Intent intent = new Intent(context, OpusInfoActivity.class);
        intent.putExtra("id", id);
        intent.putExtra("seekReply", seekReply);
        startActivitySafely(context, intent);
    }

    private Result<ArticleInfo> fetchArticleInfo(long cvid, Scope owner) {
        try {
            ArticleInfo article = ArticleApi.getArticle(cvid);
            if (article != null && owner != null) {
                owner.cache.put(ContentType.Article.getTypeCode() + "_" + cvid, article);
            }
            return Result.success(article);
        } catch (Exception t) {
            return Result.failure(t);
        }
    }

    /**
     * 从任意 Context 拉起页面，非 Activity 的 Context 自动补 NEW_TASK。
     *
     * <p>为什么需要：深链的短链跟随、番剧 id 反查都是异步的，回调回来时入口 Activity
     * （GetIntentActivity 在 onCreate 里就无条件 finish）可能已经没了，那时只能用应用 Context
     * 跳转；而 Application 这类 Context 不带 NEW_TASK 会直接抛「Calling startActivity() from
     * outside of an Activity context requires the FLAG_ACTIVITY_NEW_TASK flag」（反馈 #478）。
     */
    private static void startActivitySafely(Context context, Intent intent) {
        if (!(context instanceof Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        context.startActivity(intent);
    }

    // 动态详情页跳转
    public void enterDynamicDetailPage(Context context, long id) {
        enterDynamicDetailPage(context, id, 0, -1);
    }

    public void enterDynamicDetailPage(Context context, long id, int position) {
        enterDynamicDetailPage(context, id, position, -1);
    }

    public void enterDynamicDetailPage(Context context, long id, int position, long seekReply) {
        Intent intent = new Intent(context, OpusInfoActivity.class);
        intent.putExtra("position", position);
        intent.putExtra("id", id);
        intent.putExtra("seekReply", seekReply);
        startActivitySafely(context, intent);
    }

    /*
     * 由于动态有可删除的特性，部分页面依赖动态页面activity的result实现页面更新，这里加入额外的一个兼容方法
     */
    public void enterDynamicDetailPageForResult(Activity activity, long id, int position, int requestId) {
        Intent intent = new Intent(activity, OpusInfoActivity.class);
        intent.putExtra("id", id);
        intent.putExtra("position", position);
        activity.startActivityForResult(intent, requestId);
    }

    private Result<Opus> fetchOpus(long id, Scope owner) {
        try {
            Opus opus = OpusApi.getOpus(id);
            if (owner != null) {
                owner.cache.put(ContentType.Opus.getTypeCode() + "_" + id, opus);
            }
            return Result.success(opus);
        } catch (Exception t) {
            return Result.failure(t);
        }
    }

    private Result<Dynamic> fetchDynamic(long id, Scope owner) {
        try {
            Dynamic dynamic = DynamicApi.getDynamic(id);
            if (owner != null) {
                owner.cache.put(ContentType.Dynamic.getTypeCode() + "_" + id, dynamic);
            }
            return Result.success(dynamic);
        } catch (Exception t) {
            return Result.failure(t);
        }
    }

    /**
     * 进行一个直播详情页的启动
     *
     * @param context Android上下文对象
     * @param roomId  直播房间号
     */
    public void enterLiveDetailPage(Context context, long roomId) {
        Intent intent = new Intent(context, LiveInfoActivity.class);
        intent.putExtra("room_id", roomId);
        startActivitySafely(context, intent);
    }

    public Result<LiveInfo> fetchLiveInfo(long roomId, boolean saveToCache) {
        Scope owner = scope();
        Result<LiveInfo> result = fetchLiveInfo(roomId, saveToCache ? owner : null);
        return owner.current() ? result : Result.failure(new IllegalTerminalStateException("账号已切换"));
    }

    private Result<LiveInfo> fetchLiveInfo(long roomId, Scope owner) {
        Future<LivePlayInfo> livePlayInfoFuture = CenterThreadPool.supplyAsyncWithFuture(() -> LiveApi.getRoomPlayInfo(roomId, 80));
        //利用future的特性让UserInfo在后面慢慢下着，同时开始下载LiveRoom，这里要等待LiveRoom下载完成。
        try {
            LiveRoom liveRoom = LiveApi.getRoomInfo(roomId);
            if (liveRoom == null) {
                return Result.failure(new IllegalTerminalStateException("liveRoom is null"));
            }
            //LiveRoom下载完成后下UserInfo
            UserInfo userInfo = UserInfoApi.getUserInfo(liveRoom.uid);
            // 原来是无超时的 get()：getRoomPlayInfo 一旦挂住（房间已下播、接口半死不活），
            // 调用方会永久阻塞在一个 IO 线程上，直播页则一直转圈。
            // 30s 足够覆盖一次连接(8s)+读(16s)并留出重试余量；超时就放弃这次预取并取消后台任务。
            LivePlayInfo playInfo;
            try {
                playInfo = livePlayInfoFuture.get(30, TimeUnit.SECONDS);
            } catch (TimeoutException e) {
                livePlayInfoFuture.cancel(true);
                return Result.failure(new IllegalTerminalStateException("获取直播播放信息超时（30s）"));
            }
            LiveInfo liveInfo = new LiveInfo(userInfo, liveRoom, playInfo);
            if (owner != null) {
                owner.cache.put(ContentType.Live.getTypeCode() + "_" + roomId, liveInfo);
            }
            return Result.success(liveInfo);
        } catch (Exception t) {
            return Result.failure(t);
        }
    }
    // ---------------------------详情页跳转功能 end---------------------------------------

    public Result<Reply> fetchReply(ContentType contentType, long contentId, long replyId, boolean saveToCache) {
        Scope owner = scope();
        Result<Reply> result = fetchReply(contentType, contentId, replyId, saveToCache ? owner : null);
        return owner.current() ? result : Result.failure(new IllegalTerminalStateException("账号已切换"));
    }

    private Result<Reply> fetchReply(ContentType contentType, long contentId, long replyId, Scope owner) {
        Result<Reply> replyResult = ReplyApi.getRootReply(contentType, contentId, replyId);
        if (replyResult.isSuccess() && owner != null) {
            Reply reply = replyResult.getOrNull();
            if (reply != null) {
                owner.cache.put(contentType.getTypeCode() + "_" + contentId + "_" + replyId, reply);
            }
        }
        return replyResult;
    }

    // ---------------------------- 数据源上下文 ----------------------------------------
    // 不让排队线程、已 post 未投递的成功结果，或后台页面恢复后的缓存值跨过账号边界。
    private static final class DetailResult<T> extends MutableLiveData<Result<T>> {
        private final Scope owner;
        DetailResult(Scope owner) { this.owner = owner; }

        @Override public void setValue(Result<T> result) {
            super.setValue(owner.current() ? result : expired());
        }

        @Override protected void onActive() {
            super.onActive();
            if (!owner.current()) setValue(expired());
        }

        private Result<T> expired() {
            return Result.failure(new IllegalTerminalStateException("账号已切换，请重新打开详情"));
        }
    }

    private <T> LiveData<Result<T>> read(Scope owner, String key, Class<T> type, Callable<Result<T>> load) {
        DetailResult<T> result = new DetailResult<>(owner);
        Object hit = owner.cache.get(key);
        if (type.isInstance(hit)) {
            // 保留原先的即时缓存命中（调用方从主线程订阅）。
            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper())
                result.setValue(Result.success(type.cast(hit)));
            else result.postValue(Result.success(type.cast(hit)));
        } else {
            CenterThreadPool.run(() -> {
                try {
                    if (!owner.current()) throw new IllegalTerminalStateException("账号已切换");
                    result.postValue(load.call());
                } catch (Exception e) {
                    result.postValue(Result.failure(e));
                }
            });
        }
        return result;
    }

    public LiveData<Result<VideoInfo>> getVideoInfoByAidOrBvId(long aid, String bvid) {
        Scope owner = scope();
        String key = ContentType.Video.getTypeCode() + "_" + (aid > 0 ? String.valueOf(aid) : bvid);
        return read(owner, key, VideoInfo.class, () -> fetchVideoInfoByAidOrBvId(aid, bvid, owner));
    }

    public LiveData<Result<ArticleInfo>> getArticleInfoByCvId(long cvid) {
        Scope owner = scope();
        return read(owner, ContentType.Article.getTypeCode() + "_" + cvid, ArticleInfo.class, () -> fetchArticleInfo(cvid, owner));
    }

    public LiveData<Result<Dynamic>> getDynamicById(long id) {
        Scope owner = scope();
        return read(owner, ContentType.Dynamic.getTypeCode() + "_" + id, Dynamic.class, () -> fetchDynamic(id, owner));
    }

    public LiveData<Result<Opus>> getOpusById(long id) {
        Scope owner = scope();
        return read(owner, ContentType.Opus.getTypeCode() + "_" + id, Opus.class, () -> fetchOpus(id, owner));
    }

    public LiveData<Result<LiveInfo>> getLiveInfoByRoomId(long roomId) {
        Scope owner = scope();
        return read(owner, ContentType.Live.getTypeCode() + "_" + roomId, LiveInfo.class, () -> fetchLiveInfo(roomId, owner));
    }

    public LiveData<Result<Reply>> getReply(ContentType contentType, long contentId, long replyId) {
        Scope owner = scope();
        return read(owner, contentType.getTypeCode() + "_" + contentId + "_" + replyId, Reply.class, () -> fetchReply(contentType, contentId, replyId, owner));
    }

    // ------------------------- 数据源上下文 end ------------------------------------


    //----------------------------------私有函数区----------------------------------------
    private static final class InstanceHolder {
        static final TerminalContext INSTANCE = new TerminalContext();
    }

    public static TerminalContext getInstance() {
        return InstanceHolder.INSTANCE;
    }

    public static class IllegalTerminalStateException extends Exception {
        private final String description;

        public IllegalTerminalStateException() {
            description = "";
        }

        public IllegalTerminalStateException(String description) {
            this.description = description;
        }

        @Nullable
        @org.jetbrains.annotations.Nullable
        @Override
        public String getMessage() {
            return this.description;
        }

        @Nullable
        @org.jetbrains.annotations.Nullable
        @Override
        public String getLocalizedMessage() {
            return this.description;
        }
    }
}

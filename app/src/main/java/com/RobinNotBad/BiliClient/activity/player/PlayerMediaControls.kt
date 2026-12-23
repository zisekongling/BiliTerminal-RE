package com.RobinNotBad.BiliClient.activity.player

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.util.DisguiseSilencer
import com.RobinNotBad.BiliClient.util.Logu

/** 普通播放器的系统媒体会话和媒体控件通知，不持有播放内核。 */
internal class PlayerMediaControls(
    private val activity: PlayerActivity,
    private val playbackNotificationEnabled: () -> Boolean
) {
    /**
     * 系统媒体会话（[MediaSession]，API 21+）。
     *
     * **字段刻意声明成 [Any]**：MediaSession 是 API 21 才有的类，而本应用 minSdk 19。
     * 字段描述符里的类型在类加载/校验阶段就可能被解析，若这里写 `MediaSession?`，API 19
     * 设备加载本 Activity 时有 NoClassDefFoundError 风险（媒体控件默认关闭，但类照样要加载）。
     * 因此所有真实用法都放在 `SDK_INT >= LOLLIPOP` 的分支里，用局部 `as? MediaSession`
     * 强转后再操作；未初始化时字段为 null。
     */
    private var mediaSession: Any? = null

    /**
     * 取未初始化的会话对象（API 19 恒为 null）。
     *
     * 刻意返回 [Any] 而不是 MediaSession：方法签名里的类型同样会在链接/校验阶段参与解析，
     * 让 API21 的类名只出现在 `SDK_INT >= LOLLIPOP` 分支内的局部 `as? MediaSession`，
     * 才是 API19 上最稳妥的写法。调用方拿到后必须自行强转。
     */
    private fun mediaSessionOrNull(): Any? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) mediaSession else null

    val hasSession: Boolean
        get() = mediaSessionOrNull() != null

    @SuppressLint("WrongConstant")
    fun start(
        onPlay: () -> Unit,
        onPause: () -> Unit,
        onNext: () -> Unit,
        onPrevious: () -> Unit,
        onSeek: (Long) -> Unit
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return
        // 媒体控件通知的渠道在这里建好（幂等）；通知本身等 onPrepared 元数据齐了再挂，
        // 见 postMediaControlNotification。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notifyManager = activity.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_MEDIA_CONTROL,
                activity.getString(R.string.channel_media_control),
                NotificationManager.IMPORTANCE_LOW
            )
            channel.description = activity.getString(R.string.channel_media_control_desc)
            channel.setShowBadge(false)
            channel.setSound(null, null)
            channel.enableVibration(false)
            notifyManager.createNotificationChannel(channel)
        }
        mediaSession = MediaSession(activity, "BiliClientPlayer")
        // 字段是 Any?（见声明处注释），这里起所有会话操作都走局部变量，避免每处 `!!` 强转
        val session = mediaSessionOrNull() as? MediaSession ?: return
        session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
        session.setCallback(object : MediaSession.Callback() {
            override fun onPlay() {
                super.onPlay()
                activity.runOnUiThread { onPlay() }
            }

            override fun onPause() {
                super.onPause()
                activity.runOnUiThread { onPause() }
            }

            override fun onSkipToNext() {
                super.onSkipToNext()
                activity.runOnUiThread { onNext() }
            }

            override fun onSkipToPrevious() {
                super.onSkipToPrevious()
                activity.runOnUiThread { onPrevious() }
            }

            override fun onSeekTo(pos: Long) {
                super.onSeekTo(pos)
                activity.runOnUiThread { onSeek(pos) }
            }
        })
        session.isActive = true
    }

    fun updateMetadata(videoTitle: String?, durationMs: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return
        val session = mediaSessionOrNull() as? MediaSession ?: return
        val metadataBuilder = MediaMetadata.Builder()
        if (videoTitle != null) metadataBuilder.putString(MediaMetadata.METADATA_KEY_TITLE, videoTitle)
        if (durationMs > 0) metadataBuilder.putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs.toLong())
        session.setMetadata(metadataBuilder.build())
        // 元数据齐了才挂媒体控件通知：它按会话令牌配对，是手表系统给媒体控件归类的依据
        postMediaControlNotification(videoTitle)
    }

    fun updatePlaybackState(isPlaying: Boolean, position: Long, canNext: Boolean, canPrevious: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return
        val session = mediaSessionOrNull() as? MediaSession ?: return
        val state = if (isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        var actions = (PlaybackState.ACTION_PLAY.toLong()
                or PlaybackState.ACTION_PAUSE.toLong()
                or PlaybackState.ACTION_PLAY_PAUSE.toLong()
                or PlaybackState.ACTION_SEEK_TO.toLong()
                or PlaybackState.ACTION_SKIP_TO_NEXT.toLong()
                or PlaybackState.ACTION_SKIP_TO_PREVIOUS.toLong())
        if (!canNext) actions = actions and PlaybackState.ACTION_SKIP_TO_NEXT.inv()
        if (!canPrevious) actions = actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS.inv()
        val stateBuilder = PlaybackState.Builder()
            .setState(state, position, 1.0f)
            .setActions(actions)
        session.setPlaybackState(stateBuilder.build())
    }

    /**
     * 挂上带 [Notification.MediaStyle] 的媒体控件通知。
     *
     * <h3>为什么要补这条通知</h3>
     * 本页的 [MediaSession] 此前从未绑定过任何通知。手表系统给媒体控件归类时，
     * 找不到会话专属的媒体通知，就按应用当时挂着的那条通知取渠道——正在下载的机器上
     * 挂着的是「下载」渠道，控件于是被识别成「下载」而不是播放。补一条 MediaStyle +
     * 会话令牌的常驻通知后，系统有了明确的配对对象（Android 11+ 的媒体卡片也要求
     * 这条通知才会显示会话）。渠道名取「音乐播放」、分类取 CATEGORY_TRANSPORT，
     * 双保险对齐系统的媒体归类。
     *
     * <p>只在元数据变化时重发（onPrepared、切 P、换清晰度、出错重建）；
     * 播放中每秒一次的 [updatePlaybackState] 不碰通知，避免 Binder 风暴。
     * 进度由 PlaybackState 提供，通知上不放进度条。
     */
    private fun postMediaControlNotification(videoTitle: String?) {
        if (!playbackNotificationEnabled()) {
            // 开关关掉了（反馈 #241）：连在播的旧通知一起撤掉，别让用户关完还看到一条
            cancelNotification()
            return
        }
        if (DisguiseSilencer.isActive()) {
            // 伪装页在前台（26.12.13）：这条通知的标题就是正在看的视频名，必须撤掉；
            // 记一笔，回到前台时由 onResume 补挂，免得退出伪装后媒体控件一直不回来
            notificationSuppressedByDisguise = true
            cancelNotification()
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return
        val session = mediaSessionOrNull() as? MediaSession ?: return
        val notifyManager = activity.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(activity, CHANNEL_MEDIA_CONTROL)
        else
            Notification.Builder(activity)
        // 与 PlaybackService 的通知同款：REORDER_TO_FRONT 复用已有播放页实例
        val contentIntent = PendingIntent.getActivity(
            activity, 0,
            (activity.packageManager.getLaunchIntentForPackage(activity.packageName)
                ?: Intent(activity, PlayerActivity::class.java))
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        builder.setContentTitle(videoTitle?.takeIf { it.isNotBlank() } ?: activity.getString(R.string.uitext_playbackservice_004))
            .setSmallIcon(R.drawable.notification_small_icon)
            .setContentIntent(contentIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O)
            builder.setPriority(Notification.PRIORITY_LOW)
        builder.setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken))
        try {
            notifyManager.notify(NOTIFY_ID_MEDIA_CONTROL, builder.build())
        } catch (e: Exception) {
            // 通知只是媒体控件的载体，挂不上不该影响播放
            Logu.e("媒体通知", e.message ?: "挂媒体控件通知失败")
        }
    }

    /** 撤掉播放页的媒体控件通知（开关关掉时用，页面销毁那条走 [release]）。 */
    fun cancelNotification() {
        (activity.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)
            ?.cancel(NOTIFY_ID_MEDIA_CONTROL)
    }

    /** 本页上一次应用到的「后台播放通知」开关值；null 表示还没处理过。 */
    private var appliedNotificationEnabled: Boolean? = null

    /** 伪装期间把媒体控件通知压住了（见 [postMediaControlNotification]），回到前台要补挂一次。 */
    private var notificationSuppressedByDisguise = false

    /**
     * 设置页里可能刚改过「后台播放通知」开关，回到前台时按新值补挂或撤掉媒体控件通知。
     * 只在与上次应用值不同时才动手：元数据没变时 [updateMetadata] 不会再发通知，
     * 但也别每次 onResume 都重发一遍。
     */
    private fun syncPlaybackNotificationSetting(videoTitle: String?) {
        val enabled = playbackNotificationEnabled()
        if (appliedNotificationEnabled == enabled) return
        appliedNotificationEnabled = enabled
        if (enabled) {
            if (videoTitle != null) postMediaControlNotification(videoTitle)
        } else {
            cancelNotification()
        }
    }

    fun onResume(videoTitle: String?) {
        // 「后台播放通知」开关可能刚在设置页里被改过：改了才补挂/撤掉媒体控件通知
        syncPlaybackNotificationSetting(videoTitle)
        // 伪装期间被压住的媒体控件通知：从伪装页回来时补挂（只在自己压过、且已不在伪装里时补）
        if (notificationSuppressedByDisguise) {
            notificationSuppressedByDisguise = false
            if (!DisguiseSilencer.isActive()) postMediaControlNotification(videoTitle)
        }
    }

    fun release() {
        // API19 上 mediaSession 恒为 null；类型只在 SDK 分支里出现，避免类加载/校验解析
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            val session = mediaSessionOrNull() as? MediaSession
            if (session != null) {
                // 先撤媒体控件通知再释放会话：通知是按会话令牌配对的，会话没了通知必须跟着走，
                // 否则会留下一张点不动的「僵尸」媒体卡片，还可能被系统按渠道再次误归类
                cancelNotification()
                session.release()
            }
        }
        mediaSession = null
    }

    private companion object {
        /**
         * 媒体控件通知 ID。1027 下载 / 1028 后台播放 / 1029 新消息 / 1030 追番更新已占用，勿改。
         */
        private const val NOTIFY_ID_MEDIA_CONTROL = 1031

        /** 媒体控件通知的渠道 ID；渠道名取 strings.xml 的 channel_media_control（「音乐播放」）。 */
        private const val CHANNEL_MEDIA_CONTROL = "channel_media_control"
    }
}

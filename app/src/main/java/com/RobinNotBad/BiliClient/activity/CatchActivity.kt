package com.RobinNotBad.BiliClient.activity

import com.RobinNotBad.BiliClient.util.UiText

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.os.Process
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import android.widget.CheckBox
import android.widget.TextView
import com.RobinNotBad.BiliClient.BuildConfig
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.api.AppInfoApi
import com.RobinNotBad.BiliClient.model.ApiResult
import com.RobinNotBad.BiliClient.service.DownloadService
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.PublicLogRecorder
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.StringUtil
import com.google.android.material.button.MaterialButton

class CatchActivity : BaseActivity() {

    private var openStack: Boolean = false

    @SuppressLint("MissingInflatedId", "SetTextI18n")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_catch)

        val reasonView = findViewById<TextView>(R.id.catch_reason)
        val stackView = findViewById<TextView>(R.id.stack)
        val btnUpload = findViewById<MaterialButton>(R.id.upload_btn)

        val intent = intent
        val stack = intent.getStringExtra("stack")

        stackView.text = stack

        // 26.10.09（自建崩溃报告）：这些 extra 由 ErrorCatch 在崩溃瞬间塞进来，
        // 因为主进程马上就被 killProcess，页面轨迹之类的东西只在那一刻存在。
        val exception = intent.getStringExtra("exception")
        val message = intent.getStringExtra("message")
        val crashThread = intent.getStringExtra("thread")
        val trail = intent.getStringExtra("trail")
        val uptime = intent.getLongExtra("uptime", 0L)

        // 26.10.16（崩溃报告附带应用日志）：内存日志快照由 ErrorCatch 在崩溃瞬间从主进程
        // 取好、经 Intent extra 带过来。**这里不能再调 Logu.ringSnapshot()**——崩溃页跑在
        // :error_activity 独立进程，那边的 Logu 内存缓冲是空的，直接调只会拿到空串。
        val ringLog = intent.getStringExtra("ring_log")

        // 诊断包：把崩溃现场直接追加到 Download/rebili-full.log。
        // 主进程已经被 killProcess，只有这里还能把堆栈、页面轨迹、崩溃前的环形日志落到同一个文件里；
        // 先落盘再走后面的上报流程，避免用户点「退出」把现场带走。
        if (BuildConfig.DEBUG && BuildConfig.DIAG_FULL_LOG) {
            val body = buildString {
                append("异常: ").append(exception).append('\n')
                append("消息: ").append(message).append('\n')
                append("线程: ").append(crashThread).append('\n')
                append("运行时长: ").append(uptime).append("ms\n")
                append("--- 页面轨迹 ---\n").append(trail.orEmpty()).append('\n')
                append("--- 内存环形日志（W/E/F）---\n").append(ringLog.orEmpty()).append('\n')
                append("--- 堆栈 ---\n").append(stack.orEmpty())
            }.take(200_000)
            PublicLogRecorder.appendCrash(applicationContext, "CRASH", body)
        }

        val attachLogCard = findViewById<android.view.View>(R.id.attach_ring_log_card)
        val attachLogBox = findViewById<CheckBox>(R.id.attach_ring_log)
        val autoStatusView = findViewById<TextView>(R.id.auto_report_status)
        if (!OptionalFeatures.attachOptionalCrashReport(
                this,
                attachLogCard,
                autoStatusView,
                attachLogBox,
                exception,
                message,
                crashThread,
                stack,
                trail,
                ringLog,
                uptime
            )
        ) {
            attachLogCard.visibility = android.view.View.GONE
            autoStatusView.visibility = android.view.View.GONE
        }

        findViewById<android.view.View>(R.id.exit_btn).setOnClickListener { android.os.Process.killProcess(android.os.Process.myPid()) }

        var reasonStr: SpannableString? = null

        if (stack != null) {

            var allowUpload = false

            if (stack.contains("java.lang.NumberFormatException"))
                reasonStr = SpannableString(UiText.of("可能的崩溃原因：\n数值转换出错"))
            else if (stack.contains("java.lang.UnsatisfiedLinkError"))
                reasonStr = SpannableString(UiText.of("可能的崩溃原因：\n外部库加载出错，可能设备太老或修改了安装包"))
            else if (stack.contains("org.json.JSONException"))
                reasonStr = SpannableString(UiText.of("可能的崩溃原因：\n数据解析错误"))
            else if (stack.contains("java.lang.OutOfMemoryError"))
                reasonStr = SpannableString(UiText.of("可能的崩溃原因：\n内存爆了，这在小内存设备上很正常"))
            else
                allowUpload = true

            // **刻意不显示这个按钮**：XML 里 upload_btn 就是 gone，这里也不再设回 VISIBLE。
            // 理由：它走的是上游 api.biliterminal.cn，那台服务器只服务其自身版本——本 fork 点它
            // 一律被拒（实测返回「请使用最新版本上传」）。而崩溃上报已由上面的自建通道自动完成，
            // 留一个永远失败的按钮只会让人撞墙。上游接口本身按约定原样保留
            //（`AppInfoApi.uploadStack` 不动），将来上游若开放本版本，把 visibility 设回 VISIBLE 即可。
            if (allowUpload) btnUpload.setOnClickListener {
                btnUpload.isEnabled = false
                if (SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, -1) == -1L)
                    MsgUtil.toast(UiText.of("我们不对未登录时遇到的问题负责\n——除非它真的经常出现且非常影响使用"))
                else {
                    CenterThreadPool.run {
                        val res: ApiResult = AppInfoApi.uploadStack(stack, this@CatchActivity)
                        runOnUiThread {
                            if (isDestroyed) return@runOnUiThread
                            if (res.code >= 0)
                                btnUpload.text = "请带着你的报错ID：${res.code}\n和你崩溃前进行的操作\n去找开发者\n（提醒：开发者不保证会修好也不保证随时回复你）"
                            else btnUpload.text = res.message +
                                UiText.of("\n\n（这个按钮走的是上游服务器，本 fork 常被它按版本拒绝；") +
                                UiText.of("崩溃报告以上面自动上报的报错ID 为准）")

                            if (res.code == -1) btnUpload.isEnabled = true
                        }
                    }
                }
            }
            else btnUpload.text = UiText.of("此类型报错不可上传\n非特殊情况请勿打扰开发者谢谢喵")

        } else finish()

        findViewById<android.view.View>(R.id.restart_btn).setOnClickListener {
            finish()
            stopService(Intent(this, DownloadService::class.java))
            startActivity(Intent(this, SplashActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            Process.killProcess(Process.myPid())
        }

        if (reasonStr != null) {
            // 结束下标必须夹到字符串长度内：早先写死 8，一旦上面某条原因文案短于 8 个字
            // 就会 IndexOutOfBoundsException——崩溃页自己再崩一次，报错信息还全丢了。
            val boldEnd = minOf(8, reasonStr.length)
            if (boldEnd > 0)
                reasonStr.setSpan(StyleSpan(Typeface.BOLD), 0, boldEnd, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
            reasonView.text = reasonStr
        } else reasonView.text = UiText.of("未知的崩溃原因")

        stackView.setOnClickListener {
            openStack = !openStack
            if (openStack) stackView.maxLines = 200
            else stackView.maxLines = 5
        }

        StringUtil.setCopy(stackView)
    }

    override fun eventBusEnabled(): Boolean {
        return false
    }
}
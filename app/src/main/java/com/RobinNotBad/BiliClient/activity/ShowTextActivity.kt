package com.RobinNotBad.BiliClient.activity

import com.RobinNotBad.BiliClient.ui.widget.RoundChoiceListOverlay
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.ToolsUtil
import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.util.StringUtil
import com.google.android.material.card.MaterialCardView
import org.json.JSONException
import org.json.JSONObject

class ShowTextActivity : BaseActivity() {
    override val allowEdgeToEdgeRoundBottom: Boolean get() = true


    @SuppressLint("MissingInflatedId")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_simple_text)
        RoundChoiceListOverlay.installScrollView(
            this,
            findViewById(R.id.readingViewport),
            horizontalInsetRatio = 0.10f,
            transparentEdges = true
        )

        val intent = intent
        var content = intent.getStringExtra("content")

        val pagename = findViewById<TextView>(R.id.pageName)
        pagename.text = intent.getStringExtra("title")

        // 透传来源标注（由调用方通过 relay_source extra 控制）；
        // 其他用途（彩蛋、视频摘要、更新日志等）不显示这一行。
        val relaySource = findViewById<TextView>(R.id.relaySource)
        val hasRelaySource = intent.getBooleanExtra("relay_source", false)
        relaySource.visibility = if (hasRelaySource) View.VISIBLE else View.GONE

        val textView = findViewById<TextView>(R.id.textView)
        if (RoundScreenCompat.isRoundModeEnabled(this)) {
            // 圆屏阅读略增行距与顶部呼吸感，方屏维持原紧凑排版
            textView.setLineSpacing(0f, 1.2f)
            textView.setPadding(
                textView.paddingLeft,
                textView.paddingTop + ToolsUtil.dp2px(if (hasRelaySource) 2f else 4f),
                textView.paddingRight,
                textView.paddingBottom
            )
        }

        if (content != null) {
            content = content.replace("[extra_insert]", "<extra_insert>")
            val extraStart = content.indexOf("<extra_insert>")
            if (extraStart != -1) {
                try {
                    val jsonObject = JSONObject(content.substring(extraStart + 14))
                    if (jsonObject.getString("type") == "video") {
                        val videoCard =
                            View.inflate(this, R.layout.cell_message_reply, findViewById(R.id.linearLayout))
                        val cardView = videoCard.findViewById<MaterialCardView>(R.id.cardView)
                        cardView.setOnClickListener { BiliTerminal.jumpToVideo(this, jsonObject.optString("content")) }
                        val titleVideo = videoCard.findViewById<TextView>(R.id.content)
                        titleVideo.text = jsonObject.optString("title")
                        content = content.substring(0, extraStart)
                    } else {
                        content = "$content\n文本中存在无法识别的附加信息，请更新版本查看"
                    }
                } catch (e: JSONException) {
                    content = "$content\n文本中存在无法识别的附加信息，请更新版本查看"
                }
            }
        }
        if (intent.data != null) {
            content = intent.data.toString()
        }

        textView.text = content
        StringUtil.setCopy(textView)
    }
}
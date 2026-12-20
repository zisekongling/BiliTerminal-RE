package com.RobinNotBad.BiliClient.activity.settings

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.ToolsUtil
import com.google.android.material.card.MaterialCardView
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme

class SettingPlayerChooseActivity : BaseActivity() {

    private var playerCurr: String = SharedPreferencesUtil.getString(SettingsKeys.PLAYER, "null")
    private lateinit var terminalPlayer: MaterialCardView
    private lateinit var mtvPlayer: MaterialCardView
    private lateinit var aliangPlayer: MaterialCardView
    private lateinit var cardViewList: ArrayList<MaterialCardView>
    private var checkPosition: Int = -1
    private val playerList = arrayOf("null", "terminalPlayer", "mtvPlayer", "aliangPlayer")

    private var justCreate: Boolean = true


    @SuppressLint("MissingInflatedId", "SetTextI18n", "InflateParams")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        asyncInflate(R.layout.activity_setting_player_choose) { _, _ ->
            terminalPlayer = findViewById(R.id.terminalPlayer)
            mtvPlayer = findViewById(R.id.mtvPlayer)
            aliangPlayer = findViewById(R.id.aliangPlayer)
            // 详情页仍能直接打开选择器，所有偏好通过普通点按进入同一个设置目录。
            findViewById<View>(R.id.player_preferences).setOnClickListener {
                startActivity(Intent(this, SettingTerminalPlayerActivity::class.java))
            }
            cardViewList = ArrayList()
            cardViewList.add(terminalPlayer)
            cardViewList.add(mtvPlayer)
            cardViewList.add(aliangPlayer)

            for (i in 1 until playerList.size) {
                if (playerList[i] == playerCurr) {
                    setChecked(i - 1)
                    break
                }
            }

            setOnClick()

            // 长按「内置播放器」卡片进入内置播放器设置
            terminalPlayer.setOnLongClickListener {
                val intent = Intent()
                intent.setClass(this, SettingTerminalPlayerActivity::class.java)
                startActivity(intent)
                true
            }

            justCreate = false

            val scrollView = findViewById<View>(R.id.scrollView)
            scrollView.isFocusable = true
            scrollView.isFocusableInTouchMode = true
            scrollView.requestFocus()
        }
    }

    override fun onResume() {
        super.onResume()
        // 从播放目录切换了播放器后返回，只回显，不触发选择回调。
        if (!::cardViewList.isInitialized) return
        playerCurr = SharedPreferencesUtil.getString(SettingsKeys.PLAYER, "null")
        val current = playerList.indexOf(playerCurr)
        if (current > 0) {
            justCreate = true
            setChecked(current - 1)
            justCreate = false
        }
    }
    private fun setOnClick() {
        for (i in cardViewList.indices) {
            val finalI = i
            cardViewList[i].setOnClickListener {
                setChecked(finalI)
            }
        }
    }

    private fun setChecked(position: Int) {
        checkPosition = position
        for (i in cardViewList.indices) {
            if (position == i) {
                cardViewList[i].strokeColor = ColorScheme.getPrimary(this)
                cardViewList[i].strokeWidth = ToolsUtil.dp2px(1f)
            } else {
                cardViewList[i].strokeColor = ColorScheme.getBorder(this)
                cardViewList[i].strokeWidth = ToolsUtil.dp2px(0.1f)
            }
        }
        if (!justCreate) {
            when (playerList[checkPosition + 1]) {
                "terminalPlayer" -> {
                    if (playerCurr == "null")
                        startActivity(Intent(this, SettingTerminalPlayerActivity::class.java))
                }
                "mtvPlayer" -> {
                    TerminalDialog.alert(this, SettingText.resolve(this, "提醒"), SettingText.resolve(this, "不再推荐使用小电视播放器，许多功能已不再支持，推荐使用内置播放器")).show()
                }

                "aliangPlayer" -> {
                    if (Build.VERSION.SDK_INT <= 19)
                        TerminalDialog.alert(this, SettingText.resolve(this, "提醒"), SettingText.resolve(this, "您的安卓版本过低，可能无法使用凉腕播放器，可以使用内置播放器")).show()
                }
            }
            playerCurr = playerList[checkPosition + 1]
            SharedPreferencesUtil.putString(SettingsKeys.PLAYER, playerCurr)
        }
    }
}

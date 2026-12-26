package com.RobinNotBad.BiliClient.activity.settings

import com.RobinNotBad.BiliClient.util.view.ReadingViewport
import android.annotation.SuppressLint
import android.os.Bundle
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity

class UIPreviewActivity : BaseActivity() {
    override val protectReadingContent: Boolean get() = true


    @SuppressLint("MissingInflatedId")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_setting_ui_preview)
        ReadingViewport.rows(findViewById(R.id.readingViewport), findViewById(R.id.previewList))
    }
}
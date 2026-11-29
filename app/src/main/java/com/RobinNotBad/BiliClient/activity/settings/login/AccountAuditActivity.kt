package com.RobinNotBad.BiliClient.activity.settings.login

import android.os.Bundle
import android.view.View
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.adapter.AccountAuditAdapter
import com.RobinNotBad.BiliClient.util.AccountAuditLog
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil

/**
 * 登录活动记录页：本地审计日志的时间线（新记录在最前）。
 *
 * 用途只有一个——掉登录之后能回答「上一次是谁、什么时候登的/退的/续的」，
 * 所以这里没有也能不提供任何凭据，连 SESSDATA 的片段都没有。
 *
 * 每次都从 ServicePreference 现读：日志可能被别处（登录、后台续期）随时追加，
 * 页面留着旧快照反而误导。
 */
class AccountAuditActivity : BaseActivity() {

    private lateinit var recyclerView: RecyclerView
    private lateinit var swipeRefreshLayout: SwipeRefreshLayout
    private var adapter: AccountAuditAdapter? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_simple_refresh)

        setPageName(getString(R.string.pagename_account_audit))

        recyclerView = findViewById(R.id.recyclerView)
        swipeRefreshLayout = findViewById(R.id.swipeRefreshLayout)

        // 这些记录只在本机、只由本机追加，下拉刷新没有意义
        swipeRefreshLayout.isEnabled = false
        recyclerView.layoutManager = LinearLayoutManager(this)
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    private fun load() {
        CenterThreadPool.run {
            val entries = AccountAuditLog.list()
            runOnUiThread {
                // 页面可能在后台任务回来之前就被关掉
                if (isFinishing || isDestroyed) return@runOnUiThread
                val emptyTip = findViewById<View>(R.id.emptyTip)
                if (entries.isEmpty()) {
                    adapter = null
                    recyclerView.adapter = null
                    emptyTip.visibility = View.VISIBLE
                    MsgUtil.showMsg(getString(R.string.account_audit_empty))
                } else {
                    emptyTip.visibility = View.GONE
                    adapter = AccountAuditAdapter(this, entries.toMutableList())
                    recyclerView.adapter = adapter
                }
            }
        }
    }
}

package com.RobinNotBad.BiliClient.activity.user

import android.os.Bundle
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.RefreshListActivity
import com.RobinNotBad.BiliClient.adapter.video.VideoCardAdapter
import com.RobinNotBad.BiliClient.api.BiliApiException
import com.RobinNotBad.BiliClient.api.RecentInteractionApi
import com.RobinNotBad.BiliClient.api.RecentInteractionApi.Kind
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import java.io.IOException

/** 「我的」二级只读列表；复用现有卡片的详情跳转、表冠与圆屏布局。 */
class RecentInteractionActivity : RefreshListActivity() {
    companion object { const val EXTRA_KIND = "recent_kind" }

    private lateinit var kind: Kind
    private var generation = 0L
    private var loadedOwner: Long? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        kind = Kind.values().firstOrNull { it.key == intent.getStringExtra(EXTRA_KIND) }
            ?: run { finish(); return }
        setPageName(getString(if (kind == Kind.LIKES) R.string.recent_interaction_likes else R.string.recent_interaction_coins))
        setOnRefreshListener { reload() }
    }

    override fun onStart() {
        super.onStart()
        if (!isFinishing && (loadedOwner == null || loadedOwner != RecentInteractionApi.currentSession()?.mid)) reload()
    }

    private fun reload() {
        val ticket = ++generation
        val session = RecentInteractionApi.currentSession()
        if (session == null || loadedOwner != session.mid) recyclerView.adapter = null
        loadedOwner = session?.mid
        if (session == null) {
            showMessage(getString(R.string.recent_interaction_login))
            return
        }
        hideEmptyView()
        setRefreshing(true)
        CenterThreadPool.run {
            var cards: List<VideoCard> = emptyList()
            val message = try {
                cards = RecentInteractionApi.load(kind, session)
                if (cards.isNotEmpty()) null else getString(if (kind == Kind.LIKES)
                    R.string.recent_interaction_empty_likes else R.string.recent_interaction_empty_coins)
            } catch (e: BiliApiException) {
                when (e.code) {
                    -101 -> getString(R.string.recent_interaction_login)
                    53013, -403 -> getString(R.string.recent_interaction_private)
                    else -> getString(R.string.recent_interaction_refused, e.code)
                }
            } catch (_: IOException) {
                getString(R.string.recent_interaction_network)
            } catch (_: org.json.JSONException) {
                getString(R.string.recent_interaction_format)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || ticket != generation) return@runOnUiThread
                if (RecentInteractionApi.currentSession()?.mid != session.mid) {
                    reload()
                    return@runOnUiThread
                }
                if (message != null) showMessage(message) else {
                    setAdapter(VideoCardAdapter(this, cards))
                    hideEmptyView()
                    setRefreshing(false)
                }
            }
        }
    }

    private fun showMessage(message: String) {
        recyclerView.adapter = null
        setOnEmptyRetry { reload() }
        emptyView?.text = message
        showEmptyView()
        setRefreshing(false)
    }
}

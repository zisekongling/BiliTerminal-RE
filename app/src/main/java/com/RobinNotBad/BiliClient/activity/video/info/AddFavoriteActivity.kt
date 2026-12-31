package com.RobinNotBad.BiliClient.activity.video.info

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.RefreshListActivity
import com.RobinNotBad.BiliClient.adapter.favorite.FavoritePickerOutcome
import com.RobinNotBad.BiliClient.adapter.favorite.FolderChooseAdapter
import com.RobinNotBad.BiliClient.api.ApiErrorText
import com.RobinNotBad.BiliClient.api.FavoriteApi
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.TerminalContext
import com.RobinNotBad.BiliClient.util.UiText
import java.lang.ref.WeakReference

class AddFavoriteActivity : RefreshListActivity() {
    private var adapter: FolderChooseAdapter? = null
    private var aid: Long = 0
    private var accountMid = 0L
    private var accountGeneration = 0L
    private var restoredOutcome: FavoritePickerOutcome? = null
    private var finishRequested = false
    private val finishHandler = Handler(Looper.getMainLooper())
    private val finishDeadline = Runnable {
        if (!isFinishing && !isDestroyed && finishRequested) finishConfirmed(unconfirmed = adapter?.adding == true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setPageName(UiText.of("添加收藏"))
        aid = intent.getLongExtra("aid", 0)
        accountMid = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0)
        accountGeneration = NetWorkUtil.getAccountGeneration()
        if (intent.getLongExtra(EXTRA_ACCOUNT_GENERATION, accountGeneration) != accountGeneration) {
            finish()
            return
        }
        if (accountMid == 0L) {
            MsgUtil.showMsg(ApiErrorText.loginRequired())
            finish()
            return
        }

        // 已成功的操作跨 Activity 重建保留；尚未收到结果的请求不视为成功。
        if (savedInstanceState?.getLong(EXTRA_AID) == aid && savedInstanceState.getLong(EXTRA_ACCOUNT_MID) == accountMid &&
            savedInstanceState.getLong(EXTRA_ACCOUNT_GENERATION, -1) == accountGeneration &&
            savedInstanceState.containsKey(EXTRA_INITIAL_FAVORITE) && savedInstanceState.containsKey(STATE_FINAL_FAVORITE)) {
            restoredOutcome = FavoritePickerOutcome(savedInstanceState.getBoolean(EXTRA_INITIAL_FAVORITE),
                savedInstanceState.getBoolean(STATE_FINAL_FAVORITE))
            updateResult()
        }
        loadFolders(WeakReference(this), aid, accountGeneration)
    }

    private fun installFolders(folders: Folders, generation: Long) {
        if (isFinishing || isDestroyed || generation != NetWorkUtil.getAccountGeneration()) return
        val picker = FolderChooseAdapter(this, folders.names, folders.mediaIds, folders.chosen, folders.counts,
            folders.maxCounts, aid, accountGeneration, restoredOutcome) { addedSuccessfully ->
            updateResult()
            if (!currentAccount() || finishRequested ||
                (addedSuccessfully && SharedPreferencesUtil.getBoolean("fav_single", false))) finish()
        }
        adapter = picker
        setAdapter(picker)
        setRefreshing(false)
    }

    private fun currentAccount(): Boolean = accountGeneration == NetWorkUtil.getAccountGeneration() &&
        accountMid == SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0)

    private fun confirmedOutcome(): FavoritePickerOutcome? = adapter?.outcome ?: restoredOutcome

    /** 只有至少一次成功写操作才回传结果。按最终所有夹的状态返回，不能按一次添加操作的旧标志返回。 */
    private fun updateResult(unconfirmed: Boolean = false) {
        val outcome = confirmedOutcome()
        if (!currentAccount() || (outcome == null && !unconfirmed)) {
            setResult(RESULT_CANCELED)
            return
        }
        val data = Intent().putExtra(EXTRA_AID, aid).putExtra(EXTRA_ACCOUNT_MID, accountMid)
            .putExtra(EXTRA_ACCOUNT_GENERATION, accountGeneration).putExtra(EXTRA_UNCONFIRMED, unconfirmed)
        if (outcome == null) setResult(RESULT_CANCELED, data)
        else {
            data.putExtra(EXTRA_INITIAL_FAVORITE, outcome.initiallyFavorite)
            setResult(if (outcome.favorite) RESULT_ADDED else RESULT_DELETED, data)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val outcome = confirmedOutcome()
        if (outcome != null && currentAccount()) {
            outState.putLong(EXTRA_AID, aid)
            outState.putLong(EXTRA_ACCOUNT_MID, accountMid)
            outState.putLong(EXTRA_ACCOUNT_GENERATION, accountGeneration)
            outState.putBoolean(EXTRA_INITIAL_FAVORITE, outcome.initiallyFavorite)
            outState.putBoolean(STATE_FINAL_FAVORITE, outcome.favorite)
        }
    }

    override fun finish() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            runOnUiThread { finish() }
            return
        }
        if (isFinishing || isDestroyed) return
        if (adapter?.adding == true && currentAccount()) {
            // 先等已发出的请求，不让返回键把尚未落到主线程的成功结果漏掉；弱网最长等 10 秒。
            if (!finishRequested) {
                finishRequested = true
                MsgUtil.showMsg(getString(R.string.uitext_videoinfofragment_009))
                finishHandler.postDelayed(finishDeadline, FINISH_WAIT_MS)
            }
            return
        }
        finishConfirmed(unconfirmed = false)
    }

    private fun finishConfirmed(unconfirmed: Boolean) {
        finishHandler.removeCallbacks(finishDeadline)
        finishRequested = false
        updateResult(unconfirmed)
        val outcome = confirmedOutcome().takeIf { currentAccount() }
        if (unconfirmed && currentAccount()) TerminalContext.getInstance().invalidateCachedVideo(aid, intent.getStringExtra("bvid"), accountGeneration)
        super.finish()
        if (unconfirmed) {
            // 已确认的操作仍回传；超时的这笔不能假装成功或失败，下一次进入选择页会重新读取服务端。
            MsgUtil.showMsg(getString(R.string.msg_favorite_operation_unconfirmed))
        } else if (outcome != null && SharedPreferencesUtil.getBoolean("fav_notice", true)) {
            val text = when {
                !outcome.initiallyFavorite && outcome.favorite -> UiText.of("添加成功")
                outcome.initiallyFavorite && !outcome.favorite -> UiText.of("删除成功")
                else -> UiText.of("更改成功")
            }
            MsgUtil.showMsg(text)
        }
    }

    override fun onDestroy() {
        finishHandler.removeCallbacks(finishDeadline)
        super.onDestroy()
    }

    private class Folders {
        val names = ArrayList<String>()
        val fids = ArrayList<Long>()
        val mediaIds = ArrayList<Long>()
        val chosen = ArrayList<Boolean>()
        val counts = ArrayList<Int>()
        val maxCounts = ArrayList<Int>()
    }

    companion object {
        internal const val RESULT_ADDED = 1
        internal const val RESULT_DELETED = -1
        internal const val EXTRA_AID = "aid"
        internal const val EXTRA_ACCOUNT_MID = "favorite_result_mid"
        internal const val EXTRA_ACCOUNT_GENERATION = "favorite_result_generation"
        internal const val EXTRA_INITIAL_FAVORITE = "favorite_result_initial"
        internal const val EXTRA_UNCONFIRMED = "favorite_result_unconfirmed"
        private const val STATE_FINAL_FAVORITE = "favorite_state_final"
        private const val FINISH_WAIT_MS = 10_000L

        private fun loadFolders(owner: WeakReference<AddFavoriteActivity>, aid: Long, generation: Long) {
            CenterThreadPool.run {
                try {
                    if (NetWorkUtil.getAccountGeneration() != generation) return@run
                    val folders = Folders()
                    FavoriteApi.getFavoriteState(aid, folders.names, folders.fids, folders.mediaIds, folders.chosen,
                        folders.counts, folders.maxCounts)
                    CenterThreadPool.runOnUiThread { owner.get()?.installFolders(folders, generation) }
                } catch (e: Exception) {
                    CenterThreadPool.runOnUiThread {
                        val activity = owner.get() ?: return@runOnUiThread
                        if (!activity.isFinishing && !activity.isDestroyed && activity.currentAccount()) activity.loadFail(e)
                    }
                }
            }
        }
    }
}

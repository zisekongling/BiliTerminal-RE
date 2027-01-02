package com.RobinNotBad.BiliClient.activity.user.info

import android.util.Log
import com.RobinNotBad.BiliClient.activity.base.RefreshListFragment

/**
 * 用户主页列表页签的共同入口。
 *
 * <p>1. 首屏请求必须等页签真正可见才发出，避免 ViewPager 预建五个页签时同秒并发触发风控。
 * 2. 失败提示只属于正在显示的页签；已经划走的页签即使请求失败，也不能在别的页面上弹错误。
 * 数据与重试状态不受影响：隐藏页仍会保留自己的失败空态，切回来后可下拉重试。
 */
abstract class UserProfileListFragment : RefreshListFragment() {

    private val initialLoadGate = ProfileLoadGate {
        isAdded && isResumed && view != null && userVisibleHint
    }

    /** 登记本页签的首屏加载；已经可见时立即执行，隐藏时等首次可见再执行。 */
    protected fun armInitialLoad(load: () -> Unit) {
        initialLoadGate.arm(load)
    }

    @Suppress("DEPRECATION")
    override fun setUserVisibleHint(isVisibleToUser: Boolean) {
        super.setUserVisibleHint(isVisibleToUser)
        if (isVisibleToUser) initialLoadGate.tryStart()
    }

    override fun onResume() {
        super.onResume()
        initialLoadGate.tryStart()
    }

    override fun onDestroyView() {
        initialLoadGate.cancel()
        super.onDestroyView()
    }

    override fun announceLoadFailure(error: Throwable?) {
        runOnUiThread {
            // ViewPagerFragmentAdapter 使用 BEHAVIOR_SET_USER_VISIBLE_HINT，后台页也可能是 RESUMED，
            // 所以必须同时看 userVisibleHint；响应抵达时用户可能已经划到别的页签。
            if (userVisibleHint && isResumed && view != null) {
                super.announceLoadFailure(error)
            } else if (error != null) {
                Log.w("UserProfile", "后台分页加载失败", error)
            } else {
                Log.w("UserProfile", "后台分页加载失败（无异常详情）")
            }
        }
    }
}

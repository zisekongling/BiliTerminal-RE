package com.RobinNotBad.BiliClient.activity.user.info

import android.util.Log
import com.RobinNotBad.BiliClient.activity.base.RefreshListFragment

/** 用户主页预建全部分页。预加载失败只应留在本页，不能在另一个已加载成功的页签弹错。 */
abstract class UserProfileListFragment : RefreshListFragment() {
    // ViewPagerFragmentAdapter 使用 BEHAVIOR_SET_USER_VISIBLE_HINT，后台页也可能是 RESUMED。
    @Suppress("DEPRECATION")
    final override fun announceLoadFailure(error: Throwable?) {
        runOnUiThread {
            // 响应抵达时用户可能已经切换页签，不能用发起请求时的可见性。
            if (userVisibleHint && isResumed) super.announceLoadFailure(error)
            else if (error != null) Log.w("UserProfile", "后台分页加载失败", error)
        }
    }
}

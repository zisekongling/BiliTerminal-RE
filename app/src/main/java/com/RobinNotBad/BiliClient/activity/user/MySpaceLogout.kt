package com.RobinNotBad.BiliClient.activity.user

import android.app.Activity
import android.content.Intent
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.settings.login.LoginActivity
import com.RobinNotBad.BiliClient.api.UserInfoApi
import com.RobinNotBad.BiliClient.util.AccountManager
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.TerminalDialog

/** 个人页和菜单快捷入口共用同一确认与退出流程。 */
internal fun Activity.confirmMySpaceLogout() {
    TerminalDialog.confirm(
        context = this,
        title = getString(R.string.uitext_myspaceactivity_004),
        message = getString(R.string.uitext_myspaceactivity_010),
        confirmText = getString(R.string.uitext_myspaceactivity_004),
        onConfirm = {
            // 旧实现是「丢进线程池请求服务端注销」后立刻清本地 Cookie，两者构成竞态：
            // exitLogin 在后台线程读 csrf 时本地可能已经清空 → csrf 读成空串 → 服务端会话（含 refresh_token）压根没被注销。
            // 所以这里把「请求服务端注销 → 清本地登录态」放进同一个后台任务，保证先后顺序。
            MsgUtil.showMsg(getString(R.string.uitext_myspaceactivity_003))
            CenterThreadPool.run {
                val serverLogoutOk = try {
                    UserInfoApi.exitLogin()
                } catch (e: Exception) {
                    false
                }
                // 不论服务端成功与否都要清本地登录态：否则网络故障会把用户永久卡在「已登录」状态里退不出去。
                // 服务端失败的情况靠下面的提示告知用户，不阻塞本地退出。
                //
                // 走统一入口而不是逐个 removeValue：原实现只删了 5 个键，既不升账号代际
                // （在飞的旧请求回来还能把 Cookie 写回去，退完登录又"自己登上了"），
                // 也不清按账号走的本地缓存（大会员状态、未读红点会串到下一个账号）。
                AccountManager.clearCurrentLogin()
                runOnUiThread {
                    // 服务端注销失败时明确提示：用户/排查者才知道服务端会话可能仍然有效
                    MsgUtil.showMsg(getString(if (serverLogoutOk) R.string.uitext_myspaceactivity_006 else R.string.uitext_myspaceactivity_007))
                    startActivity(Intent(this, LoginActivity::class.java))
                    finish()
                }
            }
        }
    ).show()
}

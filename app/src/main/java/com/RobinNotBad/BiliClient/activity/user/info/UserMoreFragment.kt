package com.RobinNotBad.BiliClient.activity.user.info

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.google.android.material.button.MaterialButton
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.api.UserInfoApi
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import com.RobinNotBad.BiliClient.util.OptionalFeatures
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.ShareSheet
import com.RobinNotBad.BiliClient.util.TerminalDialog
import com.RobinNotBad.BiliClient.util.UiText

/**
 * 用户信息页的最后一页「更多」（26.12.12 新增）。
 *
 * <h3>为什么单独一页</h3>
 * 用户主页原本四页（动态 / 视频 / 专栏 / 收藏夹）都是「看他发了什么」，而分享主页、拉黑
 * 这些是「对这个人做什么」。混进列表面板里只能在每个列表顶部再堆一排按钮，翻到最后一页
 * 集中成一个动作页，手指划到底就是「这一页只跟这个人有关」。
 *
 * <h3>三个动作的来路</h3>
 * - **分享主页链接**：`https://space.bilibili.com/<mid>` 是拼出来的，不需要接口；
 *   走 [ShareSheet] 面板（复制链接 / 其它 app 打开 / 系统分享），行为与视频页一致。
 * - **拉黑 / 解除拉黑**：`POST x/relation/modify`，`act=5` 拉黑、`act=6` 解除，
 *   码值与错误码见 bilibili-API 公开快照 `docs/user/relation.md`「操作用户关系」。
 *   当前状态由 `GET x/relation?fid=` 的 `attribute`（128 = 已拉黑）决定。
 *   拉黑会连带解除关注，所以必须先弹确认框（危险色）。
 * - **举报**：公开快照里没有「举报用户」接口，这一项由私有侧提供
 *   （[OptionalFeatures.userReportLabel] / [OptionalFeatures.userReport]）。
 *   公开构建拿不到文案，按钮保持 gone——与引入私有功能之前完全一致。
 *
 * <h3>自己的主页</h3>
 * 拉黑自己会被服务端拒（22001），所以看自己的主页时直接藏掉拉黑与举报，
 * 底部说明改成「这是你自己的主页」。
 */
class UserMoreFragment : Fragment() {

    private var mid: Long = 0L
    private val initialLoadGate = ProfileLoadGate {
        isAdded && isResumed && view != null && userVisibleHint
    }

    /** 目标用户昵称；取不到就是空串（分享文案回落到「一位 B 站用户」）。 */
    private var userName: String = ""

    /** 当前是否已拉黑。默认 false，拉关系属性回来后再定。 */
    private var blocked: Boolean = false

    /** 关系属性查到了没有：没查到（未登录 / 网络失败）时按钮文案仍按「拉黑」显示。 */
    private var relationLoaded: Boolean = false

    private var targetView: TextView? = null
    private var shareButton: MaterialButton? = null
    private var blockButton: MaterialButton? = null
    private var reportButton: MaterialButton? = null
    private var noteView: TextView? = null

    companion object {
        fun newInstance(mid: Long): UserMoreFragment {
            val fragment = UserMoreFragment()
            val args = Bundle()
            args.putLong("mid", mid)
            fragment.arguments = args
            return fragment
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mid = arguments?.getLong("mid") ?: 0L
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_user_more, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        targetView = view.findViewById(R.id.more_target)
        shareButton = view.findViewById(R.id.more_share)
        blockButton = view.findViewById(R.id.more_block)
        reportButton = view.findViewById(R.id.more_report)
        noteView = view.findViewById(R.id.more_note)

        targetView?.text = getString(R.string.user_more_target_unknown, mid)
        shareButton?.setOnClickListener { shareSpace() }
        blockButton?.setOnClickListener { onBlockClicked() }

        // 举报由私有侧提供文案；公开构建里这一项不显示
        val reportLabel = OptionalFeatures.userReportLabel(requireContext())
        if (reportLabel != null && !isSelf()) {
            reportButton?.text = reportLabel
            reportButton?.visibility = View.VISIBLE
            reportButton?.setOnClickListener {
                OptionalFeatures.userReport(requireContext(), mid)
            }
        }

        if (isSelf()) {
            blockButton?.visibility = View.GONE
            noteView?.text = getString(R.string.user_more_self)
        }

        // 主页五个页签会被 ViewPager 一并预建；「更多」最后才显示，不能开场就跟着打两个请求。
        initialLoadGate.arm { loadRelation() }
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

    /** 是不是在看自己的主页。 */
    private fun isSelf(): Boolean {
        val selfMid = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L)
        return mid > 0L && mid == selfMid
    }

    /**
     * 后台取昵称与关系属性。
     *
     * 两个都是轻量请求（card 只取 name、relation 只取 attribute）；未登录时 relation 必然失败，
     * 那就只显示「拉黑」，点下去再提示需要登录——不因为拿不到状态就把入口藏掉。
     */
    private fun loadRelation() {
        if (mid <= 0L) return
        val loggedIn = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L) > 0L
        CenterThreadPool.run {
            var attribute = -1
            // getUserName 内部已把请求异常吞成空串（api/UserInfoApi.java 的 getUserName），
            // 这里再包一层 try/catch 永远进不去；getRelationAttribute 会抛，下面单独包
            val name = UserInfoApi.getUserName(mid)
            if (loggedIn) {
                try {
                    attribute = UserInfoApi.getRelationAttribute(mid)
                } catch (e: Exception) {
                    Logu.w("用户更多", "取关系属性失败：" + e.message)
                }
            }
            CenterThreadPool.runOnUiThread {
                if (!isAdded) return@runOnUiThread
                userName = name
                relationLoaded = attribute >= 0
                blocked = UserInfoApi.isBlockedAttribute(attribute)
                refresh()
            }
        }
    }

    /** 把已有的状态刷到界面上（昵称、拉黑 / 解除拉黑）。 */
    private fun refresh() {
        val name = userName
        targetView?.text = if (name.isEmpty()) {
            getString(R.string.user_more_target_unknown, mid)
        } else {
            getString(R.string.user_more_target, name, mid)
        }
        if (isSelf()) return
        blockButton?.text = getString(
            if (blocked) R.string.user_more_unblock else R.string.user_more_block
        )
        // 状态没查到时不置灰：允许用户直接点，服务端会给出明确错误（22120 已在黑名单里等）
        if (!relationLoaded) blockButton?.alpha = 0.85f
    }

    /** 分享面板：主页链接是拼出来的，复制 / 外部打开 / 系统分享三选一。 */
    private fun shareSpace() {
        if (mid <= 0L) return
        val url = "https://space.bilibili.com/$mid"
        val text = if (userName.isEmpty()) {
            getString(R.string.user_more_share_text_unknown, url)
        } else {
            getString(R.string.user_more_share_text, userName, url)
        }
        ShareSheet.panel(requireContext())
            .copyLink(url)
            .openInOtherApp(url)
            .shareText(R.string.share_user_space, text, url)
            .show()
    }

    /** 关系操作在路上的闸（见 [applyBlock]）。 */
    private var blockBusy = false

    /** 点拉黑 / 解除：先确认（拉黑是危险操作），再发请求。 */
    private fun onBlockClicked() {
        if (mid <= 0L) return
        if (SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L) <= 0L) {
            MsgUtil.showMsg(getString(R.string.user_more_need_login))
            return
        }
        val target = !blocked
        TerminalDialog.confirm(
            requireContext(),
            title = getString(if (target) R.string.user_more_block else R.string.user_more_unblock),
            message = getString(
                if (target) R.string.user_more_block_confirm else R.string.user_more_unblock_confirm
            ),
            confirmText = getString(if (target) R.string.user_more_block else R.string.user_more_unblock),
            confirmIsDanger = target
        ) { applyBlock(target) }.show()
    }

    /** 调 `x/relation/modify`；成功才改本地状态，失败把错误码翻成人话。 */
    private fun applyBlock(target: Boolean) {
        // 连点闸：确认弹窗可以连着点两次，第二次会在第一条请求还没回来时又发一遍，
        // 两次结果谁后到谁生效，界面状态就与服务器对不上了。
        if (blockBusy) return
        blockBusy = true
        blockButton?.isEnabled = false
        CenterThreadPool.run {
            try {
                val code = UserInfoApi.relationModify(
                    mid,
                    UserInfoApi.actForBlock(target),
                    UserInfoApi.RELATION_RE_SRC_SPACE
                )
                CenterThreadPool.runOnUiThread {
                    blockBusy = false
                    if (!isAdded) return@runOnUiThread
                    blockButton?.isEnabled = true
                    if (code == 0) {
                        blocked = target
                        relationLoaded = true
                        refresh()
                        MsgUtil.showMsg(
                            getString(
                                if (target) R.string.user_more_blocked else R.string.user_more_unblocked
                            )
                        )
                    } else {
                        val reason = UserInfoApi.relationErrorMsg(code)
                        MsgUtil.showMsg(getString(R.string.user_more_block_failed, reason))
                    }
                }
            } catch (e: Exception) {
                Logu.w("用户更多", "关系操作失败：" + e.message)
                CenterThreadPool.runOnUiThread {
                    blockBusy = false
                    if (!isAdded) return@runOnUiThread
                    blockButton?.isEnabled = true
                    MsgUtil.showMsg(getString(R.string.user_more_failed_retry))
                }
            }
        }
    }
}

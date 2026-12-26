package com.RobinNotBad.BiliClient.activity.video.info

import android.os.Bundle
import android.util.Log
import android.view.View
import com.RobinNotBad.BiliClient.activity.base.RefreshListFragment
import com.RobinNotBad.BiliClient.adapter.video.VideoCardAdapter
import com.RobinNotBad.BiliClient.api.RecommendApi
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.recommend.BlockedKeywordStore
import com.RobinNotBad.BiliClient.util.recommend.RecommendFilter

class VideoRcmdFragment : RefreshListFragment() {

    private var aid: Long = 0

    companion object {
        @JvmStatic
        fun newInstance(aid: Long): VideoRcmdFragment {
            val fragment = VideoRcmdFragment()
            val args = Bundle()
            args.putLong("aid", aid)
            fragment.arguments = args
            return fragment
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (arguments != null) {
            aid = requireArguments().getLong("aid")
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        Log.e("debug-av号", aid.toString())

        CenterThreadPool.supplyAsyncWithLiveData { RecommendApi.getRelated(aid) }
            .observe(viewLifecycleOwner) { result ->
                result.onSuccess { videoList ->
                    // 推荐屏蔽词（反馈 #467）：相关推荐也按标题过滤，且在**建 adapter 之前**滤，
                    // 交给适配器的就是最终列表（适配器持有的是同一个列表引用，事后改它不会重排已上屏的行）。
                    // 全部被滤空时照样 setAdapter 空列表：页面显示列表自身的空态，而不是留一片没有适配器的白屏。
                    val visible = RecommendFilter.withoutKeywords(videoList, BlockedKeywordStore.list())
                    val adapter = VideoCardAdapter(requireContext(), visible, allowVideoBatch = true)
                    setAdapter(adapter)
                    setRefreshing(false)
                }.onFailure { loadFail(it) }
            }
    }
}
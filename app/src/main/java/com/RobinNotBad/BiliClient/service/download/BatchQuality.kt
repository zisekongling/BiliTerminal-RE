package com.RobinNotBad.BiliClient.service.download

import com.RobinNotBad.BiliClient.model.PlayerData

/** 入队前和服务重新取流时都核对实际流，不能只看可选清晰度列表。 */
internal object BatchQuality {
    fun matches(data: PlayerData, requested: Int): Boolean {
        val served = data.dashData?.getVideoStream(requested)?.id ?: data.servedMuxedQn
        return served == requested && !data.videoUrl.isNullOrBlank()
    }
}

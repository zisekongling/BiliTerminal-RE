package com.RobinNotBad.BiliClient.ui.crown

import com.RobinNotBad.BiliClient.api.DynamicApi
import com.RobinNotBad.BiliClient.model.Dynamic
import com.RobinNotBad.BiliClient.model.UserInfo
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/** 只替代动态数据来源。分页游标、末页判定、加载状态和列表更新由实际动态页维护。 */
@Implements(value = DynamicApi::class, isInAndroidSdk = false)
class OfflineCrownFeed {
    companion object {
        val offsets = CopyOnWriteArrayList<Long>()
        val loading = CountDownLatch(1)
        val nextPage = CountDownLatch(1)

        @JvmStatic @Implementation
        fun getRecentUpList(): List<DynamicApi.UpInfo> = emptyList()

        @JvmStatic @Implementation
        fun getDynamicList(list: MutableList<Dynamic>, offset: Long, mid: Long, type: String): Long {
            offsets.add(offset)
            if (offset != 0L) {
                loading.countDown()
                check(nextPage.await(10, TimeUnit.SECONDS))
            }
            repeat(5) { i ->
                list.add(Dynamic().apply {
                    dynamicId = offset + i + 1
                    this.type = "DYNAMIC_TYPE_WORD"
                    content = "离线动态 $dynamicId"
                    pubTime = "刚刚"
                    userInfo = UserInfo(dynamicId, "作者 $dynamicId", "", "", 0, 0, 1, false, "", 0, "", 0)
                    ensureDetailFields()
                })
            }
            return if (offset == 0L) 42L else -1L
        }
    }
}

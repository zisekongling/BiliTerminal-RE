package com.RobinNotBad.BiliClient.model

data class UpdateConfig(
    var versionCode: Int = 0,
    var versionName: String? = null,
    var description: String? = null,
    var downloadUrl: String? = null,
    var isForceUpdate: Boolean = false,
    /**
     * 增量补丁直链（26.11.30 起）；没有就是 null，直接走 [downloadUrl] 整包下载。
     *
     * **放在最后**是有意的：这个类还有按位置传参的老调用点（UpdateActivity 从 intent 里还原强制更新配置那两处），
     * 插在中间会让老调用悄悄把布尔值喂给新字段。
     */
    var patchUrl: String? = null
)
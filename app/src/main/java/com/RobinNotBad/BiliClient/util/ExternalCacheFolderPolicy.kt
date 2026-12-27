package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.LocalVideo
import com.RobinNotBad.BiliClient.model.VideoFolder

/**
 * 「将所有外部视频装入一个文件夹」的纯逻辑策略（无 Android 依赖，可 JVM 单测）。
 *
 * 虚拟文件夹不写入 `.folders_info.json`：关闭开关即无痕恢复原状，
 * 且保留每条外部视频原本的 [LocalVideo.externalFolder]，迁移到本应用时仍可还原原分组。
 */
object ExternalCacheFolderPolicy {

    /** 虚拟文件夹默认名称（对应 strings.xml 的 `cache_external_folder_name`）。 */
    const val DEFAULT_FOLDER_NAME = "外部视频"

    /**
     * 把外部条目归入单个虚拟文件夹（仅改内存列表，不碰磁盘）。
     *
     * @return 是否往 [folders] 末尾追加了虚拟文件夹（若原本已有同名夹则复用，不重复插入）
     */
    @JvmStatic
    @JvmOverloads
    fun applyGrouping(
        folders: MutableList<VideoFolder>,
        videos: List<LocalVideo>,
        folderName: String = DEFAULT_FOLDER_NAME
    ): Boolean {
        var externalCount = 0
        for (video in videos) {
            if (!video.externalRoot.isNullOrEmpty()) {
                video.folderName = folderName
                externalCount++
            }
        }
        if (externalCount == 0) return false
        if (folders.any { it.name == folderName }) return false
        folders.add(VideoFolder(folderName))
        return true
    }

    /** 该文件夹名是否是开启开关后生成的虚拟「外部视频」聚合夹。 */
    @JvmStatic
    @JvmOverloads
    fun isVirtualExternalFolder(
        name: String?,
        groupExternalEnabled: Boolean,
        realFolderNames: Set<String>,
        folderName: String = DEFAULT_FOLDER_NAME
    ): Boolean {
        if (!groupExternalEnabled || name.isNullOrEmpty() || name != folderName) return false
        return name !in realFolderNames
    }

    /** 过滤掉虚拟文件夹名，避免保存排序或批量拆散时把它写进 `.folders_info.json`。 */
    @JvmStatic
    fun filterPersistableNames(
        names: List<String>,
        realFolderNames: Set<String>
    ): List<String> = names.filter { it in realFolderNames }
}

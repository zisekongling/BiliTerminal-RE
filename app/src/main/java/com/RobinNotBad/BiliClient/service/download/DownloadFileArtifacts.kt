package com.RobinNotBad.BiliClient.service.download

import com.RobinNotBad.BiliClient.util.Logu
import java.io.File
import java.io.IOException

/** 下载产物、备份、残留与续传存档的文件操作；不决定任务状态。 */
internal object DownloadFileArtifacts {
    /**
     * 临时文件替换正式文件（备份→替换→恢复），返回是否成功。
     * 下载先写临时文件、全部成功后才替换，避免下载期间破坏旧视频；
     * 替换失败时恢复旧文件，保证重新下载（切换清晰度）不丢旧数据。
     *
     * 审计 M11-c：原来返回 void，替换失败只留一行日志，调用方照样
     * `notifyCompletion("下载成功")` 并删掉下载记录 —— 用户以为下好了，实际文件没换过去。
     *
     * @param keepBackup 替换成功后**保留** .bak（默认删掉）。DASH 的 video/audio 要成对替换，
     *                   video 先换、audio 换成功后才允许删 video 的备份；否则 audio 失败时无法
     *                   把 video 回滚到替换前 —— 见 [replaceDashPair]。
     */
    fun safeReplaceTemp(
        tmpFile: File,
        finalFile: File,
        keepBackup: Boolean = false,
        expectedAid: Long? = null,
        expectedCid: Long? = null
    ): Boolean {
        if ((expectedAid != null || expectedCid != null) &&
            (tmpFile.parentFile != finalFile.parentFile ||
                !DownloadPathResolver.owns(finalFile.parentFile, expectedAid ?: 0L, expectedCid ?: 0L))) {
            Logu.e("DownloadService", "替换拒绝：缓存目录归属不匹配 ${finalFile.parentFile?.name}")
            return false
        }
        if (!tmpFile.exists()) {
            Logu.e("DownloadService", "替换失败：临时文件不存在 ${tmpFile.name}")
            return false
        }
        val bakFile = File(finalFile.parentFile, finalFile.name + ".bak")
        var ok = false
        try {
            // 无旧文件，或旧文件成功备份到 .bak，才走正常替换
            if (!finalFile.exists() || finalFile.renameTo(bakFile)) {
                if (tmpFile.renameTo(finalFile)) {
                    if (!keepBackup && bakFile.exists()) bakFile.delete()
                    ok = true
                } else {
                    // 替换失败：恢复旧文件，保留临时文件供排查
                    if (bakFile.exists()) bakFile.renameTo(finalFile)
                    Logu.e("DownloadService", "替换文件失败：${finalFile.name}，已保留旧文件")
                }
            } else {
                // 视频还需等待音频发布，缺少可回滚备份时不能覆盖旧视频。
                if (keepBackup) return false
                ok = tmpFile.renameTo(finalFile)
                if (ok) tmpFile.delete()
                else Logu.e("DownloadService", "备份与覆盖均失败：${finalFile.name}")
            }
        } catch (e: Exception) {
            Logu.e("DownloadService", "替换文件异常：${finalFile.name} ${e.message}")
            if (bakFile.exists() && !finalFile.exists()) {
                try { bakFile.renameTo(finalFile) } catch (_: Exception) {}
            }
        }
        return ok
    }

    /**
     * DASH 的 video/audio 是一对配套文件，必须成对替换到**同一代**。
     *
     * 原来顺序调两次 safeReplaceTemp：video 换好、audio 失败时，磁盘上留下「新视频 + 旧音频」，
     * 播放器按旧音频时间轴播新视频，画面与声音对不上；用户看到的是"下载失败"，实际却已被污染。
     *
     * 做法：video 替换时保留旧成品备份 → audio 替换成功才删备份；audio 失败则把 video 从备份
     * 还原，整体判失败（两个临时文件都留着，下次重下不必从头来）。
     * 返回 false 时调用方直接结束本次下载，状态由 runDownloadSection 统一收敛。
     */
    fun replaceDashPair(
        videoTmp: File,
        videoFinal: File,
        audioTmp: File,
        audioFinal: File,
        expectedAid: Long? = null,
        expectedCid: Long? = null
    ): Boolean {
        if ((expectedAid != null || expectedCid != null) &&
            (videoFinal.parentFile != audioFinal.parentFile || audioTmp.parentFile != audioFinal.parentFile ||
                !DownloadPathResolver.owns(videoFinal.parentFile, expectedAid ?: 0L, expectedCid ?: 0L))) {
            Logu.e("DownloadService", "DASH 替换拒绝：缓存目录归属不匹配 ${videoFinal.parentFile?.name}")
            return false
        }
        if (!videoTmp.isFile || videoTmp.length() == 0L || !audioTmp.isFile || audioTmp.length() == 0L) {
            Logu.e("DownloadService", "DASH 替换失败：临时轨道缺失或为空")
            return false
        }
        val videoBak = File(videoFinal.parentFile, videoFinal.name + ".bak")
        // 先记住有没有旧成品：没有的话"回滚"就是删掉刚换上的新视频，回到下载前的状态
        val hadOldVideo = videoFinal.exists()
        if (!safeReplaceTemp(videoTmp, videoFinal, keepBackup = true,
                expectedAid = expectedAid, expectedCid = expectedCid)) return false
        if (safeReplaceTemp(audioTmp, audioFinal, expectedAid = expectedAid, expectedCid = expectedCid)) {
            if (videoBak.exists()) videoBak.delete()
            return true
        }
        // 音频替换失败：把视频回滚到替换前的旧成品，避免「新视频 + 旧音频」的混代
        if (hadOldVideo && videoBak.exists()) {
            // 先删掉刚换上的新视频再改名：renameTo 在目标已存在时并非所有实现都会覆盖，
            // 先删一次才能保证这一步是真正的"回滚"而不是又留一对混代文件
            videoFinal.delete()
            if (videoBak.renameTo(videoFinal)) {
                Logu.e("DownloadService", "DASH 音频替换失败，已把视频回滚到旧文件")
            } else {
                Logu.e("DownloadService", "DASH 音频替换失败，且视频回滚失败，旧视频保留在 ${videoBak.name}")
            }
        } else if (!hadOldVideo) {
            // 下载前本来没有视频（例如从「仅音频」改成 DASH）：删掉刚换上的新视频，
            // 回到下载前的状态，不留孤立的新视频配旧音频
            videoFinal.delete()
            Logu.e("DownloadService", "DASH 音频替换失败，已删除新视频回到下载前状态")
        } else {
            Logu.e("DownloadService", "DASH 音频替换失败，且视频回滚失败：${videoFinal.name}")
        }
        return false
    }

    /**
     * 收拾失败任务的目录，让它下次既能重新入队、又能接着下（反馈 #136 + #250/#252/#253）。
     *
     * 以前这里分两种结局：有成品就只清临时产物，一个成品都没有就整目录删掉。整目录删确实解决了
     * #136（`.DOWNLOADING` 还在，详情页于是永远弹「已在下载队列」），但连用户下了十几分钟的
     * `video_new.mp4` 一起删了——「下到 99% 断网就得从 0 开始」（#250）就是这么来的。
     *
     * 现在只动 [DownloadResiduePolicy] 算出来的那几样：
     * - 摘掉 `.DOWNLOADING`：详情页/多P页据此判定"正在下载"，摘掉就能重新入队（#136 不回退）；
     * - 删坏合并件 `video_merging.tmp`、删没有对应临时文件的孤儿 `*.resume`；
     * - 被打断的 `.bak`（替换正式文件时留下的备份）按"正式名缺失就改名回去、存在就删备份"处理，
     *   与 FileUtil.cleanDownloadTempFiles 的老规则一致。
     * 半成品、多段分片、封面、弹幕、字幕、元数据、成品，以及用户自己放进去的文件一律不动。
     */
    fun cleanFailedResidue(folder: File?) {
        if (folder == null || !folder.isDirectory) return
        val plan = DownloadResiduePolicy.cleanupPlan(folder.list()?.toList())
        if (plan.isNoop) return
        for (name in plan.restoreFromBackup) {
            val target = DownloadResiduePolicy.backupTargetName(name)
            try {
                if (File(folder, name).renameTo(File(folder, target)))
                    Logu.i("DownloadService", "失败任务 ${folder.name} 的成品备份已恢复：$target")
            } catch (e: Exception) {
                Logu.w("DownloadService", "恢复成品备份失败：$name ${e.message}")
            }
        }
        for (name in plan.deleteNames) {
            try {
                if (File(folder, name).delete())
                    Logu.d("DownloadService", "已清理失败任务的 $name（${folder.name}）")
            } catch (e: Exception) {
                Logu.w("DownloadService", "清理失败任务文件失败：$name ${e.message}")
            }
        }
    }

    fun resetFile(file: File): Boolean {
        return try {
            if (file.exists()) {
                file.delete() && file.createNewFile()
            } else {
                file.createNewFile()
            }
        } catch (e: IOException) {
            false
        }
    }

    /** 临时文件旁边的续传存档（`video_new.mp4` → `video_new.mp4.resume`）；目录不可用则 null。 */
    private fun resumeSidecar(file: File): File? {
        val parent = file.parentFile ?: return null
        return File(parent, DownloadPathSpec.resumeNameFor(file.name))
    }

    /** 读续传存档。没有、读坏、版本对不上都返回 null —— 语义就是"从头下"，不是错误。 */
    fun readResumeRecord(file: File): DownloadResumePolicy.Record? {
        val sidecar = resumeSidecar(file) ?: return null
        if (!sidecar.isFile) return null
        return try {
            DownloadResumePolicy.fromJson(sidecar.readText())
        } catch (e: Exception) {
            Logu.w("DownloadService", "续传存档读取失败（当作从头下载）：${sidecar.name} ${e.message}")
            null
        }
    }

    /** 写续传存档。写不进去只记日志：最坏退化成从头下载，不能因此让下载失败。 */
    fun writeResumeRecord(file: File, record: DownloadResumePolicy.Record) {
        val sidecar = resumeSidecar(file) ?: return
        try {
            sidecar.writeText(DownloadResumePolicy.toJson(record))
        } catch (e: Exception) {
            Logu.w("DownloadService", "续传存档写入失败：${sidecar.name} ${e.message}")
        }
    }

    /** 下载成功后清掉续传存档（临时文件马上会被替换成成品，存档留着只会误导下一次）。 */
    fun clearResumeRecord(file: File) {
        val sidecar = resumeSidecar(file) ?: return
        try {
            if (sidecar.exists() && !sidecar.delete())
                Logu.w("DownloadService", "续传存档删除失败：${sidecar.name}")
        } catch (e: Exception) {
            Logu.w("DownloadService", "续传存档删除失败：${sidecar.name} ${e.message}")
        }
    }
}

package com.RobinNotBad.BiliClient.util.patch

import android.content.Context
import com.RobinNotBad.BiliClient.util.Logu
import java.io.File

/**
 * 设备侧的增量更新：拿**已安装包的 APK**当基座，用补丁在本地重组出完整新包。
 *
 * 为什么基座是已安装包而不是某个下载缓存：用户手里的旧版 APK 早就没了（装完就清缓存、或根本没经过本应用下载），
 * 但 `/data/app/…/base.apk` 就是当初装进去的那份字节。补丁头里记着基座的整包 SHA-256，
 * 对不上（商店重签、系统改包、用户装的是共存版装了普通版补丁…）就**当场放弃**，
 * 由调用方静默退回整包下载——绝不拼一个来路不明的包交给安装器。
 *
 * 重组结果还会被 [ApkPatch] 与补丁头里的新包 SHA-256 比一遍；比对通过后再走原有的
 * `ApkVerifier`（包名 + 签名证书）与安装流程，那两道一道都不省。
 */
object DeltaUpdater {

    private const val TAG = "增量更新"

    /**
     * 已安装包的 APK 路径（`PackageManager.getApplicationInfo().sourceDir`）。
     *
     * 取不到（极少见，例如系统把包信息藏了）返回 null，调用方直接走整包。
     */
    fun installedApk(context: Context): File? = try {
        val info = context.packageManager.getApplicationInfo(context.packageName, 0)
        File(info.sourceDir).takeIf { it.isFile && it.length() > 0 }
    } catch (e: Exception) {
        Logu.w(TAG, "取已安装包路径失败：" + e.message)
        null
    }

    /**
     * 用补丁重组新包。
     *
     * @param patchFile 已下载的补丁
     * @param outFile   重组产物路径（会覆盖）
     * @return 重组并通过 SHA-256 校验的产物；补丁用不上或过程中出错都返回 null（不抛，调用方只管退回整包）
     */
    fun rebuild(context: Context, patchFile: File, outFile: File): File? {
        val oldApk = installedApk(context) ?: return null
        return try {
            val stats = ApkPatch.apply(oldApk, patchFile, outFile)
            Logu.i(
                TAG,
                "补丁应用完成：copy=" + stats.copySegments + " rebuild=" + stats.rebuildSegments +
                    " raw=" + stats.rawSegments + "，产出 " + stats.bytesWritten + " 字节，耗时 " +
                    stats.elapsedMs + " ms"
            )
            outFile
        } catch (e: Exception) {
            // 走到这里最常见的原因是「已安装包不是补丁基座」（商店重签、跨渠道装包），属于正常分支
            Logu.w(TAG, "补丁不可用，退回整包下载：" + e.message)
            outFile.delete()
            null
        }
    }
}

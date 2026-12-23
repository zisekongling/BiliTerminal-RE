package com.RobinNotBad.BiliClient.util

import android.os.Build
import android.os.Environment
import java.io.File

/**
 * 别的分支（分叉仓库）的缓存目录 —— 缓存页把它们当成额外的**只读**来源。
 *
 * ## 为什么按目录枚举，而不是按包名
 *
 * 分叉仓库改 applicationId 是常规操作（本仓库自己的共存版就是 `com.RobinNotBad.BiliClient.re`），
 * 名单里只要少一个名字，那台机器上就什么都扫不到。所以这里**不认识任何包名**：
 * `Android/media/<包名形式>` 与 `Android/data/<任意>` 下的目录作为候选，**是不是缓存目录由内容决定**
 * （注意：Kotlin 的块注释会嵌套，注释里写「斜杠加星号」会把后面全吞掉，所以这里一律写 <任意>）
 * （判据统一走 [CacheMediaPolicy]，与本地扫描同源，改判据不会两边打架）。
 *
 * 列 `Android/media`、`Android/data` 这两层不需要任何权限；子目录读不进去时
 * `listFiles()` 返回 null，直接跳过即可 —— 于是「有没有存储权限」不是要分情况写的分支，
 * 只是命中条数的差别。真要在别人的目录里读到东西，要么有「所有文件访问」
 * （设置 → 下载路径 → 授予存储权限），要么有 root。
 *
 * ## 为什么不做成用户维护的路径列表
 *
 * 用户拍板「只自动扫」。多一个路径列表就多一处会过期、要解释、要清理的状态，
 * 而候选目录本身每次进缓存页现算一遍只有几十次 `stat`，手表上也看不出耗时。
 */
object ExternalCacheRoots {

    /**
     * `Android/data/<包名>/` 下真正放缓存的常见层级。
     *
     * 本仓库自己的下载根挂在 `Android/media/<包名>`，但别的实现有把缓存放
     * `files/`、`files/video/`、`files/download/` 的；再往下的目录名没有共识，
     * 继续猜下去只会扫到一堆无关目录。
     */
    private val DATA_SUBDIRS = listOf("files", "files/video", "files/download")

    /**
     * `Android/media/<包名>/` 下可能再套一层的缓存子目录名。
     *
     * 本仓库自己的下载根就是 `Android/media/<包名>`（见 `FileUtil.getVideoDownloadPath`），
     * 一级子目录就是视频标题。但别的实现 / 旧版本会再套一层 `video/`、`download/`，
     * **那一层的子目录才是标题**。不展开的话，用户看到的就是一条标题叫「video」、没有封面的
     * 假条目，迁移过去也只是把整层容器搬过来（反馈 #321）。
     */
    private val MEDIA_SUBDIRS = listOf("video", "download", "files", "media", "movies")

    /**
     * 所有可能的「别人的缓存根」。
     *
     * @param exclude 本机的下载根：扫到自己等于把同一批视频列两遍（导过的内容还会重复），
     *        按**规范路径**比较，符号链接、`/sdcard` 与 `/storage/emulated/0` 的写法差异都不影响
     */
    @JvmStatic
    fun candidateRoots(exclude: File?): List<File> {
        val out = ArrayList<File>()
        val seen = HashSet<String>()
        val external = externalStorageDir() ?: return out
        if (exclude != null) seen.add(canonical(exclude))

        // Android/media/<包名>：本仓库自己的下载根就在这一层；再套了 video/ 之类的则钻进去
        val mediaContainer = File(external, "Android/media")
        val mediaChildren = mediaContainer.listFiles() ?: emptyArray()
        for (child in mediaChildren) {
            if (!child.isDirectory) continue
            // 限制继续枚举的范围，避免深入不相关目录。无法防护上一级 listFiles 本身的失败。
            if (!looksLikePackageDir(child.name)) continue
            val nested = containerSubDirs(child)
            if (nested.isEmpty()) {
                addRoot(child, seen, out)
            } else {
                for (sub in nested) addRoot(sub, seen, out)
            }
        }

        // Android/data/<包名>/files[...]：仅在有全盘访问权限（API < 30 或已授 MANAGE_EXTERNAL_STORAGE）时扫描，
        // 无权限的 Android 11+ 设备上百个包目录全不可读，枚举只会白白触发数百次 stat
        if (canAccessExternalAppData()) {
            val dataContainer = File(external, "Android/data")
            val dataChildren = dataContainer.listFiles() ?: emptyArray()
            for (pkgDir in dataChildren) {
                if (!pkgDir.isDirectory) continue
                for (sub in DATA_SUBDIRS) addRoot(File(pkgDir, sub), seen, out)
            }
        }
        return out
    }

    /**
     * 当前进程是否有权读取其他应用在 `Android/data/<pkg>` 下的目录。
     *
     * API < 30（或纯 JVM 测试环境 SDK_INT == 0）放行；API 30+ 必须有 MANAGE_EXTERNAL_STORAGE。
     */
    internal fun canAccessExternalAppData(): Boolean {
        if (Build.VERSION.SDK_INT < 30) return true
        return try {
            Environment.isExternalStorageManager()
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * `<包名>` 下是不是还套着一层容器目录（`video/`、`Video/`、`download/` 之类），返回该用哪个当根。
     *
     * **只有 `<包名>` 自己不像缓存根时才展开**：它下面直接有媒体文件，或者有
     * `.folders_info.json`（文件夹记录），都说明标题就长在它下面，直接用它。
     *
     * 匹配忽略大小写（如 Orbit 使用首字母大写的 `Video/`），避免在 Linux 大小写敏感文件系统上漏扫。
     * 先用 `list()` 拿纯文件名集合再做判断，避免每个包目录都产生一批 File 对象与额外 exists() stat。
     */
    internal fun containerSubDirs(pkgDir: File): List<File> {
        val childNames = pkgDir.list() ?: return emptyList()
        val nameSet = childNames.toHashSet()
        if (CacheMediaPolicy.pickMediaName(nameSet) != null) return emptyList()
        if (FOLDERS_FILE_NAME in nameSet) return emptyList()
        val byLower = HashMap<String, MutableList<String>>(childNames.size * 2)
        for (childName in childNames) {
            byLower.getOrPut(childName.lowercase(java.util.Locale.ROOT)) { ArrayList(1) }.add(childName)
        }
        val out = ArrayList<File>()
        for (targetLower in MEDIA_SUBDIRS) {
            val matchedNames = byLower[targetLower] ?: continue
            for (actualName in matchedNames) {
                val sub = File(pkgDir, actualName)
                if (sub.isDirectory) out.add(sub)
            }
        }
        return out
    }

    /** 与本机 `FolderManager` 的文件夹记录同名；这里只做存在性判断，不需要解析。 */
    private const val FOLDERS_FILE_NAME = ".folders_info.json"

    /** 仅按名称初筛，避免访问目录内容。不依赖已知客户端包名清单。 */
    internal fun looksLikePackageDir(name: String?): Boolean {
        if (name.isNullOrEmpty()) return false
        // 包名长度远小于此；超长的多半是文件系统里的异常条目
        if (name.length > 128) return false
        val first = name[0]
        if (first !in 'a'..'z' && first !in 'A'..'Z') return false
        if (name.indexOf('.') < 0) return false
        if (name.contains("..")) return false
        return name.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '.' || it == '_' }
    }

    private fun addRoot(dir: File, seen: MutableSet<String>, out: MutableList<File>) {
        if (!dir.isDirectory) return
        val path = canonical(dir)
        // 同一个目录可能被两条路找到（Android/data/<包名>/files 与 .../files/download 互为父子时不会，
        // 但符号链接会），去重后再交给扫描，免得同一条视频被列两遍
        if (!seen.add(path)) return
        out.add(dir)
    }

    private fun externalStorageDir(): File? = try {
        Environment.getExternalStorageDirectory()
    } catch (e: Exception) {
        null
    }

    private fun canonical(file: File): String = try {
        file.canonicalPath
    } catch (e: Exception) {
        file.absolutePath
    }
}

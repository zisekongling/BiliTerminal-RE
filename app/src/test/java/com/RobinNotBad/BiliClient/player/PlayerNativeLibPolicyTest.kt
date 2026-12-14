package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.player.PlayerNativeLibPolicy.FailureKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [PlayerNativeLibPolicy] 的纯判据（26.12.12）。
 *
 * 用例里的设备 ABI 与库目录清单都是照线上控台那些崩溃现场抄的：
 * 4.4 手表装出空库目录、改包只塞了 libgame.so、库在却打不开（#48）。
 */
class PlayerNativeLibPolicyTest {

    private val allLibs = PlayerNativeLibPolicy.NATIVE_LIB_FILES

    // ==================== 安装包条目 → 齐了三件套的 ABI ====================

    @Test
    fun apkLibAbis_只算三件套齐了的ABI() {
        val entries = listOf(
            "lib/arm64-v8a/libijkffmpeg.so",
            "lib/arm64-v8a/libijksdl.so",
            "lib/arm64-v8a/libijkplayer.so",
            "lib/arm64-v8a/libbrotli.so",
            // 只齐了一部分，不算
            "lib/armeabi-v7a/libijksdl.so",
            "lib/armeabi-v7a/libbrotli.so",
        )
        assertEquals(setOf("arm64-v8a"), PlayerNativeLibPolicy.apkLibAbis(entries))
    }

    @Test
    fun apkLibAbis_忽略非lib目录与非法条目() {
        val entries = listOf(
            "META-INF/com/android/build/gradle/app-metadata.properties",
            "assets/lib/x86/libijksdl.so",
            "lib/armeabi-v7a/libijkffmpeg.so",
            "lib/armeabi-v7a/libijksdl.so",
            "lib/armeabi-v7a/libijkplayer.so",
            "lib/armeabi-v7a/notes.txt",
        )
        assertEquals(setOf("armeabi-v7a"), PlayerNativeLibPolicy.apkLibAbis(entries))
    }

    @Test
    fun apkLibAbis_大小写不敏感() {
        val entries = listOf(
            "lib/ARM64-V8A/libIJKFFMPEG.SO",
            "lib/ARM64-V8A/LibIjkSdl.so",
            "lib/ARM64-V8A/libijkplayer.so",
        )
        assertEquals(setOf("arm64-v8a"), PlayerNativeLibPolicy.apkLibAbis(entries))
    }

    @Test
    fun apkLibAbis_空表与null返回空集() {
        assertTrue(PlayerNativeLibPolicy.apkLibAbis(null).isEmpty())
        assertTrue(PlayerNativeLibPolicy.apkLibAbis(emptyList()).isEmpty())
        assertTrue(PlayerNativeLibPolicy.apkLibAbis(listOf("lib/x86/classes.dex")).isEmpty())
    }

    // ==================== 自愈该解压哪套 ABI ====================

    @Test
    fun pickApkAbi_按设备ABI优先序挑() {
        // 64 位设备：包里有 arm64 就用 arm64
        assertEquals(
            "arm64-v8a",
            PlayerNativeLibPolicy.pickApkAbi(
                listOf("arm64-v8a", "armeabi-v7a"),
                setOf("arm64-v8a", "armeabi-v7a")
            )
        )
        // 只带 32 位库的包：退到 v7a
        assertEquals(
            "armeabi-v7a",
            PlayerNativeLibPolicy.pickApkAbi(
                listOf("arm64-v8a", "armeabi-v7a"),
                setOf("armeabi-v7a")
            )
        )
    }

    @Test
    fun pickApkAbi_跳过设备不支持与包里没有的ABI() {
        assertEquals(
            "x86",
            PlayerNativeLibPolicy.pickApkAbi(listOf("x86_64", "x86"), setOf("x86"))
        )
        // 包里有库，但设备不是那个架构
        assertNull(PlayerNativeLibPolicy.pickApkAbi(listOf("armeabi-v7a"), setOf("x86")))
        // 设备支持，但包里没有
        assertNull(PlayerNativeLibPolicy.pickApkAbi(listOf("arm64-v8a"), setOf("armeabi-v7a")))
    }

    @Test
    fun pickApkAbi_空表返回null() {
        assertNull(PlayerNativeLibPolicy.pickApkAbi(null, setOf("arm64-v8a")))
        assertNull(PlayerNativeLibPolicy.pickApkAbi(emptyList(), setOf("arm64-v8a")))
        assertNull(PlayerNativeLibPolicy.pickApkAbi(listOf("arm64-v8a"), null))
        assertNull(PlayerNativeLibPolicy.pickApkAbi(listOf("arm64-v8a"), emptySet()))
    }

    // ==================== 失败分类 ====================

    @Test
    fun classify_空库目录且包里没有本机库_判装错架构() {
        // 4.4 手表现场：libDir 存在可读可执行，但 list() 是空目录
        assertEquals(
            FailureKind.WRONG_ABI_PACKAGE,
            PlayerNativeLibPolicy.classify(allLibs, emptyList(), apkHasDeviceAbiLibs = false)
        )
        // 库目录压根不存在（list() 返回 null）
        assertEquals(
            FailureKind.WRONG_ABI_PACKAGE,
            PlayerNativeLibPolicy.classify(allLibs, null, apkHasDeviceAbiLibs = false)
        )
    }

    @Test
    fun classify_三件套全缺但目录里有自家其它库_仍判装错架构() {
        val entries = listOf("libbrotli.so", "libndkbitmap.so")
        assertEquals(
            FailureKind.WRONG_ABI_PACKAGE,
            PlayerNativeLibPolicy.classify(allLibs, entries, apkHasDeviceAbiLibs = false)
        )
    }

    @Test
    fun classify_目录里有第三方so_判包被改过() {
        assertEquals(
            FailureKind.PACKAGE_MODIFIED,
            PlayerNativeLibPolicy.classify(allLibs, listOf("libgame.so"), apkHasDeviceAbiLibs = false)
        )
    }

    @Test
    fun classify_只缺一部分_判安装损坏() {
        assertEquals(
            FailureKind.INSTALL_CORRUPT,
            PlayerNativeLibPolicy.classify(
                listOf("libijksdl.so"),
                listOf("libbrotli.so", "libijkffmpeg.so", "libijkplayer.so"),
                apkHasDeviceAbiLibs = false
            )
        )
    }

    @Test
    fun classify_库都在却打不开_判安装损坏() {
        val entries = PlayerNativeLibPolicy.OWN_LIB_FILES
        assertEquals(
            FailureKind.INSTALL_CORRUPT,
            PlayerNativeLibPolicy.classify(emptyList(), entries, apkHasDeviceAbiLibs = false)
        )
    }

    @Test
    fun classify_包里有本机库却仍失败_判安装损坏() {
        assertEquals(
            FailureKind.INSTALL_CORRUPT,
            PlayerNativeLibPolicy.classify(allLibs, emptyList(), apkHasDeviceAbiLibs = true)
        )
    }

    @Test
    fun classify_missingLibs传null等价于三个都缺() {
        assertEquals(
            PlayerNativeLibPolicy.classify(allLibs, null, false),
            PlayerNativeLibPolicy.classify(null, null, false)
        )
    }

    // ==================== 第三方 .so 判定 ====================

    @Test
    fun isForeignLib_只把不认识的自有之外的so算进来() {
        assertTrue(PlayerNativeLibPolicy.isForeignLib("libgame.so"))
        assertTrue(PlayerNativeLibPolicy.isForeignLib("libwechat.so"))
        // 自家的库（含非 ijk 的）不算
        assertFalse(PlayerNativeLibPolicy.isForeignLib("libbrotli.so"))
        assertFalse(PlayerNativeLibPolicy.isForeignLib("libndkbitmap.so"))
        assertFalse(PlayerNativeLibPolicy.isForeignLib("libijksdl.so"))
        // 非 .so 的残留文件不构成改包证据
        assertFalse(PlayerNativeLibPolicy.isForeignLib("notes.txt"))
        assertFalse(PlayerNativeLibPolicy.isForeignLib("libijksdl.so.tmp"))
        assertFalse(PlayerNativeLibPolicy.isForeignLib(null))
        assertFalse(PlayerNativeLibPolicy.isForeignLib("   "))
    }

    // ==================== 该劝用户装哪套包 ====================

    @Test
    fun recommendedAbi_按设备ABI优先序给建议() {
        assertEquals("arm64-v8a", PlayerNativeLibPolicy.recommendedAbi(listOf("arm64-v8a", "armeabi-v7a")))
        assertEquals("armeabi-v7a", PlayerNativeLibPolicy.recommendedAbi(listOf("armeabi-v7a", "armeabi")))
        assertEquals("x86", PlayerNativeLibPolicy.recommendedAbi(listOf("x86")))
    }

    @Test
    fun recommendedAbi_一个都覆盖不到时返回null() {
        assertNull(PlayerNativeLibPolicy.recommendedAbi(listOf("x86_64")))
        assertNull(PlayerNativeLibPolicy.recommendedAbi(listOf("mips", "mips64")))
        assertNull(PlayerNativeLibPolicy.recommendedAbi(null))
        assertNull(PlayerNativeLibPolicy.recommendedAbi(emptyList()))
    }

    @Test
    fun normalizeAbi_去空白并小写() {
        assertEquals("arm64-v8a", PlayerNativeLibPolicy.normalizeAbi(" ARM64-V8A "))
        assertNull(PlayerNativeLibPolicy.normalizeAbi("   "))
        assertNull(PlayerNativeLibPolicy.normalizeAbi(null))
        assertEquals("armeabi-v7a", PlayerNativeLibPolicy.canonicalAbi("ARMEABI-V7A"))
        assertNull(PlayerNativeLibPolicy.canonicalAbi("x86_64"))
    }
}

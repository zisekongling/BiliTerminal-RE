package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [SearchKeywordCleaner] 的单元测试。
 *
 * 重点是两条边界：**只切结尾的时间尾巴**（昵称自带「·」、或本身以「更新」结尾的名字不能被切），
 * 以及切完为空时返回空串（交给调用方走「还没输入内容」）。
 */
class SearchKeywordCleanerTest {

    @Test
    fun 普通热词原样返回() {
        assertEquals("明日方舟莫菲丝", SearchKeywordCleaner.clean("明日方舟莫菲丝"))
    }

    @Test
    fun 切掉小时后缀() {
        assertEquals("韭菜实验室", SearchKeywordCleaner.clean("韭菜实验室·16小时前更新"))
    }

    @Test
    fun 天数分钟秒都切() {
        assertEquals("镜野七罪", SearchKeywordCleaner.clean("镜野七罪·10天前更新"))
        assertEquals("镜野七罪", SearchKeywordCleaner.clean("镜野七罪·5分钟前更新"))
        assertEquals("镜野七罪", SearchKeywordCleaner.clean("镜野七罪·30秒前更新"))
        assertEquals("镜野七罪", SearchKeywordCleaner.clean("镜野七罪·30秒钟前更新"))
        assertEquals("镜野七罪", SearchKeywordCleaner.clean("镜野七罪·1周前更新"))
        assertEquals("镜野七罪", SearchKeywordCleaner.clean("镜野七罪·1星期前更新"))
        assertEquals("镜野七罪", SearchKeywordCleaner.clean("镜野七罪·3个月前更新"))
        assertEquals("镜野七罪", SearchKeywordCleaner.clean("镜野七罪·2年前更新"))
    }

    @Test
    fun 刚刚更新也切() {
        assertEquals("韭菜实验室", SearchKeywordCleaner.clean("韭菜实验室·刚刚更新"))
    }

    @Test
    fun 各种中点都能识别() {
        assertEquals("韭菜实验室", SearchKeywordCleaner.clean("韭菜实验室・16小时前更新"))
        assertEquals("韭菜实验室", SearchKeywordCleaner.clean("韭菜实验室•16小时前更新"))
        assertEquals("韭菜实验室", SearchKeywordCleaner.clean("韭菜实验室‧16小时前更新"))
        assertEquals("韭菜实验室", SearchKeywordCleaner.clean("韭菜实验室∙16小时前更新"))
    }

    @Test
    fun 数字与单位之间允许空格且去首尾空白() {
        assertEquals("韭菜实验室", SearchKeywordCleaner.clean("  韭菜实验室·3 天前更新  "))
    }

    @Test
    fun 昵称自带中点但无时间后缀时不动() {
        assertEquals("A·B", SearchKeywordCleaner.clean("A·B"))
        assertEquals("A·B·C", SearchKeywordCleaner.clean("A·B·C"))
    }

    @Test
    fun 以更新结尾但不是时间时不动() {
        assertEquals("番剧更新", SearchKeywordCleaner.clean("番剧更新"))
        assertEquals("某人·每周更新", SearchKeywordCleaner.clean("某人·每周更新"))
        assertEquals("某人·16小时前更新合集", SearchKeywordCleaner.clean("某人·16小时前更新合集"))
    }

    @Test
    fun 后缀不在结尾时不切() {
        assertEquals("A·16小时前更新 · B", SearchKeywordCleaner.clean("A·16小时前更新 · B"))
    }

    @Test
    fun 整串就是后缀时返回空串() {
        assertEquals("", SearchKeywordCleaner.clean("·16小时前更新"))
        assertEquals("", SearchKeywordCleaner.clean(" ·刚刚更新 "))
    }

    @Test
    fun 空与null() {
        assertEquals("", SearchKeywordCleaner.clean(""))
        assertEquals("", SearchKeywordCleaner.clean("   "))
        assertEquals("", SearchKeywordCleaner.clean(null))
    }

    @Test
    fun 全角数字和空格只在时间尾巴里清理() {
        assertEquals("Ａ·１２", SearchKeywordCleaner.clean("Ａ·１２　·　１6　小时前更新"))
        assertEquals("Ａ·３天前更新合集", SearchKeywordCleaner.clean("Ａ·３天前更新合集"))
    }

    @Test
    fun 兼容繁体时间提示() {
        for (suffix in listOf("３小時前", "2分鐘前", "1秒鐘前", "４週前", "2個月前", "剛剛")) {
            assertEquals("作者", SearchKeywordCleaner.clean("作者·${suffix}更新"))
        }
        assertEquals("", SearchKeywordCleaner.clean("·　剛剛更新"))
        assertEquals("作者·每週更新", SearchKeywordCleaner.clean("作者·每週更新"))
    }
}

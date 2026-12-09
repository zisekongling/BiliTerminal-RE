package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [BackExitPolicy] 纯逻辑单测（反馈 #502）。
 */
class BackExitPolicyTest {

    @Test
    fun backDisabledTakesPriorityOverEverything() {
        val d = BackExitPolicy.decide(
            backDisabled = true,
            isTaskRoot = true,
            doubleExitEnabled = true,
            exitToBackgroundEnabled = true,
            nowMs = 1000L,
            lastPressMs = 500L,
        )
        assertEquals(BackExitPolicy.Action.IGNORE, d.action)
        assertEquals(500L, d.nextLastPressMs)
    }

    @Test
    fun nonTaskRootAlwaysFallsBackToSuperBack() {
        val d = BackExitPolicy.decide(
            backDisabled = false,
            isTaskRoot = false,
            doubleExitEnabled = true,
            exitToBackgroundEnabled = true,
            nowMs = 1000L,
            lastPressMs = 500L,
        )
        assertEquals(BackExitPolicy.Action.SUPER_BACK, d.action)
        assertEquals(500L, d.nextLastPressMs)
    }

    @Test
    fun defaultFlagsExitDirectly() {
        val d = BackExitPolicy.decide(
            backDisabled = false,
            isTaskRoot = true,
            doubleExitEnabled = false,
            exitToBackgroundEnabled = false,
            nowMs = 1000L,
            lastPressMs = BackExitPolicy.NONE_PRESS_TIME,
        )
        assertEquals(BackExitPolicy.Action.SUPER_BACK, d.action)
        assertEquals(BackExitPolicy.NONE_PRESS_TIME, d.nextLastPressMs)
    }

    @Test
    fun doubleExitPromptsFirstThenExitsWithinWindow() {
        val first = BackExitPolicy.decide(
            backDisabled = false,
            isTaskRoot = true,
            doubleExitEnabled = true,
            exitToBackgroundEnabled = false,
            nowMs = 1000L,
            lastPressMs = BackExitPolicy.NONE_PRESS_TIME,
        )
        assertEquals(BackExitPolicy.Action.PROMPT_DOUBLE_EXIT, first.action)
        assertEquals(1000L, first.nextLastPressMs)

        // 边界：恰好 2000ms 内仍有效
        val second = BackExitPolicy.decide(
            backDisabled = false,
            isTaskRoot = true,
            doubleExitEnabled = true,
            exitToBackgroundEnabled = false,
            nowMs = 1000L + BackExitPolicy.DOUBLE_EXIT_WINDOW_MS,
            lastPressMs = first.nextLastPressMs,
        )
        assertEquals(BackExitPolicy.Action.SUPER_BACK, second.action)
        assertEquals(BackExitPolicy.NONE_PRESS_TIME, second.nextLastPressMs)
    }

    @Test
    fun doubleExitRePromptsAfterWindowExpiresOrClockRewinds() {
        val expired = BackExitPolicy.decide(
            backDisabled = false,
            isTaskRoot = true,
            doubleExitEnabled = true,
            exitToBackgroundEnabled = false,
            nowMs = 1000L + BackExitPolicy.DOUBLE_EXIT_WINDOW_MS + 1L,
            lastPressMs = 1000L,
        )
        assertEquals(BackExitPolicy.Action.PROMPT_DOUBLE_EXIT, expired.action)
        assertEquals(1000L + BackExitPolicy.DOUBLE_EXIT_WINDOW_MS + 1L, expired.nextLastPressMs)

        val rewound = BackExitPolicy.decide(
            backDisabled = false,
            isTaskRoot = true,
            doubleExitEnabled = true,
            exitToBackgroundEnabled = false,
            nowMs = 800L,
            lastPressMs = 1000L,
        )
        assertEquals(BackExitPolicy.Action.PROMPT_DOUBLE_EXIT, rewound.action)
        assertEquals(800L, rewound.nextLastPressMs)
    }

    @Test
    fun exitToBackgroundOnlyMovesToBackImmediately() {
        val d = BackExitPolicy.decide(
            backDisabled = false,
            isTaskRoot = true,
            doubleExitEnabled = false,
            exitToBackgroundEnabled = true,
            nowMs = 1000L,
            lastPressMs = BackExitPolicy.NONE_PRESS_TIME,
        )
        assertEquals(BackExitPolicy.Action.MOVE_TO_BACK, d.action)
        assertEquals(BackExitPolicy.NONE_PRESS_TIME, d.nextLastPressMs)
    }

    @Test
    fun bothEnabledPromptsFirstThenMovesToBackAndResetsTimestamp() {
        val first = BackExitPolicy.decide(
            backDisabled = false,
            isTaskRoot = true,
            doubleExitEnabled = true,
            exitToBackgroundEnabled = true,
            nowMs = 5000L,
            lastPressMs = BackExitPolicy.NONE_PRESS_TIME,
        )
        assertEquals(BackExitPolicy.Action.PROMPT_DOUBLE_EXIT, first.action)
        assertEquals(5000L, first.nextLastPressMs)

        val second = BackExitPolicy.decide(
            backDisabled = false,
            isTaskRoot = true,
            doubleExitEnabled = true,
            exitToBackgroundEnabled = true,
            nowMs = 6200L,
            lastPressMs = first.nextLastPressMs,
        )
        assertEquals(BackExitPolicy.Action.MOVE_TO_BACK, second.action)
        assertEquals(BackExitPolicy.NONE_PRESS_TIME, second.nextLastPressMs)

        // 切回前台后再次按返回，因为时间戳已清零，仍应先提示
        val third = BackExitPolicy.decide(
            backDisabled = false,
            isTaskRoot = true,
            doubleExitEnabled = true,
            exitToBackgroundEnabled = true,
            nowMs = 6500L,
            lastPressMs = second.nextLastPressMs,
        )
        assertEquals(BackExitPolicy.Action.PROMPT_DOUBLE_EXIT, third.action)
        assertEquals(6500L, third.nextLastPressMs)
    }

    @Test
    fun duplicateLauncherGuardMatchesOnlyNonRootLauncherMainIntent() {
        assertTrue(
            BackExitPolicy.shouldFinishDuplicateLauncher(
                isTaskRoot = false,
                action = BackExitPolicy.ACTION_MAIN,
                isLauncherCategory = true,
            )
        )
        assertFalse(
            BackExitPolicy.shouldFinishDuplicateLauncher(
                isTaskRoot = true,
                action = BackExitPolicy.ACTION_MAIN,
                isLauncherCategory = true,
            )
        )
        assertFalse(
            BackExitPolicy.shouldFinishDuplicateLauncher(
                isTaskRoot = false,
                action = "android.intent.action.VIEW",
                isLauncherCategory = true,
            )
        )
        assertFalse(
            BackExitPolicy.shouldFinishDuplicateLauncher(
                isTaskRoot = false,
                action = BackExitPolicy.ACTION_MAIN,
                isLauncherCategory = false,
            )
        )
    }
}

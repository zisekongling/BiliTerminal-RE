package com.RobinNotBad.BiliClient.activity.player

import com.RobinNotBad.BiliClient.model.InteractionVideoData
import com.RobinNotBad.BiliClient.model.InteractionVideoData.InteractionHiddenVar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerInteractionExpressionsTest {
    private val score = InteractionHiddenVar().apply {
        id = "legacy"
        idV2 = "score"
        value = 4
    }
    private var data: InteractionVideoData? = InteractionVideoData().apply {
        hiddenVars = listOf(score)
    }
    private val expressions = PlayerInteractionExpressions { data }

    @Test fun aliasesAndOrderedAssignmentsUseTheCurrentValue() {
        assertTrue(expressions.evaluateCondition("legacy >= 4"))
        assertFalse(expressions.evaluateCondition("score > 4"))
        expressions.executeNativeAction("legacy = score + 3; score = legacy - 2")
        assertEquals(5L, score.value)
        assertTrue(expressions.evaluateCondition("score == 5"))
    }

    @Test fun absentModelLeavesConditionsPermissiveAndActionsInert() {
        data = null
        assertTrue(expressions.evaluateCondition("score > 100"))
        expressions.executeNativeAction("score = 100")
        assertEquals(4L, score.value)
    }
}

package com.RobinNotBad.BiliClient.activity.message

import org.junit.Assert.*
import org.junit.Test

class PrivateDeliveryGateTest {
    @Test fun recreatedEditorCannotSubmitAnotherRequestForSamePairUntilCompletion() {
        val gate = PrivateDeliveryGate()
        assertTrue(gate.begin(1, 2)); assertFalse(gate.begin(1, 2))
        gate.end(1, 2); assertTrue(gate.begin(1, 2))
    }
    @Test fun independentAccountsAndConversationsDoNotBlockOneAnother() {
        val gate = PrivateDeliveryGate()
        assertTrue(gate.begin(1, 2)); assertTrue(gate.begin(1, 3)); assertTrue(gate.begin(4, 2))
        gate.end(1, 3); assertFalse(gate.begin(1, 2))
    }
}

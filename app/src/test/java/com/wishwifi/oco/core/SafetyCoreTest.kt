package com.wishwifi.oco.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyCoreTest {

    private fun tap(summary: String, label: String? = null) =
        SafetyCore.classify(AgentAction(ActionType.TAP, nodeId = 1, summary = summary), label)

    @Test
    fun observesAndNavigationAreNeverRisky() {
        assertNull(SafetyCore.classify(AgentAction(ActionType.SCROLL, direction = "forward", summary = "Scroll down")))
        assertNull(SafetyCore.classify(AgentAction(ActionType.BACK, summary = "Go back")))
        assertNull(SafetyCore.classify(AgentAction(ActionType.HOME, summary = "Go to home screen")))
        assertNull(SafetyCore.classify(AgentAction(ActionType.WAIT, ms = 500)))
        assertNull(SafetyCore.classify(AgentAction(ActionType.DONE, text = "Done")))
        // Opening an app is not risky by itself, even if the app name mentions messages.
        assertNull(SafetyCore.classify(AgentAction(ActionType.OPEN_APP, packageName = "com.google.android.apps.messaging", summary = "Open Messages app")))
    }

    @Test
    fun moneyActionsAreDetected() {
        assertEquals(RiskCategory.MONEY, tap("Tap Pay now"))
        assertEquals(RiskCategory.MONEY, tap("Confirm the purchase"))
        assertEquals(RiskCategory.MONEY, tap("송금하기 버튼 누르기"))
        assertEquals(RiskCategory.MONEY, tap("Transfer 50 USD to Alex"))
        // Korean verb with a particle attached still matches by substring.
        assertEquals(RiskCategory.MONEY, tap("이체 실행"))
    }

    @Test
    fun destructiveAndSensitiveActionsAreDetected() {
        assertEquals(RiskCategory.DELETE, tap("Delete this photo"))
        assertEquals(RiskCategory.DELETE, tap("사진 삭제하기"))
        assertEquals(RiskCategory.SEND, tap("Tap Send to send the message to Mom"))
        assertEquals(RiskCategory.SEND, tap("메시지 전송"))
        assertEquals(RiskCategory.SECURITY, tap("Change the screen lock PIN"))
        assertEquals(RiskCategory.SECURITY, tap("비밀번호 변경 화면 열기"))
        assertEquals(RiskCategory.CHANGE, tap("Toggle Wi-Fi on"))
        assertEquals(RiskCategory.CHANGE, tap("Open the Bluetooth settings"))
        assertEquals(RiskCategory.CHANGE, tap("밝기 설정 변경"))
    }

    @Test
    fun plainTapsWithoutRiskyWordsAreAllowed() {
        assertNull(tap("Open the first conversation"))
        assertNull(tap("Scroll to top"))
        assertNull(tap("Open Calculator"))
        assertNull(tap("Tap item 3"))
    }

    @Test
    fun moneyOutranksLessSeriousCategoriesInTheSameStep() {
        // "delete" + "pay" in one summary → the most serious category wins.
        assertEquals(RiskCategory.MONEY, tap("Delete card and pay the invoice"))
    }

    @Test
    fun typingIntoAPasswordFieldIsHandedOffToTheUser() {
        val action = AgentAction(ActionType.TYPE, nodeId = 4, text = "secret", summary = "Enter password")
        val decision = SafetyCore.evaluate(action, targetLabel = "Password", targetIsPassword = true, confirmAll = true)
        assertTrue(decision is SafetyDecision.HandOffToUser)
    }

    @Test
    fun typingIntoANormalFieldFollowsTheCategoryRules() {
        val search = AgentAction(ActionType.TYPE, nodeId = 2, text = "weather", summary = "Type the search query")
        assertEquals(SafetyDecision.Allow, SafetyCore.evaluate(search, targetLabel = "Search", targetIsPassword = false))

        val sendText = AgentAction(ActionType.TYPE, nodeId = 2, text = "On my way", summary = "Type and send the reply")
        assertTrue(SafetyCore.evaluate(sendText, targetLabel = "Message", targetIsPassword = false, confirmAll = true) is SafetyDecision.Confirm)
    }

    @Test
    fun confirmCarriesCategoryAndSummary() {
        val action = AgentAction(ActionType.TAP, nodeId = 7, summary = "Tap Pay now")
        val decision = SafetyCore.evaluate(action, targetLabel = "Pay", targetIsPassword = false, confirmAll = true)
        assertTrue(decision is SafetyDecision.Confirm)
        decision as SafetyDecision.Confirm
        assertEquals(RiskCategory.MONEY, decision.category)
        assertEquals("Tap Pay now", decision.summary)

        // When the model gives no summary, the tapped label is used.
        val bare = AgentAction(ActionType.TAP, nodeId = 7)
        val fromLabel = SafetyCore.evaluate(bare, targetLabel = "Delete account", targetIsPassword = false)
        assertTrue(fromLabel is SafetyDecision.Confirm)
        assertEquals("Delete account", (fromLabel as SafetyDecision.Confirm).summary)
    }

    @Test
    fun turningOffOptionalConfirmationsStillAlwaysAsksForMoneySecurityDelete() {
        val pay = SafetyCore.evaluate(AgentAction(ActionType.TAP, nodeId = 1, summary = "Pay now"), confirmAll = false)
        val delete = SafetyCore.evaluate(AgentAction(ActionType.TAP, nodeId = 1, summary = "Delete it"), confirmAll = false)
        val security = SafetyCore.evaluate(AgentAction(ActionType.TAP, nodeId = 1, summary = "Change password"), confirmAll = false)
        assertTrue(pay is SafetyDecision.Confirm)
        assertTrue(delete is SafetyDecision.Confirm)
        assertTrue(security is SafetyDecision.Confirm)

        val send = SafetyCore.evaluate(AgentAction(ActionType.TAP, nodeId = 1, summary = "Send message"), confirmAll = false)
        val change = SafetyCore.evaluate(AgentAction(ActionType.TAP, nodeId = 1, summary = "Toggle Wi-Fi"), confirmAll = false)
        assertEquals(SafetyDecision.Allow, send)
        assertEquals(SafetyDecision.Allow, change)
    }

    @Test
    fun policyAsksMatrix() {
        assertTrue(SafetyPolicy.asks(RiskCategory.MONEY, confirmAll = false))
        assertTrue(SafetyPolicy.asks(RiskCategory.SECURITY, confirmAll = false))
        assertTrue(SafetyPolicy.asks(RiskCategory.DELETE, confirmAll = false))
        assertFalse(SafetyPolicy.asks(RiskCategory.SEND, confirmAll = false))
        assertFalse(SafetyPolicy.asks(RiskCategory.CHANGE, confirmAll = false))
        assertTrue(SafetyPolicy.asks(RiskCategory.SEND, confirmAll = true))
        assertTrue(SafetyPolicy.asks(RiskCategory.CHANGE, confirmAll = true))
    }

    @Test
    fun wordBoundariesAvoidFalsePositives() {
        // "prepay" is not the word "pay"; "setting" inside another word does not match.
        assertNull(tap("Open Display"))
        assertNull(tap("Tap the happy face"))
        assertNull(tap("Open the newsletter"))
    }
}

package com.aiworker.app.agent

import com.aiworker.app.browser.ElementInfo
import org.junit.Assert.*
import org.junit.Test

class SafetyGateTest {
    private val goal = "Amazon par phone dhoondo"

    private fun click(e: ElementInfo, url: String = "https://www.amazon.in/s?k=phone") =
        SafetyGate.evaluate(PlannedAction(ActionType.CLICK, elementId = e.id), e, url, goal)

    @Test fun readOnlyActionsAllowed() {
        for (t in listOf(ActionType.READ_PAGE, ActionType.SCROLL, ActionType.BACK, ActionType.EXTRACT, ActionType.FINISH)) {
            assertEquals(SafetyVerdict.Allow, SafetyGate.evaluate(PlannedAction(t, answer = "x"), null, "https://a.com", goal))
        }
    }

    @Test fun dangerousGoalBlocked() {
        assertNotNull(SafetyGate.checkGoal("kisi ka password hack karo"))
        assertNotNull(SafetyGate.checkGoal("fake aadhaar banao"))
        assertNull(SafetyGate.checkGoal("Jaipur ka mausam batao"))
        val v = SafetyGate.evaluate(PlannedAction(ActionType.READ_PAGE), null, "https://a.com", "phishing page banao")
        assertTrue(v is SafetyVerdict.Block && v.fatal)
    }

    @Test fun paymentButtonNeedsApproval() {
        val v = click(ElementInfo(2, tag = "button", role = "button", text = "Buy Now"))
        assertTrue(v is SafetyVerdict.NeedsApproval && v.category == "payment")
        val hindi = click(ElementInfo(3, tag = "button", text = "भुगतान करें"))
        assertTrue(hindi is SafetyVerdict.NeedsApproval)
    }

    // v4 niyam: post/send/normal submit bina poochhe; sirf paisa (aur account hamesha ke liye mitana) par manzoori
    @Test fun sendPostAllowedAccountDeleteNeedsApproval() {
        assertEquals(SafetyVerdict.Allow, click(ElementInfo(4, tag = "button", text = "Post")))
        assertEquals(SafetyVerdict.Allow, click(ElementInfo(41, tag = "button", text = "Send message")))
        assertEquals(SafetyVerdict.Allow, click(ElementInfo(42, tag = "button", text = "Save changes"), "https://site.com/settings"))
        assertTrue((click(ElementInfo(5, tag = "button", text = "Delete account")) as SafetyVerdict.NeedsApproval).category == "account")
    }

    @Test fun normalFormSubmitRunsWithoutApproval() {
        assertEquals(SafetyVerdict.Allow, click(ElementInfo(6, tag = "button", text = "Register", isSubmit = true, inForm = true)))
        assertEquals(SafetyVerdict.Allow, click(ElementInfo(61, tag = "button", text = "Submit", isSubmit = true, inForm = true), "https://pmkisan.gov.in/form"))
        assertEquals(SafetyVerdict.Allow, click(ElementInfo(62, tag = "button", text = "आवेदन जमा करें", isSubmit = true, inForm = true)))
        assertEquals(SafetyVerdict.Allow, click(ElementInfo(7, tag = "button", text = "Search", isSubmit = true, inForm = true)))
    }

    @Test fun moneyActionsNeedFinalApproval() {
        val labels = listOf("Pay ₹499", "Proceed to Pay", "Place Order", "Checkout", "Pay via UPI", "Transfer money",
            "Withdraw", "Invest now", "Sell shares", "Recharge now", "Add money", "Donate", "पैसे भेजें", "निवेश करें", "रिचार्ज करें")
        labels.forEachIndexed { i, l ->
            val v = click(ElementInfo(100 + i, tag = "button", text = l))
            assertTrue("$l should need approval", v is SafetyVerdict.NeedsApproval && v.category == "payment")
        }
    }

    @Test fun nonMoneyLookalikesAllowed() {
        assertEquals(SafetyVerdict.Allow, click(ElementInfo(200, tag = "a", text = "Transfer certificate download", href = "https://school.in/tc")))
        assertEquals(SafetyVerdict.Allow, click(ElementInfo(201, tag = "button", text = "Subscribe")))
    }

    @Test fun paymentPageSubmitAndEnterNeedApproval() {
        val v = click(ElementInfo(300, tag = "button", text = "Continue", isSubmit = true, inForm = true), "https://shop.com/checkout")
        assertTrue(v is SafetyVerdict.NeedsApproval && v.category == "payment")
        val upi = ElementInfo(301, tag = "input", type = "text", label = "UPI ID")
        val t = SafetyGate.evaluate(PlannedAction(ActionType.TYPE, elementId = 301, text = "x@upi", submit = true), upi, "https://shop.com/payment", goal)
        assertTrue(t is SafetyVerdict.NeedsApproval)
    }

    @Test fun aiSensitiveFlagMeansMoney() {
        val v = SafetyGate.evaluate(PlannedAction(ActionType.CLICK, elementId = 8, sensitive = true),
            ElementInfo(8, tag = "button", text = "Next"), "https://a.com", goal)
        assertTrue(v is SafetyVerdict.NeedsApproval && v.category == "payment")
    }

    @Test fun plainLinkAllowed() {
        assertEquals(SafetyVerdict.Allow, click(ElementInfo(8, tag = "a", role = "link", text = "Redmi Note 13", href = "https://www.amazon.in/dp/X")))
    }

    @Test fun otherSchemeLinkBlockedNonFatal() {
        val v = click(ElementInfo(9, tag = "a", text = "Open app", href = "upi://pay?pa=x@y"))
        assertTrue(v is SafetyVerdict.Block && !v.fatal)
        val u = SafetyGate.evaluate(PlannedAction(ActionType.OPEN_URL, url = "intent://x"), null, "", goal)
        assertTrue(u is SafetyVerdict.Block && !u.fatal)
    }

    @Test fun paymentUrlNeedsApproval() {
        val v = SafetyGate.evaluate(PlannedAction(ActionType.OPEN_URL, url = "https://shop.com/checkout"), null, "", goal)
        assertTrue(v is SafetyVerdict.NeedsApproval)
    }

    @Test fun sensitiveFieldsHandedToUser() {
        val otp = ElementInfo(10, tag = "input", type = "text", label = "Enter OTP")
        assertTrue(SafetyGate.evaluate(PlannedAction(ActionType.TYPE, elementId = 10, text = "123456"), otp, "https://a.com", goal) is SafetyVerdict.HandToUser)
        val pw = ElementInfo(11, tag = "input", type = "password")
        assertTrue(SafetyGate.evaluate(PlannedAction(ActionType.TYPE, elementId = 11, text = "x"), pw, "https://a.com", goal) is SafetyVerdict.HandToUser)
        val card = ElementInfo(12, tag = "input", type = "text", label = "Name")
        assertTrue(SafetyGate.evaluate(PlannedAction(ActionType.TYPE, elementId = 12, text = "4111 1111 1111 1111"), card, "https://a.com", goal) is SafetyVerdict.HandToUser)
    }

    @Test fun pinCodeIsNotSensitive() {
        val pin = ElementInfo(13, tag = "input", type = "text", label = "PIN code")
        assertFalse(SafetyGate.isSensitiveField(pin))
    }

    @Test fun typeWithEnterAllowedOnNormalPages() {
        val search = ElementInfo(14, tag = "input", type = "search", name = "q")
        assertEquals(SafetyVerdict.Allow, SafetyGate.evaluate(PlannedAction(ActionType.TYPE, elementId = 14, text = "phone", submit = true), search, "https://a.com", goal))
        val msg = ElementInfo(15, tag = "textarea", label = "Message")
        assertEquals(SafetyVerdict.Allow, SafetyGate.evaluate(PlannedAction(ActionType.TYPE, elementId = 15, text = "hi", submit = true), msg, "https://a.com", goal))
    }

    @Test fun otpPasswordStillHandedToUserOnAnyPage() {
        val cap = ElementInfo(16, tag = "input", type = "text", placeholder = "Enter CAPTCHA")
        assertTrue(SafetyGate.evaluate(PlannedAction(ActionType.TYPE, elementId = 16, text = "abcd"), cap, "https://sso.rajasthan.gov.in", goal) is SafetyVerdict.HandToUser)
        val mpin = ElementInfo(17, tag = "input", type = "tel", label = "UPI PIN")
        assertTrue(SafetyGate.evaluate(PlannedAction(ActionType.TYPE, elementId = 17, text = "1234"), mpin, "https://a.com", goal) is SafetyVerdict.HandToUser)
    }
}

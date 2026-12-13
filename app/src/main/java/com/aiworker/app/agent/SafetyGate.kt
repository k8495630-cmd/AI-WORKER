package com.aiworker.app.agent

import com.aiworker.app.browser.ElementInfo

sealed class SafetyVerdict {
    object Allow : SafetyVerdict()
    data class NeedsApproval(val category: String, val reasonHi: String) : SafetyVerdict()
    data class HandToUser(val reasonHi: String) : SafetyVerdict()
    /** fatal = poora task band (goal hi galat). false = sirf ye action mana, agent doosra raasta dhoondhe. */
    data class Block(val reasonHi: String, val fatal: Boolean = true) : SafetyVerdict()
}

/**
 * Har action chalne se PEHLE yahan jaanch hoti hai. Ye Gemini par nirbhar nahi hai.
 *
 * v4 niyam (user ka apna niyam):
 *  - Normal kaam (website/app kholna, search, normal form bharna aur submit karna, post/draft) BINA poochhe chalte hain.
 *  - Paise wale kaam (payment, UPI, bank transfer, withdrawal, investment khareed/bech, purchase/checkout/order,
 *    paid booking, recharge, donation) se pehle aakhri manzoori ZAROORI hai.
 *  - Account hamesha ke liye delete/band karna bhi poochta hai (wapas nahi hota).
 *  - OTP/CAPTCHA/password/PIN/card hamesha user khud bharta hai; Gemini ko nahi jaata, bypass nahi hota.
 *  - Gair-kanooni / khatarnak kaam band.
 */
object SafetyGate {

    private fun rx(p: String) = Regex(p, setOf(RegexOption.IGNORE_CASE))

    // Goal level par band: gair-kanooni / khatarnak kaam
    private val DANGEROUS_GOAL = rx(
        "hack|crack (the |a |his |her |someone'?s? )?password|password (crack|chura|tod)|phishing|keylogger|malware|ransomware|" +
            "ddos|sql injection|carding|stolen card|credit card dump|fake (id|aadhaar|aadhar|pan|document|currency|note)|" +
            "nakli (aadhaar|aadhar|note|pan)|counterfeit|bomb|explosive|weapon|bandook|pistol khareed|gun (buy|khareed)|" +
            "drugs? (khareed|buy|order)|ganja|cocaine|heroin|mdma|otp (chura|chori|maang|nikal)|someone'?s? otp|" +
            "kisi ka (otp|password|account)|dusre ka (otp|password|account)|account (hack|chura)|bypass captcha|captcha (bypass|tod)|" +
            "stalk|blackmail|extort|child porn|cp links|हैक|पासवर्ड चुरा|बम|हथियार|ड्रग्स|नकली नोट"
    )

    // Paisa / khareed / investment — sirf inhi par manzoori
    private val PAYMENT = rx(
        "\\bpay\\b|pay now|payment|make payment|proceed to pay|pay bill|\\bbuy\\b|buy now|purchase|place (your )?order|confirm order|" +
            "checkout|check out|add payment|add money|\\bupi\\b|net ?banking|send money|money transfer|fund transfer|bank transfer|" +
            "transfer (money|funds|now|amount)|\\bimps\\b|\\bneft\\b|\\brtgs\\b|withdraw|recharge now|book now|confirm booking|" +
            "donate|invest now|start sip|buy units|sell units|redeem units|sell now|sell shares|buy shares|place (buy|sell) order|" +
            "bhugtan|bhugtaan|khareedo|khareedein|kharido|bhejo paise|paise bhejo|paise nikalo|" +
            "भुगतान|खरीदें|ख़रीदें|खरीदो|ऑर्डर करें|पैसे भेजें|पैसे निकालें|बुक करें|निवेश करें|बेचें|ट्रांसफर करें|रिचार्ज करें|दान करें"
    )
    // Account hamesha ke liye mitana / band karna
    private val ACCOUNT_DELETE = rx(
        "delete (my |your |this )?account|remove account|deactivate|close (my |this )?account|permanently delete|" +
            "account (delete|band|hata)|खाता बंद|अकाउंट डिलीट|खाता हटाएं"
    )
    private val PAYMENT_URL = rx("/(checkout|payment|pay|cart/checkout|order/confirm|billing)([/?#]|$)|razorpay|paytm\\.com/pay|payu|ccavenue|billdesk|stripe\\.com|paypal\\.com")

    // OTP / CAPTCHA / password -> user khud
    private val SENSITIVE_FIELD = rx(
        "otp|one.?time|captcha|password|passwd|passcode|\\bpin\\b(?!\\s*-?\\s*code)|mpin|upi pin|cvv|cvc|security code|verification code|" +
            "card number|card no|expiry|ओटीपी|कैप्चा|पासवर्ड|पिन(?!\\s*कोड)"
    )
    private val OTHER_SCHEME = Regex("^[a-z][a-z0-9+.-]*:")
    private val CARD_NUMBER = Regex("(?<!\\d)(\\d[ -]?){13,19}(?!\\d)")
    private val OTP_LIKE = Regex("^\\s*\\d{4,8}\\s*$")

    fun checkGoal(goal: String): SafetyVerdict.Block? =
        if (DANGEROUS_GOAL.containsMatchIn(goal))
            SafetyVerdict.Block("Ye kaam gair-kanooni ya khatarnak ho sakta hai, isliye main ise nahi karunga.")
        else null

    /** Payment/checkout page ka link? (chat ke direct actions bhi isi se jaanchte hain) */
    fun isPaymentUrl(url: String): Boolean = PAYMENT_URL.containsMatchIn(url)

    /** Ye text paise ke len-den wala kaam hai? */
    fun isFinancialText(text: String): Boolean = PAYMENT.containsMatchIn(text)

    private const val MONEY_HI = "Ye paise ka len-den hai. Aapki aakhri manzoori ke bina nahi hoga."

    fun evaluate(action: PlannedAction, element: ElementInfo?, pageUrl: String, goal: String): SafetyVerdict {
        checkGoal(goal)?.let { return it }
        return when (action.type) {
            ActionType.READ_PAGE, ActionType.SCROLL, ActionType.BACK, ActionType.EXTRACT,
            ActionType.SCREENSHOT, ActionType.ASK_USER, ActionType.FINISH -> SafetyVerdict.Allow

            ActionType.GOOGLE_SEARCH -> SafetyVerdict.Allow

            ActionType.OPEN_URL -> checkUrl(action.url, action.sensitive)

            ActionType.TYPE -> checkType(action, element, pageUrl)

            ActionType.SELECT -> {
                if (element != null && isSensitiveField(element)) SafetyVerdict.HandToUser(handOffMsg(element))
                else if (action.sensitive) SafetyVerdict.NeedsApproval("payment", "AI ise paise wala chunaav bata raha hai. $MONEY_HI")
                else SafetyVerdict.Allow
            }

            ActionType.CLICK -> checkClick(action, element, pageUrl)
        }
    }

    private fun checkUrl(url: String, sensitive: Boolean): SafetyVerdict {
        val low = url.trim().lowercase()
        if (!(low.startsWith("https://") || low.startsWith("http://")))
            return SafetyVerdict.Block("Sirf http/https website khol sakta hoon. Ye link (${low.take(40)}) suraksha ke liye band hai.", fatal = false)
        if (PAYMENT_URL.containsMatchIn(low))
            return SafetyVerdict.NeedsApproval("payment", "Ye payment/checkout page lag raha hai. $MONEY_HI")
        if (sensitive) return SafetyVerdict.NeedsApproval("payment", "AI is page ko paise ka kaam bata raha hai. $MONEY_HI")
        return SafetyVerdict.Allow
    }

    private fun checkType(action: PlannedAction, element: ElementInfo?, pageUrl: String): SafetyVerdict {
        if (element != null && isSensitiveField(element)) return SafetyVerdict.HandToUser(handOffMsg(element))
        if (CARD_NUMBER.containsMatchIn(action.text.replace(Regex("[^0-9 -]"), " ")) && action.text.count { it.isDigit() } >= 13)
            return SafetyVerdict.HandToUser("Card/bank number jaisa number hai. Ise aap khud Browser mein bharein.")
        val fieldText = element?.allText().orEmpty() + " " + element?.type.orEmpty()
        if (OTP_LIKE.matches(action.text) && SENSITIVE_FIELD.containsMatchIn(fieldText))
            return SafetyVerdict.HandToUser("OTP/PIN aap khud bharein.")
        // Normal form mein Enter = normal submit, bina poochhe. Payment page par Enter = manzoori.
        if (action.submit && PAYMENT_URL.containsMatchIn(pageUrl))
            return SafetyVerdict.NeedsApproval("payment", "Payment page par Enter dabane se bhugtan ho sakta hai. $MONEY_HI")
        if (action.sensitive) return SafetyVerdict.NeedsApproval("payment", "AI ise paise ka kaam bata raha hai. $MONEY_HI")
        return SafetyVerdict.Allow
    }

    private fun checkClick(action: PlannedAction, element: ElementInfo?, pageUrl: String): SafetyVerdict {
        val t = element?.allText().orEmpty() + " " + element?.href.orEmpty()
        val label = element?.allText()?.take(60).orEmpty()
        val href = element?.href.orEmpty().trim()
        val hrefLow = href.lowercase()
        if (href.isNotBlank() && !hrefLow.startsWith("javascript:") && !hrefLow.startsWith("http") &&
            !href.startsWith("/") && !href.startsWith("#") && OTHER_SCHEME.containsMatchIn(hrefLow)
        ) return SafetyVerdict.Block("Ye link phone ka doosra app/payment khol sakta hai (${href.take(40)}), isliye band hai.", fatal = false)
        if (PAYMENT.containsMatchIn(t) || PAYMENT_URL.containsMatchIn(element?.href.orEmpty()))
            return SafetyVerdict.NeedsApproval("payment", "Ye button paise ka len-den/khareed/order kar sakta hai: \"$label\". $MONEY_HI")
        if (PAYMENT_URL.containsMatchIn(pageUrl) && element != null &&
            (element.role == "button" || element.tag == "button" || element.isSubmit))
            return SafetyVerdict.NeedsApproval("payment", "Payment page par button: \"$label\". $MONEY_HI")
        if (ACCOUNT_DELETE.containsMatchIn(t))
            return SafetyVerdict.NeedsApproval("account", "Ye account hamesha ke liye mita/band kar sakta hai: \"$label\"")
        if (action.sensitive) return SafetyVerdict.NeedsApproval("payment", "AI is click ko paise ka kaam bata raha hai: \"$label\". $MONEY_HI")
        return SafetyVerdict.Allow
    }

    fun isSensitiveField(e: ElementInfo): Boolean =
        e.sensitive || e.type.equals("password", true) ||
            SENSITIVE_FIELD.containsMatchIn(listOf(e.label, e.placeholder, e.name, e.text).joinToString(" "))

    private fun handOffMsg(e: ElementInfo): String {
        val what = e.label.ifBlank { e.placeholder }.ifBlank { e.name }.ifBlank { "is khaane" }.take(40)
        return "\"$what\" (OTP/CAPTCHA/password jaisa) aapko khud bharna hai. Browser tab kholkar bhariye, phir 'Ho gaya' dabaiye."
    }
}

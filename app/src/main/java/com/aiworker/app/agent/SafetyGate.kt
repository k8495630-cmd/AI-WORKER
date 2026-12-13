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
 * Har action chalne se PEHLE yahan jaanch hoti hai. Ye Gemini par nirbhar nahi hai:
 * AI kuch bhi kahe, payment/order/submit/post/message/settings par app rukta hai aur
 * aapki manzoori maangta hai. OTP/CAPTCHA/password aapko diye jaate hain.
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

    // Paisa / khareed
    private val PAYMENT = rx(
        "\\bpay\\b|pay now|payment|make payment|proceed to pay|\\bbuy\\b|buy now|purchase|place (your )?order|confirm order|" +
            "checkout|check out|add payment|\\bupi\\b|net ?banking|transfer|send money|recharge now|book now|confirm booking|" +
            "subscribe|donate|bhugtan|bhugtaan|bhugtan karein|khareedo|khareedein|kharido|bhejo paise|paise bhejo|" +
            "भुगतान|खरीदें|ख़रीदें|खरीदो|ऑर्डर करें|पैसे भेजें|बुक करें"
    )
    // Bhejna / post karna
    private val SEND_POST = rx(
        "\\bsend\\b|send message|\\bpost\\b|publish|tweet|\\breply\\b|comment|share now|upload|\\bbhejo\\b|bhejein|bhejen|post karo|" +
            "भेजें|भेजो|पोस्ट|प्रकाशित|टिप्पणी"
    )
    // Form submit
    private val SUBMIT = rx(
        "submit|register|sign ?up|apply|save and continue|save & continue|final submit|continue to|confirm|proceed|" +
            "jama karein|jama karo|aavedan|आवेदन|जमा करें|सबमिट|पंजीकरण|पुष्टि"
    )
    // Account settings / delete
    private val ACCOUNT = rx(
        "delete|remove account|deactivate|close account|change password|update password|save changes|update profile|" +
            "update settings|change email|change number|unsubscribe|log ?out of all|logout all|hata do|mitao|" +
            "हटाएं|डिलीट|बदलें|सेटिंग"
    )
    private val SETTINGS_URL = rx("/(settings|account|profile|security|preferences|privacy)([/?#]|$)")
    private val PAYMENT_URL = rx("/(checkout|payment|pay|cart/checkout|order/confirm|billing)([/?#]|$)|razorpay|paytm\\.com/pay|payu|ccavenue|billdesk|stripe\\.com|paypal\\.com")

    // OTP / CAPTCHA / password -> user khud
    private val SENSITIVE_FIELD = rx(
        "otp|one.?time|captcha|password|passwd|passcode|\\bpin\\b(?!\\s*-?\\s*code)|mpin|upi pin|cvv|cvc|security code|verification code|" +
            "card number|card no|expiry|ओटीपी|कैप्चा|पासवर्ड|पिन(?!\\s*कोड)"
    )
    private val SEARCH_FIELD = rx("search|khoj|dhoond|खोज|\\bq\\b|query|find")
    private val SEARCH_BUTTON = rx("search|khoj|खोज|dhoond|\\bgo\\b|\\bfind\\b|btnk")
    private val OTHER_SCHEME = Regex("^[a-z][a-z0-9+.-]*:")
    private val CARD_NUMBER = Regex("(?<!\\d)(\\d[ -]?){13,19}(?!\\d)")
    private val OTP_LIKE = Regex("^\\s*\\d{4,8}\\s*$")

    fun checkGoal(goal: String): SafetyVerdict.Block? =
        if (DANGEROUS_GOAL.containsMatchIn(goal))
            SafetyVerdict.Block("Ye kaam gair-kanooni ya khatarnak ho sakta hai, isliye main ise nahi karunga.")
        else null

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
                else if (action.sensitive) SafetyVerdict.NeedsApproval("form", "AI is chunaav ko zaroori/sensitive bata raha hai.")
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
            return SafetyVerdict.NeedsApproval("payment", "Ye payment/checkout page lag raha hai.")
        if (sensitive) return SafetyVerdict.NeedsApproval("sensitive", "AI is page ko sensitive bata raha hai.")
        return SafetyVerdict.Allow
    }

    private fun checkType(action: PlannedAction, element: ElementInfo?, pageUrl: String): SafetyVerdict {
        if (element != null && isSensitiveField(element)) return SafetyVerdict.HandToUser(handOffMsg(element))
        if (CARD_NUMBER.containsMatchIn(action.text.replace(Regex("[^0-9 -]"), " ")) && action.text.count { it.isDigit() } >= 13)
            return SafetyVerdict.HandToUser("Card/bank number jaisa number hai. Ise aap khud Browser tab mein bharein.")
        val fieldText = element?.allText().orEmpty() + " " + element?.type.orEmpty()
        if (OTP_LIKE.matches(action.text) && SENSITIVE_FIELD.containsMatchIn(fieldText))
            return SafetyVerdict.HandToUser("OTP/PIN aap khud bharein.")
        if (action.submit) {
            val isSearch = element != null && (element.type == "search" || element.role == "searchbox" ||
                SEARCH_FIELD.containsMatchIn(element.allText()))
            if (!isSearch) return SafetyVerdict.NeedsApproval("form", "Enter dabane se form submit/message send ho sakta hai.")
        }
        if (action.sensitive) return SafetyVerdict.NeedsApproval("sensitive", "AI ise sensitive bata raha hai.")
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
            return SafetyVerdict.NeedsApproval("payment", "Ye button payment/khareed/order kar sakta hai: \"$label\"")
        if (SEND_POST.containsMatchIn(t))
            return SafetyVerdict.NeedsApproval("send", "Ye button kuch bhej/post kar sakta hai: \"$label\"")
        if (ACCOUNT.containsMatchIn(t) || (SETTINGS_URL.containsMatchIn(pageUrl) && rx("save|update|change|apply").containsMatchIn(t)))
            return SafetyVerdict.NeedsApproval("account", "Ye account setting badal/mita sakta hai: \"$label\"")
        if (element != null && element.isSubmit && SEARCH_BUTTON.containsMatchIn(element.allText() + " " + element.name))
            return SafetyVerdict.Allow
        if (element != null && (element.isSubmit || (SUBMIT.containsMatchIn(t) && element.inForm)))
            return SafetyVerdict.NeedsApproval("form", "Ye form submit kar dega: \"$label\"")
        if (element != null && SUBMIT.containsMatchIn(t) && rx("submit|जमा|सबमिट").containsMatchIn(t))
            return SafetyVerdict.NeedsApproval("form", "Ye form submit kar dega: \"$label\"")
        if (PAYMENT_URL.containsMatchIn(pageUrl) && element != null && (element.role == "button" || element.tag == "button"))
            return SafetyVerdict.NeedsApproval("payment", "Payment page par button: \"$label\"")
        if (action.sensitive) return SafetyVerdict.NeedsApproval("sensitive", "AI is click ko sensitive bata raha hai: \"$label\"")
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

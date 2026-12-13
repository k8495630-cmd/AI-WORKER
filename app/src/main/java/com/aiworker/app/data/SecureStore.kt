package com.aiworker.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Encrypted storage (Android Keystore). Yahan sirf API key aur form-profile rehta hai.
 * Password aur OTP kabhi save nahi hote.
 */
class SecureStore(ctx: Context) {

    private val prefs: SharedPreferences = run {
        val key = MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            ctx, "secure_store", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    var apiKey: String
        get() = prefs.getString("api_key", "") ?: ""
        set(v) = prefs.edit().putString("api_key", v.trim()).apply()

    fun getProfile(): Map<String, String> =
        ProfileFields.ALL.associate { it.key to (prefs.getString("p_" + it.key, "") ?: "") }

    fun saveProfile(values: Map<String, String>) {
        val e = prefs.edit()
        values.forEach { (k, v) -> e.putString("p_$k", v.trim()) }
        e.apply()
    }

    fun clearAll() = prefs.edit().clear().apply()
}

/**
 * keywords: field ke naam/id/label mein dhoondhe jaate hain (English + Hindi).
 * "=" se shuru keyword sirf poore shabd se match hota hai (jaise "=pin" -> "shipping" mein nahi).
 * avoid: agar label mein ye mile to ye field is jankari ke liye nahi hai.
 * Kram (order) zaroori hai: pehle specific (pita, zila...), aakhir mein general "naam".
 */
data class ProfileField(
    val key: String,
    val label: String,
    val keywords: List<String>,
    val avoid: String = "",
    val multiline: Boolean = false
)

object ProfileFields {
    val ALL = listOf(
        ProfileField("fullName", "Poora naam / Full name",
            listOf("full name", "fullname", "applicant", "candidate", "beneficiary", "name", "naam",
                "नाम", "आवेदक", "लाभार्थी", "प्रार्थी"),
            avoid = "father|mother|husband|spouse|guardian|pita|mata|=pati|पिता|माता|पति|user ?name|login|bank|branch|" +
                "account|holder|village|district|state|city|school|company|nominee|relative|=gram|गाँव|गांव|ग्राम|जिला|राज्य|बैंक"),
        ProfileField("fatherName", "Pita ka naam / Father's name",
            listOf("father", "=pita", "पिता", "=f/o", "fathers"), avoid = "mother|माता"),
        ProfileField("motherName", "Mata ka naam / Mother's name",
            listOf("mother", "=mata", "माता", "माँ"), avoid = "father|पिता"),
        ProfileField("spouseName", "Pati/Patni ka naam / Spouse name",
            listOf("husband", "spouse", "=pati", "=patni", "पति", "पत्नी", "wife")),
        ProfileField("mobile", "Mobile number",
            listOf("mobile", "=mob", "phone", "contact no", "contact number", "मोबाइल", "फ़ोन", "फोन", "दूरभाष")),
        ProfileField("email", "Email",
            listOf("email", "e-mail", "e mail", "mail id", "ईमेल", "ई-मेल")),
        ProfileField("dob", "Janm tithi / DOB (DD/MM/YYYY)",
            listOf("=dob", "date of birth", "birth", "=janm", "janam", "जन्म", "d.o.b")),
        ProfileField("gender", "Ling / Gender",
            listOf("gender", "=sex", "=ling", "लिंग")),
        ProfileField("pincode", "Pincode",
            listOf("pincode", "pin code", "=pin", "postal", "=zip", "पिन", "पिनकोड"), avoid = "mpin|upi|atm|card"),
        ProfileField("aadhaar", "Aadhaar number (12 ank)",
            listOf("aadhaar", "aadhar", "adhaar", "adhar", "=uid", "आधार"),
            avoid = "name|naam|नाम|enrol|=eid|=vid|mobile|मोबाइल|address|पता|seed"),
        ProfileField("ifsc", "Bank IFSC code",
            listOf("ifsc", "आईएफएससी")),
        ProfileField("bankAccount", "Bank khata number / Account no.",
            listOf("account no", "account number", "acc no", "a/c", "bank account", "khata", "खाता"),
            avoid = "holder|name|type|ifsc|नाम|प्रकार"),
        ProfileField("village", "Gaon / Village",
            listOf("village", "=gaon", "=gram", "गाँव", "गांव", "ग्राम"), avoid = "panchayat|पंचायत"),
        ProfileField("district", "Zila / District",
            listOf("district", "=zila", "=jila", "जिला", "ज़िला", "=dist")),
        ProfileField("state", "Rajya / State",
            listOf("state", "=rajya", "राज्य"), avoid = "statement"),
        ProfileField("address", "Pata / Address",
            listOf("address", "=addr", "=pata", "पता", "residence", "निवास"), avoid = "email|ip address|ईमेल",
            multiline = true)
    )
}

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

data class ProfileField(val key: String, val label: String, val keywords: List<String>)

object ProfileFields {
    val ALL = listOf(
        ProfileField("fullName", "Poora naam / Full name",
            listOf("fullname", "full_name", "name", "naam", "नाम", "applicant", "candidate")),
        ProfileField("fatherName", "Pita ka naam / Father's name",
            listOf("father", "pita", "पिता", "guardian")),
        ProfileField("motherName", "Mata ka naam / Mother's name",
            listOf("mother", "mata", "माता")),
        ProfileField("dob", "Janm tithi / DOB (DD/MM/YYYY)",
            listOf("dob", "birth", "janm", "जन्म")),
        ProfileField("gender", "Ling / Gender",
            listOf("gender", "sex", "ling", "लिंग")),
        ProfileField("mobile", "Mobile number",
            listOf("mobile", "phone", "contact", "मोबाइल", "फ़ोन")),
        ProfileField("email", "Email",
            listOf("email", "e-mail", "mail", "ईमेल")),
        ProfileField("address", "Pata / Address",
            listOf("address", "pata", "पता")),
        ProfileField("district", "Zila / District",
            listOf("district", "zila", "जिला")),
        ProfileField("state", "Rajya / State",
            listOf("state", "rajya", "राज्य")),
        ProfileField("pincode", "Pincode",
            listOf("pin", "pincode", "postal", "zip", "पिन"))
    )
}

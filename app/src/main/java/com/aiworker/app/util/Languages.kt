package com.aiworker.app.util

/** Settings ki 20 bhashayein. sttTag = bolkar likhne (speech-to-text) ka locale. */
data class AppLanguage(val code: String, val english: String, val native: String, val sttTag: String)

object Languages {
    val ALL = listOf(
        AppLanguage("hi", "Hindi", "हिन्दी", "hi-IN"),
        AppLanguage("en", "English", "English", "en-IN"),
        AppLanguage("sa", "Sanskrit", "संस्कृतम्", "sa-IN"),
        AppLanguage("gu", "Gujarati", "ગુજરાતી", "gu-IN"),
        AppLanguage("mr", "Marathi", "मराठी", "mr-IN"),
        AppLanguage("pa", "Punjabi", "ਪੰਜਾਬੀ", "pa-IN"),
        AppLanguage("bn", "Bengali", "বাংলা", "bn-IN"),
        AppLanguage("ta", "Tamil", "தமிழ்", "ta-IN"),
        AppLanguage("te", "Telugu", "తెలుగు", "te-IN"),
        AppLanguage("kn", "Kannada", "ಕನ್ನಡ", "kn-IN"),
        AppLanguage("ml", "Malayalam", "മലയാളം", "ml-IN"),
        AppLanguage("or", "Odia", "ଓଡ଼ିଆ", "or-IN"),
        AppLanguage("ur", "Urdu", "اردو", "ur-IN"),
        AppLanguage("ne", "Nepali", "नेपाली", "ne-NP"),
        AppLanguage("fr", "French", "Français", "fr-FR"),
        AppLanguage("de", "German", "Deutsch", "de-DE"),
        AppLanguage("es", "Spanish", "Español", "es-ES"),
        AppLanguage("ar", "Arabic", "العربية", "ar-SA"),
        AppLanguage("zh", "Chinese", "中文", "zh-CN"),
        AppLanguage("ja", "Japanese", "日本語", "ja-JP")
    )

    fun byCode(code: String?): AppLanguage? = ALL.firstOrNull { it.code == code }

    /** "hi" / "en" / kisi bhi bhasha ka code / seedha locale tag -> speech locale. */
    fun sttTag(codeOrTag: String?): String {
        val c = codeOrTag?.trim().orEmpty()
        if (c.contains('-')) return c
        return byCode(c)?.sttTag ?: "hi-IN"
    }

    fun locale(codeOrTag: String?): java.util.Locale = java.util.Locale.forLanguageTag(sttTag(codeOrTag))

    /**
     * Jawab ka text kis bhasha mein hai (TTS ke liye). Lipi (script) se andaza; ek hi lipi wali bhashaon
     * (Hindi/Marathi/Nepali/Sanskrit, Arabic/Urdu) mein Settings ki mic-bhasha ko tarjeeh.
     */
    fun detectForSpeech(text: String, preferred: String): String {
        var deva = 0; var beng = 0; var guru = 0; var guj = 0; var ori = 0; var tam = 0; var tel = 0
        var kan = 0; var mal = 0; var arab = 0; var kana = 0; var han = 0; var latin = 0
        for (ch in text) {
            when (ch.code) {
                in 0x0900..0x097F -> deva++
                in 0x0980..0x09FF -> beng++
                in 0x0A00..0x0A7F -> guru++
                in 0x0A80..0x0AFF -> guj++
                in 0x0B00..0x0B7F -> ori++
                in 0x0B80..0x0BFF -> tam++
                in 0x0C00..0x0C7F -> tel++
                in 0x0C80..0x0CFF -> kan++
                in 0x0D00..0x0D7F -> mal++
                in 0x0600..0x06FF -> arab++
                in 0x3040..0x30FF -> kana++
                in 0x4E00..0x9FFF -> han++
                in 0x0041..0x005A, in 0x0061..0x007A -> latin++
            }
        }
        val counts = mapOf(
            "deva" to deva, "bn" to beng, "pa" to guru, "gu" to guj, "or" to ori, "ta" to tam, "te" to tel,
            "kn" to kan, "ml" to mal, "arab" to arab, "ja" to kana * 3, "zh" to han, "latin" to latin
        )
        val top = counts.maxByOrNull { it.value } ?: return preferred
        if (top.value == 0) return preferred
        return when (top.key) {
            "deva" -> if (preferred in setOf("mr", "ne", "sa")) preferred else "hi"
            "arab" -> if (preferred == "ar") "ar" else "ur"
            "zh" -> if (kana > 0) "ja" else "zh"
            "latin" -> if (preferred in setOf("fr", "de", "es")) preferred else "en"
            else -> top.key
        }
    }
}

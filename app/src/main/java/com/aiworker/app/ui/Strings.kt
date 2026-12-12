package com.aiworker.app.ui

/** Simple do-bhasha text. lang = "hi" ya "en" */
object T {
    fun s(lang: String, hi: String, en: String) = if (lang == "hi") hi else en
}

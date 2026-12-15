package com.astra.ai.config

import com.astra.ai.BuildConfig

/** Runtime view of build-time setup state. No fake replies when setup is pending. */
object AppConfig {
    const val SETUP_PENDING_MESSAGE =
        "Backend/Firebase setup pending. Astra abhi kaam nahi kar sakta — " +
            "backend (ASTRA_BACKEND_URL) aur Firebase (google-services.json) configure karke APK dobara build karein. " +
            "See docs/RENDER_FREE_SETUP_HI.md."

    fun isBackendUrlConfigured(url: String, placeholder: String): Boolean {
        val u = url.trim()
        if (u.isEmpty() || u == placeholder) return false
        if (u.contains("not-configured") || u.contains("xxxxx")) return false
        return u.startsWith("https://") || u.startsWith("http://")
    }

    val backendConfigured: Boolean
        get() = isBackendUrlConfigured(BuildConfig.BACKEND_BASE_URL, BuildConfig.BACKEND_PLACEHOLDER_URL)

    val firebaseConfigured: Boolean
        get() = BuildConfig.FIREBASE_CONFIGURED

    /** Null when everything is configured, else a human-readable reason. */
    fun setupProblem(): String? = when {
        !backendConfigured && !firebaseConfigured -> "$SETUP_PENDING_MESSAGE\n(Backend not configured, Firebase not configured)"
        !backendConfigured -> "$SETUP_PENDING_MESSAGE\n(Backend not configured)"
        !firebaseConfigured -> "$SETUP_PENDING_MESSAGE\n(Firebase not configured)"
        else -> null
    }
}

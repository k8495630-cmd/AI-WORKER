package com.aiworker.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.aiworker.app.agent.AgentEngine
import com.aiworker.app.browser.BrowserController
import com.aiworker.app.browser.WebViewBrowserBackend
import com.aiworker.app.data.AppDatabase
import com.aiworker.app.data.SecureStore
import com.aiworker.app.data.SettingsStore
import com.aiworker.app.util.NetworkMonitor
import com.aiworker.app.util.Speaker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AiWorkerApp : Application() {

    lateinit var db: AppDatabase
        private set
    lateinit var secure: SecureStore
        private set
    lateinit var settings: SettingsStore
        private set
    lateinit var network: NetworkMonitor
        private set
    lateinit var browser: BrowserController
        private set
    lateinit var engine: AgentEngine
        private set
    /** v4: chat se chale agent task ki live lines + report chat mein. */
    lateinit var chatBridge: com.aiworker.app.agent.ChatTaskBridge
        private set

    /** TTS: pehli baar zaroorat par banta hai */
    val speaker: Speaker by lazy { Speaker(this).also { it.preferredVoice = settings.ttsVoice } }

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        instance = this
        db = AppDatabase.get(this)
        secure = SecureStore(this)
        settings = SettingsStore(this)
        createChannels()
        network = NetworkMonitor(this)
        browser = BrowserController(this)
        engine = AgentEngine(this, { WebViewBrowserBackend(this, browser) }, network)
        engine.restoreOnLaunch()
        chatBridge = com.aiworker.app.agent.ChatTaskBridge(this, appScope)
        appScope.launch {
            engine.narration.collect { text ->
                // Chat se chale task ki narration chat-voice/Live mode ko na kaate, isliye sirf setting on hone par
                if (settings.speakProgress) speaker.speak(text, "hi")
            }
        }
    }

    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_TASKS, "Tasks aur Reminders", NotificationManager.IMPORTANCE_HIGH)
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_AGENT, "AI agent live progress", NotificationManager.IMPORTANCE_LOW)
        )
    }

    companion object {
        const val CHANNEL_TASKS = "tasks"
        const val CHANNEL_AGENT = "agent_live"
        lateinit var instance: AiWorkerApp
            private set
    }
}

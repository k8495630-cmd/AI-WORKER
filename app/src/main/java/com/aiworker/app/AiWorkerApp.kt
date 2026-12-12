package com.aiworker.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.aiworker.app.data.AppDatabase
import com.aiworker.app.data.SecureStore
import com.aiworker.app.data.SettingsStore

class AiWorkerApp : Application() {

    lateinit var db: AppDatabase
        private set
    lateinit var secure: SecureStore
        private set
    lateinit var settings: SettingsStore
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        db = AppDatabase.get(this)
        secure = SecureStore(this)
        settings = SettingsStore(this)
        createChannels()
    }

    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_TASKS, "Tasks aur Reminders", NotificationManager.IMPORTANCE_HIGH)
        )
    }

    companion object {
        const val CHANNEL_TASKS = "tasks"
        lateinit var instance: AiWorkerApp
            private set
    }
}

package com.aiworker.app.agent

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.aiworker.app.AiWorkerApp
import com.aiworker.app.MainActivity
import com.aiworker.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Task chalte samay foreground service + ongoing notification, taaki Android app ko jaldi band na kare.
 * Imaandari: ye app ke process ko zinda rakhne mein madad karta hai, lekin agar user app ko
 * "Recent apps" se hata de ya phone process maar de, to WebView automation ruk jaata hai.
 * App dobara khulne par task "Ruka hua" dikhega aur Resume se aage badhega.
 */
class AgentService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            AiWorkerApp.instance.engine.stop()
        }
        val n = build("AI Worker kaam kar raha hai…", "", AiWorkerApp.instance.engine.live.value.taskId ?: -1L)
        try {
            ServiceCompat.startForeground(
                this, NOTIF_ID, n,
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
            )
        } catch (e: Exception) {
            Log.w("AIWorker", "startForeground fail", e)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!started) {
            started = true
            scope.launch {
                AiWorkerApp.instance.engine.live.collectLatest { s ->
                    val title = when (s.status) {
                        TaskStatus.WAITING_APPROVAL -> "✋ Manzoori chahiye"
                        TaskStatus.WAITING_USER -> "🙋 Aapki zaroorat hai"
                        TaskStatus.PAUSED_NETWORK -> "📶 Internet ka intezaar"
                        else -> "🤖 Step ${s.step}/${s.maxSteps}: ${s.goal.take(40)}"
                    }
                    runCatching {
                        androidx.core.app.NotificationManagerCompat.from(this@AgentService)
                            .notify(NOTIF_ID, build(title, s.activity, s.taskId ?: -1L))
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun build(title: String, text: String, taskId: Long = -1L) = NotificationCompat.Builder(this, AiWorkerApp.CHANNEL_AGENT)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(title)
        .setContentText(text.ifBlank { "Live progress ke liye kholiye" })
        .setStyle(NotificationCompat.BigTextStyle().bigText(text))
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setContentIntent(
            PendingIntent.getActivity(this, 1,
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .apply { if (taskId > 0) putExtra(com.aiworker.app.util.Notifier.EXTRA_TASK_ID, taskId) },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        )
        .addAction(
            0, "Stop / Ruko",
            PendingIntent.getService(this, 2, Intent(this, AgentService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        )
        .build()

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val NOTIF_ID = 4242
        const val ACTION_STOP = "com.aiworker.app.STOP_TASK"

        fun start(ctx: Context) {
            try {
                ContextCompat.startForegroundService(ctx, Intent(ctx, AgentService::class.java))
            } catch (e: Exception) {
                // Android 12+: background se foreground service shuru karna mana ho sakta hai
                Log.w("AIWorker", "AgentService start fail", e)
            }
        }

        fun stop(ctx: Context) {
            runCatching { ctx.stopService(Intent(ctx, AgentService::class.java)) }
        }
    }
}

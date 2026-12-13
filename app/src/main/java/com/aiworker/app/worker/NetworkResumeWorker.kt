package com.aiworker.app.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.aiworker.app.AiWorkerApp
import com.aiworker.app.agent.TaskStatus
import com.aiworker.app.util.Notifier

/**
 * WorkManager (network constraint): internet wapas aane par chalta hai.
 * Agar app zinda hai to engine khud task aage badha chuka hota hai. Agar app band ho gaya tha,
 * to ye sirf notification deta hai ki "Resume" dabayein (background mein WebView nahi chala sakte).
 */
class NetworkResumeWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val dao = AiWorkerApp.instance.db.agent()
        val paused = dao.tasksWithStatus(listOf(TaskStatus.PAUSED.name, TaskStatus.PAUSED_NETWORK.name))
        val engineRunning = AiWorkerApp.instance.engine.busy.value
        if (paused.isNotEmpty() && !engineRunning && AiWorkerApp.instance.settings.notificationsEnabled) {
            val t = paused.last()
            Notifier.showTask(applicationContext, 4999, "📶 Internet wapas aa gaya",
                "Ruka hua task: \"${t.goal.take(60)}\". Kholkar 'Resume' dabaiye.", t.id)
        }
        return Result.success()
    }

    companion object {
        fun enqueue(ctx: Context) {
            val req = OneTimeWorkRequestBuilder<NetworkResumeWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(ctx).enqueueUniqueWork("network-resume", ExistingWorkPolicy.REPLACE, req)
        }
    }
}

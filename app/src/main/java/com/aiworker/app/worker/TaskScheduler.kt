package com.aiworker.app.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.aiworker.app.AiWorkerApp
import com.aiworker.app.data.ScheduledTaskEntity
import java.util.Calendar
import java.util.UUID
import java.util.concurrent.TimeUnit

/** WorkManager se ek baar / roz / har hafte wale kaam set karta hai. */
object TaskScheduler {

    /** atHour diya ho to agla wo samay; warna abhi + delayMinutes. */
    fun nextRunAt(delayMinutes: Long, atHour: Int?, atMinute: Int?): Long {
        if (atHour == null) return System.currentTimeMillis() + maxOf(1L, delayMinutes) * 60_000L
        val c = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, atHour.coerceIn(0, 23))
            set(Calendar.MINUTE, (atMinute ?: 0).coerceIn(0, 59))
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        if (c.timeInMillis <= System.currentTimeMillis()) c.add(Calendar.DAY_OF_YEAR, 1)
        return c.timeInMillis
    }

    suspend fun schedule(ctx: Context, title: String, message: String, runAt: Long, repeat: String): Long {
        val dao = AiWorkerApp.instance.db.schedule()
        val workName = "task-" + UUID.randomUUID()
        val id = dao.insert(
            ScheduledTaskEntity(title = title, message = message, firstRunAt = runAt, repeat = repeat, workName = workName)
        )
        val data = workDataOf(
            ReminderWorker.KEY_ID to id, ReminderWorker.KEY_TITLE to title, ReminderWorker.KEY_MSG to message
        )
        val delay = maxOf(0L, runAt - System.currentTimeMillis())
        val wm = WorkManager.getInstance(ctx)
        when (repeat) {
            "DAILY", "WEEKLY" -> {
                val period = if (repeat == "DAILY") 1L else 7L
                val req = PeriodicWorkRequestBuilder<ReminderWorker>(period, TimeUnit.DAYS)
                    .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                    .setInputData(data)
                    .setBackoffCriteria(BackoffPolicy.LINEAR, 15, TimeUnit.MINUTES)
                    .build()
                wm.enqueueUniquePeriodicWork(workName, ExistingPeriodicWorkPolicy.UPDATE, req)
            }
            else -> {
                val req = OneTimeWorkRequestBuilder<ReminderWorker>()
                    .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                    .setInputData(data)
                    .setBackoffCriteria(BackoffPolicy.LINEAR, 15, TimeUnit.MINUTES)
                    .build()
                wm.enqueueUniqueWork(workName, ExistingWorkPolicy.REPLACE, req)
            }
        }
        return id
    }

    suspend fun cancel(ctx: Context, task: ScheduledTaskEntity) {
        WorkManager.getInstance(ctx).cancelUniqueWork(task.workName)
        AiWorkerApp.instance.db.schedule().delete(task.id)
    }

    suspend fun cancelAll(ctx: Context) {
        WorkManager.getInstance(ctx).cancelAllWork()
        AiWorkerApp.instance.db.schedule().clear()
    }
}

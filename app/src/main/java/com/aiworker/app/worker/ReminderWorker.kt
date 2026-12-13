package com.aiworker.app.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.aiworker.app.AiWorkerApp
import com.aiworker.app.data.TaskHistoryEntity
import com.aiworker.app.util.Notifier

/** Tay samay par chalta hai: notification dikhata hai aur history mein likhta hai. */
class ReminderWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val id = inputData.getLong(KEY_ID, -1)
        val title = inputData.getString(KEY_TITLE) ?: "AI Worker"
        val msg = inputData.getString(KEY_MSG) ?: ""
        val db = AiWorkerApp.instance.db
        return try {
            Notifier.show(applicationContext, (id % Int.MAX_VALUE).toInt(), "⏰ $title", msg.ifBlank { title })
            db.history().insert(TaskHistoryEntity(title = title, detail = "Reminder diya gaya", status = "SUCCESS"))
            val task = db.schedule().byId(id)
            if (task != null && task.repeat == "ONCE") db.schedule().update(task.copy(active = false))
            Result.success()
        } catch (e: Exception) {
            if (runAttemptCount < 3) {
                Result.retry()
            } else {
                db.history().insert(TaskHistoryEntity(title = title, detail = "Reminder nahi de paaye", status = "FAILED"))
                Result.failure()
            }
        }
    }

    companion object {
        const val KEY_ID = "id"
        const val KEY_TITLE = "title"
        const val KEY_MSG = "msg"
    }
}

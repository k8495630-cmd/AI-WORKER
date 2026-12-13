package com.aiworker.app.data

import android.content.Context
import android.net.Uri
import android.util.Log
import com.aiworker.app.AiWorkerApp
import com.aiworker.app.worker.TaskScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.UUID

/**
 * Backup / Restore (Storage Access Framework se, user khud jagah chunta hai).
 * Backup mein: kaam (reminders), history, "Meri jankari" aur aapka naam.
 * API key kabhi backup mein NAHI jaati.
 */
object BackupManager {
    private const val TAG = "AIWorker"
    const val FORMAT = "ai-worker-backup"
    const val FORMAT_VERSION = 1

    data class Result(val tasks: Int, val history: Int, val profile: Int)

    suspend fun exportTo(ctx: Context, uri: Uri): Result = withContext(Dispatchers.IO) {
        val core = AiWorkerApp.instance
        val tasks = core.db.schedule().list()
        val history = core.db.history().list()
        val profile = core.secure.getProfile().filterValues { it.isNotBlank() }
        val root = JSONObject()
            .put("format", FORMAT)
            .put("formatVersion", FORMAT_VERSION)
            .put("app", "AI Worker")
            .put("exportedAt", System.currentTimeMillis())
            .put("userName", core.settings.userName)
            .put("tasks", JSONArray().apply {
                tasks.forEach {
                    put(JSONObject().put("title", it.title).put("message", it.message)
                        .put("firstRunAt", it.firstRunAt).put("repeat", it.repeat).put("active", it.active))
                }
            })
            .put("history", JSONArray().apply {
                history.forEach {
                    put(JSONObject().put("title", it.title).put("detail", it.detail)
                        .put("status", it.status).put("time", it.time))
                }
            })
            .put("profile", JSONObject().apply { profile.forEach { (k, v) -> put(k, v) } })
        val out = ctx.contentResolver.openOutputStream(uri, "wt") ?: error("output stream null")
        out.use { it.write(root.toString(2).toByteArray(Charsets.UTF_8)) }
        Result(tasks.size, history.size, profile.size)
    }

    suspend fun importFrom(ctx: Context, uri: Uri): Result = withContext(Dispatchers.IO) {
        val core = AiWorkerApp.instance
        val text = ctx.contentResolver.openInputStream(uri)?.use { it.bufferedReader(Charsets.UTF_8).readText() }
            ?: error("input stream null")
        val root = JSONObject(text)
        require(root.optString("format") == FORMAT) { "not an AI Worker backup" }

        // History: jo pehle se hai (same title + time) use dobara nahi daalte
        val existingHist = core.db.history().list().map { it.title + "|" + it.time }.toHashSet()
        var h = 0
        root.optJSONArray("history")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val title = o.optString("title"); val time = o.optLong("time", System.currentTimeMillis())
                if (!existingHist.add("$title|$time")) continue
                core.db.history().insert(TaskHistoryEntity(title = title, detail = o.optString("detail"),
                    status = o.optString("status", "SUCCESS"), time = time))
                h++
            }
        }

        // Kaam / reminders: active wale dobara schedule hote hain
        val existingTasks = core.db.schedule().list().map { it.title + "|" + it.repeat + "|" + it.firstRunAt }.toHashSet()
        var t = 0
        root.optJSONArray("tasks")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val title = o.optString("title", "Reminder")
                val message = o.optString("message")
                val repeat = o.optString("repeat", "ONCE").uppercase().let { if (it in listOf("ONCE", "DAILY", "WEEKLY")) it else "ONCE" }
                val first = o.optLong("firstRunAt", 0L)
                val active = o.optBoolean("active", true)
                if (!existingTasks.add("$title|$repeat|$first")) continue
                val now = System.currentTimeMillis()
                when {
                    active && repeat == "ONCE" && first > now ->
                        TaskScheduler.schedule(ctx, title, message, first, repeat)
                    active && repeat != "ONCE" ->
                        TaskScheduler.schedule(ctx, title, message, nextOccurrence(first, repeat), repeat)
                    else -> core.db.schedule().insert(
                        ScheduledTaskEntity(title = title, message = message, firstRunAt = first, repeat = repeat,
                            workName = "restored-" + UUID.randomUUID(), active = false)
                    )
                }
                t++
            }
        }

        // Meri jankari (sirf jaani-pehchaani keys)
        val known = ProfileFields.ALL.map { it.key }.toSet()
        val p = root.optJSONObject("profile")
        val restored = mutableMapOf<String, String>()
        p?.keys()?.forEach { k -> if (k in known) p.optString(k).takeIf { it.isNotBlank() }?.let { restored[k] = it } }
        if (restored.isNotEmpty()) core.secure.saveProfile(restored)
        root.optString("userName").takeIf { it.isNotBlank() && core.settings.userName.isBlank() }?.let {
            core.settings.userName = it
        }
        Log.i(TAG, "Restore: tasks=$t history=$h profile=${restored.size}")
        Result(t, h, restored.size)
    }

    /** Roz/hafte wale kaam ka agla samay (wahi ghanta-minute). */
    private fun nextOccurrence(first: Long, repeat: String): Long {
        val now = System.currentTimeMillis()
        if (first > now) return first
        val step = if (repeat == "WEEKLY") 7 else 1
        val c = Calendar.getInstance().apply { timeInMillis = first }
        while (c.timeInMillis <= now) c.add(Calendar.DAY_OF_YEAR, step)
        return c.timeInMillis
    }
}

package com.aiworker.app.util

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import com.aiworker.app.ai.AgentAction
import com.aiworker.app.worker.TaskScheduler

/** User ki manzoori ke baad actions chalata hai. */
object ActionExecutor {

    data class InstalledApp(val label: String, val packageName: String)

    fun installedApps(ctx: Context): List<InstalledApp> {
        val pm = ctx.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val list = if (android.os.Build.VERSION.SDK_INT >= 33) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION") pm.queryIntentActivities(intent, 0)
        }
        return list.map { InstalledApp(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    private val aliases = mapOf(
        "insta" to "instagram", "इंस्टाग्राम" to "instagram", "yt" to "youtube", "यूट्यूब" to "youtube",
        "whatsapp" to "whatsapp", "व्हाट्सएप" to "whatsapp", "क्रोम" to "chrome", "camera" to "camera",
        "कैमरा" to "camera", "gallery" to "photos", "setting" to "settings", "सेटिंग" to "settings"
    )

    fun findApp(ctx: Context, name: String): InstalledApp? {
        var q = name.lowercase().trim()
        aliases.forEach { (k, v) -> if (q.contains(k)) q = v }
        val apps = installedApps(ctx)
        return apps.firstOrNull { it.label.lowercase() == q }
            ?: apps.firstOrNull { it.label.lowercase().startsWith(q) }
            ?: apps.firstOrNull { it.label.lowercase().contains(q) }
            ?: apps.firstOrNull { it.packageName.lowercase().contains(q.replace(" ", "")) }
    }

    /** @return user ko dikhane wala natija */
    suspend fun execute(ctx: Context, action: AgentAction): Pair<Boolean, String> = try {
        when (action) {
            is AgentAction.OpenApp -> {
                val app = findApp(ctx, action.appName)
                val launch = if (app != null) ctx.packageManager.getLaunchIntentForPackage(app.packageName) else null
                if (app == null || launch == null) false to "'${action.appName}' app phone mein nahi mila."
                else {
                    ctx.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    true to "${app.label} khol diya."
                }
            }
            is AgentAction.OpenUrl -> {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(action.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true to "Link khol diya."
            }
            is AgentAction.WebSearch -> {
                val i = Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, action.query)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try { ctx.startActivity(i) } catch (_: ActivityNotFoundException) {
                    ctx.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(action.query)))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
                true to "Search khol diya: ${action.query}"
            }
            is AgentAction.Dial -> {
                ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + action.number)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true to "Dialer khul gaya. Call button aap khud dabayein."
            }
            is AgentAction.Reminder -> {
                val at = TaskScheduler.nextRunAt(action.delayMinutes, action.atHour, action.atMinute)
                TaskScheduler.schedule(ctx, action.title, action.message, at, action.repeat)
                true to "Reminder set: ${action.describe()}"
            }
        }
    } catch (e: Exception) {
        android.util.Log.w("AIWorker", "action fail", e)
        false to "Kaam nahi ho paaya. Dobara try karo."
    }
}

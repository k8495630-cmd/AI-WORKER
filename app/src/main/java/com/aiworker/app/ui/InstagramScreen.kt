package com.aiworker.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.aiworker.app.AiWorkerApp
import com.aiworker.app.ai.ContentAssistant
import com.aiworker.app.ai.GeminiClient
import com.aiworker.app.data.TaskHistoryEntity
import kotlinx.coroutines.launch

/**
 * Instagram helper: photo/video chuno, AI se caption+hashtag banao,
 * phir user ki manzoori ke baad Instagram ke official share screen pe bhejo.
 * Post ka aakhri button user khud Instagram mein dabata hai.
 */
@Composable
fun InstagramScreen(lang: String) {
    val ctx = LocalContext.current
    val core = AiWorkerApp.instance
    val scope = rememberCoroutineScope()
    var media by remember { mutableStateOf<Uri?>(null) }
    var isVideo by remember { mutableStateOf(false) }
    var kind by remember { mutableStateOf("Reel") }
    var topic by remember { mutableStateOf("") }
    var output by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var aiStatus by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            media = uri
            isVideo = ctx.contentResolver.getType(uri)?.startsWith("video") == true
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Instagram Worker", style = MaterialTheme.typography.titleLarge)
        Row {
            listOf("Reel", "Story", "Post").forEach { k ->
                FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(k) }, modifier = Modifier.padding(end = 6.dp))
            }
        }
        Button(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }) {
            Text(if (media == null) T.s(lang, "Photo/Video chuno", "Pick photo/video")
                 else T.s(lang, "Chuna gaya ✔ (badlo)", "Selected ✔ (change)"))
        }
        OutlinedTextField(topic, { topic = it }, Modifier.fillMaxWidth(),
            label = { Text(T.s(lang, "Video kis baare mein hai?", "What is it about?")) })
        Button(enabled = topic.isNotBlank() && !loading, onClick = {
            val key = core.secure.apiKey
            if (key.isBlank()) {
                Toast.makeText(ctx, "Pehle Settings mein Gemini API key daaliye", Toast.LENGTH_LONG).show()
                return@Button
            }
            loading = true
            scope.launch {
                output = try {
                    ContentAssistant(GeminiClient(key, core.settings.model)).captionAndHashtags(topic, kind, lang) { st ->
                        aiStatus = com.aiworker.app.ai.AiErrors.status(st, lang)
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) { "⚠️ " + com.aiworker.app.ai.AiErrors.friendly(e, lang) }
                aiStatus = ""
                loading = false
            }
        }) { Text(if (loading) aiStatus.ifEmpty { "…" } else T.s(lang, "Caption + Hashtag banao", "Generate caption + hashtags")) }

        if (output.isNotBlank()) {
            OutlinedTextField(output, { output = it }, Modifier.fillMaxWidth(), minLines = 6,
                label = { Text(T.s(lang, "Caption (edit kar sakte hain)", "Caption (editable)")) })
            OutlinedButton(onClick = { copy(ctx, output) }) { Text(T.s(lang, "Copy karo", "Copy")) }
        }

        Button(enabled = media != null, onClick = { confirm = true }) {
            Text(T.s(lang, "Instagram pe bhejo ($kind)", "Send to Instagram ($kind)"))
        }

        Text(
            T.s(lang,
                "Note: Instagram mein aakhri 'Share' button aap khud dabate hain. Caption copy ho jata hai, " +
                    "Instagram mein paste kar dein. Scheduled post ke liye Tasks mein reminder lagayein.",
                "Note: You tap the final Share button in Instagram yourself. The caption is copied for pasting. " +
                    "For scheduling, add a reminder in Tasks."),
            style = MaterialTheme.typography.bodySmall
        )
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(T.s(lang, "Pakka bhejein?", "Confirm")) },
            text = { Text(T.s(lang, "Ye $kind Instagram mein khulega. Post aap wahan check karke khud karenge.",
                "This $kind will open in Instagram for you to review and post.")) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    val picked = media ?: return@TextButton
                    if (output.isNotBlank()) copy(ctx, output)
                    val ok = shareToInstagram(ctx, picked, isVideo, kind == "Story")
                    scope.launch {
                        core.db.history().insert(TaskHistoryEntity(
                            title = "Instagram $kind",
                            detail = if (ok) "Instagram share screen khula" else "Instagram app nahi mila",
                            status = if (ok) "SUCCESS" else "FAILED"))
                    }
                }) { Text(T.s(lang, "Haan", "Yes")) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(T.s(lang, "Nahi", "No")) } }
        )
    }
}

private fun copy(ctx: Context, text: String) {
    val cm = ctx.getSystemService(ClipboardManager::class.java)
    cm.setPrimaryClip(ClipData.newPlainText("caption", text))
    Toast.makeText(ctx, "Copy ho gaya", Toast.LENGTH_SHORT).show()
}

private fun shareToInstagram(ctx: Context, picked: Uri, isVideo: Boolean, story: Boolean): Boolean {
    val type = if (isVideo) "video/*" else "image/*"
    // Chuni hui file ko app ke cache mein copy karke FileProvider se share karte hain (safe tareeka).
    val uri = try {
        val dir = java.io.File(ctx.cacheDir, "shared").apply { mkdirs() }
        val file = java.io.File(dir, if (isVideo) "share.mp4" else "share.jpg")
        ctx.contentResolver.openInputStream(picked)?.use { input ->
            file.outputStream().use { input.copyTo(it) }
        } ?: return false
        androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
    } catch (e: Exception) {
        android.util.Log.w("AIWorker", "share file", e)
        Toast.makeText(ctx, "File padh nahi paaye, doosri file chuno.", Toast.LENGTH_LONG).show(); return false
    }
    val intent = if (story) {
        Intent("com.instagram.share.ADD_TO_STORY").apply { setDataAndType(uri, type) }
    } else {
        Intent(Intent.ACTION_SEND).apply {
            this.type = type
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("media", uri)
        }
    }
    intent.setPackage("com.instagram.android")
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    return try {
        ctx.startActivity(intent); true
    } catch (e: android.content.ActivityNotFoundException) {
        Toast.makeText(ctx, "Instagram app nahi mila", Toast.LENGTH_LONG).show(); false
    }
}

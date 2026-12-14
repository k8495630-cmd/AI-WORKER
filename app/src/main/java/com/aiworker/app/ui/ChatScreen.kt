package com.aiworker.app.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.TextSnippet
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.aiworker.app.AiWorkerApp
import com.aiworker.app.agent.TaskStatus
import com.aiworker.app.ai.WebSearch
import com.aiworker.app.ai.WebSource
import com.aiworker.app.attach.AttachKind
import com.aiworker.app.attach.Attachment
import com.aiworker.app.attach.AttachmentProcessor
import com.aiworker.app.attach.AudioPlayer
import com.aiworker.app.attach.AudioRecorder
import com.aiworker.app.attach.LocationHelper
import com.aiworker.app.data.ChatMessageEntity
import com.aiworker.app.util.Languages
import com.aiworker.app.util.VoiceInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val SUGGESTIONS = listOf(
    "आज जयपुर का मौसम बताओ",
    "Amazon पर 15000 तक का अच्छा 5G फ़ोन ढूँढो",
    "आज 24 कैरेट सोने का भाव क्या है?",
    "छुट्टी के लिए एक अर्ज़ी लिखो",
    "PM Kisan की अगली किस्त कब आएगी?",
    "कल सुबह 7 बजे पानी पीने की याद दिलाना",
    "इस फ़ोटो में क्या लिखा है? (फ़ोटो जोड़ें)",
    "Instagram खोलो"
)

private const val MIME_DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
private const val MIME_XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

fun fileUri(ctx: Context, path: String): Uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", File(path))

private fun openFile(ctx: Context, a: Attachment) {
    runCatching {
        if (a.kind == AttachKind.LOCATION) {
            val url = Regex("https://maps\\.google\\.com/\\?q=[0-9.,-]+").find(a.text)?.value ?: return
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        if (a.path.isBlank() || !File(a.path).exists()) {
            Toast.makeText(ctx, "फ़ाइल अब फ़ोन में नहीं है", Toast.LENGTH_SHORT).show(); return
        }
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(fileUri(ctx, a.path), a.mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(Intent.createChooser(i, a.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure { Toast.makeText(ctx, "इसे खोलने वाला ऐप नहीं मिला", Toast.LENGTH_SHORT).show() }
}

private fun copyText(ctx: Context, text: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("AI WORKER", text))
    Toast.makeText(ctx, "कॉपी हो गया", Toast.LENGTH_SHORT).show()
}

private fun shareText(ctx: Context, text: String) {
    val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    runCatching { ctx.startActivity(Intent.createChooser(i, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

private fun kindIcon(k: AttachKind): ImageVector = when (k) {
    AttachKind.IMAGE -> Icons.Filled.Image
    AttachKind.PDF -> Icons.Filled.PictureAsPdf
    AttachKind.DOCX -> Icons.Filled.Description
    AttachKind.XLSX -> Icons.Filled.TableChart
    AttachKind.VIDEO -> Icons.Filled.Movie
    AttachKind.AUDIO -> Icons.Filled.GraphicEq
    AttachKind.TEXT -> Icons.AutoMirrored.Filled.TextSnippet
    AttachKind.LOCATION -> Icons.Filled.LocationOn
    AttachKind.OTHER -> Icons.Filled.AttachFile
}

/** v4 mukhya Chat screen (home). */
@Composable
fun ChatScreen(
    vm: ChatViewModel,
    lang: String,
    onOpenBrowser: () -> Unit,
    onOpenTask: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    liveMode: Boolean
) {
    val ctx = LocalContext.current
    val core = AiWorkerApp.instance
    val speaker = core.speaker
    val scope = rememberCoroutineScope()
    val messages by vm.messages.collectAsState()
    val busy by vm.busy.collectAsState()
    val progress by vm.progress.collectAsState()
    val pending by vm.pending.collectAsState()
    val lastReply by vm.lastReply.collectAsState()
    val atts by vm.attachments.collectAsState()
    val attaching by vm.attaching.collectAsState()
    val live by core.engine.live.collectAsState()
    val sttLang by core.settings.sttLangFlow.collectAsState()
    val voiceReply by core.settings.voiceReplyFlow.collectAsState()
    val webSearchOn by core.settings.webSearchFlow.collectAsState()
    val forceWeb by vm.forceWeb.collectAsState()
    var input by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    var menuOpen by remember { mutableStateOf(false) }
    var listening by remember { mutableStateOf(false) }
    val voice = remember { VoiceInput(ctx) }
    val recorder = remember { AudioRecorder(ctx) }
    var recording by remember { mutableStateOf(false) }
    var recSeconds by remember { mutableIntStateOf(0) }
    var cameraFile by rememberSaveable { mutableStateOf<String?>(null) }
    var locating by remember { mutableStateOf(false) }
    val hasKey = remember(messages.size) { core.secure.apiKey.isNotBlank() }

    DisposableEffect(Unit) {
        onDispose { voice.stop(); if (recorder.isRecording) recorder.cancel(); AudioPlayer.stop() }
    }
    LaunchedEffect(Unit) { vm.notices.collect { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show() } }
    LaunchedEffect(messages.size) { if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1) }
    LaunchedEffect(lastReply) {
        val r = lastReply ?: return@LaunchedEffect
        if (voiceReply && !liveMode) speaker.speak(r.text, Languages.detectForSpeech(r.text, sttLang))
    }
    LaunchedEffect(recording) {
        recSeconds = 0
        while (recording) { delay(1000); recSeconds++ }
    }

    // ---------- Launchers ----------
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val path = cameraFile
        cameraFile = null
        if (path != null) {
            val f = File(path)
            if (ok && f.exists() && f.length() > 0) {
                vm.addUris(listOf(Uri.fromFile(f)))
                // Asli badi camera file processing ke baad hata do (chhoti copy rehti hai)
                scope.launch { delay(15_000); runCatching { f.delete() } }
            } else f.delete()
        }
    }
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        vm.addUris(uris)
    }
    val docsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        vm.addUris(uris)
    }
    val videoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.addUris(listOf(uri))
    }

    fun startRecording() {
        if (recorder.start()) recording = true
        else Toast.makeText(ctx, "रिकॉर्डिंग शुरू नहीं हुई। दूसरा ऐप माइक इस्तेमाल तो नहीं कर रहा?", Toast.LENGTH_LONG).show()
    }

    fun startListening() {
        if (!voice.available) {
            Toast.makeText(ctx, "इस फ़ोन पर बोलकर लिखना उपलब्ध नहीं है (Google ऐप/Speech Services चाहिए)", Toast.LENGTH_LONG).show(); return
        }
        listening = true
        val before = input
        voice.start(sttLang,
            onPartial = { input = (before + " " + it).trim() },
            onResult = { input = (before + " " + it).trim(); listening = false },
            onError = { listening = false })
    }

    var micPurpose by remember { mutableStateOf("stt") }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) {
            Toast.makeText(ctx, "माइक की अनुमति चाहिए (Settings → Permissions)", Toast.LENGTH_LONG).show()
        } else if (micPurpose == "record") startRecording() else startListening()
    }
    fun withMic(purpose: String, action: () -> Unit) {
        micPurpose = purpose
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) action()
        else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    fun shareLocation() {
        if (!LocationHelper.isEnabled(ctx)) {
            Toast.makeText(ctx, "फ़ोन की Location (GPS) चालू करें, फिर दोबारा आज़माएँ।", Toast.LENGTH_LONG).show(); return
        }
        locating = true
        scope.launch {
            val loc = LocationHelper.current(ctx)
            locating = false
            if (loc == null) Toast.makeText(ctx, "लोकेशन नहीं मिली। खुले में जाकर दोबारा आज़माएँ।", Toast.LENGTH_LONG).show()
            else vm.addLocation(loc.latitude, loc.longitude, if (loc.hasAccuracy()) loc.accuracy else null)
        }
    }
    val locPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res.values.any { it }) shareLocation()
        else Toast.makeText(ctx, "लोकेशन भेजने के लिए अनुमति चाहिए।", Toast.LENGTH_LONG).show()
    }

    fun openCamera() {
        runCatching {
            val f = AttachmentProcessor.newCameraFile(ctx)
            cameraFile = f.absolutePath
            cameraLauncher.launch(fileUri(ctx, f.absolutePath))
        }.onFailure { Toast.makeText(ctx, "कैमरा नहीं खुला", Toast.LENGTH_SHORT).show() }
    }

    fun doSend() {
        if (!hasKey && atts.isNotEmpty()) {
            Toast.makeText(ctx, "फ़ाइल समझने के लिए Settings में Gemini API key डालें", Toast.LENGTH_LONG).show(); return
        }
        vm.send(input)
        input = ""
    }

    Column(Modifier.fillMaxSize()) {
        // ---------- Messages ----------
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (messages.isEmpty()) {
                EmptyState(hasKey, onPick = { input = it }, onOpenSettings = onOpenSettings)
            } else {
                LazyColumn(Modifier.fillMaxSize().padding(horizontal = 10.dp), state = listState,
                    contentPadding = PaddingValues(vertical = 8.dp)) {
                    items(messages, key = { it.id }) { m ->
                        MessageItem(m, onSpeak = { t ->
                            if (core.speaker.speaking.value) speaker.stop()
                            else speaker.speak(t, Languages.detectForSpeech(t, sttLang))
                        }, onOpenTask = onOpenTask)
                    }
                }
            }
        }

        // ---------- Live agent ----------
        val st = live.status
        if (st != null && st.isActive && st != TaskStatus.WAITING_APPROVAL && st != TaskStatus.WAITING_USER) {
            Surface(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp), shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.secondaryContainer) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Step ${live.step}/${live.maxSteps} • ${live.activity}", Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = onOpenBrowser) { Text("देखें") }
                    TextButton(onClick = { core.engine.stop() }) { Text("रोकें") }
                }
            }
        }
        Box(Modifier.padding(horizontal = 10.dp)) { PendingActionCard(live, lang, onOpenBrowser) }

        // ---------- Soch raha hai ----------
        if (progress.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text(progress, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { vm.stop() }) { Icon(Icons.Filled.Stop, null); Spacer(Modifier.width(4.dp)); Text("रोकें") }
            }
        }

        // ---------- Paise wale action ki manzoori ----------
        if (pending.isNotEmpty()) {
            Card(Modifier.fillMaxWidth().padding(10.dp), shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Column(Modifier.padding(14.dp)) {
                    Text("✋ आपकी आख़िरी मंज़ूरी चाहिए (पैसे का काम)", style = MaterialTheme.typography.titleSmall)
                    pending.forEach { Text("• " + it.describe(), Modifier.padding(top = 4.dp)) }
                    Row(Modifier.padding(top = 10.dp)) {
                        Button(onClick = { vm.approve() }) { Text("हाँ, करो") }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = { vm.reject() }) { Text("नहीं") }
                    }
                }
            }
        }

        // ---------- Attachment chips ----------
        if (atts.isNotEmpty() || attaching || locating) {
            LazyRow(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(atts, key = { it.path + it.name + it.text.hashCode() }) { a -> AttachmentChip(a, onRemove = { vm.removeAttachment(a) }) }
                if (attaching || locating) item {
                    AssistChip(onClick = {}, label = { Text(if (locating) "लोकेशन ढूँढ रहा हूँ…" else "फ़ाइल तैयार हो रही है…") },
                        leadingIcon = { CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp) })
                }
            }
        }

        // ---------- Input ----------
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
            if (recording) {
                Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(MaterialTheme.colorScheme.error))
                    Spacer(Modifier.width(10.dp))
                    Text("रिकॉर्ड हो रहा है  %d:%02d".format(recSeconds / 60, recSeconds % 60), Modifier.weight(1f))
                    TextButton(onClick = { recorder.cancel(); recording = false }) { Text("रद्द") }
                    Button(onClick = {
                        val f = recorder.stop(); recording = false
                        if (f != null) vm.addRecording(f) else Toast.makeText(ctx, "रिकॉर्डिंग नहीं बनी", Toast.LENGTH_SHORT).show()
                    }) { Icon(Icons.Filled.Check, null); Spacer(Modifier.width(4.dp)); Text("जोड़ो") }
                }
            } else {
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.AddCircle, contentDescription = "Attach", tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(30.dp))
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            AttachMenuItem("कैमरा से फ़ोटो", Icons.Filled.PhotoCamera) { menuOpen = false; openCamera() }
                            AttachMenuItem("गैलरी (एक या कई फ़ोटो, कोई सीमा नहीं)", Icons.Filled.PhotoLibrary) {
                                menuOpen = false
                                runCatching { galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                            }
                            AttachMenuItem("PDF", Icons.Filled.PictureAsPdf) { menuOpen = false; runCatching { docsLauncher.launch(arrayOf("application/pdf")) } }
                            AttachMenuItem("Word (.docx)", Icons.Filled.Description) {
                                menuOpen = false; runCatching { docsLauncher.launch(arrayOf(MIME_DOCX, "application/msword")) }
                            }
                            AttachMenuItem("Excel (.xlsx)", Icons.Filled.TableChart) {
                                menuOpen = false; runCatching { docsLauncher.launch(arrayOf(MIME_XLSX, "application/vnd.ms-excel")) }
                            }
                            AttachMenuItem("वीडियो (14 MB तक)", Icons.Filled.Movie) {
                                menuOpen = false
                                runCatching { videoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }
                            }
                            AttachMenuItem("आवाज़ रिकॉर्ड करें", Icons.Filled.KeyboardVoice) { menuOpen = false; withMic("record") { startRecording() } }
                            AttachMenuItem("ऑडियो फ़ाइल", Icons.Filled.AudioFile) { menuOpen = false; runCatching { docsLauncher.launch(arrayOf("audio/*")) } }
                            AttachMenuItem("दूसरी फ़ाइल (txt, csv…)", Icons.Filled.AttachFile) {
                                menuOpen = false; runCatching { docsLauncher.launch(arrayOf("text/*", "application/json", "application/xml", "*/*")) }
                            }
                            AttachMenuItem("मेरी लोकेशन भेजें", Icons.Filled.LocationOn) {
                                menuOpen = false
                                val fine = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                                val coarse = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                                if (fine || coarse) shareLocation()
                                else locPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                            }
                        }
                    }
                    if (webSearchOn && hasKey) {
                        IconButton(onClick = {
                            vm.toggleForceWeb()
                            Toast.makeText(ctx, if (!forceWeb) "🌐 वेब सर्च चालू: हर सवाल Google पर खोजा जाएगा"
                                else "🌐 वेब सर्च ज़रूरत पड़ने पर अपने आप", Toast.LENGTH_SHORT).show()
                        }) {
                            Icon(Icons.Filled.Language, contentDescription = "वेब सर्च",
                                tint = if (forceWeb) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(if (forceWeb) 28.dp else 24.dp)
                                    .then(if (forceWeb) Modifier.background(MaterialTheme.colorScheme.primaryContainer, CircleShape) else Modifier))
                        }
                    }
                    OutlinedTextField(
                        value = input, onValueChange = { input = it },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(24.dp),
                        placeholder = { Text(when {
                            listening -> "सुन रहा हूँ… बोलिए"
                            forceWeb && webSearchOn -> "🌐 वेब पर खोजें…"
                            else -> "कुछ भी पूछिए या काम बताइए…"
                        }) },
                        maxLines = 5
                    )
                    val canSend = (input.isNotBlank() || atts.isNotEmpty()) && !busy
                    if (canSend) {
                        IconButton(onClick = { doSend() }) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "भेजें", tint = MaterialTheme.colorScheme.primary)
                        }
                    } else {
                        IconButton(onClick = {
                            if (listening) { voice.stop(); listening = false } else withMic("stt") { startListening() }
                        }) {
                            Icon(if (listening) Icons.Filled.MicOff else Icons.Filled.Mic, contentDescription = "बोलकर लिखें",
                                tint = if (listening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AttachMenuItem(text: String, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(text) }, leadingIcon = { Icon(icon, null) }, onClick = onClick)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyState(hasKey: Boolean, onPick: (String) -> Unit, onOpenSettings: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        AppLogo(96.dp)
        Spacer(Modifier.height(12.dp))
        Text("Hello! मैं AI WORKER हूँ", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text("कुछ भी पूछिए, फ़ोटो/PDF/फ़ाइल भेजिए, या कोई काम बताइए — वेबसाइट वाला काम मैं खुद करूँगा।",
            style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!hasKey) {
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onOpenSettings) { Text("🔑 पहले Settings में Gemini API key डालें") }
        }
        Spacer(Modifier.height(18.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SUGGESTIONS.forEach { s ->
                SuggestionChip(onClick = { onPick(s) }, label = { Text(s, maxLines = 2) })
            }
        }
    }
}

@Composable
private fun AttachmentChip(a: Attachment, onRemove: () -> Unit) {
    val ctx = LocalContext.current
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(Modifier.padding(start = 6.dp, end = 2.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (a.kind == AttachKind.IMAGE && a.path.isNotBlank()) Thumb(a.path, 40)
            else Icon(kindIcon(a.kind), null, Modifier.size(22.dp))
            Spacer(Modifier.width(6.dp))
            Column(Modifier.widthIn(max = 150.dp).clickable { openFile(ctx, a) }) {
                Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                if (a.size > 0) Text(sizeLabel(a.size), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (a.kind == AttachKind.AUDIO && a.path.isNotBlank()) AudioButton(a.path)
            IconButton(onClick = onRemove, modifier = Modifier.size(32.dp)) { Icon(Icons.Filled.Close, "हटाएँ", Modifier.size(18.dp)) }
        }
    }
}

fun sizeLabel(b: Long): String = when {
    b >= 1024 * 1024 -> "%.1f MB".format(b / (1024.0 * 1024.0))
    b >= 1024 -> "${b / 1024} KB"
    else -> "$b B"
}

@Composable
private fun AudioButton(path: String) {
    var playing by remember(path) { mutableStateOf(AudioPlayer.playingPath == path) }
    IconButton(onClick = { playing = AudioPlayer.toggle(path) { playing = false } }, modifier = Modifier.size(34.dp)) {
        Icon(if (playing) Icons.Filled.Stop else Icons.Filled.PlayArrow, "चलाएँ")
    }
}

@Composable
private fun Thumb(path: String, sizeDp: Int) {
    val bmp by produceState<ImageBitmap?>(null, path) {
        value = withContext(Dispatchers.IO) { AttachmentProcessor.thumbnail(path, sizeDp * 3)?.asImageBitmap() }
    }
    val b = bmp
    if (b != null) Image(b, null, Modifier.size(sizeDp.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
    else Box(Modifier.size(sizeDp.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.outlineVariant))
}

@Composable
private fun MessageAttachments(list: List<Attachment>) {
    val ctx = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val images = list.filter { it.kind == AttachKind.IMAGE && it.path.isNotBlank() }
        if (images.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(images) { a -> Box(Modifier.clickable { openFile(ctx, a) }) { Thumb(a.path, 120) } }
            }
        }
        list.filter { it !in images }.forEach { a ->
            Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                Row(Modifier.padding(6.dp).clickable { openFile(ctx, a) }, verticalAlignment = Alignment.CenterVertically) {
                    Icon(kindIcon(a.kind), null, Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (a.kind == AttachKind.LOCATION) "📍 " + a.text.substringBefore(". Map") else a.name,
                        Modifier.widthIn(max = 220.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall)
                    if (a.kind == AttachKind.AUDIO && a.path.isNotBlank()) AudioButton(a.path)
                }
            }
        }
    }
}

@Composable
private fun MessageItem(m: ChatMessageEntity, onSpeak: (String) -> Unit, onOpenTask: (Long) -> Unit) {
    val ctx = LocalContext.current
    val atts = remember(m.attachments) { Attachment.listFromJson(m.attachments) }
    when {
        m.fromUser -> Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.End) {
            Surface(color = MaterialTheme.colorScheme.primary, shape = RoundedCornerShape(20.dp, 20.dp, 4.dp, 20.dp),
                modifier = Modifier.widthIn(max = 320.dp)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (atts.isNotEmpty()) MessageAttachments(atts)
                    if (m.text.isNotBlank()) Text(m.text, color = MaterialTheme.colorScheme.onPrimary,
                        style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        m.kind == KIND_SOURCES -> WebSourcesRow(m.text)
        m.kind == "status" -> Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(14.dp),
                modifier = Modifier.widthIn(max = 320.dp).animateContentSize()
                    .then(if (m.taskId > 0) Modifier.clickable { onOpenTask(m.taskId) } else Modifier)) {
                Text(m.text, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer)
            }
        }
        else -> Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Surface(color = if (m.kind == "report") MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(20.dp, 20.dp, 20.dp, 4.dp), modifier = Modifier.widthIn(max = 340.dp)) {
                Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 2.dp)) {
                    MarkdownText(m.text, MaterialTheme.colorScheme.onSurface)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { copyText(ctx, m.text) }, Modifier.size(36.dp)) { Icon(Icons.Filled.ContentCopy, "कॉपी", Modifier.size(18.dp)) }
                        IconButton(onClick = { shareText(ctx, m.text) }, Modifier.size(36.dp)) { Icon(Icons.Filled.Share, "शेयर", Modifier.size(18.dp)) }
                        IconButton(onClick = { onSpeak(m.text) }, Modifier.size(36.dp)) { Icon(Icons.AutoMirrored.Filled.VolumeUp, "सुनें", Modifier.size(18.dp)) }
                        if (m.kind == "report" && m.taskId > 0) TextButton(onClick = { onOpenTask(m.taskId) }) { Text("पूरी जानकारी") }
                    }
                }
            }
        }
    }
}

private fun openLink(ctx: Context, url: String) {
    runCatching {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure { Toast.makeText(ctx, "लिंक खोलने वाला ऐप नहीं मिला", Toast.LENGTH_SHORT).show() }
}

/** v4.1: web jawab ke neeche sources (tappable chips) + Google Search suggestions. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WebSourcesRow(json: String) {
    val ctx = LocalContext.current
    val data = remember(json) { WebSearch.fromJson(json) }
    Column(Modifier.fillMaxWidth().padding(start = 4.dp, end = 24.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (data.sources.isNotEmpty()) {
            Text("🌐 स्रोत", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                data.sources.forEachIndexed { i, s -> SourceChip(i + 1, s) { openLink(ctx, s.uri) } }
            }
        }
        if (data.searchEntryHtml.isNotBlank()) SearchSuggestions(data.searchEntryHtml)
    }
}

@Composable
private fun SourceChip(n: Int, s: WebSource, onClick: () -> Unit) {
    AssistChip(onClick = onClick,
        label = { Text("$n. " + s.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp),
            style = MaterialTheme.typography.labelSmall) },
        leadingIcon = { Icon(Icons.Filled.Link, null, Modifier.size(14.dp)) })
}

/** Google ka searchEntryPoint.renderedContent (Search suggestions) chhote WebView mein; tap par browser mein khulta hai. */
@Composable
private fun SearchSuggestions(html: String) {
    Column {
        Text("Google Search suggestions", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        AndroidView(
            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp, max = 140.dp).clip(RoundedCornerShape(12.dp)),
            factory = { c ->
                android.webkit.WebView(c).apply {
                    settings.javaScriptEnabled = false
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    isVerticalScrollBarEnabled = false
                    webViewClient = object : android.webkit.WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: android.webkit.WebView, request: android.webkit.WebResourceRequest): Boolean {
                            openLink(c, request.url.toString()); return true
                        }
                    }
                    tag = html
                    loadDataWithBaseURL("https://www.google.com", html, "text/html", "utf-8", null)
                }
            },
            update = { w ->
                if (w.tag != html) { w.tag = html; w.loadDataWithBaseURL("https://www.google.com", html, "text/html", "utf-8", null) }
            }
        )
    }
}

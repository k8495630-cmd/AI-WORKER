package com.astra.ai.ui

import android.Manifest
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.astra.ai.model.ChatMessage
import com.astra.ai.model.MemoryItem
import com.astra.ai.model.TaskItem
import com.astra.ai.model.TaskState
import com.astra.ai.ui.theme.*
import com.astra.ai.viewmodel.AstraViewModel
import com.astra.ai.voice.VoiceAssistantManager
import java.io.File

enum class ActiveDrawerSection {
    NONE, MY_TASKS, MEMORY, CHAT_HISTORY, SETTINGS, SECURITY, ABOUT
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AstraMainScreen(viewModel: AstraViewModel) {
    val context = LocalContext.current
    val messages by viewModel.messages.collectAsState()
    val tasks by viewModel.tasks.collectAsState()
    val selectedTask by viewModel.selectedTaskForDetails.collectAsState()
    val memories by viewModel.memories.collectAsState()
    val pendingAttachments by viewModel.pendingAttachments.collectAsState()
    val isSending by viewModel.isSending.collectAsState()
    val voiceResponseEnabled by viewModel.voiceResponseEnabled.collectAsState()
    val selectedLanguage by viewModel.selectedLanguage.collectAsState()

    var inputText by remember { mutableStateOf("") }
    var isListening by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var showPlusSheet by remember { mutableStateOf(false) }
    var activeSection by remember { mutableStateOf(ActiveDrawerSection.NONE) }
    var cameraTempUri by remember { mutableStateOf<Uri?>(null) }

    val voiceManager = remember {
        VoiceAssistantManager(
            context = context,
            onTranscriptReady = { transcript ->
                inputText = transcript
            },
            onListeningChanged = { listening ->
                isListening = listening
            }
        )
    }

    DisposableEffect(Unit) {
        onDispose { voiceManager.release() }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) voiceManager.startListening(selectedLanguage)
    }

    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.uploadUriAttachment(context, it) }
        showPlusSheet = false
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { viewModel.uploadUriAttachment(context, it) }
        showPlusSheet = false
    }

    val genericFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.uploadUriAttachment(context, it) }
        showPlusSheet = false
    }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        if (success) {
            cameraTempUri?.let { viewModel.uploadUriAttachment(context, it) }
        }
        showPlusSheet = false
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val photoFile = File(context.cacheDir, "astra_cam_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", photoFile)
            cameraTempUri = uri
            cameraLauncher.launch(uri)
        }
    }

    Scaffold(
        containerColor = DeepNavyBackground,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = DeepNavyBackground,
                    titleContentColor = TextPrimaryWhite
                ),
                title = {
                    Text(
                        text = "Astra AI",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimaryWhite
                    )
                },
                actions = {
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "Menu",
                                tint = TextPrimaryWhite
                            )
                        }
                        DropdownMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false },
                            modifier = Modifier.background(ElevatedCardNavy)
                        ) {
                            DropdownMenuItem(
                                text = { Text("My Tasks", color = TextPrimaryWhite) },
                                onClick = {
                                    showMenu = false
                                    viewModel.refreshTasksList()
                                    activeSection = ActiveDrawerSection.MY_TASKS
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Memory", color = TextPrimaryWhite) },
                                onClick = {
                                    showMenu = false
                                    viewModel.refreshMemories()
                                    activeSection = ActiveDrawerSection.MEMORY
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Chat History", color = TextPrimaryWhite) },
                                onClick = {
                                    showMenu = false
                                    activeSection = ActiveDrawerSection.CHAT_HISTORY
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Settings", color = TextPrimaryWhite) },
                                onClick = {
                                    showMenu = false
                                    activeSection = ActiveDrawerSection.SETTINGS
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Security", color = TextPrimaryWhite) },
                                onClick = {
                                    showMenu = false
                                    activeSection = ActiveDrawerSection.SECURITY
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("About", color = TextPrimaryWhite) },
                                onClick = {
                                    showMenu = false
                                    activeSection = ActiveDrawerSection.ABOUT
                                }
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MidnightSurface)
                    .navigationBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                if (pendingAttachments.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        pendingAttachments.forEach { att ->
                            Surface(
                                color = ElevatedCardNavy,
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(
                                    text = att.filename,
                                    color = SoftVioletAccent,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    IconButton(
                        onClick = { showPlusSheet = true },
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(ElevatedCardNavy)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Add Attachment",
                            tint = SoftVioletAccent
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        modifier = Modifier.weight(1f),
                        placeholder = {
                            Text("Message Astra AI...", color = TextMutedSlate, fontSize = 14.sp)
                        },
                        shape = RoundedCornerShape(24.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = IndigoPurpleAccent,
                            unfocusedBorderColor = ElevatedCardNavy,
                            focusedContainerColor = ElevatedCardNavy,
                            unfocusedContainerColor = ElevatedCardNavy,
                            focusedTextColor = TextPrimaryWhite,
                            unfocusedTextColor = TextPrimaryWhite
                        ),
                        maxLines = 4
                    )

                    Spacer(modifier = Modifier.width(6.dp))

                    IconButton(
                        onClick = {
                            if (isListening) {
                                voiceManager.stopListening()
                            } else {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(if (isListening) IndigoPurpleAccent else ElevatedCardNavy)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Mic,
                            contentDescription = "Voice Input",
                            tint = Color.White
                        )
                    }

                    Spacer(modifier = Modifier.width(6.dp))

                    IconButton(
                        onClick = {
                            val msg = inputText
                            inputText = ""
                            viewModel.sendUserMessage(msg) { reply, lang ->
                                voiceManager.speak(reply, lang)
                            }
                        },
                        enabled = !isSending && inputText.isNotBlank(),
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(IndigoPurpleAccent)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Send",
                            tint = Color.White
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 12.dp)
        ) {
            val setupProblem = com.astra.ai.config.AppConfig.setupProblem()
            if (setupProblem != null && messages.isEmpty()) {
                item(key = "setup_banner") {
                    Surface(color = ElevatedCardNavy, shape = RoundedCornerShape(12.dp)) {
                        Text(
                            text = setupProblem,
                            color = Color(0xFFFBBF24),
                            fontSize = 13.sp,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
            items(messages, key = { it.id }) { msg ->
                ChatBubbleItem(
                    message = msg,
                    onInspectTask = { taskId ->
                        tasks.find { it.taskId == taskId }?.let { viewModel.openTaskDetails(it) }
                    }
                )
            }
        }
    }

    if (showPlusSheet) {
        ModalBottomSheet(
            onDismissRequest = { showPlusSheet = false },
            containerColor = MidnightSurface
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AttachmentOptionRow(Icons.Default.PictureAsPdf, "PDF / Document Upload") {
                    pdfPicker.launch(arrayOf("application/pdf", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "text/plain"))
                }
                AttachmentOptionRow(Icons.Default.PhotoLibrary, "Photo Upload") {
                    photoPicker.launch("image/*")
                }
                AttachmentOptionRow(Icons.Default.CameraAlt, "Camera") {
                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                }
                AttachmentOptionRow(Icons.Default.AttachFile, "File Attachment") {
                    genericFilePicker.launch(arrayOf("*/*"))
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    selectedTask?.let { task ->
        TaskDetailsDialog(
            task = task,
            onDismiss = { viewModel.closeTaskDetails() },
            onSubmitOtp = { otp -> viewModel.submitTaskOtp(task.taskId, otp) },
            onApprove = { approved -> viewModel.submitTaskApproval(task.taskId, approved) },
            onCancel = { viewModel.cancelTask(task.taskId) }
        )
    }

    if (activeSection != ActiveDrawerSection.NONE) {
        MenuSectionDialog(
            section = activeSection,
            tasks = tasks,
            memories = memories,
            voiceEnabled = voiceResponseEnabled,
            selectedLanguage = selectedLanguage,
            onDismiss = { activeSection = ActiveDrawerSection.NONE },
            onSelectTask = {
                activeSection = ActiveDrawerSection.NONE
                viewModel.openTaskDetails(it)
            },
            onDeleteMemory = { viewModel.deleteMemory(it) },
            onToggleVoice = { viewModel.toggleVoiceResponse(it) },
            onChangeLanguage = { viewModel.setLanguage(it) },
            onSavePhone = { viewModel.savePhoneWithConsent(it) },
            onDeleteAllData = { viewModel.deleteAllData() }
        )
    }
}

@Composable
private fun ChatBubbleItem(message: ChatMessage, onInspectTask: (String) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (message.isUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            color = if (message.isUser) IndigoPurpleAccent else ElevatedCardNavy,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.widthIn(max = 310.dp)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                if (message.attachmentNames.isNotEmpty()) {
                    Text(
                        text = "Attached: ${message.attachmentNames.joinToString()}",
                        fontSize = 11.sp,
                        color = Color.White.copy(alpha = 0.8f)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                }
                Text(
                    text = message.text,
                    color = TextPrimaryWhite,
                    fontSize = 15.sp
                )
                if (message.linkedTaskId != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    TextButton(
                        onClick = { onInspectTask(message.linkedTaskId) },
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text("Open Task Details", color = SoftVioletAccent, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun AttachmentOptionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = label, tint = SoftVioletAccent)
        Spacer(modifier = Modifier.width(14.dp))
        Text(label, color = TextPrimaryWhite, fontSize = 16.sp)
    }
}

@Composable
private fun TaskDetailsDialog(
    task: TaskItem,
    onDismiss: () -> Unit,
    onSubmitOtp: (String) -> Unit,
    onApprove: (Boolean) -> Unit,
    onCancel: () -> Unit
) {
    var otpInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MidnightSurface,
        title = {
            Text("Task Details • ${task.state.name}", color = TextPrimaryWhite, fontSize = 17.sp)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(task.goal, color = TextPrimaryWhite, fontWeight = FontWeight.Medium)
                Text(task.statusMessage, color = TextMutedSlate, fontSize = 13.sp)

                task.latestScreenshotBase64?.let { b64 ->
                    val bitmap = remember(b64) {
                        val bytes = Base64.decode(b64, Base64.DEFAULT)
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                    }
                    bitmap?.let {
                        Image(
                            bitmap = it,
                            contentDescription = "Cloud Browser Live View",
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                                .clip(RoundedCornerShape(10.dp))
                        )
                    }
                }

                if (task.state == TaskState.WAITING_FOR_OTP) {
                    Text(
                        text = task.pendingPromptReason ?: "Enter the OTP received on your phone:",
                        color = SoftVioletAccent,
                        fontSize = 13.sp
                    )
                    OutlinedTextField(
                        value = otpInput,
                        onValueChange = { otpInput = it },
                        singleLine = true,
                        placeholder = { Text("Enter OTP") }
                    )
                    Button(
                        onClick = {
                            if (otpInput.isNotBlank()) {
                                onSubmitOtp(otpInput)
                                otpInput = ""
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = IndigoPurpleAccent)
                    ) {
                        Text("Submit OTP Securely")
                    }
                }

                if (task.state == TaskState.WAITING_FOR_APPROVAL) {
                    Text(
                        text = "Approval Required: ${task.pendingPromptReason ?: "Confirm final action"}",
                        color = Color(0xFFFBBF24),
                        fontSize = 13.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { onApprove(true) },
                            colors = ButtonDefaults.buttonColors(containerColor = IndigoPurpleAccent)
                        ) {
                            Text("Approve & Execute")
                        }
                        OutlinedButton(onClick = { onApprove(false) }) {
                            Text("Reject", color = TextPrimaryWhite)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = SoftVioletAccent)
            }
        },
        dismissButton = {
            if (task.state == TaskState.RUNNING || task.state == TaskState.QUEUED ||
                task.state == TaskState.WAITING_FOR_OTP || task.state == TaskState.WAITING_FOR_APPROVAL
            ) {
                TextButton(onClick = onCancel) {
                    Text("Cancel Task", color = Color(0xFFF87171))
                }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MenuSectionDialog(
    section: ActiveDrawerSection,
    tasks: List<TaskItem>,
    memories: List<MemoryItem>,
    voiceEnabled: Boolean,
    selectedLanguage: String,
    onDismiss: () -> Unit,
    onSelectTask: (TaskItem) -> Unit,
    onDeleteMemory: (String) -> Unit,
    onToggleVoice: (Boolean) -> Unit,
    onChangeLanguage: (String) -> Unit,
    onSavePhone: (String) -> Unit,
    onDeleteAllData: () -> Unit
) {
    var phoneInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MidnightSurface,
        title = {
            Text(section.name.replace("_", " "), color = TextPrimaryWhite)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (section) {
                    ActiveDrawerSection.MY_TASKS -> {
                        if (tasks.isEmpty()) Text("No background tasks yet.", color = TextMutedSlate)
                        tasks.forEach { t ->
                            Surface(
                                color = ElevatedCardNavy,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectTask(t) }
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(t.goal, color = TextPrimaryWhite, fontWeight = FontWeight.SemiBold)
                                    Text("State: ${t.state.name}", color = SoftVioletAccent, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                    ActiveDrawerSection.MEMORY -> {
                        if (memories.isEmpty()) Text("No stored memories.", color = TextMutedSlate)
                        memories.forEach { m ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(m.fact, color = TextPrimaryWhite, modifier = Modifier.weight(1f), fontSize = 13.sp)
                                IconButton(onClick = { onDeleteMemory(m.memoryId) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete", tint = TextMutedSlate)
                                }
                            }
                        }
                    }
                    ActiveDrawerSection.CHAT_HISTORY -> {
                        Text("Conversations are persisted securely per user account in Firestore.", color = TextMutedSlate)
                    }
                    ActiveDrawerSection.SETTINGS -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Voice Response (TTS)", color = TextPrimaryWhite)
                            Switch(checked = voiceEnabled, onCheckedChange = onToggleVoice)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("auto" to "Auto", "hi" to "Hindi", "en" to "English").forEach { (code, label) ->
                                FilterChip(
                                    selected = selectedLanguage == code,
                                    onClick = { onChangeLanguage(code) },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }
                    ActiveDrawerSection.SECURITY -> {
                        Text("Save Mobile Number (Used with consent for cloud forms):", color = TextPrimaryWhite, fontSize = 13.sp)
                        OutlinedTextField(
                            value = phoneInput,
                            onValueChange = { phoneInput = it },
                            placeholder = { Text("+91XXXXXXXXXX") }
                        )
                        Button(onClick = { if (phoneInput.isNotBlank()) onSavePhone(phoneInput) }) {
                            Text("Save With Consent")
                        }
                        HorizontalDivider(color = ElevatedCardNavy)
                        Button(
                            onClick = onDeleteAllData,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                        ) {
                            Text("Delete All My Data")
                        }
                    }
                    ActiveDrawerSection.ABOUT -> {
                        Text(
                            "Astra AI v1.0 — Isolated Cloud Browser Assistant.\nZero phone app control. Ephemeral encrypted OTP handling. Explicit approval required before any payment or final submission.",
                            color = TextMutedSlate,
                            fontSize = 13.sp
                        )
                    }
                    ActiveDrawerSection.NONE -> {}
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done", color = SoftVioletAccent)
            }
        }
    )
}

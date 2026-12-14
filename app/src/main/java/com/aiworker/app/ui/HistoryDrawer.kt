package com.aiworker.app.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aiworker.app.data.ConversationEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DrawerEntry(val route: String, val title: String, val icon: ImageVector)

/** Drawer: nayi chat, khojo, chat history (pin / naam badlo / mitao), phir tools. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatHistoryDrawer(
    vm: ChatViewModel,
    currentRoute: String,
    onNewChat: () -> Unit,
    onOpenChat: (Long) -> Unit,
    tools: () -> List<DrawerEntry>,
    onOpenTool: (String) -> Unit
) {
    val list by vm.conversations.collectAsState()
    val query by vm.searchQuery.collectAsState()
    val currentId by vm.conversationId.collectAsState()
    var menuFor by remember { mutableStateOf<ConversationEntity?>(null) }
    var renameFor by remember { mutableStateOf<ConversationEntity?>(null) }
    var deleteFor by remember { mutableStateOf<ConversationEntity?>(null) }
    val fmt = remember { SimpleDateFormat("dd MMM", Locale("en", "IN")) }
    val toolList = remember { tools() }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 8.dp)) {
                AppLogo(36.dp)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("AI WORKER", style = MaterialTheme.typography.titleMedium)
                    Text("v4.1", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item {
            Button(onClick = onNewChat, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                Icon(Icons.Filled.AddComment, null); Spacer(Modifier.width(8.dp)); Text("नई चैट")
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = query, onValueChange = { vm.searchQuery.value = it },
                modifier = Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(16.dp),
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { vm.searchQuery.value = "" }) { Icon(Icons.Filled.Close, "साफ़") } },
                placeholder = { Text("चैट खोजें…") }
            )
            Spacer(Modifier.height(6.dp))
            Text("चैट history", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(vertical = 6.dp))
        }
        if (list.isEmpty()) item {
            Text(if (query.isBlank()) "अभी कोई चैट नहीं।" else "कुछ नहीं मिला।",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(8.dp))
        }
        items(list, key = { it.id }) { c ->
            val selected = currentRoute == "chat" && c.id == currentId
            Box {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                        .combinedClickable(onClick = { onOpenChat(c.id) }, onLongClick = { menuFor = c })
                ) {
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (c.pinned) { Icon(Icons.Filled.PushPin, "Pinned", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(6.dp)) }
                        Column(Modifier.weight(1f)) {
                            Text(c.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                            Text(fmt.format(Date(c.updatedAt)), style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { menuFor = c }, Modifier.size(32.dp)) { Icon(Icons.Filled.MoreVert, "विकल्प", Modifier.size(18.dp)) }
                    }
                }
                DropdownMenu(expanded = menuFor?.id == c.id, onDismissRequest = { menuFor = null }) {
                    DropdownMenuItem(text = { Text(if (c.pinned) "Pin हटाएँ" else "Pin करें") },
                        leadingIcon = { Icon(Icons.Filled.PushPin, null) }, onClick = { vm.togglePin(c); menuFor = null })
                    DropdownMenuItem(text = { Text("नाम बदलें") }, leadingIcon = { Icon(Icons.Filled.Edit, null) },
                        onClick = { renameFor = c; menuFor = null })
                    DropdownMenuItem(text = { Text("मिटाएँ") }, leadingIcon = { Icon(Icons.Filled.Delete, null) },
                        onClick = { deleteFor = c; menuFor = null })
                }
            }
        }
        item {
            HorizontalDivider(Modifier.padding(vertical = 10.dp))
            Text("टूल्स", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(vertical = 4.dp))
        }
        items(toolList, key = { "tool_" + it.route }) { t ->
            NavigationDrawerItem(
                label = { Text(t.title) },
                icon = { Icon(t.icon, null) },
                selected = currentRoute == t.route,
                onClick = { onOpenTool(t.route) },
                modifier = Modifier.padding(vertical = 1.dp)
            )
        }
    }

    renameFor?.let { c ->
        var name by remember(c.id) { mutableStateOf(c.title) }
        AlertDialog(
            onDismissRequest = { renameFor = null },
            title = { Text("चैट का नाम बदलें") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.rename(c.id, name); renameFor = null }, enabled = name.isNotBlank()) { Text("सेव करें") } },
            dismissButton = { TextButton(onClick = { renameFor = null }) { Text("रद्द") } }
        )
    }
    deleteFor?.let { c ->
        AlertDialog(
            onDismissRequest = { deleteFor = null },
            title = { Text("ये चैट मिटा दें?") },
            text = { Text("\"${c.title}\" और इसकी फ़ाइलें हट जाएँगी। ये वापस नहीं आएगी।") },
            confirmButton = { TextButton(onClick = { vm.deleteConversation(c.id); deleteFor = null }) { Text("हाँ, मिटाओ") } },
            dismissButton = { TextButton(onClick = { deleteFor = null }) { Text("नहीं") } }
        )
    }
}

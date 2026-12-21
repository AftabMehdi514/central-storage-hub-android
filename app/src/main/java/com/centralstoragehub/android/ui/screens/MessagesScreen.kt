package com.centralstoragehub.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.centralstoragehub.android.model.HubMessage
import com.centralstoragehub.android.model.MessageChannel
import com.centralstoragehub.android.ui.HubUiState
import com.centralstoragehub.android.ui.theme.HubColors
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private sealed class ChatListItem {
    data class DateHeader(val label: String) : ChatListItem()
    data class Bubble(val msg: HubMessage) : ChatListItem()
}

private fun formatBubbleTime(iso: String): String {
    return runCatching {
        val zdt = Instant.parse(iso).atZone(ZoneId.systemDefault())
        zdt.format(DateTimeFormatter.ofPattern("h:mm a"))
    }.getOrDefault("")
}

private fun formatDateDivider(iso: String): String {
    return runCatching {
        val date = Instant.parse(iso).atZone(ZoneId.systemDefault()).toLocalDate()
        val today = LocalDate.now()
        when (date) {
            today -> "Today"
            today.minusDays(1) -> "Yesterday"
            else -> date.format(DateTimeFormatter.ofPattern("MMM d, yyyy"))
        }
    }.getOrDefault("")
}

private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val kb = bytes / 1024.0
    if (kb < 1024) return "${"%.1f".format(kb)} KB"
    val mb = kb / 1024.0
    if (mb < 1024) return "${"%.1f".format(mb)} MB"
    return "${"%.2f".format(mb / 1024.0)} GB"
}

private fun fileExtBadge(fileName: String): String {
    val ext = fileName.substringAfterLast('.', "").uppercase(Locale.US)
    return if (ext.isNotBlank() && ext.length <= 5 && ext != fileName.uppercase(Locale.US)) ext else "FILE"
}

private fun fileTypeIcon(fileName: String, mime: String?): ImageVector {
    val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
    val m = mime.orEmpty().lowercase(Locale.US)
    return when {
        ext in setOf("zip", "rar", "7z", "tar", "gz", "tgz") || m.contains("zip") || m.contains("compressed") || m.contains("rar") ->
            Icons.Outlined.FolderZip
        ext == "apk" || m.contains("android.package") ->
            Icons.Outlined.Android
        m.startsWith("image/") || ext in setOf("png", "jpg", "jpeg", "webp", "gif", "svg") ->
            Icons.Outlined.Image
        m.startsWith("video/") || ext in setOf("mp4", "mkv", "mov", "avi", "webm") ->
            Icons.Outlined.Movie
        m.startsWith("audio/") || ext in setOf("mp3", "wav", "m4a", "ogg", "flac") ->
            Icons.Outlined.AudioFile
        ext in setOf("pdf", "doc", "docx", "txt", "md", "csv", "xls", "xlsx", "ppt", "pptx") ->
            Icons.Outlined.Description
        else ->
            Icons.Outlined.InsertDriveFile
    }
}

@Composable
fun MessagesScreen(
    state: HubUiState,
    onComposerTextChange: (String) -> Unit,
    onRemovePendingAttachment: (String) -> Unit,
    onClearPendingAttachments: () -> Unit,
    onPickAttachments: () -> Unit,
    onSelectChannel: (String) -> Unit,
    onCreateChannel: (String) -> Unit,
    onRenameChannel: (String, String) -> Unit,
    onSetDefaultChannel: (String) -> Unit,
    onDeleteChannel: (String) -> Unit,
    onRefresh: () -> Unit,
    onSendMessage: (channelId: String) -> Unit,
    onDeleteMessage: (String) -> Unit,
    onDownloadAttachment: (fileId: String, fileName: String, mime: String, size: Long) -> Unit,
    onOpenSettings: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val workspace = state.messagesWorkspace

    val activeChannel = remember(workspace.channels, workspace.defaultChannelId, state.activeChannelId) {
        workspace.channels.firstOrNull { it.id == state.activeChannelId }
            ?: workspace.channels.firstOrNull { it.id == workspace.defaultChannelId }
            ?: workspace.channels.firstOrNull()
            ?: MessageChannel("general", "General")
    }

    val channelMessages = remember(workspace.messages, workspace.defaultChannelId, activeChannel.id) {
        workspace.messages.filter {
            (it.channelId.ifBlank { workspace.defaultChannelId }) == activeChannel.id
        }
    }

    val countByChannel = remember(workspace.messages, workspace.defaultChannelId) {
        workspace.messages.groupingBy { it.channelId.ifBlank { workspace.defaultChannelId } }.eachCount()
    }

    val timeline = remember(channelMessages) {
        val out = mutableListOf<ChatListItem>()
        var lastDate = ""
        for (m in channelMessages) {
            val d = formatDateDivider(m.createdAt)
            if (d.isNotBlank() && d != lastDate) {
                out.add(ChatListItem.DateHeader(d))
                lastDate = d
            }
            out.add(ChatListItem.Bubble(m))
        }
        out
    }

    val listState = rememberLazyListState()
    LaunchedEffect(timeline.size, activeChannel.id) {
        if (timeline.isNotEmpty()) {
            listState.animateScrollToItem(timeline.lastIndex)
        }
    }

    var showCreateChannelDialog by remember { mutableStateOf(false) }
    var newChannelName by remember { mutableStateOf("") }
    var showChannelMenu by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf("") }

    fun triggerSend() {
        if (state.isStagingAttachments) return
        if (state.composerText.isBlank() && state.pendingAttachments.isEmpty()) return
        onSendMessage(activeChannel.id)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(HubColors.CanvasBg)
            .imePadding()
    ) {
        // Obsidian Top Header
        Surface(color = HubColors.Obsidian, modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "ShipDeck Messages",
                                color = Color.White,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color(0x3310B981))
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "#${activeChannel.name}",
                                    color = HubColors.Emerald,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Text(
                            text = "${channelMessages.size} messages · Synced with Desktop via Drive",
                            color = Color(0xFF94A3B8),
                            fontSize = 11.5.sp
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onRefresh, enabled = state.activeAccount != null && !state.isLoadingMessages) {
                            Icon(
                                Icons.Outlined.Refresh,
                                contentDescription = "Sync",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Box {
                            IconButton(
                                onClick = { showChannelMenu = true },
                                enabled = state.activeAccount != null
                            ) {
                                Icon(
                                    Icons.Outlined.MoreVert,
                                    contentDescription = "Channel options",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            DropdownMenu(
                                expanded = showChannelMenu,
                                onDismissRequest = { showChannelMenu = false }
                            ) {
                                if (activeChannel.id != workspace.defaultChannelId) {
                                    DropdownMenuItem(
                                        text = { Text("Set #${activeChannel.name} as Default") },
                                        leadingIcon = { Icon(Icons.Outlined.StarBorder, null, modifier = Modifier.size(18.dp)) },
                                        onClick = {
                                            showChannelMenu = false
                                            onSetDefaultChannel(activeChannel.id)
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Rename Channel") },
                                    leadingIcon = { Icon(Icons.Outlined.Edit, null, modifier = Modifier.size(18.dp)) },
                                    onClick = {
                                        showChannelMenu = false
                                        renameText = activeChannel.name
                                        showRenameDialog = true
                                    }
                                )
                                if (workspace.channels.size > 1) {
                                    DropdownMenuItem(
                                        text = { Text("Delete Channel", color = HubColors.Danger) },
                                        leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null, tint = HubColors.Danger, modifier = Modifier.size(18.dp)) },
                                        onClick = {
                                            showChannelMenu = false
                                            onDeleteChannel(activeChannel.id)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Clean Horizontal Channel Chip Bar (Mobile-Edge Friendly)
        Surface(
            color = HubColors.CardBg,
            modifier = Modifier
                .fillMaxWidth()
                .border(0.5.dp, HubColors.BorderSubtle)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (ch in workspace.channels) {
                    val isSelected = ch.id == activeChannel.id
                    val isDefault = ch.id == workspace.defaultChannelId
                    val count = countByChannel[ch.id] ?: 0
                    val bg = if (isSelected) HubColors.Obsidian else Color(0xFFF1F5F9)
                    val fg = if (isSelected) Color.White else HubColors.TextPrimary

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(bg)
                            .clickable { onSelectChannel(ch.id) }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("#", color = fg.copy(alpha = 0.6f), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text(ch.name, color = fg, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        if (isDefault) {
                            Icon(
                                Icons.Filled.Star,
                                contentDescription = "Default",
                                tint = HubColors.Emerald,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                        if (count > 0) {
                            Text(
                                text = count.toString(),
                                color = if (isSelected) Color(0xFF94A3B8) else HubColors.TextMuted,
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                // New Channel Chip
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .border(1.dp, HubColors.BorderSubtle, RoundedCornerShape(999.dp))
                        .clickable(enabled = state.activeAccount != null) {
                            newChannelName = ""
                            showCreateChannelDialog = true
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = "New channel", tint = HubColors.TextSecondary, modifier = Modifier.size(14.dp))
                    Text("New", color = HubColors.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        }

        // Chat Timeline
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (state.activeAccount == null) {
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Outlined.Forum, null, tint = HubColors.TextMuted, modifier = Modifier.size(40.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("Connect Google Drive first", fontWeight = FontWeight.SemiBold, color = HubColors.TextPrimary)
                    Spacer(Modifier.height(4.dp))
                    Text("Messages and files sync privately via your Drive.", fontSize = 12.5.sp, color = HubColors.TextMuted)
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = onOpenSettings,
                        colors = ButtonDefaults.buttonColors(containerColor = HubColors.DarkCta)
                    ) {
                        Text("Open Settings")
                    }
                }
            } else if (state.isLoadingMessages && timeline.isEmpty()) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = HubColors.Emerald
                )
            } else if (timeline.isEmpty()) {
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Outlined.ChatBubbleOutline, null, tint = HubColors.TextMuted, modifier = Modifier.size(36.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("#${activeChannel.name} is empty", fontWeight = FontWeight.SemiBold, color = HubColors.TextPrimary)
                    Spacer(Modifier.height(4.dp))
                    Text("Send notes, links, ZIPs, APKs, or any file to sync with your PCs.", fontSize = 12.5.sp, color = HubColors.TextMuted)
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(timeline) { entry ->
                        when (entry) {
                            is ChatListItem.DateHeader -> {
                                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = entry.label,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = HubColors.TextMuted,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(Color(0xFFE2E8F0))
                                            .padding(horizontal = 10.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            is ChatListItem.Bubble -> {
                                val msg = entry.msg
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .widthIn(min = 120.dp, max = 300.dp)
                                            .clip(
                                                RoundedCornerShape(
                                                    topStart = 14.dp,
                                                    topEnd = 14.dp,
                                                    bottomStart = 14.dp,
                                                    bottomEnd = 4.dp
                                                )
                                            )
                                            .background(if (msg.pending) Color(0xFFF0FDF4) else HubColors.EmeraldSoft)
                                            .border(
                                                1.dp,
                                                Color(0xFFD1FAE5),
                                                RoundedCornerShape(14.dp, 14.dp, 4.dp, 14.dp)
                                            )
                                            .padding(horizontal = 12.dp, vertical = 8.dp)
                                    ) {
                                        val attachName = msg.attachmentName
                                        if (!attachName.isNullOrBlank()) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(9.dp))
                                                    .background(Color.White.copy(alpha = 0.9f))
                                                    .border(0.5.dp, HubColors.BorderSubtle, RoundedCornerShape(9.dp))
                                                    .clickable(enabled = !msg.pending && !msg.attachmentFileId.isNullOrBlank()) {
                                                        onDownloadAttachment(
                                                            msg.attachmentFileId!!,
                                                            attachName,
                                                            msg.attachmentMime ?: "application/octet-stream",
                                                            msg.attachmentSize ?: 0L
                                                        )
                                                    }
                                                    .padding(8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(
                                                    fileTypeIcon(attachName, msg.attachmentMime),
                                                    contentDescription = null,
                                                    tint = HubColors.EmeraldDark,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = attachName,
                                                        fontSize = 12.5.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = HubColors.TextPrimary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                    ) {
                                                        Text(
                                                            text = fileExtBadge(attachName),
                                                            fontSize = 9.5.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = HubColors.EmeraldDark,
                                                            modifier = Modifier
                                                                .clip(RoundedCornerShape(4.dp))
                                                                .background(HubColors.EmeraldSoft)
                                                                .padding(horizontal = 4.dp, vertical = 1.dp)
                                                        )
                                                        Text(
                                                            text = if (msg.pending) "Uploading..." else formatFileSize(msg.attachmentSize ?: 0L),
                                                            fontSize = 11.sp,
                                                            color = HubColors.TextMuted
                                                        )
                                                    }
                                                }
                                                if (!msg.pending && !msg.attachmentFileId.isNullOrBlank()) {
                                                    Icon(
                                                        Icons.Outlined.Download,
                                                        contentDescription = "Download",
                                                        tint = HubColors.Obsidian,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            }
                                            if (msg.text.isNotBlank()) Spacer(Modifier.height(6.dp))
                                        }

                                        if (msg.text.isNotBlank()) {
                                            Text(
                                                text = msg.text,
                                                fontSize = 14.sp,
                                                lineHeight = 20.sp,
                                                color = HubColors.TextPrimary
                                            )
                                        }

                                        Spacer(Modifier.height(4.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                if (msg.text.isNotBlank()) {
                                                    Icon(
                                                        Icons.Outlined.ContentCopy,
                                                        contentDescription = "Copy",
                                                        tint = HubColors.TextMuted,
                                                        modifier = Modifier
                                                            .size(14.dp)
                                                            .clickable {
                                                                clipboard.setText(AnnotatedString(msg.text))
                                                            }
                                                    )
                                                }
                                                if (!msg.pending) {
                                                    Icon(
                                                        Icons.Outlined.DeleteOutline,
                                                        contentDescription = "Delete",
                                                        tint = HubColors.TextMuted,
                                                        modifier = Modifier
                                                            .size(14.dp)
                                                            .clickable { onDeleteMessage(msg.id) }
                                                    )
                                                }
                                            }
                                            Text(
                                                text = "${msg.deviceName} · ${if (msg.pending) "Sending..." else formatBubbleTime(msg.createdAt)}",
                                                fontSize = 10.5.sp,
                                                color = HubColors.TextMuted
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // WhatsApp-Style Bottom Composer with Multi-File & Share Sheet Staging
        Surface(
            color = HubColors.CardBg,
            modifier = Modifier
                .fillMaxWidth()
                .border(0.5.dp, HubColors.BorderSubtle)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                // External Share Ready Banner
                if (state.openedFromShare && (state.pendingAttachments.isNotEmpty() || state.composerText.isNotBlank())) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFFECFDF5))
                            .border(0.5.dp, Color(0xFFA7F3D0), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Outlined.Share, null, tint = HubColors.EmeraldDark, modifier = Modifier.size(14.dp))
                            Text(
                                text = "Shared to #${activeChannel.name} · Add note or tap Send",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = HubColors.EmeraldDark
                            )
                        }
                        if (state.pendingAttachments.size > 1) {
                            Text(
                                text = "Clear all",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = HubColors.TextSecondary,
                                modifier = Modifier.clickable { onClearPendingAttachments() }
                            )
                        }
                    }
                }

                // Staging Progress Indicator (while copying large shared ZIP/video into cache)
                if (state.isStagingAttachments) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFFF1F5F9))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = HubColors.Emerald
                        )
                        Text(
                            text = "Preparing shared file(s)...",
                            fontSize = 12.sp,
                            color = HubColors.TextSecondary
                        )
                    }
                }

                // Staged Attachments Strip (supports ANY file type: ZIP, RAR, 7Z, APK, PDF, media, etc.)
                if (state.pendingAttachments.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        state.pendingAttachments.forEach { att ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(Color(0xFFF1F5F9))
                                    .border(0.5.dp, HubColors.BorderSubtle, RoundedCornerShape(9.dp))
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        fileTypeIcon(att.name, att.mimeType),
                                        contentDescription = null,
                                        tint = HubColors.EmeraldDark,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = att.name,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = HubColors.TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${fileExtBadge(att.name)} · ${formatFileSize(att.size)}",
                                            fontSize = 10.5.sp,
                                            color = HubColors.TextMuted
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { onRemovePendingAttachment(att.id) },
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Icon(Icons.Outlined.Close, contentDescription = "Remove", modifier = Modifier.size(15.dp))
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(
                        onClick = onPickAttachments,
                        enabled = state.activeAccount != null && !state.isStagingAttachments,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(Icons.Outlined.AttachFile, contentDescription = "Attach any file", tint = HubColors.TextSecondary)
                    }

                    OutlinedTextField(
                        value = state.composerText,
                        onValueChange = onComposerTextChange,
                        modifier = Modifier.weight(1f),
                        placeholder = {
                            Text(
                                text = if (state.pendingAttachments.isNotEmpty()) {
                                    "Add a caption (optional)..."
                                } else {
                                    "Message #${activeChannel.name}..."
                                },
                                fontSize = 13.5.sp
                            )
                        },
                        maxLines = 4,
                        enabled = state.activeAccount != null,
                        shape = RoundedCornerShape(22.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { triggerSend() }),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = HubColors.Emerald,
                            unfocusedBorderColor = HubColors.BorderSubtle,
                            focusedContainerColor = Color.White,
                            unfocusedContainerColor = Color(0xFFF8FAFC)
                        )
                    )

                    val canSend = state.activeAccount != null
                        && !state.isStagingAttachments
                        && (state.composerText.isNotBlank() || state.pendingAttachments.isNotEmpty())
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(if (canSend) HubColors.Obsidian else Color(0xFFCBD5E1))
                            .clickable(enabled = canSend) { triggerSend() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.AutoMirrored.Outlined.Send,
                            contentDescription = "Send",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }

    if (showCreateChannelDialog) {
        AlertDialog(
            onDismissRequest = { showCreateChannelDialog = false },
            title = { Text("New Channel") },
            text = {
                OutlinedTextField(
                    value = newChannelName,
                    onValueChange = { newChannelName = it },
                    placeholder = { Text("e.g. Phone Links, Work") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(
                    enabled = newChannelName.trim().isNotEmpty(),
                    onClick = {
                        onCreateChannel(newChannelName.trim())
                        showCreateChannelDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = HubColors.DarkCta)
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateChannelDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Rename Channel") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(
                    enabled = renameText.trim().isNotEmpty(),
                    onClick = {
                        onRenameChannel(activeChannel.id, renameText.trim())
                        showRenameDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = HubColors.DarkCta)
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("Cancel") }
            }
        )
    }
}

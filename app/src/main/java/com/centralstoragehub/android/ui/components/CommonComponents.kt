package com.centralstoragehub.android.ui.components

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.centralstoragehub.android.model.DriveAccount
import com.centralstoragehub.android.model.DriveFileItem
import com.centralstoragehub.android.model.TransferItem
import com.centralstoragehub.android.ui.theme.HubColors
import java.io.File
import java.util.Locale

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var idx = 0
    while (value >= 1024.0 && idx < units.lastIndex) {
        value /= 1024.0
        idx++
    }
    return if (idx == 0) "$bytes B" else String.format(Locale.US, "%.1f %s", value, units[idx])
}

fun formatSpeed(bps: Double): String {
    if (bps <= 1.0) return ""
    return "${formatBytes(bps.toLong())}/s"
}

fun formatEta(seconds: Long?): String {
    if (seconds == null || seconds < 0L) return ""
    return when {
        seconds < 60L -> "${seconds}s left"
        seconds < 3600L -> "${seconds / 60}m ${seconds % 60}s left"
        else -> "${seconds / 3600}h ${(seconds % 3600) / 60}m left"
    }
}

fun formatDateShort(iso: String): String {
    if (iso.length >= 10) return iso.substring(0, 10)
    return iso.ifBlank { "—" }
}

@Composable
fun ProgressRing(
    progress: Float,
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    strokeWidth: Dp = 3.dp,
    trackColor: Color = HubColors.BorderSubtle,
    progressColor: Color = HubColors.Emerald
) {
    val clamped = progress.coerceIn(0f, 1f)
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round)
            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                style = stroke
            )
            drawArc(
                color = progressColor,
                startAngle = -90f,
                sweepAngle = 360f * clamped,
                useCenter = false,
                style = stroke
            )
        }
        Text(
            text = "${(clamped * 100).toInt()}%",
            fontSize = 9.sp,
            fontWeight = FontWeight.SemiBold,
            color = HubColors.TextPrimary
        )
    }
}

@Composable
fun AppIconBox(
    localPath: String?,
    platform: String,
    size: Dp = 48.dp
) {
    val bitmap = remember(localPath) {
        if (!localPath.isNullOrBlank() && File(localPath).exists()) {
            runCatching { BitmapFactory.decodeFile(localPath)?.asImageBitmap() }.getOrNull()
        } else null
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFFF1F5F9))
            .border(1.dp, HubColors.BorderSubtle, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = if (platform == "android") Icons.Outlined.Android else Icons.Outlined.DesktopWindows,
                contentDescription = null,
                tint = HubColors.Obsidian,
                modifier = Modifier.size(size * 0.52f)
            )
        }
    }
}

fun fileIconFor(item: DriveFileItem): ImageVector {
    if (item.isFolder) return Icons.Outlined.Folder
    val lower = item.name.lowercase(Locale.US)
    val mime = item.mimeType.lowercase(Locale.US)
    return when {
        lower.endsWith(".apk") -> Icons.Outlined.Android
        lower.endsWith(".zip") || lower.endsWith(".rar") || lower.endsWith(".7z") || lower.endsWith(".tar") ->
            Icons.Outlined.FolderZip
        lower.endsWith(".pdf") || mime.contains("pdf") -> Icons.Outlined.PictureAsPdf
        mime.startsWith("image/") || lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".webp") ->
            Icons.Outlined.Image
        mime.startsWith("video/") || lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".mov") ->
            Icons.Outlined.Movie
        mime.startsWith("audio/") || lower.endsWith(".mp3") || lower.endsWith(".wav") || lower.endsWith(".flac") ->
            Icons.Outlined.AudioFile
        lower.endsWith(".doc") || lower.endsWith(".docx") || lower.endsWith(".txt") || lower.endsWith(".md") || mime.contains("document") ->
            Icons.Outlined.Description
        lower.endsWith(".xls") || lower.endsWith(".xlsx") || lower.endsWith(".csv") || mime.contains("spreadsheet") ->
            Icons.Outlined.TableChart
        lower.endsWith(".ppt") || lower.endsWith(".pptx") || mime.contains("presentation") ->
            Icons.Outlined.Slideshow
        else -> Icons.Outlined.InsertDriveFile
    }
}

@Composable
fun FileIconBadge(
    item: DriveFileItem,
    size: Dp = 42.dp
) {
    val bg = if (item.isFolder) Color(0xFFEEF2F6) else Color(0xFFF8FAFC)
    val tint = if (item.isFolder) HubColors.Obsidian else HubColors.TextSecondary
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(1.dp, HubColors.BorderSubtle, RoundedCornerShape(10.dp)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = fileIconFor(item),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(size * 0.52f)
        )
    }
}

@Composable
fun TransferDock(
    transfers: List<TransferItem>,
    onClearCompleted: () -> Unit,
    onOpenDownloaded: (TransferItem) -> Unit = {},
    onShareWhatsApp: (TransferItem) -> Unit = {},
    onShareFile: (TransferItem) -> Unit = {},
    onDeleteDownloaded: (TransferItem) -> Unit = {},
    modifier: Modifier = Modifier
) {
    if (transfers.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    val active = transfers.filter { it.status == "active" }
    val lead = active.firstOrNull() ?: transfers.first()
    val leadProgress = if (lead.totalBytes > 0) (lead.bytesDone.toFloat() / lead.totalBytes.toFloat()) else if (lead.status == "completed") 1f else 0f

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        shape = RoundedCornerShape(14.dp),
        color = HubColors.CardBg,
        border = BorderStroke(1.dp, HubColors.BorderSubtle),
        shadowElevation = 4.dp
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (lead.status == "active") {
                    ProgressRing(progress = leadProgress, size = 34.dp, strokeWidth = 3.dp)
                } else {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(if (lead.status == "error") HubColors.DangerSoft else HubColors.EmeraldSoft),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (lead.status == "error") Icons.Outlined.ErrorOutline else Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint = if (lead.status == "error") HubColors.Danger else HubColors.Emerald,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (active.size > 1) "${active.size} active transfers" else lead.fileName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val meta = buildString {
                        append(lead.message)
                        if (lead.status == "active") {
                            val sp = formatSpeed(lead.speedBps)
                            val eta = formatEta(lead.etaSeconds)
                            if (sp.isNotEmpty()) append(" · $sp")
                            if (eta.isNotEmpty()) append(" · $eta")
                        }
                    }
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = HubColors.TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (active.isEmpty()) {
                    IconButton(onClick = onClearCompleted, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.Close, contentDescription = "Clear", tint = HubColors.TextMuted, modifier = Modifier.size(18.dp))
                    }
                } else {
                    Icon(
                        imageVector = if (expanded) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess,
                        contentDescription = null,
                        tint = HubColors.TextMuted
                    )
                }
            }

            if (active.isEmpty() && lead.kind == "download" && lead.status == "completed" && !lead.downloadedUri.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = { onOpenDownloaded(lead) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = HubColors.Obsidian,
                            contentColor = Color.White
                        )
                    ) {
                        Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Open", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                    FilledTonalButton(
                        onClick = { onShareWhatsApp(lead) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = HubColors.EmeraldSoft,
                            contentColor = HubColors.Emerald
                        )
                    ) {
                        Icon(Icons.Outlined.Send, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("WhatsApp", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = { onShareFile(lead) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, HubColors.BorderSubtle)
                    ) {
                        Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(14.dp), tint = HubColors.TextPrimary)
                        Spacer(Modifier.width(4.dp))
                        Text("Share", fontSize = 11.sp, color = HubColors.TextPrimary)
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(
                        onClick = { onDeleteDownloaded(lead) },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.Outlined.DeleteOutline,
                            contentDescription = "Delete downloaded file",
                            tint = HubColors.Danger,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(HubColors.CanvasBg)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    transfers.take(6).forEach { t ->
                        val p = if (t.totalBytes > 0) (t.bytesDone.toFloat() / t.totalBytes.toFloat()).coerceIn(0f, 1f) else if (t.status == "completed") 1f else 0f
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (t.kind == "upload") Icons.Outlined.CloudUpload else Icons.Outlined.CloudDownload,
                                    contentDescription = null,
                                    tint = if (t.status == "error") HubColors.Danger else HubColors.TextSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = t.fileName,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = if (t.totalBytes > 0) "${formatBytes(t.bytesDone)} / ${formatBytes(t.totalBytes)}" else t.status,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = HubColors.TextMuted
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            LinearProgressIndicator(
                                progress = { p },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(99.dp)),
                                color = if (t.status == "error") HubColors.Danger else HubColors.Emerald,
                                trackColor = HubColors.BorderSubtle
                            )
                        }
                    }
                    if (transfers.any { it.status != "active" }) {
                        TextButton(
                            onClick = onClearCompleted,
                            modifier = Modifier.align(Alignment.End),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("Clear finished", style = MaterialTheme.typography.labelMedium, color = HubColors.TextSecondary)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileActionBottomSheet(
    item: DriveFileItem,
    onDismiss: () -> Unit,
    onDownload: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onDuplicate: () -> Unit,
    onTrash: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = HubColors.CardBg,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FileIconBadge(item = item, size = 44.dp)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            if (item.isFolder) append("Folder") else append(formatBytes(item.size))
                            append(" · Modified ${formatDateShort(item.modifiedTime)}")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = HubColors.TextMuted
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = HubColors.BorderSubtle)
            Spacer(Modifier.height(8.dp))

            if (!item.isFolder) {
                SheetActionRow(Icons.Outlined.Download, "Download to Downloads/CentralHub", onClick = {
                    onDismiss()
                    onDownload()
                })
                SheetActionRow(Icons.Outlined.ContentCopy, "Duplicate in Drive", onClick = {
                    onDismiss()
                    onDuplicate()
                })
            }
            SheetActionRow(Icons.Outlined.DriveFileRenameOutline, "Rename", onClick = {
                onDismiss()
                onRename()
            })
            SheetActionRow(Icons.Outlined.DriveFileMove, "Move to another folder", onClick = {
                onDismiss()
                onMove()
            })
            SheetActionRow(
                icon = Icons.Outlined.DeleteOutline,
                label = "Move to Trash",
                tint = HubColors.Danger,
                onClick = {
                    onDismiss()
                    onTrash()
                }
            )
        }
    }
}

@Composable
private fun SheetActionRow(
    icon: ImageVector,
    label: String,
    tint: Color = HubColors.TextPrimary,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = tint, fontWeight = FontWeight.Medium)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveSwitcherSheet(
    accounts: List<DriveAccount>,
    activeAccountId: String?,
    onSelect: (String) -> Unit,
    onAddDrive: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = HubColors.CardBg,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Connected Google Drives", style = MaterialTheme.typography.titleMedium)
            accounts.forEach { acc ->
                val isActive = acc.id == activeAccountId
                val pct = if (acc.storageLimit > 0) (acc.storageUsed.toFloat() / acc.storageLimit.toFloat()).coerceIn(0f, 1f) else 0f
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onSelect(acc.id)
                            onDismiss()
                        },
                    shape = RoundedCornerShape(12.dp),
                    color = if (isActive) HubColors.EmeraldSoft else HubColors.CanvasBg,
                    border = BorderStroke(1.dp, if (isActive) HubColors.Emerald else HubColors.BorderSubtle)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Outlined.CloudQueue,
                                contentDescription = null,
                                tint = if (isActive) HubColors.EmeraldDark else HubColors.Obsidian,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(acc.displayName.ifBlank { acc.email }, style = MaterialTheme.typography.titleSmall)
                                Text(acc.email, style = MaterialTheme.typography.bodySmall, color = HubColors.TextMuted)
                            }
                            if (isActive) {
                                Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = HubColors.Emerald, modifier = Modifier.size(20.dp))
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { pct },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(99.dp)),
                            color = HubColors.Emerald,
                            trackColor = HubColors.BorderSubtle
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "${formatBytes(acc.storageUsed)} of ${formatBytes(acc.storageLimit)} used",
                            style = MaterialTheme.typography.labelSmall,
                            color = HubColors.TextMuted
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = {
                    onDismiss()
                    onAddDrive()
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(99.dp),
                colors = ButtonDefaults.buttonColors(containerColor = HubColors.DarkCta)
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Connect Another Google Drive")
            }
        }
    }
}

@Composable
fun NewFolderDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = HubColors.CardBg,
        title = { Text("New Folder", style = MaterialTheme.typography.titleMedium) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text("Folder name") },
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = { if (name.isNotBlank()) onConfirm(name.trim()) },
                enabled = name.isNotBlank(),
                shape = RoundedCornerShape(99.dp),
                colors = ButtonDefaults.buttonColors(containerColor = HubColors.DarkCta)
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = HubColors.TextSecondary) }
        }
    )
}

@Composable
fun RenameDialog(
    currentName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember(currentName) { mutableStateOf(currentName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = HubColors.CardBg,
        title = { Text("Rename Item", style = MaterialTheme.typography.titleMedium) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text("New name") },
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = { if (name.isNotBlank()) onConfirm(name.trim()) },
                enabled = name.isNotBlank(),
                shape = RoundedCornerShape(99.dp),
                colors = ButtonDefaults.buttonColors(containerColor = HubColors.DarkCta)
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = HubColors.TextSecondary) }
        }
    )
}

@Composable
fun MoveFolderDialog(
    itemCount: Int,
    currentFolderName: String,
    folders: List<DriveFileItem>,
    isLoading: Boolean,
    canGoUp: Boolean,
    onGoUp: () -> Unit,
    onOpenFolder: (DriveFileItem) -> Unit,
    onConfirmHere: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = HubColors.CardBg,
        title = {
            Column {
                Text(
                    text = if (itemCount == 1) "Move 1 item" else "Move $itemCount items",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "Destination: $currentFolderName",
                    style = MaterialTheme.typography.bodySmall,
                    color = HubColors.TextMuted
                )
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 320.dp)) {
                if (canGoUp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onGoUp)
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.ArrowUpward, contentDescription = null, modifier = Modifier.size(18.dp), tint = HubColors.TextSecondary)
                        Spacer(Modifier.width(8.dp))
                        Text("Up one folder", style = MaterialTheme.typography.labelMedium, color = HubColors.TextSecondary)
                    }
                    HorizontalDivider(color = HubColors.BorderSubtle)
                }
                if (isLoading) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp), color = HubColors.Emerald)
                    }
                } else if (folders.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("No subfolders here", style = MaterialTheme.typography.bodySmall, color = HubColors.TextMuted)
                    }
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(folders, key = { it.id }) { folder ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenFolder(folder) }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Outlined.Folder, contentDescription = null, tint = HubColors.Obsidian, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(10.dp))
                                Text(folder.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = HubColors.TextMuted, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmHere,
                shape = RoundedCornerShape(99.dp),
                colors = ButtonDefaults.buttonColors(containerColor = HubColors.DarkCta)
            ) {
                Text("Move Here")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = HubColors.TextSecondary) }
        }
    )
}

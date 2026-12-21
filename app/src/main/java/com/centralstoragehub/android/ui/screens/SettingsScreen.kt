package com.centralstoragehub.android.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import com.centralstoragehub.android.notifications.DownloadNotificationManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.centralstoragehub.android.BuildConfig
import com.centralstoragehub.android.model.BrowseScope
import com.centralstoragehub.android.ui.HubUiState
import com.centralstoragehub.android.ui.components.formatBytes
import com.centralstoragehub.android.ui.theme.HubColors

@Composable
fun SettingsScreen(
    state: HubUiState,
    onConnectDrive: () -> Unit,
    onSetDefaultAccount: (String) -> Unit,
    onRemoveAccount: (String) -> Unit,
    onScopeChange: (BrowseScope) -> Unit,
    onSaveOAuth: (clientId: String, clientSecret: String, hubRootName: String) -> Unit,
    onImportOAuthJson: (String) -> Unit,
    onExportOAuthJson: () -> String,
    onCopyLogsText: () -> String,
    onClearLogs: () -> Unit,
    onToggleUpdateReview: (Boolean) -> Unit,
    onToggleAutoUpdate: (Boolean) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    var drivesOpen by remember { mutableStateOf(true) }
    var oauthOpen by remember { mutableStateOf(state.oauth.clientId.isBlank()) }
    var logsOpen by remember { mutableStateOf(false) }

    var clientId by remember(state.oauth.clientId) { mutableStateOf(state.oauth.clientId) }
    var clientSecret by remember(state.oauth.clientSecret) { mutableStateOf(state.oauth.clientSecret) }
    var hubRootName by remember(state.oauth.hubRootName) { mutableStateOf(state.oauth.hubRootName) }
    var showImportDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(HubColors.CanvasBg)
    ) {
        // Obsidian Header
        Surface(
            color = HubColors.Obsidian,
            shape = RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Settings, contentDescription = null, tint = HubColors.Emerald, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Settings & Diagnostics", style = MaterialTheme.typography.titleLarge, color = Color.White, modifier = Modifier.weight(1f))
                    Text("v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.labelMedium, color = Color(0xFF94A3B8))
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "Multi-account Drive sync, Desktop-compatible OAuth JSON, and live logs",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF94A3B8)
                )
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Connected Drives Accordion
            item {
                AccordionCard(
                    title = "Connected Google Drives (${state.accounts.size})",
                    icon = Icons.Outlined.CloudQueue,
                    expanded = drivesOpen,
                    onToggle = { drivesOpen = !drivesOpen }
                ) {
                    if (state.accounts.isEmpty()) {
                        Text(
                            "No Google Drive connected yet. Import your Desktop OAuth JSON below, then tap Connect.",
                            style = MaterialTheme.typography.bodySmall,
                            color = HubColors.TextMuted
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            state.accounts.forEach { acc ->
                                val pct = if (acc.storageLimit > 0) (acc.storageUsed.toFloat() / acc.storageLimit.toFloat()).coerceIn(0f, 1f) else 0f
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = HubColors.CanvasBg,
                                    border = BorderStroke(1.dp, HubColors.BorderSubtle),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(acc.displayName.ifBlank { acc.email }, style = MaterialTheme.typography.titleSmall)
                                                Text(acc.email, style = MaterialTheme.typography.bodySmall, color = HubColors.TextMuted)
                                            }
                                            IconButton(onClick = { onSetDefaultAccount(acc.id) }, modifier = Modifier.size(34.dp)) {
                                                Icon(
                                                    imageVector = if (acc.isDefault) Icons.Outlined.Star else Icons.Outlined.StarBorder,
                                                    contentDescription = "Default",
                                                    tint = if (acc.isDefault) HubColors.Emerald else HubColors.TextMuted
                                                )
                                            }
                                            IconButton(onClick = { onRemoveAccount(acc.id) }, modifier = Modifier.size(34.dp)) {
                                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Disconnect", tint = HubColors.Danger)
                                            }
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        LinearProgressIndicator(
                                            progress = { pct },
                                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(99.dp)),
                                            color = HubColors.Emerald,
                                            trackColor = HubColors.BorderSubtle
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            "${formatBytes(acc.storageUsed)} of ${formatBytes(acc.storageLimit)} used · Hub: ${acc.hubFolderName}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = HubColors.TextMuted
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = onConnectDrive,
                        enabled = !state.isConnectingDrive,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(99.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = HubColors.DarkCta)
                    ) {
                        if (state.isConnectingDrive) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Waiting for Google Sign-In...")
                        } else {
                            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Connect Google Drive")
                        }
                    }
                }
            }

            // 2. Explorer Scope Card
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = HubColors.CardBg,
                    border = BorderStroke(1.dp, HubColors.BorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Explorer Root Scope", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Browse only your clean Central Hub folder or switch to Full Google Drive.",
                            style = MaterialTheme.typography.bodySmall,
                            color = HubColors.TextMuted
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            ScopeChip(
                                label = "Central Hub",
                                selected = state.scope == BrowseScope.HUB,
                                onClick = { onScopeChange(BrowseScope.HUB) },
                                modifier = Modifier.weight(1f)
                            )
                            ScopeChip(
                                label = "Full Drive",
                                selected = state.scope == BrowseScope.DRIVE,
                                onClick = { onScopeChange(BrowseScope.DRIVE) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            // 2b. App Store & Update Behavior
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = HubColors.CardBg,
                    border = BorderStroke(1.dp, Color(0xFFE2E8F0))
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Outlined.SystemUpdate,
                                contentDescription = null,
                                tint = HubColors.Emerald,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                "App Store & Updates",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = HubColors.Obsidian
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    "Review Changelog Before Updating",
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    color = HubColors.Obsidian
                                )
                                Text(
                                    "Show all accumulated upgrades, release notes, and version picker when tapping Update (default: On).",
                                    fontSize = 11.5.sp,
                                    color = HubColors.TextMuted
                                )
                            }
                            Switch(
                                checked = state.showUpdateReview,
                                onCheckedChange = onToggleUpdateReview
                            )
                        }
                        HorizontalDivider(color = Color(0xFFE2E8F0))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    "Auto-Update Installed Apps",
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    color = HubColors.Obsidian
                                )
                                Text(
                                    "Automatically download updates when found and open the 1-tap Android install prompt (default: Off).",
                                    fontSize = 11.5.sp,
                                    color = HubColors.TextMuted
                                )
                            }
                            Switch(
                                checked = state.autoUpdateApps,
                                onCheckedChange = onToggleAutoUpdate
                            )
                        }
                        HorizontalDivider(color = Color(0xFFE2E8F0))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    "Hide Persistent Sync Notification",
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    color = HubColors.Obsidian
                                )
                                Text(
                                    "Turn off only the background sync status bar item while keeping New Messages popups ON.",
                                    fontSize = 11.5.sp,
                                    color = HubColors.TextMuted
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    DownloadNotificationManager.ensureChannels(context)
                                    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                                            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                            putExtra(Settings.EXTRA_CHANNEL_ID, DownloadNotificationManager.CHANNEL_SYNC_BG)
                                        }
                                    } else {
                                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                        }
                                    }
                                    runCatching { context.startActivity(intent) }
                                },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text("Hide", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            // 3. Google OAuth Setup Accordion
            item {
                AccordionCard(
                    title = "Google OAuth Credentials",
                    icon = Icons.Outlined.VpnKey,
                    expanded = oauthOpen,
                    onToggle = { oauthOpen = !oauthOpen }
                ) {
                    Text(
                        "Reuse the exact same Desktop OAuth JSON from your Windows PC (Settings -> Copy JSON -> Paste here).",
                        style = MaterialTheme.typography.bodySmall,
                        color = HubColors.TextSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                val pasted = clipboard.getText()?.text.orEmpty()
                                if (pasted.trim().startsWith("{")) {
                                    onImportOAuthJson(pasted)
                                } else {
                                    showImportDialog = true
                                }
                            },
                            shape = RoundedCornerShape(99.dp),
                            border = BorderStroke(1.dp, HubColors.BorderSubtle),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp), tint = HubColors.TextPrimary)
                            Spacer(Modifier.width(6.dp))
                            Text("Import JSON", color = HubColors.TextPrimary, style = MaterialTheme.typography.labelMedium)
                        }
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(onExportOAuthJson()))
                            },
                            shape = RoundedCornerShape(99.dp),
                            border = BorderStroke(1.dp, HubColors.BorderSubtle),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp), tint = HubColors.TextPrimary)
                            Spacer(Modifier.width(6.dp))
                            Text("Copy JSON", color = HubColors.TextPrimary, style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = clientId,
                        onValueChange = { clientId = it },
                        label = { Text("OAuth Client ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = clientSecret,
                        onValueChange = { clientSecret = it },
                        label = { Text("OAuth Client Secret (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = hubRootName,
                        onValueChange = { hubRootName = it },
                        label = { Text("Hub Folder Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { onSaveOAuth(clientId, clientSecret, hubRootName) },
                        shape = RoundedCornerShape(99.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = HubColors.DarkCta),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Save OAuth Config")
                    }
                }
            }

            // 4. Activity & Error Log Accordion (Copyable)
            item {
                AccordionCard(
                    title = "Activity & Error Log (${state.logs.size})",
                    icon = Icons.Outlined.Terminal,
                    expanded = logsOpen,
                    onToggle = { logsOpen = !logsOpen }
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { clipboard.setText(AnnotatedString(onCopyLogsText())) },
                            shape = RoundedCornerShape(99.dp),
                            border = BorderStroke(1.dp, HubColors.BorderSubtle)
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp), tint = HubColors.TextPrimary)
                            Spacer(Modifier.width(6.dp))
                            Text("Copy Log", color = HubColors.TextPrimary, style = MaterialTheme.typography.labelMedium)
                        }
                        TextButton(onClick = onClearLogs) {
                            Text("Clear", color = HubColors.TextMuted)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    if (state.logs.isEmpty()) {
                        Text("No events logged yet.", style = MaterialTheme.typography.bodySmall, color = HubColors.TextMuted)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            state.logs.take(40).forEach { entry ->
                                val tint = when (entry.level) {
                                    "error" -> HubColors.Danger
                                    "success" -> HubColors.EmeraldDark
                                    else -> HubColors.TextMuted
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = HubColors.CanvasBg,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(8.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = entry.timestamp,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 11.sp,
                                                color = HubColors.TextMuted
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = entry.title,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = tint,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (entry.detail.isNotBlank()) {
                                            Text(
                                                text = entry.detail,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 11.sp,
                                                color = HubColors.TextSecondary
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
    }

    if (showImportDialog) {
        var rawJson by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            containerColor = HubColors.CardBg,
            title = { Text("Paste OAuth JSON", style = MaterialTheme.typography.titleMedium) },
            text = {
                OutlinedTextField(
                    value = rawJson,
                    onValueChange = { rawJson = it },
                    label = { Text("JSON from Windows Desktop app") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showImportDialog = false
                        onImportOAuthJson(rawJson)
                    },
                    enabled = rawJson.isNotBlank(),
                    shape = RoundedCornerShape(99.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = HubColors.DarkCta)
                ) {
                    Text("Import")
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) { Text("Cancel", color = HubColors.TextSecondary) }
            }
        )
    }
}

@Composable
private fun ScopeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(99.dp),
        color = if (selected) HubColors.DarkCta else HubColors.CanvasBg,
        border = BorderStroke(1.dp, if (selected) HubColors.DarkCta else HubColors.BorderSubtle),
        modifier = modifier
    ) {
        Box(modifier = Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) Color.White else HubColors.TextSecondary,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun AccordionCard(
    title: String,
    icon: ImageVector,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = HubColors.CardBg,
        border = BorderStroke(1.dp, HubColors.BorderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(icon, contentDescription = null, tint = HubColors.Obsidian, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Icon(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = HubColors.TextMuted
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 14.dp)
                ) {
                    HorizontalDivider(color = HubColors.BorderSubtle)
                    Spacer(Modifier.height(12.dp))
                    content()
                }
            }
        }
    }
}

package com.centralstoragehub.android.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.centralstoragehub.android.BuildConfig
import com.centralstoragehub.android.model.InstalledAppRecord
import com.centralstoragehub.android.model.StoreApp
import com.centralstoragehub.android.model.StoreRelease
import com.centralstoragehub.android.ui.HubUiState
import com.centralstoragehub.android.ui.components.AppIconBox
import com.centralstoragehub.android.ui.components.formatBytes
import com.centralstoragehub.android.ui.components.formatDateShort
import com.centralstoragehub.android.ui.theme.HubColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppStoreScreen(
    state: HubUiState,
    onRefresh: () -> Unit,
    onFilterChange: (String) -> Unit,
    onOpenInstallPermission: () -> Unit,
    onInstallRelease: (StoreApp, StoreRelease) -> Unit,
    onLaunchApp: (StoreApp) -> Unit,
    onOpenSettings: () -> Unit
) {
    var reviewUpdateApp by remember { mutableStateOf<StoreApp?>(null) }

    val visibleApps = remember(state.storeCatalog.apps, state.storePlatformFilter) {
        when (state.storePlatformFilter) {
            "android" -> state.storeCatalog.apps.filter { it.platform == "android" }
            "windows" -> state.storeCatalog.apps.filter { it.platform == "windows" }
            else -> state.storeCatalog.apps
        }
    }
    val androidApps = remember(state.storeCatalog.apps) {
        state.storeCatalog.apps.filter { it.platform == "android" }
    }
    val installedCount = remember(androidApps, state.installedApps) {
        androidApps.count { state.installedApps[it.appId] != null }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(HubColors.CanvasBg)
    ) {
        // Obsidian Store Hero Card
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
                    Icon(
                        imageVector = Icons.Outlined.Storefront,
                        contentDescription = null,
                        tint = HubColors.Emerald,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Private App Store",
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        shape = RoundedCornerShape(99.dp),
                        color = HubColors.EmeraldSoft
                    ) {
                        Text(
                            text = "v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.labelSmall,
                            color = HubColors.EmeraldDark,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    IconButton(onClick = onRefresh, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh", tint = Color.White)
                    }
                }

                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Synced with hidden .CentralAppStore on Google Drive",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF94A3B8)
                )

                Spacer(Modifier.height(14.dp))

                // KPI Telemetry Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StoreStatPill("CATALOG", "${state.storeCatalog.apps.size}", Modifier.weight(1f))
                    StoreStatPill("INSTALLED", "$installedCount", Modifier.weight(1f))
                    StoreStatPill(
                        label = "UPDATES",
                        value = "${state.androidUpdatesCount}",
                        modifier = Modifier.weight(1f),
                        highlight = state.androidUpdatesCount > 0
                    )
                }
            }
        }

        // Vivo / Android Unknown Sources Permission Banner
        if (!state.canInstallApks) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                shape = RoundedCornerShape(14.dp),
                color = HubColors.WarningSoft,
                border = BorderStroke(1.dp, Color(0xFFFCD34D))
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Security, contentDescription = null, tint = HubColors.Warning, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Allow APK Installs", style = MaterialTheme.typography.titleSmall, color = HubColors.TextPrimary)
                        Text(
                            "Enable 'Install unknown apps' once for 1-tap installs and updates.",
                            style = MaterialTheme.typography.bodySmall,
                            color = HubColors.TextSecondary
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = onOpenInstallPermission,
                        shape = RoundedCornerShape(99.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = HubColors.DarkCta),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("Allow", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        // Platform Filter Pills
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val filters = listOf(
                "android" to "Android APK",
                "all" to "All Platforms",
                "windows" to "Windows Desktop"
            )
            items(filters) { (key, label) ->
                val active = state.storePlatformFilter == key
                Surface(
                    onClick = { onFilterChange(key) },
                    shape = RoundedCornerShape(99.dp),
                    color = if (active) HubColors.DarkCta else HubColors.CardBg,
                    border = BorderStroke(1.dp, if (active) HubColors.DarkCta else Color(0xFFE2E8F0)Subtle)
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (active) Color.White else HubColors.TextSecondary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                    )
                }
            }
        }

        // App Catalog List
        if (state.activeAccount == null) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Outlined.CloudOff, contentDescription = null, tint = HubColors.TextMuted, modifier = Modifier.size(40.dp))
                    Spacer(Modifier.height(10.dp))
                    Text("Connect Google Drive first", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = onOpenSettings,
                        shape = RoundedCornerShape(99.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = HubColors.DarkCta)
                    ) {
                        Text("Open Settings")
                    }
                }
            }
        } else {
            PullToRefreshBox(
                isRefreshing = state.isLoadingStore,
                onRefresh = onRefresh,
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) {
                if (visibleApps.isEmpty() && !state.isLoadingStore) {
                    Box(modifier = Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Outlined.Inventory2, contentDescription = null, tint = HubColors.TextMuted, modifier = Modifier.size(44.dp))
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = if (state.storePlatformFilter == "android") "No Android APKs published yet" else "No apps in catalog",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Publish any Android APK from your Windows PC's ShipDeck App Store and pull down to refresh.",
                                style = MaterialTheme.typography.bodySmall,
                                color = HubColors.TextMuted
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(visibleApps, key = { it.appId }) { app ->
                            StoreAppCard(
                                app = app,
                                installed = state.installedApps[app.appId],
                                isBusy = state.installingAppId == app.appId,
                                onInstallRelease = { rel ->
                                    val instRec = state.installedApps[app.appId]
                                    val isLatest = app.releases.firstOrNull()?.version == rel.version
                                    val hasUpd = instRec != null && app.latestVersion.isNotBlank() && instRec.installedVersion != app.latestVersion
                                    if (state.showUpdateReview && isLatest && (hasUpd || app.releases.size > 1)) {
                                        reviewUpdateApp = app
                                    } else {
                                        onInstallRelease(app, rel)
                                    }
                                },
                                onLaunch = { onLaunchApp(app) }
                            )
                        }
                    }
                }
            }
        }
    }

    reviewUpdateApp?.let { targetApp ->
        UpdateReviewDialog(
            app = targetApp,
            installed = state.installedApps[targetApp.appId],
            onDismiss = { reviewUpdateApp = null },
            onInstall = { rel ->
                reviewUpdateApp = null
                onInstallRelease(targetApp, rel)
            }
        )
    }
}

@Composable
private fun UpdateReviewDialog(
    app: StoreApp,
    installed: InstalledAppRecord?,
    onDismiss: () -> Unit,
    onInstall: (StoreRelease) -> Unit
) {
    var showEarlier by remember { mutableStateOf(false) }
    val releases = app.releases
    val latest = releases.firstOrNull()
    val curIdx = if (installed != null) releases.indexOfFirst { it.version == installed.installedVersion } else -1
    val accumulated = when {
        curIdx > 0 -> releases.subList(0, curIdx)
        curIdx == 0 -> emptyList()
        else -> releases.take(1)
    }
    val earlier = when {
        curIdx > 0 -> releases.subList(curIdx, releases.size)
        curIdx == 0 -> releases
        else -> releases.drop(1)
    }
    val primaryList = if (accumulated.isNotEmpty()) accumulated else releases.take(1)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = HubColors.CardBg,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Review Update · ${app.name}",
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    color = HubColors.Obsidian
                )
                Text(
                    text = buildString {
                        if (installed != null) {
                            append("v${installed.installedVersion} → v${app.latestVersion}")
                        } else {
                            append("Latest v${app.latestVersion}")
                        }
                        if (accumulated.size > 1) {
                            append(" · ${accumulated.size} accumulated upgrades")
                        }
                    },
                    fontSize = 12.sp,
                    color = HubColors.Emerald,
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        text = {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(primaryList) { rel ->
                    val isLatest = latest != null && rel.version == latest.version
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isLatest) Color(0xFFF0FDF4) else HubColors.CanvasBg,
                        border = BorderStroke(1.dp, if (isLatest) Color(0xFF86EFAC) else Color(0xFFE2E8F0))
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = if (isLatest) "v${rel.version} · Latest" else "v${rel.version}",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.5.sp,
                                        color = HubColors.Obsidian
                                    )
                                    Text(
                                        text = "${formatDateShort(rel.publishedAt)} · ${formatBytes(rel.size)}",
                                        fontSize = 11.sp,
                                        color = HubColors.TextMuted
                                    )
                                }
                                OutlinedButton(
                                    onClick = { onInstall(rel) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text("Install", fontSize = 11.5.sp)
                                }
                            }
                            Text(
                                text = rel.releaseNotes.ifBlank { "No release notes provided for this version." },
                                fontSize = 12.sp,
                                color = Color(0xFF334155)
                            )
                        }
                    }
                }
                if (earlier.isNotEmpty()) {
                    item {
                        TextButton(onClick = { showEarlier = !showEarlier }) {
                            Text(
                                if (showEarlier) "Hide Earlier Versions" else "Choose Specific Previous Version (${earlier.size})",
                                fontSize = 12.sp,
                                color = HubColors.Obsidian
                            )
                        }
                    }
                    if (showEarlier) {
                        items(earlier) { rel ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = HubColors.CardBg,
                                border = BorderStroke(1.dp, Color(0xFFE2E8F0))
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text("v${rel.version}", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = HubColors.Obsidian)
                                        if (rel.releaseNotes.isNotBlank()) {
                                            Text(rel.releaseNotes, fontSize = 11.5.sp, color = HubColors.TextMuted, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = { onInstall(rel) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text(if (installed?.installedVersion == rel.version) "Reinstall" else "Install", fontSize = 11.5.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (latest != null) {
                Button(
                    onClick = { onInstall(latest) },
                    colors = ButtonDefaults.buttonColors(containerColor = HubColors.Emerald, contentColor = Color.White)
                ) {
                    Text("Update to Latest (v${latest.version})")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = HubColors.TextMuted)
            }
        }
    )
}

@Composable
private fun StoreStatPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    highlight: Boolean = false
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = HubColors.ObsidianElevated,
        border = BorderStroke(1.dp, if (highlight) HubColors.Emerald else Color(0xFF334155))
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
            Text(label, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF94A3B8))
            Spacer(Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = if (highlight) HubColors.Emerald else Color.White,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun StoreAppCard(
    app: StoreApp,
    installed: InstalledAppRecord?,
    isBusy: Boolean,
    onInstallRelease: (StoreRelease) -> Unit,
    onLaunch: () -> Unit
) {
    var historyExpanded by remember { mutableStateOf(false) }
    val latestRelease = app.releases.firstOrNull { it.version == app.latestVersion } ?: app.releases.firstOrNull()
    val isAndroid = app.platform == "android"
    val hasUpdate = isAndroid && installed != null && app.latestVersion.isNotBlank() && installed.installedVersion != app.latestVersion
    val isUpToDate = isAndroid && installed != null && !hasUpdate

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = HubColors.CardBg,
        border = BorderStroke(1.dp, Color(0xFFE2E8F0)Subtle)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                AppIconBox(localPath = app.localIconPath, platform = app.platform, size = 50.dp)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = app.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            append("Latest v${app.latestVersion}")
                            if (latestRelease != null && latestRelease.size > 0) {
                                append(" · ${formatBytes(latestRelease.size)}")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = HubColors.TextMuted
                    )
                }
                Spacer(Modifier.width(8.dp))
                val (badgeText, badgeBg, badgeFg) = when {
                    !isAndroid -> Triple("Windows PC", Color(0xFFF1F5F9), HubColors.TextSecondary)
                    hasUpdate -> Triple("Update", HubColors.WarningSoft, HubColors.Warning)
                    isUpToDate -> Triple("Up to date", HubColors.EmeraldSoft, HubColors.EmeraldDark)
                    else -> Triple("Not installed", Color(0xFFF1F5F9), HubColors.TextMuted)
                }
                Surface(shape = RoundedCornerShape(99.dp), color = badgeBg) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeFg,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }

            if (app.description.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = app.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = HubColors.TextSecondary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.height(12.dp))

            // Action Buttons
            if (isAndroid) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (hasUpdate && latestRelease != null) {
                        Button(
                            onClick = { onInstallRelease(latestRelease) },
                            enabled = !isBusy,
                            shape = RoundedCornerShape(99.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = HubColors.Emerald),
                            modifier = Modifier.weight(1f)
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Outlined.SystemUpdate, contentDescription = null, modifier = Modifier.size(17.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text("Update to v${app.latestVersion}")
                        }
                        OutlinedButton(
                            onClick = onLaunch,
                            shape = RoundedCornerShape(99.dp),
                            border = BorderStroke(1.dp, Color(0xFFE2E8F0)Subtle)
                        ) {
                            Text("Open", color = HubColors.TextPrimary)
                        }
                    } else if (isUpToDate) {
                        Button(
                            onClick = onLaunch,
                            shape = RoundedCornerShape(99.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = HubColors.DarkCta),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Open")
                        }
                        if (latestRelease != null) {
                            OutlinedButton(
                                onClick = { onInstallRelease(latestRelease) },
                                enabled = !isBusy,
                                shape = RoundedCornerShape(99.dp),
                                border = BorderStroke(1.dp, Color(0xFFE2E8F0)Subtle)
                            ) {
                                Text("Reinstall", color = HubColors.TextSecondary)
                            }
                        }
                    } else if (latestRelease != null) {
                        Button(
                            onClick = { onInstallRelease(latestRelease) },
                            enabled = !isBusy,
                            shape = RoundedCornerShape(99.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = HubColors.DarkCta),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text("Install v${app.latestVersion}")
                        }
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = HubColors.CanvasBg,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.DesktopWindows, contentDescription = null, tint = HubColors.TextMuted, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Installable from ShipDeck on Windows PC",
                            style = MaterialTheme.typography.bodySmall,
                            color = HubColors.TextMuted
                        )
                    }
                }
            }

            // Collapsible Version History Accordion
            if (app.releases.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = Color(0xFFE2E8F0)Subtle)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { historyExpanded = !historyExpanded }
                        .padding(top = 10.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.History, contentDescription = null, tint = HubColors.TextMuted, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Version History (${app.releases.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = HubColors.TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = if (historyExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = null,
                        tint = HubColors.TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }

                AnimatedVisibility(visible = historyExpanded) {
                    Column(
                        modifier = Modifier.padding(top = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        app.releases.forEach { rel ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = HubColors.CanvasBg,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "v${rel.version} · ${formatDateShort(rel.publishedAt)}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        if (rel.releaseNotes.isNotBlank()) {
                                            Text(
                                                text = rel.releaseNotes,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = HubColors.TextSecondary
                                            )
                                        }
                                        Text(
                                            text = "${formatBytes(rel.size)} · ${rel.fileName}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = HubColors.TextMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (isAndroid) {
                                        TextButton(
                                            onClick = { onInstallRelease(rel) },
                                            enabled = !isBusy
                                        ) {
                                            Text("Install", color = HubColors.EmeraldDark, fontWeight = FontWeight.SemiBold)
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
}

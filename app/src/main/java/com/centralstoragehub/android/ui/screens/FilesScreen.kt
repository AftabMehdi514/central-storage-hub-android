package com.centralstoragehub.android.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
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
import com.centralstoragehub.android.model.*
import com.centralstoragehub.android.ui.HubUiState
import com.centralstoragehub.android.ui.components.*
import com.centralstoragehub.android.ui.theme.HubColors
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun FilesScreen(
    state: HubUiState,
    onRefresh: () -> Unit,
    onSelectAccount: (String) -> Unit,
    onAddDrive: () -> Unit,
    onOpenSettings: () -> Unit,
    onSearchChange: (String) -> Unit,
    onViewModeChange: (ViewMode) -> Unit,
    onCategoryChange: (CategoryFilter) -> Unit,
    onOpenFolder: (DriveFileItem) -> Unit,
    onNavigateBreadcrumb: (Int) -> Unit,
    onNavigateUp: () -> Boolean,
    onToggleSelect: (String) -> Unit,
    onClearSelection: () -> Unit,
    onUploadClick: () -> Unit,
    onCreateFolder: (String) -> Unit,
    onDownloadItems: (List<DriveFileItem>) -> Unit,
    onRenameItem: (DriveFileItem, String) -> Unit,
    onDuplicateItem: (DriveFileItem) -> Unit,
    onStartMove: (List<DriveFileItem>) -> Unit,
    onTrashItems: (List<DriveFileItem>) -> Unit
) {
    var showDriveSheet by remember { mutableStateOf(false) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var actionSheetItem by remember { mutableStateOf<DriveFileItem?>(null) }
    var renameTarget by remember { mutableStateOf<DriveFileItem?>(null) }
    var showFabMenu by remember { mutableStateOf(false) }

    BackHandler(enabled = state.selectedIds.isNotEmpty() || state.breadcrumbs.size > 1) {
        if (state.selectedIds.isNotEmpty()) {
            onClearSelection()
        } else {
            onNavigateUp()
        }
    }

    val filteredFiles = remember(state.files, state.searchQuery, state.categoryFilter) {
        val q = state.searchQuery.trim().lowercase(Locale.US)
        state.files.filter { item ->
            val matchesQuery = q.isEmpty() || item.name.lowercase(Locale.US).contains(q)
            val lower = item.name.lowercase(Locale.US)
            val mime = item.mimeType.lowercase(Locale.US)
            val matchesCat = when (state.categoryFilter) {
                CategoryFilter.ALL -> true
                CategoryFilter.FOLDERS -> item.isFolder
                CategoryFilter.DOCS -> !item.isFolder && (
                    lower.endsWith(".pdf") || lower.endsWith(".doc") || lower.endsWith(".docx") ||
                        lower.endsWith(".xls") || lower.endsWith(".xlsx") || lower.endsWith(".ppt") ||
                        lower.endsWith(".pptx") || lower.endsWith(".txt") || lower.endsWith(".md") ||
                        mime.contains("document") || mime.contains("pdf") || mime.contains("spreadsheet")
                    )
                CategoryFilter.MEDIA -> !item.isFolder && (
                    mime.startsWith("image/") || mime.startsWith("video/") || mime.startsWith("audio/") ||
                        lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
                        lower.endsWith(".mp4") || lower.endsWith(".mp3") || lower.endsWith(".webp")
                    )
            }
            matchesQuery && matchesCat
        }
    }

    val activeAccount = state.activeAccount

    Box(modifier = Modifier.fillMaxSize().background(HubColors.CanvasBg)) {
        if (activeAccount == null) {
            EmptyNoDriveCard(
                hasOAuth = state.oauth.clientId.isNotBlank(),
                isConnecting = state.isConnectingDrive,
                onConnectDrive = onAddDrive,
                onOpenSettings = onOpenSettings
            )
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top Obsidian Header (or Contextual Multi-Select Bar)
                if (state.selectedIds.isNotEmpty()) {
                    val selectedItems = state.files.filter { it.id in state.selectedIds }
                    Surface(
                        color = HubColors.Obsidian,
                        shape = RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = onClearSelection) {
                                Icon(Icons.Outlined.Close, contentDescription = "Cancel", tint = Color.White)
                            }
                            Text(
                                text = "${selectedItems.size} selected",
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { onDownloadItems(selectedItems) }) {
                                Icon(Icons.Outlined.Download, contentDescription = "Download", tint = Color.White)
                            }
                            IconButton(onClick = { onStartMove(selectedItems) }) {
                                Icon(Icons.Outlined.DriveFileMove, contentDescription = "Move", tint = Color.White)
                            }
                            IconButton(onClick = { onTrashItems(selectedItems) }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Trash", tint = Color(0xFFFCA5A5))
                            }
                        }
                    }
                } else {
                    Surface(
                        color = HubColors.Obsidian,
                        shape = RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Surface(
                                    onClick = { showDriveSheet = true },
                                    shape = RoundedCornerShape(99.dp),
                                    color = HubColors.ObsidianElevated,
                                    border = BorderStroke(1.dp, Color(0xFF334155)),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(HubColors.Emerald)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = activeAccount.displayName.ifBlank { "Central Storage Hub" },
                                                style = MaterialTheme.typography.titleSmall,
                                                color = Color.White,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${activeAccount.email} · ${formatBytes(activeAccount.storageUsed)} / ${formatBytes(activeAccount.storageLimit)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color(0xFF94A3B8),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Icon(
                                            Icons.Outlined.KeyboardArrowDown,
                                            contentDescription = "Switch drive",
                                            tint = Color(0xFFCBD5E1),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Spacer(Modifier.width(8.dp))
                                IconButton(
                                    onClick = {
                                        onViewModeChange(if (state.viewMode == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST)
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (state.viewMode == ViewMode.LIST) Icons.Outlined.GridView else Icons.Outlined.ViewList,
                                        contentDescription = "Toggle layout",
                                        tint = Color.White
                                    )
                                }
                                IconButton(onClick = onRefresh) {
                                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh", tint = Color.White)
                                }
                            }

                            Spacer(Modifier.height(10.dp))

                            // Search Input inside Obsidian Header
                            OutlinedTextField(
                                value = state.searchQuery,
                                onValueChange = onSearchChange,
                                placeholder = {
                                    Text("Search in ${state.breadcrumbs.lastOrNull()?.name ?: "folder"}...", color = Color(0xFF94A3B8), style = MaterialTheme.typography.bodyMedium)
                                },
                                leadingIcon = {
                                    Icon(Icons.Outlined.Search, contentDescription = null, tint = Color(0xFF94A3B8), modifier = Modifier.size(20.dp))
                                },
                                trailingIcon = {
                                    if (state.searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { onSearchChange("") }) {
                                            Icon(Icons.Outlined.Close, contentDescription = "Clear", tint = Color(0xFF94A3B8), modifier = Modifier.size(18.dp))
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = HubColors.ObsidianElevated,
                                    unfocusedContainerColor = HubColors.ObsidianElevated,
                                    focusedBorderColor = HubColors.Emerald,
                                    unfocusedBorderColor = Color(0xFF334155),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    cursorColor = HubColors.Emerald
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                // Breadcrumbs Strip
                if (state.breadcrumbs.isNotEmpty()) {
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        itemsIndexed(state.breadcrumbs) { idx, node ->
                            val isLast = idx == state.breadcrumbs.lastIndex
                            Text(
                                text = node.name,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isLast) HubColors.TextPrimary else HubColors.TextMuted,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable(enabled = !isLast) { onNavigateBreadcrumb(idx) }
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                            )
                            if (!isLast) {
                                Icon(
                                    Icons.Outlined.ChevronRight,
                                    contentDescription = null,
                                    tint = HubColors.TextMuted,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                // Category Filter Pills
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp)
                        .padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val chips = listOf(
                        CategoryFilter.ALL to "All",
                        CategoryFilter.FOLDERS to "Folders",
                        CategoryFilter.DOCS to "Docs",
                        CategoryFilter.MEDIA to "Media"
                    )
                    items(chips) { (cat, label) ->
                        val active = state.categoryFilter == cat
                        Surface(
                            onClick = { onCategoryChange(cat) },
                            shape = RoundedCornerShape(99.dp),
                            color = if (active) HubColors.DarkCta else HubColors.CardBg,
                            border = BorderStroke(1.dp, if (active) HubColors.DarkCta else HubColors.BorderSubtle)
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

                // File List or Grid with Pull-to-Refresh
                PullToRefreshBox(
                    isRefreshing = state.isLoadingFiles,
                    onRefresh = onRefresh,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) {
                    if (filteredFiles.isEmpty() && !state.isLoadingFiles) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                                Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = HubColors.TextMuted, modifier = Modifier.size(44.dp))
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = if (state.searchQuery.isNotBlank()) "No matching files" else "This folder is empty",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "Tap + to upload files or create a folder.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = HubColors.TextMuted
                                )
                            }
                        }
                    } else if (state.viewMode == ViewMode.LIST) {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 92.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(filteredFiles, key = { it.id }) { item ->
                                val selected = item.id in state.selectedIds
                                FileListRow(
                                    item = item,
                                    selected = selected,
                                    onClick = {
                                        if (state.selectedIds.isNotEmpty()) {
                                            onToggleSelect(item.id)
                                        } else if (item.isFolder) {
                                            onOpenFolder(item)
                                        } else {
                                            actionSheetItem = item
                                        }
                                    },
                                    onLongClick = { onToggleSelect(item.id) },
                                    onMoreClick = { actionSheetItem = item }
                                )
                            }
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 92.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(filteredFiles, key = { it.id }) { item ->
                                val selected = item.id in state.selectedIds
                                FileGridCard(
                                    item = item,
                                    selected = selected,
                                    onClick = {
                                        if (state.selectedIds.isNotEmpty()) {
                                            onToggleSelect(item.id)
                                        } else if (item.isFolder) {
                                            onOpenFolder(item)
                                        } else {
                                            actionSheetItem = item
                                        }
                                    },
                                    onLongClick = { onToggleSelect(item.id) },
                                    onMoreClick = { actionSheetItem = item }
                                )
                            }
                        }
                    }
                }
            }

            // Floating Action Button Menu
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
            ) {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (showFabMenu) {
                        SmallFabPill(
                            icon = Icons.Outlined.CreateNewFolder,
                            label = "New Folder",
                            onClick = {
                                showFabMenu = false
                                showNewFolderDialog = true
                            }
                        )
                        SmallFabPill(
                            icon = Icons.Outlined.CloudUpload,
                            label = "Upload Files",
                            onClick = {
                                showFabMenu = false
                                onUploadClick()
                            }
                        )
                    }
                    FloatingActionButton(
                        onClick = { showFabMenu = !showFabMenu },
                        containerColor = HubColors.DarkCta,
                        contentColor = Color.White,
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(
                            imageVector = if (showFabMenu) Icons.Outlined.Close else Icons.Outlined.Add,
                            contentDescription = "Add"
                        )
                    }
                }
            }
        }
    }

    if (showDriveSheet) {
        DriveSwitcherSheet(
            accounts = state.accounts,
            activeAccountId = state.activeAccountId,
            onSelect = onSelectAccount,
            onAddDrive = onAddDrive,
            onDismiss = { showDriveSheet = false }
        )
    }

    if (showNewFolderDialog) {
        NewFolderDialog(
            onDismiss = { showNewFolderDialog = false },
            onConfirm = { name ->
                showNewFolderDialog = false
                onCreateFolder(name)
            }
        )
    }

    actionSheetItem?.let { item ->
        FileActionBottomSheet(
            item = item,
            onDismiss = { actionSheetItem = null },
            onDownload = { onDownloadItems(listOf(item)) },
            onRename = { renameTarget = item },
            onMove = { onStartMove(listOf(item)) },
            onDuplicate = { onDuplicateItem(item) },
            onTrash = { onTrashItems(listOf(item)) }
        )
    }

    renameTarget?.let { item ->
        RenameDialog(
            currentName = item.name,
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                renameTarget = null
                onRenameItem(item, newName)
            }
        )
    }
}

@Composable
private fun SmallFabPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(99.dp),
        color = HubColors.CardBg,
        border = BorderStroke(1.dp, HubColors.BorderSubtle),
        shadowElevation = 4.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = HubColors.Obsidian, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = HubColors.TextPrimary, fontWeight = FontWeight.SemiBold)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileListRow(
    item: DriveFileItem,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) HubColors.EmeraldSoft else HubColors.CardBg,
        border = BorderStroke(1.dp, if (selected) HubColors.Emerald else HubColors.BorderSubtle)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FileIconBadge(item = item, size = 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = buildString {
                        if (item.isFolder) append("Folder") else append(formatBytes(item.size))
                        append(" · ${formatDateShort(item.modifiedTime)}")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = HubColors.TextMuted
                )
            }
            if (selected) {
                Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = HubColors.Emerald, modifier = Modifier.size(22.dp))
            } else {
                IconButton(onClick = onMoreClick, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Outlined.MoreVert, contentDescription = "More", tint = HubColors.TextMuted, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileGridCard(
    item: DriveFileItem,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) HubColors.EmeraldSoft else HubColors.CardBg,
        border = BorderStroke(1.dp, if (selected) HubColors.Emerald else HubColors.BorderSubtle)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                FileIconBadge(item = item, size = 44.dp)
                Spacer(Modifier.weight(1f))
                if (selected) {
                    Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = HubColors.Emerald, modifier = Modifier.size(20.dp))
                } else {
                    IconButton(onClick = onMoreClick, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = "More", tint = HubColors.TextMuted, modifier = Modifier.size(18.dp))
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = item.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (item.isFolder) "Folder" else formatBytes(item.size),
                style = MaterialTheme.typography.labelSmall,
                color = HubColors.TextMuted
            )
        }
    }
}

@Composable
private fun EmptyNoDriveCard(
    hasOAuth: Boolean,
    isConnecting: Boolean,
    onConnectDrive: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Box(
        modifier = Modifier.fillMaxSize().padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = HubColors.CardBg,
            border = BorderStroke(1.dp, HubColors.BorderSubtle),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(HubColors.Obsidian),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Outlined.CloudQueue, contentDescription = null, tint = HubColors.Emerald, modifier = Modifier.size(28.dp))
                }
                Spacer(Modifier.height(16.dp))
                Text("Central Storage Hub", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (hasOAuth) {
                        "Your Google OAuth JSON is ready. Connect your Google Drive to sync files and your Private App Store."
                    } else {
                        "Import your Google OAuth JSON from the Windows desktop app (Settings -> Copy JSON) to connect your Drive."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = HubColors.TextSecondary
                )
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = if (hasOAuth) onConnectDrive else onOpenSettings,
                    enabled = !isConnecting,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(99.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = HubColors.DarkCta)
                ) {
                    if (isConnecting) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Waiting for Google Sign-In...")
                    } else {
                        Icon(
                            imageVector = if (hasOAuth) Icons.Outlined.Login else Icons.Outlined.Settings,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(if (hasOAuth) "Connect Google Drive" else "Import OAuth JSON in Settings")
                    }
                }
            }
        }
    }
}

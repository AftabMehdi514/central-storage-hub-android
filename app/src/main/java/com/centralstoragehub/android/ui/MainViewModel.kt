package com.centralstoragehub.android.ui

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.centralstoragehub.android.data.AppStoreManager
import com.centralstoragehub.android.data.ConfigStore
import com.centralstoragehub.android.data.DriveApiClient
import com.centralstoragehub.android.data.MessagesManager
import com.centralstoragehub.android.data.OAuthManager
import com.centralstoragehub.android.model.*
import com.centralstoragehub.android.notifications.DownloadNotificationManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.TimeUnit

data class HubUiState(
    val currentTab: MainTab = MainTab.FILES,
    val oauth: OAuthConfig = OAuthConfig(),
    val accounts: List<DriveAccount> = emptyList(),
    val activeAccountId: String? = null,
    val scope: BrowseScope = BrowseScope.HUB,
    val breadcrumbs: List<BreadcrumbNode> = emptyList(),
    val files: List<DriveFileItem> = emptyList(),
    val searchQuery: String = "",
    val viewMode: ViewMode = ViewMode.LIST,
    val categoryFilter: CategoryFilter = CategoryFilter.ALL,
    val selectedIds: Set<String> = emptySet(),
    val isLoadingFiles: Boolean = false,
    val isConnectingDrive: Boolean = false,

    // Messages v2 + Universal Share Receiver
    val messagesWorkspace: MessagesWorkspace = MessagesWorkspace(),
    val activeChannelId: String = "general",
    val isLoadingMessages: Boolean = false,
    val composerText: String = "",
    val pendingAttachments: List<PendingAttachment> = emptyList(),
    val isStagingAttachments: Boolean = false,
    val openedFromShare: Boolean = false,

    // App Store
    val storeCatalog: StoreCatalog = StoreCatalog(),
    val installedApps: Map<String, InstalledAppRecord> = emptyMap(),
    val storePlatformFilter: String = "android", // "android" | "all" | "windows"
    val isLoadingStore: Boolean = false,
    val canInstallApks: Boolean = true,
    val installingAppId: String? = null,
    val showUpdateReview: Boolean = true,
    val autoUpdateApps: Boolean = false,

    // Transfers & Logs
    val transfers: List<TransferItem> = emptyList(),
    val logs: List<LogEntry> = emptyList(),
    val toastMessage: String? = null,

    // Move Dialog
    val moveTargetItems: List<DriveFileItem> = emptyList(),
    val moveBrowseStack: List<BreadcrumbNode> = emptyList(),
    val moveFolders: List<DriveFileItem> = emptyList(),
    val moveLoading: Boolean = false
) {
    val activeAccount: DriveAccount?
        get() = accounts.firstOrNull { it.id == activeAccountId }
            ?: accounts.firstOrNull { it.isDefault }
            ?: accounts.firstOrNull()

    val currentFolderId: String
        get() = breadcrumbs.lastOrNull()?.id
            ?: if (scope == BrowseScope.HUB) activeAccount?.hubFolderId ?: "root" else "root"

    val androidUpdatesCount: Int
        get() = storeCatalog.apps.count { app ->
            if (app.platform != "android") return@count false
            val inst = installedApps[app.appId] ?: return@count false
            app.latestVersion.isNotBlank() && inst.installedVersion != app.latestVersion
        }
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    private val configStore = ConfigStore(application)
    private val oauthManager = OAuthManager(httpClient)
    private val driveClient = DriveApiClient(httpClient)
    private val storeManager = AppStoreManager(httpClient, driveClient, configStore)
    private val messagesManager = MessagesManager(httpClient, driveClient)

    private val _uiState = MutableStateFlow(HubUiState())
    val uiState: StateFlow<HubUiState> = _uiState.asStateFlow()

    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm:ss")
    private val seenMessageIds = HashSet<String>()
    private var messageBaselineReady = false
    private val uiPrefs = application.getSharedPreferences("shipdeck_ui_prefs", android.content.Context.MODE_PRIVATE)
    private val autoUpdatedKeys = HashSet<String>()

    init {
        val persisted = configStore.loadState()
        val defaultAcc = persisted.accounts.firstOrNull { it.isDefault } ?: persisted.accounts.firstOrNull()
        val canInstall = storeManager.canInstallApks(application)
        val initialCrumbs = if (defaultAcc != null) {
            listOf(BreadcrumbNode(defaultAcc.hubFolderId, defaultAcc.hubFolderName))
        } else emptyList()

        _uiState.value = HubUiState(
            oauth = persisted.oauth,
            accounts = persisted.accounts,
            activeAccountId = defaultAcc?.id,
            breadcrumbs = initialCrumbs,
            canInstallApks = canInstall,
            showUpdateReview = uiPrefs.getBoolean("show_update_review", true),
            autoUpdateApps = uiPrefs.getBoolean("auto_update_apps", false)
        )
        addLog("info", "ShipDeck Mobile ready", "Universal Share Sheet + Multi-Channel Messages active.")
        cleanupStaleStagedFiles()

        if (defaultAcc != null) {
            refreshCurrentFolder()
            refreshStoreCatalog()
            refreshMessages()
        }

        // Instant live poller: 3s while on Messages tab, 8s on other tabs
        viewModelScope.launch {
            while (true) {
                val waitMs = if (_uiState.value.currentTab == MainTab.MESSAGES) 1_500L else 8_000L
                delay(waitMs)
                if (_uiState.value.activeAccount != null) {
                    refreshMessages(silent = true)
                }
            }
        }
    }

    private fun cleanupStaleStagedFiles() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val dir = File(getApplication<Application>().cacheDir, "staged_attachments")
                val cutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
                dir.listFiles()?.forEach { f ->
                    if (f.lastModified() < cutoff) f.delete()
                }
            }
        }
    }

    fun onResumeRefresh() {
        val ctx = getApplication<Application>()
        val canInstall = storeManager.canInstallApks(ctx)
        val resolved = storeManager.resolveInstalledApps(ctx, _uiState.value.storeCatalog.apps)
        _uiState.update { it.copy(canInstallApks = canInstall, installedApps = resolved) }
    }

    fun selectTab(tab: MainTab) {
        _uiState.update { it.copy(currentTab = tab, selectedIds = emptySet()) }
        if (tab == MainTab.STORE && _uiState.value.storeCatalog.apps.isEmpty() && _uiState.value.activeAccount != null) {
            refreshStoreCatalog()
        }
        if (tab == MainTab.MESSAGES && _uiState.value.activeAccount != null) {
            _uiState.update {
                val keepCh = if (it.messagesWorkspace.channels.any { c -> c.id == it.activeChannelId }) {
                    it.activeChannelId
                } else {
                    it.messagesWorkspace.defaultChannelId
                }
                it.copy(activeChannelId = keepCh)
            }
            refreshMessages()
        }
    }

    fun setShowUpdateReview(enabled: Boolean) {
        uiPrefs.edit().putBoolean("show_update_review", enabled).apply()
        _uiState.update { it.copy(showUpdateReview = enabled) }
    }

    fun setAutoUpdateApps(enabled: Boolean) {
        uiPrefs.edit().putBoolean("auto_update_apps", enabled).apply()
        _uiState.update { it.copy(autoUpdateApps = enabled) }
        if (enabled) {
            triggerAutoUpdateIfEnabled()
        }
    }

    private fun triggerAutoUpdateIfEnabled() {
        val state = _uiState.value
        if (!state.autoUpdateApps || state.installingAppId != null) return
        val candidate = state.storeCatalog.apps.firstOrNull { app ->
            if (app.platform != "android" || app.archived || app.releases.isEmpty()) return@firstOrNull false
            val inst = state.installedApps[app.appId] ?: return@firstOrNull false
            if (app.latestVersion.isBlank() || inst.installedVersion == app.latestVersion) return@firstOrNull false
            val key = "${app.appId}@${app.latestVersion}"
            key !in autoUpdatedKeys
        } ?: return
        val latest = candidate.releases.firstOrNull() ?: return
        autoUpdatedKeys.add("${candidate.appId}@${latest.version}")
        showToast("Auto-updating ${candidate.name} to v${latest.version}...")
        installStoreApk(candidate, latest)
    }

    fun clearToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    private fun showToast(msg: String) {
        _uiState.update { it.copy(toastMessage = msg) }
    }

    private fun addLog(level: String, title: String, detail: String) {
        val entry = LogEntry(
            id = UUID.randomUUID().toString(),
            timestamp = LocalTime.now().format(timeFmt),
            level = level,
            title = title,
            detail = detail
        )
        _uiState.update { it.copy(logs = (listOf(entry) + it.logs).take(200)) }
    }

    fun formatLogsForClipboard(): String {
        return _uiState.value.logs.joinToString("\n") {
            "[${it.timestamp}] [${it.level.uppercase()}] ${it.title} — ${it.detail}"
        }
    }

    fun clearLogs() {
        _uiState.update { it.copy(logs = emptyList()) }
    }

    // --- OAuth & Accounts ---

    fun saveOAuthConfig(clientId: String, clientSecret: String, hubRootName: String) {
        val updated = _uiState.value.oauth.copy(
            clientId = clientId.trim(),
            clientSecret = clientSecret.trim(),
            hubRootName = hubRootName.trim().ifBlank { "Central Hub" }
        )
        persist(oauth = updated)
        addLog("success", "OAuth settings saved", "Client ID updated for Google Drive sign-in.")
        showToast("OAuth configuration saved")
    }

    fun importOAuthJson(raw: String) {
        runCatching { configStore.parseOAuthJson(raw) }
            .onSuccess { cfg ->
                persist(oauth = cfg)
                addLog("success", "Imported OAuth JSON", "Ready to connect Google Drive accounts.")
                showToast("OAuth JSON imported")
            }
            .onFailure { err ->
                addLog("error", "Invalid OAuth JSON", err.message ?: "Parse error")
                showToast("Invalid OAuth JSON: ${err.message}")
            }
    }

    fun exportOAuthJson(): String = configStore.exportOAuthJson(_uiState.value.oauth)

    fun connectGoogleDrive() {
        if (_uiState.value.isConnectingDrive) return
        val cfg = _uiState.value.oauth
        if (cfg.clientId.isBlank()) {
            showToast("Import or save your Google OAuth JSON in Settings first.")
            _uiState.update { it.copy(currentTab = MainTab.SETTINGS) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isConnectingDrive = true) }
            addLog("info", "Opening Google Sign-In", "Waiting for Chrome Custom Tabs OAuth callback...")
            runCatching {
                val tokens = oauthManager.runGoogleOAuthFlow(getApplication(), cfg)
                val about = driveClient.fetchUserAndQuota(tokens.accessToken)
                val hub = driveClient.discoverOrCreateHub(tokens.accessToken, cfg.hubRootName)

                val existing = _uiState.value.accounts.toMutableList()
                val existingIdx = existing.indexOfFirst { it.email.equals(about.email, ignoreCase = true) }
                val keepRefresh = if (tokens.refreshToken.isNotBlank()) {
                    tokens.refreshToken
                } else {
                    existing.getOrNull(existingIdx)?.refreshToken.orEmpty()
                }
                val isFirst = existing.isEmpty()
                val acc = DriveAccount(
                    id = existing.getOrNull(existingIdx)?.id ?: UUID.randomUUID().toString(),
                    email = about.email,
                    displayName = about.displayName,
                    accessToken = tokens.accessToken,
                    refreshToken = keepRefresh,
                    expiresAtEpochSec = tokens.expiresAtEpochSec,
                    isDefault = existing.getOrNull(existingIdx)?.isDefault ?: isFirst,
                    hubFolderId = hub.folderId,
                    hubFolderName = hub.folderName,
                    hubDiscoveredExisting = hub.discoveredExisting,
                    storageUsed = about.storageUsed,
                    storageLimit = about.storageLimit,
                    connectedAt = Instant.now().toString()
                )
                if (existingIdx >= 0) existing[existingIdx] = acc else existing.add(acc)
                persist(accounts = existing)
                selectAccount(acc.id)
                addLog("success", "Connected ${acc.email}", "Central Hub folder: ${acc.hubFolderName}")
                showToast("Connected ${acc.email}")
            }.onFailure { err ->
                addLog("error", "Drive sign-in failed", err.message ?: "Unknown error")
                showToast("Sign-in failed: ${err.message}")
            }
            _uiState.update { it.copy(isConnectingDrive = false) }
        }
    }

    fun selectAccount(accountId: String) {
        val acc = _uiState.value.accounts.firstOrNull { it.id == accountId } ?: return
        val rootCrumb = if (_uiState.value.scope == BrowseScope.HUB) {
            BreadcrumbNode(acc.hubFolderId, acc.hubFolderName)
        } else {
            BreadcrumbNode("root", "My Drive")
        }
        _uiState.update {
            it.copy(
                activeAccountId = acc.id,
                breadcrumbs = listOf(rootCrumb),
                selectedIds = emptySet(),
                searchQuery = ""
            )
        }
        refreshCurrentFolder()
        refreshStoreCatalog()
        refreshMessages()
    }

    fun setDefaultAccount(accountId: String) {
        val updated = _uiState.value.accounts.map { it.copy(isDefault = it.id == accountId) }
        persist(accounts = updated)
        showToast("Default drive updated")
    }

    fun removeAccount(accountId: String) {
        val remaining = _uiState.value.accounts.filterNot { it.id == accountId }.toMutableList()
        if (remaining.isNotEmpty() && remaining.none { it.isDefault }) {
            remaining[0] = remaining[0].copy(isDefault = true)
        }
        persist(accounts = remaining)
        val next = remaining.firstOrNull { it.isDefault } ?: remaining.firstOrNull()
        if (next != null) {
            selectAccount(next.id)
        } else {
            _uiState.update {
                it.copy(
                    activeAccountId = null,
                    breadcrumbs = emptyList(),
                    files = emptyList(),
                    storeCatalog = StoreCatalog(),
                    selectedIds = emptySet()
                )
            }
        }
        addLog("info", "Drive disconnected", "Removed account from this device.")
    }

    fun setScope(scope: BrowseScope) {
        val acc = _uiState.value.activeAccount ?: return
        val rootCrumb = if (scope == BrowseScope.HUB) {
            BreadcrumbNode(acc.hubFolderId, acc.hubFolderName)
        } else {
            BreadcrumbNode("root", "My Drive")
        }
        _uiState.update {
            it.copy(
                scope = scope,
                breadcrumbs = listOf(rootCrumb),
                selectedIds = emptySet(),
                searchQuery = ""
            )
        }
        refreshCurrentFolder()
    }

    private fun persist(
        oauth: OAuthConfig = _uiState.value.oauth,
        accounts: List<DriveAccount> = _uiState.value.accounts
    ) {
        configStore.saveState(ConfigStore.PersistedState(oauth = oauth, accounts = accounts))
        _uiState.update { it.copy(oauth = oauth, accounts = accounts) }
    }

    private suspend fun validTokenFor(account: DriveAccount): String {
        return oauthManager.ensureValidToken(_uiState.value.oauth, account) { updatedAcc ->
            val list = _uiState.value.accounts.map { if (it.id == updatedAcc.id) updatedAcc else it }
            persist(accounts = list)
        }
    }

    // --- File Explorer ---

    fun setSearchQuery(q: String) {
        _uiState.update { it.copy(searchQuery = q) }
    }

    fun setViewMode(mode: ViewMode) {
        _uiState.update { it.copy(viewMode = mode) }
    }

    fun setCategoryFilter(filter: CategoryFilter) {
        _uiState.update { it.copy(categoryFilter = filter) }
    }

    fun toggleSelection(fileId: String) {
        _uiState.update { state ->
            val next = state.selectedIds.toMutableSet()
            if (!next.add(fileId)) next.remove(fileId)
            state.copy(selectedIds = next)
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedIds = emptySet()) }
    }

    fun openFolder(folder: DriveFileItem) {
        if (!folder.isFolder) return
        _uiState.update {
            it.copy(
                breadcrumbs = it.breadcrumbs + BreadcrumbNode(folder.id, folder.name),
                selectedIds = emptySet(),
                searchQuery = ""
            )
        }
        refreshCurrentFolder()
    }

    fun navigateToBreadcrumb(index: Int) {
        val crumbs = _uiState.value.breadcrumbs
        if (index < 0 || index >= crumbs.size) return
        _uiState.update {
            it.copy(
                breadcrumbs = crumbs.take(index + 1),
                selectedIds = emptySet(),
                searchQuery = ""
            )
        }
        refreshCurrentFolder()
    }

    fun navigateUp(): Boolean {
        val crumbs = _uiState.value.breadcrumbs
        if (crumbs.size <= 1) return false
        navigateToBreadcrumb(crumbs.lastIndex - 1)
        return true
    }

    fun refreshCurrentFolder() {
        val acc = _uiState.value.activeAccount ?: return
        val folderId = _uiState.value.currentFolderId
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingFiles = true) }
            runCatching {
                val token = validTokenFor(acc)
                val items = driveClient.listFolderItems(token, folderId)
                runCatching {
                    val about = driveClient.fetchUserAndQuota(token)
                    val updatedList = _uiState.value.accounts.map {
                        if (it.id == acc.id) it.copy(storageUsed = about.storageUsed, storageLimit = about.storageLimit) else it
                    }
                    persist(accounts = updatedList)
                }
                _uiState.update { it.copy(files = items) }
            }.onFailure { err ->
                addLog("error", "Could not load folder", err.message ?: "Network error")
                showToast("Load failed: ${err.message}")
            }
            _uiState.update { it.copy(isLoadingFiles = false) }
        }
    }

    fun createFolder(name: String) {
        val acc = _uiState.value.activeAccount ?: return
        val parentId = _uiState.value.currentFolderId
        viewModelScope.launch {
            runCatching {
                val token = validTokenFor(acc)
                driveClient.createFolder(token, parentId, name)
                addLog("success", "Created folder", name)
                showToast("Folder '$name' created")
                refreshCurrentFolder()
            }.onFailure { err ->
                addLog("error", "Create folder failed", err.message ?: "Unknown")
                showToast("Failed: ${err.message}")
            }
        }
    }

    fun renameItem(item: DriveFileItem, newName: String) {
        val acc = _uiState.value.activeAccount ?: return
        viewModelScope.launch {
            runCatching {
                val token = validTokenFor(acc)
                driveClient.renameItem(token, item.id, newName)
                addLog("success", "Renamed item", "${item.name} -> $newName")
                showToast("Renamed to $newName")
                refreshCurrentFolder()
            }.onFailure { err ->
                addLog("error", "Rename failed", err.message ?: "Unknown")
                showToast("Rename failed: ${err.message}")
            }
        }
    }

    fun duplicateItem(item: DriveFileItem) {
        val acc = _uiState.value.activeAccount ?: return
        val parentId = _uiState.value.currentFolderId
        viewModelScope.launch {
            runCatching {
                val token = validTokenFor(acc)
                val copyName = "Copy of ${item.name}"
                driveClient.copyItem(token, item.id, parentId, copyName)
                addLog("success", "Duplicated file", copyName)
                showToast("Duplicated ${item.name}")
                refreshCurrentFolder()
            }.onFailure { err ->
                addLog("error", "Duplicate failed", err.message ?: "Unknown")
                showToast("Duplicate failed: ${err.message}")
            }
        }
    }

    fun trashItems(items: List<DriveFileItem>) {
        val acc = _uiState.value.activeAccount ?: return
        if (items.isEmpty()) return
        viewModelScope.launch {
            runCatching {
                val token = validTokenFor(acc)
                items.forEach { driveClient.trashItem(token, it.id) }
                addLog("info", "Moved to Trash", "${items.size} item(s) moved to Drive Trash.")
                showToast("Moved ${items.size} item(s) to Trash")
                _uiState.update { it.copy(selectedIds = emptySet()) }
                refreshCurrentFolder()
            }.onFailure { err ->
                addLog("error", "Trash failed", err.message ?: "Unknown")
                showToast("Trash failed: ${err.message}")
            }
        }
    }

    // --- Move Folder Picker ---

    fun startMoveDialog(items: List<DriveFileItem>) {
        val acc = _uiState.value.activeAccount ?: return
        val rootCrumb = if (_uiState.value.scope == BrowseScope.HUB) {
            BreadcrumbNode(acc.hubFolderId, acc.hubFolderName)
        } else {
            BreadcrumbNode("root", "My Drive")
        }
        _uiState.update {
            it.copy(
                moveTargetItems = items,
                moveBrowseStack = listOf(rootCrumb),
                moveFolders = emptyList(),
                moveLoading = true
            )
        }
        loadMoveSubfolders(rootCrumb.id)
    }

    fun dismissMoveDialog() {
        _uiState.update { it.copy(moveTargetItems = emptyList(), moveBrowseStack = emptyList(), moveFolders = emptyList()) }
    }

    fun moveDialogOpenFolder(folder: DriveFileItem) {
        _uiState.update {
            it.copy(
                moveBrowseStack = it.moveBrowseStack + BreadcrumbNode(folder.id, folder.name),
                moveLoading = true
            )
        }
        loadMoveSubfolders(folder.id)
    }

    fun moveDialogGoUp() {
        val stack = _uiState.value.moveBrowseStack
        if (stack.size <= 1) return
        val next = stack.dropLast(1)
        _uiState.update { it.copy(moveBrowseStack = next, moveLoading = true) }
        loadMoveSubfolders(next.last().id)
    }

    private fun loadMoveSubfolders(parentId: String) {
        val acc = _uiState.value.activeAccount ?: return
        val movingIds = _uiState.value.moveTargetItems.map { it.id }.toSet()
        viewModelScope.launch {
            runCatching {
                val token = validTokenFor(acc)
                val folders = driveClient.listSubfolders(token, parentId).filterNot { it.id in movingIds }
                _uiState.update { it.copy(moveFolders = folders, moveLoading = false) }
            }.onFailure {
                _uiState.update { it.copy(moveLoading = false) }
            }
        }
    }

    fun confirmMoveHere() {
        val acc = _uiState.value.activeAccount ?: return
        val dest = _uiState.value.moveBrowseStack.lastOrNull() ?: return
        val oldParentId = _uiState.value.currentFolderId
        val items = _uiState.value.moveTargetItems
        dismissMoveDialog()
        if (items.isEmpty() || dest.id == oldParentId) return

        viewModelScope.launch {
            runCatching {
                val token = validTokenFor(acc)
                items.forEach { driveClient.moveItem(token, it.id, oldParentId, dest.id) }
                addLog("success", "Moved items", "Moved ${items.size} item(s) to ${dest.name}")
                showToast("Moved ${items.size} item(s) to ${dest.name}")
                _uiState.update { it.copy(selectedIds = emptySet()) }
                refreshCurrentFolder()
            }.onFailure { err ->
                addLog("error", "Move failed", err.message ?: "Unknown")
                showToast("Move failed: ${err.message}")
            }
        }
    }

    // --- Uploads & Downloads ---

    fun uploadUris(uris: List<Uri>) {
        val acc = _uiState.value.activeAccount ?: return
        if (uris.isEmpty()) return
        val parentId = _uiState.value.currentFolderId
        val ctx = getApplication<Application>()

        uris.forEach { uri ->
            val transferId = UUID.randomUUID().toString()
            val startedAt = System.currentTimeMillis()
            upsertTransfer(
                TransferItem(
                    id = transferId,
                    kind = "upload",
                    fileName = "Preparing upload...",
                    bytesDone = 0L,
                    totalBytes = 0L,
                    status = "active",
                    message = "Uploading to Drive",
                    startedAtMs = startedAt
                )
            )
            viewModelScope.launch {
                runCatching {
                    val token = validTokenFor(acc)
                    val uploadedName = driveClient.uploadUriResumable(
                        context = ctx,
                        accessToken = token,
                        parentId = parentId,
                        uri = uri
                    ) { done, total, name ->
                        updateTransferProgress(transferId, name, done, total, "Uploading to Drive")
                    }
                    completeTransfer(transferId, uploadedName, "Uploaded")
                    addLog("success", "Uploaded $uploadedName", "Chunked upload complete.")
                    refreshCurrentFolder()
                }.onFailure { err ->
                    failTransfer(transferId, err.message ?: "Upload failed")
                    addLog("error", "Upload failed", err.message ?: "Unknown")
                }
            }
        }
    }

    fun downloadItems(items: List<DriveFileItem>) {
        val acc = _uiState.value.activeAccount ?: return
        val filesOnly = items.filterNot { it.isFolder }
        if (filesOnly.isEmpty()) {
            showToast("Select files to download (folders cannot be downloaded directly).")
            return
        }
        val ctx = getApplication<Application>()
        _uiState.update { it.copy(selectedIds = emptySet()) }

        filesOnly.forEach { file ->
            val transferId = UUID.randomUUID().toString()
            val startedAt = System.currentTimeMillis()
            upsertTransfer(
                TransferItem(
                    id = transferId,
                    kind = "download",
                    fileName = file.name,
                    bytesDone = 0L,
                    totalBytes = file.size,
                    status = "active",
                    message = "Saving to Downloads/CentralHub",
                    startedAtMs = startedAt
                )
            )
            val notifId = DownloadNotificationManager.notificationIdFor(transferId)
            DownloadNotificationManager.showProgress(ctx, notifId, file.name, 0L, file.size)
            viewModelScope.launch {
                runCatching {
                    val token = validTokenFor(acc)
                    val destUri = driveClient.downloadToPublicDownloads(
                        context = ctx,
                        accessToken = token,
                        fileId = file.id,
                        fileName = file.name,
                        mimeType = file.mimeType,
                        totalBytes = file.size
                    ) { done, total ->
                        updateTransferProgress(transferId, file.name, done, total, "Downloading")
                        DownloadNotificationManager.showProgress(ctx, notifId, file.name, done, total)
                    }
                    completeTransfer(
                        transferId,
                        file.name,
                        "Saved to Downloads/CentralHub",
                        downloadedUri = destUri.toString(),
                        mimeType = file.mimeType
                    )
                    DownloadNotificationManager.showCompleted(ctx, notifId, file.name, destUri, file.mimeType)
                    addLog("success", "Downloaded ${file.name}", "Saved to Downloads/CentralHub ($destUri)")
                    if (filesOnly.size == 1) {
                        showToast("Saved ${file.name} to Downloads/CentralHub")
                    }
                }.onFailure { err ->
                    failTransfer(transferId, err.message ?: "Download failed")
                    DownloadNotificationManager.showFailed(ctx, notifId, file.name, err.message ?: "Download failed")
                    addLog("error", "Download failed: ${file.name}", err.message ?: "Unknown")
                }
            }
        }
    }

    // --- Private App Store ---

    fun setStorePlatformFilter(filter: String) {
        _uiState.update { it.copy(storePlatformFilter = filter) }
    }

    fun refreshStoreCatalog() {
        val acc = _uiState.value.activeAccount ?: return
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingStore = true) }
            runCatching {
                val token = validTokenFor(acc)
                val catalog = storeManager.fetchCatalog(token)
                val installed = storeManager.resolveInstalledApps(ctx, catalog.apps)
                val canInstall = storeManager.canInstallApks(ctx)
                _uiState.update {
                    it.copy(
                        storeCatalog = catalog,
                        installedApps = installed,
                        canInstallApks = canInstall
                    )
                }
                addLog("info", "App Store synced", "${catalog.apps.size} app(s) loaded from .CentralAppStore.")
                triggerAutoUpdateIfEnabled()
            }.onFailure { err ->
                addLog("error", "App Store sync failed", err.message ?: "Unknown")
                showToast("Store sync failed: ${err.message}")
            }
            _uiState.update { it.copy(isLoadingStore = false) }
        }
    }

    fun openInstallPermissionSettings() {
        storeManager.openInstallPermissionSettings(getApplication())
    }

    fun installStoreApk(app: StoreApp, release: StoreRelease) {
        val ctx = getApplication<Application>()
        if (!storeManager.canInstallApks(ctx)) {
            showToast("Enable 'Install unknown apps' for ShipDeck first.")
            storeManager.openInstallPermissionSettings(ctx)
            return
        }
        val acc = _uiState.value.activeAccount ?: return
        val transferId = UUID.randomUUID().toString()
        val startedAt = System.currentTimeMillis()
        upsertTransfer(
            TransferItem(
                id = transferId,
                kind = "download",
                fileName = "${app.name} v${release.version}",
                bytesDone = 0L,
                totalBytes = release.size,
                status = "active",
                message = "Downloading APK",
                startedAtMs = startedAt
            )
        )
        _uiState.update { it.copy(installingAppId = app.appId) }
        viewModelScope.launch {
            runCatching {
                val token = validTokenFor(acc)
                val msg = storeManager.downloadAndInstallApk(
                    context = ctx,
                    accessToken = token,
                    app = app,
                    release = release
                ) { done, total ->
                    updateTransferProgress(transferId, "${app.name} v${release.version}", done, total, "Downloading APK")
                }
                completeTransfer(transferId, "${app.name} v${release.version}", "Ready to install")
                val resolved = storeManager.resolveInstalledApps(ctx, _uiState.value.storeCatalog.apps)
                _uiState.update { it.copy(installedApps = resolved) }
                triggerAutoUpdateIfEnabled()
                addLog("success", "APK Installer launched", msg)
                showToast(msg)
            }.onFailure { err ->
                failTransfer(transferId, err.message ?: "Install failed")
                addLog("error", "APK install failed: ${app.name}", err.message ?: "Unknown")
                showToast("Install failed: ${err.message}")
            }
            _uiState.update { it.copy(installingAppId = null) }
        }
    }

    fun launchInstalledApp(app: StoreApp) {
        val record = _uiState.value.installedApps[app.appId]
        if (record == null) {
            showToast("${app.name} is not installed yet.")
            return
        }
        val ok = storeManager.launchAndroidApp(getApplication(), record)
        if (!ok) {
            showToast("Could not launch ${app.name}. Re-install if it was uninstalled.")
        }
    }

    // --- Transfer Helpers ---

    private fun upsertTransfer(item: TransferItem) {
        _uiState.update { it.copy(transfers = listOf(item) + it.transfers.filterNot { t -> t.id == item.id }) }
    }

    private fun updateTransferProgress(id: String, fileName: String, done: Long, total: Long, msg: String) {
        _uiState.update { state ->
            state.copy(
                transfers = state.transfers.map { t ->
                    if (t.id != id) t else {
                        val elapsedSec = ((System.currentTimeMillis() - t.startedAtMs).coerceAtLeast(250L)) / 1000.0
                        val bps = done / elapsedSec
                        val remaining = (total - done).coerceAtLeast(0L)
                        val eta = if (bps > 100.0 && total > 0L) (remaining / bps).toLong() else null
                        t.copy(
                            fileName = fileName,
                            bytesDone = done,
                            totalBytes = total.coerceAtLeast(done),
                            message = msg,
                            speedBps = bps,
                            etaSeconds = eta
                        )
                    }
                }
            )
        }
    }

    private fun completeTransfer(
        id: String,
        fileName: String,
        msg: String,
        downloadedUri: String? = null,
        mimeType: String? = null
    ) {
        _uiState.update { state ->
            state.copy(
                transfers = state.transfers.map { t ->
                    if (t.id != id) t else t.copy(
                        fileName = fileName,
                        bytesDone = t.totalBytes.coerceAtLeast(t.bytesDone),
                        status = "completed",
                        message = msg,
                        etaSeconds = 0L,
                        downloadedUri = downloadedUri ?: t.downloadedUri,
                        mimeType = mimeType ?: t.mimeType
                    )
                }
            )
        }
    }

    fun openDownloadedTransfer(item: TransferItem) {
        val uriStr = item.downloadedUri ?: return
        DownloadNotificationManager.openDownloadedFile(
            getApplication(),
            Uri.parse(uriStr),
            item.mimeType,
            item.fileName
        )
    }

    fun shareTransferToWhatsApp(item: TransferItem) {
        val uriStr = item.downloadedUri ?: return
        DownloadNotificationManager.shareToWhatsApp(
            getApplication(),
            Uri.parse(uriStr),
            item.mimeType,
            item.fileName
        )
    }

    fun shareTransferFile(item: TransferItem) {
        val uriStr = item.downloadedUri ?: return
        DownloadNotificationManager.shareFile(
            getApplication(),
            Uri.parse(uriStr),
            item.mimeType,
            item.fileName
        )
    }

    fun deleteDownloadedTransfer(item: TransferItem) {
        val uriStr = item.downloadedUri ?: return
        val ctx = getApplication<Application>()
        val deleted = DownloadNotificationManager.deleteDownloadedFile(ctx, Uri.parse(uriStr), item.fileName)
        DownloadNotificationManager.cancel(ctx, DownloadNotificationManager.notificationIdFor(item.id))
        if (deleted) {
            _uiState.update { state ->
                state.copy(transfers = state.transfers.filterNot { it.id == item.id })
            }
        }
    }

    private fun failTransfer(id: String, errorMsg: String) {
        _uiState.update { state ->
            state.copy(
                transfers = state.transfers.map { t ->
                    if (t.id != id) t else t.copy(status = "error", message = errorMsg, etaSeconds = null)
                }
            )
        }
    }

    fun clearCompletedTransfers() {
        _uiState.update { state ->
            state.copy(transfers = state.transfers.filter { it.status == "active" })
        }
    }

    // --- Universal Share Sheet Receiver & Attachment Staging ---

    fun setComposerText(text: String) {
        _uiState.update { it.copy(composerText = text) }
    }

    fun handleIncomingShare(uris: List<Uri>, sharedText: String?) {
        _uiState.update { state ->
            val nextText = if (!sharedText.isNullOrBlank()) {
                if (state.composerText.isBlank()) sharedText else "${state.composerText}\n$sharedText"
            } else {
                state.composerText
            }
            state.copy(
                currentTab = MainTab.MESSAGES,
                composerText = nextText,
                openedFromShare = true
            )
        }
        if (_uiState.value.activeAccount != null) {
            refreshMessages()
        }
        if (uris.isNotEmpty()) {
            stageUrisInternal(uris, fromExternalShare = true)
        } else if (!sharedText.isNullOrBlank()) {
            showToast("Shared text ready — pick a channel & tap Send")
        }
    }

    fun stagePickedAttachments(uris: List<Uri>) {
        if (uris.isEmpty()) return
        stageUrisInternal(uris, fromExternalShare = false)
    }

    private fun stageUrisInternal(uris: List<Uri>, fromExternalShare: Boolean) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            _uiState.update { it.copy(isStagingAttachments = true) }
            val staged = mutableListOf<PendingAttachment>()
            var failCount = 0

            withContext(Dispatchers.IO) {
                val cacheDir = File(ctx.cacheDir, "staged_attachments").apply { mkdirs() }
                for (uri in uris) {
                    val result = runCatching {
                        val rawMime = runCatching { ctx.contentResolver.getType(uri) }.getOrNull()
                        var displayName = extractDisplayName(ctx, uri, rawMime)
                        val resolvedMime = DriveApiClient.resolveMimeType(displayName, rawMime)

                        // If filename had no extension but MIME is known, append extension so desktop/phone recognize it
                        if (!displayName.contains('.') && resolvedMime != "application/octet-stream") {
                            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(resolvedMime)
                            if (!ext.isNullOrBlank()) {
                                displayName = "$displayName.$ext"
                            }
                        }

                        val safeDiskName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80)
                        val id = UUID.randomUUID().toString()
                        val destFile = File(cacheDir, "${id.take(8)}_$safeDiskName")

                        val input = ctx.contentResolver.openInputStream(uri)
                            ?: if (uri.scheme == "file" && uri.path != null) File(uri.path!!).inputStream()
                            else throw IllegalStateException("Cannot open shared file stream.")

                        input.use { ins ->
                            FileOutputStream(destFile).use { outs ->
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    val n = ins.read(buf)
                                    if (n <= 0) break
                                    outs.write(buf, 0, n)
                                }
                                outs.flush()
                            }
                        }

                        PendingAttachment(
                            id = id,
                            name = displayName,
                            size = destFile.length(),
                            mimeType = resolvedMime,
                            localFilePath = destFile.absolutePath,
                            fromExternalShare = fromExternalShare
                        )
                    }
                    result.onSuccess { staged.add(it) }
                    result.onFailure { err ->
                        failCount++
                        addLog("error", "Could not stage file", err.message ?: uri.toString())
                    }
                }
            }

            _uiState.update { state ->
                state.copy(
                    pendingAttachments = state.pendingAttachments + staged,
                    isStagingAttachments = false
                )
            }

            if (staged.isNotEmpty()) {
                val label = if (staged.size == 1) staged.first().name else "${staged.size} files"
                if (fromExternalShare) {
                    showToast("Attached $label — pick a channel & tap Send")
                }
                addLog("info", "Staged attachment(s)", "Ready to send: ${staged.joinToString { it.name }}")
            } else if (failCount > 0) {
                showToast("Could not read shared file ($failCount failed)")
            }
        }
    }

    private fun extractDisplayName(ctx: Application, uri: Uri, rawMime: String?): String {
        var name: String? = null
        runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val v = c.getString(0)
                    if (!v.isNullOrBlank()) name = v
                }
            }
        }
        if (name.isNullOrBlank()) {
            val seg = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')
            if (!seg.isNullOrBlank()) name = seg
        }
        if (name.isNullOrBlank()) {
            val ext = rawMime?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
            name = if (!ext.isNullOrBlank()) "shared_${System.currentTimeMillis()}.$ext"
            else "shared_${System.currentTimeMillis()}.bin"
        }
        return name!!.trim()
    }

    fun removePendingAttachment(attachmentId: String) {
        val target = _uiState.value.pendingAttachments.firstOrNull { it.id == attachmentId }
        _uiState.update { state ->
            val remaining = state.pendingAttachments.filterNot { it.id == attachmentId }
            state.copy(
                pendingAttachments = remaining,
                openedFromShare = if (remaining.isEmpty() && state.composerText.isBlank()) false else state.openedFromShare
            )
        }
        if (target != null) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { File(target.localFilePath).delete() }
            }
        }
    }

    fun clearPendingAttachments() {
        val toDelete = _uiState.value.pendingAttachments
        _uiState.update { it.copy(pendingAttachments = emptyList(), openedFromShare = false) }
        if (toDelete.isNotEmpty()) {
            viewModelScope.launch(Dispatchers.IO) {
                toDelete.forEach { runCatching { File(it.localFilePath).delete() } }
            }
        }
    }

    // --- Multi-Channel Messages (Drive-Powered, Optimistic UI) ---

    fun selectMessageChannel(channelId: String) {
        _uiState.update { it.copy(activeChannelId = channelId) }
    }

    fun refreshMessages(silent: Boolean = false) {
        val acc = _uiState.value.activeAccount ?: return
        val ctx = getApplication<Application>()
        val myDevice = (android.os.Build.MODEL?.takeIf { it.isNotBlank() } ?: "Phone").trim().lowercase()
        viewModelScope.launch {
            if (!silent) {
                _uiState.update { it.copy(isLoadingMessages = true) }
            }
            runCatching {
                val token = validTokenFor(acc)
                messagesManager.listMessages(token, acc.email)
            }.onSuccess { ws ->
                val fresh = DownloadNotificationManager.processIncomingMessages(ctx, ws.messages, myDevice)
                if (fresh.isNotEmpty() && _uiState.value.currentTab != MainTab.MESSAGES) {
                    fresh.takeLast(3).forEach { msg ->
                        val chName = ws.channels.firstOrNull { it.id == msg.channelId }?.name ?: msg.channelId
                        DownloadNotificationManager.showNewMessageNotification(
                            context = ctx,
                            messageId = msg.id,
                            channelId = msg.channelId,
                            channelName = chName,
                            deviceName = msg.deviceName,
                            text = msg.text,
                            attachmentFileId = msg.attachmentFileId,
                            attachmentName = msg.attachmentName,
                            attachmentMime = msg.attachmentMime,
                            attachmentSize = msg.attachmentSize
                        )
                    }
                }
                _uiState.update { state ->
                    val nextCh = if (ws.channels.any { it.id == state.activeChannelId }) {
                        state.activeChannelId
                    } else {
                        ws.defaultChannelId
                    }
                    state.copy(messagesWorkspace = ws, activeChannelId = nextCh)
                }
            }.onFailure { err ->
                if (!silent) {
                    addLog("error", "Messages sync failed", err.message ?: "Network error")
                }
            }
            if (!silent) {
                _uiState.update { it.copy(isLoadingMessages = false) }
            }
        }
    }

    fun openMessageFromNotification(
        channelId: String?,
        dlFileId: String?,
        dlFileName: String?,
        dlMime: String?,
        dlSize: Long
    ) {
        _uiState.update { state ->
            val targetCh = if (!channelId.isNullOrBlank()) channelId else state.activeChannelId
            state.copy(currentTab = MainTab.MESSAGES, activeChannelId = targetCh)
        }
        refreshMessages(silent = true)
        if (!dlFileId.isNullOrBlank() && !dlFileName.isNullOrBlank()) {
            downloadMessageAttachment(
                fileId = dlFileId,
                fileName = dlFileName,
                mime = dlMime ?: "application/octet-stream",
                size = dlSize
            )
        }
    }

    fun sendMessage(channelId: String) {
        val acc = _uiState.value.activeAccount ?: return
        val trimmed = _uiState.value.composerText.trim()
        val attachments = _uiState.value.pendingAttachments
        if (trimmed.isEmpty() && attachments.isEmpty()) return

        // Clear composer immediately for snappy WhatsApp-style feel
        _uiState.update {
            it.copy(
                composerText = "",
                pendingAttachments = emptyList(),
                openedFromShare = false
            )
        }

        val deviceName = android.os.Build.MODEL?.takeIf { it.isNotBlank() } ?: "Phone"

        if (attachments.isEmpty()) {
            // Text-only message
            val tempId = "pending-${UUID.randomUUID()}"
            val optimistic = HubMessage(
                id = tempId,
                channelId = channelId,
                text = trimmed,
                createdAt = Instant.now().toString(),
                deviceName = deviceName,
                pending = true
            )
            _uiState.update { state ->
                state.copy(
                    messagesWorkspace = state.messagesWorkspace.copy(
                        messages = state.messagesWorkspace.messages + optimistic
                    )
                )
            }
            viewModelScope.launch {
                runCatching {
                    val token = validTokenFor(acc)
                    messagesManager.sendMessageWithAttachment(
                        accessToken = token,
                        accountEmail = acc.email,
                        channelId = channelId,
                        text = trimmed,
                        attachment = null,
                        onProgress = { _, _, _ -> }
                    )
                }.onSuccess { ws ->
                    _uiState.update { it.copy(messagesWorkspace = ws) }
                }.onFailure { err ->
                    _uiState.update { state ->
                        state.copy(
                            messagesWorkspace = state.messagesWorkspace.copy(
                                messages = state.messagesWorkspace.messages.filterNot { it.id == tempId }
                            )
                        )
                    }
                    addLog("error", "Send message failed", err.message ?: "Unknown error")
                    showToast("Send failed: ${err.message}")
                }
            }
            return
        }

        // One or more attachments (first message carries optional caption text)
        val pendingPairs = attachments.mapIndexed { idx, att ->
            val tempId = "pending-${UUID.randomUUID()}"
            val caption = if (idx == 0) trimmed else ""
            val optimistic = HubMessage(
                id = tempId,
                channelId = channelId,
                text = caption,
                createdAt = Instant.now().toString(),
                deviceName = deviceName,
                attachmentName = att.name,
                attachmentSize = att.size,
                attachmentMime = att.mimeType,
                pending = true
            )
            Triple(tempId, caption, att) to optimistic
        }

        _uiState.update { state ->
            state.copy(
                messagesWorkspace = state.messagesWorkspace.copy(
                    messages = state.messagesWorkspace.messages + pendingPairs.map { it.second }
                )
            )
        }

        viewModelScope.launch {
            val remainingTempIds = pendingPairs.map { it.first.first }.toMutableSet()
            for ((meta, _) in pendingPairs) {
                val (tempId, caption, att) = meta
                val transferId = UUID.randomUUID().toString()
                upsertTransfer(
                    TransferItem(
                        id = transferId,
                        kind = "upload",
                        fileName = att.name,
                        bytesDone = 0L,
                        totalBytes = att.size,
                        status = "active",
                        message = "Sending to Messages",
                        startedAtMs = System.currentTimeMillis()
                    )
                )
                try {
                    val token = validTokenFor(acc)
                    val ws = messagesManager.sendMessageWithAttachment(
                        accessToken = token,
                        accountEmail = acc.email,
                        channelId = channelId,
                        text = caption,
                        attachment = att,
                        onProgress = { done, total, name ->
                            updateTransferProgress(transferId, name, done, total, "Sending to Messages")
                        }
                    )
                    completeTransfer(transferId, att.name, "Sent")
                    remainingTempIds.remove(tempId)
                    // Keep any still-uploading optimistic bubbles visible while updating real workspace
                    val stillPending = _uiState.value.messagesWorkspace.messages.filter { it.id in remainingTempIds }
                    _uiState.update {
                        it.copy(
                            messagesWorkspace = ws.copy(messages = ws.messages + stillPending)
                        )
                    }
                    addLog("success", "Sent ${att.name}", "Synced to #$channelId (${att.mimeType})")
                } catch (err: Exception) {
                    failTransfer(transferId, err.message ?: "Failed")
                    remainingTempIds.remove(tempId)
                    _uiState.update { state ->
                        state.copy(
                            messagesWorkspace = state.messagesWorkspace.copy(
                                messages = state.messagesWorkspace.messages.filterNot { it.id == tempId }
                            )
                        )
                    }
                    addLog("error", "Send failed: ${att.name}", err.message ?: "Unknown error")
                    showToast("Send failed (${att.name}): ${err.message}")
                } finally {
                    withContext(Dispatchers.IO) {
                        runCatching { File(att.localFilePath).delete() }
                    }
                }
            }
        }
    }

    fun deleteMessage(messageId: String) {
        val acc = _uiState.value.activeAccount ?: return
        _uiState.update { state ->
            state.copy(
                messagesWorkspace = state.messagesWorkspace.copy(
                    messages = state.messagesWorkspace.messages.filterNot { it.id == messageId }
                )
            )
        }
        viewModelScope.launch {
            runCatching {
                val token = validTokenFor(acc)
                messagesManager.deleteMessage(token, acc.email, messageId)
            }.onSuccess { ws ->
                _uiState.update { it.copy(messagesWorkspace = ws) }
            }.onFailure { err ->
                addLog("error", "Delete message failed", err.message ?: "Error")
                refreshMessages()
            }
        }
    }

    fun createMessageChannel(name: String) {
        val acc = _uiState.value.activeAccount ?: return
        viewModelScope.launch {
            runCatching {
                val token = validTokenFor(acc)
                messagesManager.createChannel(token, acc.email, name)
            }.onSuccess { ws ->
                val created = ws.channels.lastOrNull()
                _uiState.update {
                    it.copy(
                        messagesWorkspace = ws,
                        activeChannelId = created?.id ?: it.activeChannelId
                    )
                }
                showToast("Created #$name")
            }.onFailure { err ->
                showToast(err.message ?: "Create channel failed")
            }
        }
    }

    fun renameMessageChannel(channelId: String, newName: String) {
        val acc = _uiState.value.activeAccount ?: return
        viewModelScope.launch {
            runCatching {
                val token = validTokenFor(acc)
                messagesManager.renameChannel(token, acc.email, channelId, newName)
            }.onSuccess { ws ->
                _uiState.update { it.copy(messagesWorkspace = ws) }
                showToast("Renamed to #$newName")
            }.onFailure { err ->
                showToast(err.message ?: "Rename failed")
            }
        }
    }

    fun setDefaultMessageChannel(channelId: String) {
        val acc = _uiState.value.activeAccount ?: return
        viewModelScope.launch {
            runCatching {
                val token = validTokenFor(acc)
                messagesManager.setDefaultChannel(token, acc.email, channelId)
            }.onSuccess { ws ->
                _uiState.update { it.copy(messagesWorkspace = ws) }
                showToast("Default channel updated")
            }.onFailure { err ->
                showToast(err.message ?: "Update failed")
            }
        }
    }

    fun deleteMessageChannel(channelId: String) {
        val acc = _uiState.value.activeAccount ?: return
        viewModelScope.launch {
            runCatching {
                val token = validTokenFor(acc)
                messagesManager.deleteChannel(token, acc.email, channelId)
            }.onSuccess { ws ->
                _uiState.update { state ->
                    state.copy(
                        messagesWorkspace = ws,
                        activeChannelId = if (state.activeChannelId == channelId) ws.defaultChannelId else state.activeChannelId
                    )
                }
                showToast("Channel deleted")
            }.onFailure { err ->
                showToast(err.message ?: "Delete channel failed")
            }
        }
    }

    fun downloadMessageAttachment(fileId: String, fileName: String, mime: String, size: Long) {
        val acc = _uiState.value.activeAccount ?: return
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            val tid = UUID.randomUUID().toString()
            val notifId = DownloadNotificationManager.notificationIdFor(tid)
            upsertTransfer(TransferItem(tid, "download", fileName, 0L, size, "active", "Downloading...", System.currentTimeMillis()))
            DownloadNotificationManager.showProgress(ctx, notifId, fileName, 0L, size)
            runCatching {
                val token = validTokenFor(acc)
                driveClient.downloadToPublicDownloads(
                    context = ctx,
                    accessToken = token,
                    fileId = fileId,
                    fileName = fileName,
                    mimeType = mime,
                    totalBytes = size,
                    onProgress = { done, total ->
                        updateTransferProgress(tid, fileName, done, total, "Downloading...")
                        DownloadNotificationManager.showProgress(ctx, notifId, fileName, done, total)
                    }
                )
            }.onSuccess { destUri ->
                completeTransfer(
                    tid,
                    fileName,
                    "Saved to Downloads/CentralHub",
                    downloadedUri = destUri.toString(),
                    mimeType = mime
                )
                DownloadNotificationManager.showCompleted(ctx, notifId, fileName, destUri, mime)
                showToast("Saved $fileName to Downloads/CentralHub")
            }.onFailure { err ->
                failTransfer(tid, err.message ?: "Download failed")
                DownloadNotificationManager.showFailed(ctx, notifId, fileName, err.message ?: "Download failed")
                showToast("Download failed: ${err.message}")
            }
        }
    }
}

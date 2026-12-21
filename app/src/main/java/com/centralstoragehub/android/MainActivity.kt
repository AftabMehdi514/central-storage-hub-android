package com.centralstoragehub.android

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.centralstoragehub.android.model.MainTab
import com.centralstoragehub.android.notifications.DownloadNotificationManager
import com.centralstoragehub.android.notifications.MessageSyncService
import com.centralstoragehub.android.ui.MainViewModel
import com.centralstoragehub.android.ui.components.MoveFolderDialog
import com.centralstoragehub.android.ui.components.TransferDock
import com.centralstoragehub.android.ui.screens.AppStoreScreen
import com.centralstoragehub.android.ui.screens.FilesScreen
import com.centralstoragehub.android.ui.screens.MessagesScreen
import com.centralstoragehub.android.ui.screens.SettingsScreen
import com.centralstoragehub.android.ui.theme.CentralHubTheme
import com.centralstoragehub.android.ui.theme.HubColors

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.parseColor("#0F172A")),
            navigationBarStyle = SystemBarStyle.light(AndroidColor.WHITE, AndroidColor.WHITE)
        )

        if (savedInstanceState == null) {
            handleIncomingShareIntent(intent)
            handleNotificationIntent(intent)
        }

        setContent {
            CentralHubTheme {
                CentralHubRoot(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
        handleNotificationIntent(intent)
    }

    private fun handleNotificationIntent(intent: Intent?) {
        if (intent == null) return
        val tab = intent.getStringExtra(DownloadNotificationManager.EXTRA_OPEN_TAB) ?: return
        if (tab == "messages") {
            val chId = intent.getStringExtra(DownloadNotificationManager.EXTRA_CHANNEL_ID)
            val dlFileId = intent.getStringExtra(DownloadNotificationManager.EXTRA_DL_FILE_ID)
            val dlFileName = intent.getStringExtra(DownloadNotificationManager.EXTRA_DL_FILE_NAME)
            val dlMime = intent.getStringExtra(DownloadNotificationManager.EXTRA_DL_MIME)
            val dlSize = intent.getLongExtra(DownloadNotificationManager.EXTRA_DL_SIZE, 0L)
            viewModel.openMessageFromNotification(chId, dlFileId, dlFileName, dlMime, dlSize)
            intent.removeExtra(DownloadNotificationManager.EXTRA_OPEN_TAB)
            intent.removeExtra(DownloadNotificationManager.EXTRA_DL_FILE_ID)
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.onResumeRefresh()
        if (viewModel.uiState.value.accounts.isNotEmpty()) {
            MessageSyncService.start(this)
        }
    }

    @Suppress("DEPRECATION")
    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent == null) return
        val action = intent.action ?: return
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return

        val uris = LinkedHashSet<Uri>()

        if (action == Intent.ACTION_SEND) {
            val singleUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            if (singleUri != null) uris.add(singleUri)
        } else {
            val multiUris = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
            }
            multiUris?.forEach { if (it != null) uris.add(it) }
        }

        // ClipData fallback (used by Google Files, WhatsApp, Gallery, and many OEM file managers)
        val clip = intent.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { uris.add(it) }
            }
        }

        val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
        val sharedSubject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim().orEmpty()
        val combinedText = when {
            sharedSubject.isNotEmpty() && sharedText.isNotEmpty() && !sharedText.contains(sharedSubject) ->
                "$sharedSubject\n$sharedText"
            sharedText.isNotEmpty() -> sharedText
            sharedSubject.isNotEmpty() && uris.isEmpty() -> sharedSubject
            else -> ""
        }

        if (uris.isNotEmpty() || combinedText.isNotEmpty()) {
            viewModel.handleIncomingShare(uris.toList(), combinedText)
            // Consume so rotation/re-resume doesn't re-stage the same share
            intent.action = Intent.ACTION_MAIN
        }
    }
}

@Composable
private fun CentralHubRoot(viewModel: MainViewModel) {
    val state by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.uploadUris(uris)
        }
    }

    val messageAttachmentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.stagePickedAttachments(uris)
        }
    }

    val context = androidx.compose.ui.platform.LocalContext.current
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(state.toastMessage) {
        val msg = state.toastMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
            viewModel.clearToast()
        }
    }

    Scaffold(
        containerColor = HubColors.CanvasBg,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            Column(modifier = Modifier.background(HubColors.CanvasBg)) {
                TransferDock(
                    transfers = state.transfers,
                    onClearCompleted = viewModel::clearCompletedTransfers,
                    onOpenDownloaded = viewModel::openDownloadedTransfer,
                    onShareWhatsApp = viewModel::shareTransferToWhatsApp,
                    onShareFile = viewModel::shareTransferFile,
                    onDeleteDownloaded = viewModel::deleteDownloadedTransfer
                )
                NavigationBar(
                    containerColor = HubColors.CardBg,
                    tonalElevation = 0.dp
                ) {
                    NavigationBarItem(
                        selected = state.currentTab == MainTab.FILES,
                        onClick = { viewModel.selectTab(MainTab.FILES) },
                        icon = { Icon(Icons.Outlined.Folder, contentDescription = "Files") },
                        label = { Text("Files") },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = HubColors.Obsidian,
                            selectedTextColor = HubColors.Obsidian,
                            indicatorColor = Color(0xFFE2E8F0),
                            unselectedIconColor = HubColors.TextMuted,
                            unselectedTextColor = HubColors.TextMuted
                        )
                    )
                    NavigationBarItem(
                        selected = state.currentTab == MainTab.MESSAGES,
                        onClick = { viewModel.selectTab(MainTab.MESSAGES) },
                        icon = {
                            Box {
                                Icon(Icons.Outlined.Forum, contentDescription = "Messages")
                                if (state.pendingAttachments.isNotEmpty()) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(HubColors.Emerald)
                                            .align(Alignment.TopEnd)
                                    )
                                }
                            }
                        },
                        label = { Text("Messages") },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = HubColors.Obsidian,
                            selectedTextColor = HubColors.Obsidian,
                            indicatorColor = Color(0xFFE2E8F0),
                            unselectedIconColor = HubColors.TextMuted,
                            unselectedTextColor = HubColors.TextMuted
                        )
                    )
                    NavigationBarItem(
                        selected = state.currentTab == MainTab.STORE,
                        onClick = { viewModel.selectTab(MainTab.STORE) },
                        icon = {
                            Box {
                                Icon(Icons.Outlined.Storefront, contentDescription = "App Store")
                                if (state.androidUpdatesCount > 0) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(HubColors.Emerald)
                                            .align(Alignment.TopEnd)
                                    )
                                }
                            }
                        },
                        label = { Text("App Store") },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = HubColors.Obsidian,
                            selectedTextColor = HubColors.Obsidian,
                            indicatorColor = Color(0xFFE2E8F0),
                            unselectedIconColor = HubColors.TextMuted,
                            unselectedTextColor = HubColors.TextMuted
                        )
                    )
                    NavigationBarItem(
                        selected = state.currentTab == MainTab.SETTINGS,
                        onClick = { viewModel.selectTab(MainTab.SETTINGS) },
                        icon = { Icon(Icons.Outlined.Settings, contentDescription = "Settings") },
                        label = { Text("Settings") },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = HubColors.Obsidian,
                            selectedTextColor = HubColors.Obsidian,
                            indicatorColor = Color(0xFFE2E8F0),
                            unselectedIconColor = HubColors.TextMuted,
                            unselectedTextColor = HubColors.TextMuted
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (state.currentTab) {
                MainTab.FILES -> FilesScreen(
                    state = state,
                    onRefresh = viewModel::refreshCurrentFolder,
                    onSelectAccount = viewModel::selectAccount,
                    onAddDrive = viewModel::connectGoogleDrive,
                    onOpenSettings = { viewModel.selectTab(MainTab.SETTINGS) },
                    onSearchChange = viewModel::setSearchQuery,
                    onViewModeChange = viewModel::setViewMode,
                    onCategoryChange = viewModel::setCategoryFilter,
                    onOpenFolder = viewModel::openFolder,
                    onNavigateBreadcrumb = viewModel::navigateToBreadcrumb,
                    onNavigateUp = viewModel::navigateUp,
                    onToggleSelect = viewModel::toggleSelection,
                    onClearSelection = viewModel::clearSelection,
                    onUploadClick = { filePickerLauncher.launch(arrayOf("*/*")) },
                    onCreateFolder = viewModel::createFolder,
                    onDownloadItems = viewModel::downloadItems,
                    onRenameItem = viewModel::renameItem,
                    onDuplicateItem = viewModel::duplicateItem,
                    onStartMove = viewModel::startMoveDialog,
                    onTrashItems = viewModel::trashItems
                )

                MainTab.MESSAGES -> MessagesScreen(
                    state = state,
                    onComposerTextChange = viewModel::setComposerText,
                    onRemovePendingAttachment = viewModel::removePendingAttachment,
                    onClearPendingAttachments = viewModel::clearPendingAttachments,
                    onPickAttachments = { messageAttachmentLauncher.launch(arrayOf("*/*")) },
                    onSelectChannel = viewModel::selectMessageChannel,
                    onCreateChannel = viewModel::createMessageChannel,
                    onRenameChannel = viewModel::renameMessageChannel,
                    onSetDefaultChannel = viewModel::setDefaultMessageChannel,
                    onDeleteChannel = viewModel::deleteMessageChannel,
                    onRefresh = viewModel::refreshMessages,
                    onSendMessage = viewModel::sendMessage,
                    onDeleteMessage = viewModel::deleteMessage,
                    onDownloadAttachment = viewModel::downloadMessageAttachment,
                    onOpenSettings = { viewModel.selectTab(MainTab.SETTINGS) }
                )

                MainTab.STORE -> AppStoreScreen(
                    state = state,
                    onRefresh = viewModel::refreshStoreCatalog,
                    onFilterChange = viewModel::setStorePlatformFilter,
                    onOpenInstallPermission = viewModel::openInstallPermissionSettings,
                    onInstallRelease = viewModel::installStoreApk,
                    onLaunchApp = viewModel::launchInstalledApp,
                    onOpenSettings = { viewModel.selectTab(MainTab.SETTINGS) }
                )

                MainTab.SETTINGS -> SettingsScreen(
                    state = state,
                    onConnectDrive = viewModel::connectGoogleDrive,
                    onSetDefaultAccount = viewModel::setDefaultAccount,
                    onRemoveAccount = viewModel::removeAccount,
                    onScopeChange = viewModel::setScope,
                    onSaveOAuth = viewModel::saveOAuthConfig,
                    onImportOAuthJson = viewModel::importOAuthJson,
                    onExportOAuthJson = viewModel::exportOAuthJson,
                    onCopyLogsText = viewModel::formatLogsForClipboard,
                    onClearLogs = viewModel::clearLogs,
                    onToggleUpdateReview = viewModel::setShowUpdateReview,
                    onToggleAutoUpdate = viewModel::setAutoUpdateApps
                )
            }
        }
    }

    if (state.moveTargetItems.isNotEmpty()) {
        MoveFolderDialog(
            itemCount = state.moveTargetItems.size,
            currentFolderName = state.moveBrowseStack.lastOrNull()?.name ?: "Drive",
            folders = state.moveFolders,
            isLoading = state.moveLoading,
            canGoUp = state.moveBrowseStack.size > 1,
            onGoUp = viewModel::moveDialogGoUp,
            onOpenFolder = viewModel::moveDialogOpenFolder,
            onConfirmHere = viewModel::confirmMoveHere,
            onDismiss = viewModel::dismissMoveDialog
        )
    }
}

package com.centralstoragehub.android

import android.graphics.Color as AndroidColor
import android.net.Uri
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

        setContent {
            CentralHubTheme {
                CentralHubRoot(viewModel = viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.onResumeRefresh()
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

    var pendingMessageAttachment by remember { mutableStateOf<Uri?>(null) }
    val messageAttachmentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            pendingMessageAttachment = uri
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
                    onClearCompleted = viewModel::clearCompletedTransfers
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
                        icon = { Icon(Icons.Outlined.Forum, contentDescription = "Messages") },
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
                    pendingAttachmentUri = pendingMessageAttachment,
                    onClearPendingAttachment = { pendingMessageAttachment = null },
                    onPickAttachment = { messageAttachmentLauncher.launch(arrayOf("*/*")) },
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
                    onClearLogs = viewModel::clearLogs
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

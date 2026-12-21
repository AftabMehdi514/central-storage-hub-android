package com.centralstoragehub.android.model

data class OAuthConfig(
    val clientId: String = "",
    val clientSecret: String = "",
    val hubRootName: String = "Central Hub",
    val starterFolders: List<String> = emptyList()
)

data class DriveAccount(
    val id: String,
    val email: String,
    val displayName: String,
    val accessToken: String,
    val refreshToken: String,
    val expiresAtEpochSec: Long,
    val isDefault: Boolean,
    val hubFolderId: String,
    val hubFolderName: String,
    val hubDiscoveredExisting: Boolean,
    val storageUsed: Long,
    val storageLimit: Long,
    val connectedAt: String
)

data class DriveFileItem(
    val id: String,
    val name: String,
    val mimeType: String,
    val isFolder: Boolean,
    val size: Long,
    val modifiedTime: String,
    val webViewLink: String? = null
)

data class BreadcrumbNode(
    val id: String,
    val name: String
)

data class StoreRelease(
    val version: String,
    val releaseNotes: String,
    val fileId: String,
    val fileName: String,
    val size: Long,
    val sha256: String,
    val installType: String,
    val publishedAt: String,
    val publishedFrom: String
)

data class StoreApp(
    val appId: String,
    val name: String,
    val description: String,
    val platform: String, // "android" | "windows"
    val executableName: String, // For Android: package name e.g. com.liteoffice.app (optional)
    val latestVersion: String,
    val iconFileId: String? = null,
    val localIconPath: String? = null,
    val archived: Boolean = false,
    val releases: List<StoreRelease> = emptyList()
)

data class StoreCatalog(
    val schemaVersion: Int = 2,
    val updatedAt: String = "",
    val apps: List<StoreApp> = emptyList()
)

data class InstalledAppRecord(
    val appId: String,
    val name: String,
    val packageName: String,
    val installedVersion: String,
    val installedAt: String
)

data class MessageChannel(
    val id: String,
    val name: String,
    val createdAt: String = ""
)

data class HubMessage(
    val id: String,
    val channelId: String = "general",
    val text: String,
    val createdAt: String,
    val deviceName: String,
    val attachmentFileId: String? = null,
    val attachmentName: String? = null,
    val attachmentSize: Long? = null,
    val attachmentMime: String? = null,
    val pending: Boolean = false
)

data class MessagesWorkspace(
    val schemaVersion: Int = 2,
    val updatedAt: String = "",
    val defaultChannelId: String = "general",
    val channels: List<MessageChannel> = listOf(MessageChannel("general", "General")),
    val messages: List<HubMessage> = emptyList()
)

data class PendingAttachment(
    val id: String,
    val name: String,
    val size: Long,
    val mimeType: String,
    val localFilePath: String,
    val fromExternalShare: Boolean = false
)

data class TransferItem(
    val id: String,
    val kind: String, // "upload" | "download"
    val fileName: String,
    val bytesDone: Long,
    val totalBytes: Long,
    val status: String, // "active" | "completed" | "error"
    val message: String,
    val startedAtMs: Long,
    val speedBps: Double = 0.0,
    val etaSeconds: Long? = null,
    val downloadedUri: String? = null,
    val mimeType: String? = null
)

data class LogEntry(
    val id: String,
    val timestamp: String,
    val level: String, // "info" | "success" | "error"
    val title: String,
    val detail: String
)

enum class BrowseScope { HUB, DRIVE }
enum class ViewMode { GRID, LIST }
enum class CategoryFilter { ALL, FOLDERS, DOCS, MEDIA }
enum class MainTab { FILES, MESSAGES, STORE, SETTINGS }

package com.centralstoragehub.android.data

import android.content.Context
import android.net.Uri
import android.os.Build
import com.centralstoragehub.android.model.HubMessage
import com.centralstoragehub.android.model.MessageChannel
import com.centralstoragehub.android.model.MessagesWorkspace
import com.centralstoragehub.android.model.PendingAttachment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class MessagesManager(
    private val http: OkHttpClient,
    private val driveClient: DriveApiClient
) {
    companion object {
        private const val MESSAGES_FOLDER_NAME = ".CentralHubMessages"
        private const val MESSAGES_FILE_NAME = "messages.json"
        private const val ATTACHMENTS_SUBFOLDER = "attachments"
        private const val DEFAULT_CHANNEL_ID = "general"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }

    private data class AccountCache(
        val folderId: String,
        var messagesFileId: String?,
        var attachmentsFolderId: String?,
        var workspace: MessagesWorkspace
    )

    private val cacheMap = ConcurrentHashMap<String, AccountCache>()

    private fun normalizeWorkspace(ws: MessagesWorkspace): MessagesWorkspace {
        val now = Instant.now().toString()
        val channels = if (ws.channels.isEmpty()) {
            listOf(MessageChannel(DEFAULT_CHANNEL_ID, "General", now))
        } else {
            ws.channels
        }
        val defaultId = if (ws.defaultChannelId.isNotBlank() && channels.any { it.id == ws.defaultChannelId }) {
            ws.defaultChannelId
        } else {
            channels.first().id
        }
        val messages = ws.messages.map { m ->
            val cid = if (m.channelId.isNotBlank() && channels.any { it.id == m.channelId }) {
                m.channelId
            } else {
                defaultId
            }
            m.copy(channelId = cid, pending = false)
        }
        return MessagesWorkspace(
            schemaVersion = 2,
            updatedAt = ws.updatedAt.ifBlank { now },
            defaultChannelId = defaultId,
            channels = channels,
            messages = messages
        )
    }

    private fun parseWorkspaceJson(raw: String): MessagesWorkspace {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return normalizeWorkspace(MessagesWorkspace())
        val chArr = root.optJSONArray("channels") ?: JSONArray()
        val channels = mutableListOf<MessageChannel>()
        for (i in 0 until chArr.length()) {
            val c = chArr.optJSONObject(i) ?: continue
            val id = c.optString("id")
            val name = c.optString("name")
            if (id.isNotBlank() && name.isNotBlank()) {
                channels.add(MessageChannel(id, name, c.optString("created_at")))
            }
        }
        val msgArr = root.optJSONArray("messages") ?: JSONArray()
        val messages = mutableListOf<HubMessage>()
        for (i in 0 until msgArr.length()) {
            val m = msgArr.optJSONObject(i) ?: continue
            messages.add(
                HubMessage(
                    id = m.optString("id", UUID.randomUUID().toString()),
                    channelId = m.optString("channel_id", DEFAULT_CHANNEL_ID),
                    text = m.optString("text", ""),
                    createdAt = m.optString("created_at", ""),
                    deviceName = m.optString("device_name", "Device"),
                    attachmentFileId = m.optString("attachment_file_id").takeIf { it.isNotBlank() && it != "null" },
                    attachmentName = m.optString("attachment_name").takeIf { it.isNotBlank() && it != "null" },
                    attachmentSize = if (m.has("attachment_size") && !m.isNull("attachment_size")) m.optLong("attachment_size") else null,
                    attachmentMime = m.optString("attachment_mime").takeIf { it.isNotBlank() && it != "null" }
                )
            )
        }
        return normalizeWorkspace(
            MessagesWorkspace(
                schemaVersion = root.optInt("schema_version", 2),
                updatedAt = root.optString("updated_at"),
                defaultChannelId = root.optString("default_channel_id", DEFAULT_CHANNEL_ID),
                channels = channels,
                messages = messages
            )
        )
    }

    private fun serializeWorkspace(ws: MessagesWorkspace): String {
        val root = JSONObject().apply {
            put("schema_version", 2)
            put("updated_at", Instant.now().toString())
            put("default_channel_id", ws.defaultChannelId)
            put("channels", JSONArray().apply {
                for (c in ws.channels) {
                    put(JSONObject().apply {
                        put("id", c.id)
                        put("name", c.name)
                        put("created_at", c.createdAt)
                    })
                }
            })
            put("messages", JSONArray().apply {
                for (m in ws.messages) {
                    put(JSONObject().apply {
                        put("id", m.id)
                        put("channel_id", m.channelId)
                        put("text", m.text)
                        put("created_at", m.createdAt)
                        put("device_name", m.deviceName)
                        if (m.attachmentFileId != null) put("attachment_file_id", m.attachmentFileId)
                        if (m.attachmentName != null) put("attachment_name", m.attachmentName)
                        if (m.attachmentSize != null) put("attachment_size", m.attachmentSize)
                        if (m.attachmentMime != null) put("attachment_mime", m.attachmentMime)
                    })
                }
            })
        }
        return root.toString()
    }

    private fun queryFirstId(accessToken: String, q: String): String? {
        val url = "${DriveApiClient.DRIVE_API}/files".toHttpUrl().newBuilder()
            .addQueryParameter("q", q)
            .addQueryParameter("fields", "files(id)")
            .addQueryParameter("pageSize", "1")
            .build()
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("files") ?: return null
            return if (arr.length() > 0) arr.getJSONObject(0).optString("id") else null
        }
    }

    private fun discoverOrCreateMessagesFolder(accessToken: String): String {
        val qTag = "mimeType = '${DriveApiClient.FOLDER_MIME}' and trashed = false and appProperties has { key='central_hub_messages' and value='true' }"
        queryFirstId(accessToken, qTag)?.let { return it }

        val qName = "name = '$MESSAGES_FOLDER_NAME' and mimeType = '${DriveApiClient.FOLDER_MIME}' and 'root' in parents and trashed = false"
        queryFirstId(accessToken, qName)?.let { id ->
            val patch = JSONObject().put("appProperties", JSONObject().put("central_hub_messages", "true"))
            val req = Request.Builder()
                .url("${DriveApiClient.DRIVE_API}/files/$id")
                .header("Authorization", "Bearer $accessToken")
                .patch(patch.toString().toRequestBody(JSON_MEDIA))
                .build()
            runCatching { http.newCall(req).execute().close() }
            return id
        }

        val payload = JSONObject().apply {
            put("name", MESSAGES_FOLDER_NAME)
            put("mimeType", DriveApiClient.FOLDER_MIME)
            put("parents", JSONArray(listOf("root")))
            put("appProperties", JSONObject().put("central_hub_messages", "true"))
        }
        val req = Request.Builder()
            .url("${DriveApiClient.DRIVE_API}/files?fields=id")
            .header("Authorization", "Bearer $accessToken")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()
        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("Create messages folder failed: $body")
            return JSONObject(body).getString("id")
        }
    }

    private fun findChild(accessToken: String, parentId: String, name: String, onlyFolder: Boolean): String? {
        val safe = name.replace("'", "\\'")
        val q = if (onlyFolder) {
            "'$parentId' in parents and name = '$safe' and mimeType = '${DriveApiClient.FOLDER_MIME}' and trashed = false"
        } else {
            "'$parentId' in parents and name = '$safe' and trashed = false"
        }
        return queryFirstId(accessToken, q)
    }

    private suspend fun ensureAttachmentsFolder(accessToken: String, cache: AccountCache): String {
        cache.attachmentsFolderId?.let { return it }
        val existing = findChild(accessToken, cache.folderId, ATTACHMENTS_SUBFOLDER, true)
        if (existing != null) {
            cache.attachmentsFolderId = existing
            return existing
        }
        val created = driveClient.createFolder(accessToken, cache.folderId, ATTACHMENTS_SUBFOLDER)
        cache.attachmentsFolderId = created.id
        return created.id
    }

    private fun writeWorkspace(accessToken: String, cache: AccountCache) {
        val fid = cache.messagesFileId ?: run {
            val payload = JSONObject().apply {
                put("name", MESSAGES_FILE_NAME)
                put("mimeType", "application/json")
                put("parents", JSONArray(listOf(cache.folderId)))
            }
            val createReq = Request.Builder()
                .url("${DriveApiClient.DRIVE_API}/files?fields=id")
                .header("Authorization", "Bearer $accessToken")
                .post(payload.toString().toRequestBody(JSON_MEDIA))
                .build()
            http.newCall(createReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IllegalStateException("Create messages.json failed: $body")
                JSONObject(body).getString("id").also { cache.messagesFileId = it }
            }
        }

        val bytes = serializeWorkspace(cache.workspace)
        val patchReq = Request.Builder()
            .url("${DriveApiClient.DRIVE_UPLOAD}/files/$fid?uploadType=media")
            .header("Authorization", "Bearer $accessToken")
            .patch(bytes.toRequestBody(JSON_MEDIA))
            .build()
        http.newCall(patchReq).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("Save messages.json failed: ${resp.body?.string().orEmpty()}")
            }
        }
    }

    private suspend fun getOrLoadCache(accessToken: String, accountEmail: String): AccountCache {
        cacheMap[accountEmail]?.let { return it }
        return fetchWorkspaceFromDrive(accessToken, accountEmail)
    }

    private suspend fun fetchWorkspaceFromDrive(
        accessToken: String,
        accountEmail: String
    ): AccountCache = withContext(Dispatchers.IO) {
        val prev = cacheMap[accountEmail]
        val folderId = prev?.folderId ?: discoverOrCreateMessagesFolder(accessToken)
        val fileId = prev?.messagesFileId ?: findChild(accessToken, folderId, MESSAGES_FILE_NAME, false)

        val ws = if (fileId != null) {
            val req = Request.Builder()
                .url("${DriveApiClient.DRIVE_API}/files/$fileId?alt=media")
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    parseWorkspaceJson(resp.body?.string().orEmpty())
                } else {
                    normalizeWorkspace(MessagesWorkspace())
                }
            }
        } else {
            normalizeWorkspace(MessagesWorkspace())
        }

        val entry = AccountCache(
            folderId = folderId,
            messagesFileId = fileId,
            attachmentsFolderId = prev?.attachmentsFolderId,
            workspace = ws
        )
        cacheMap[accountEmail] = entry
        entry
    }

    suspend fun listMessages(accessToken: String, accountEmail: String): MessagesWorkspace =
        fetchWorkspaceFromDrive(accessToken, accountEmail).workspace

    suspend fun sendMessageWithAttachment(
        accessToken: String,
        accountEmail: String,
        channelId: String,
        text: String,
        attachment: PendingAttachment?,
        onProgress: (bytesDone: Long, totalBytes: Long, fileName: String) -> Unit
    ): MessagesWorkspace = withContext(Dispatchers.IO) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() && attachment == null) {
            throw IllegalArgumentException("Enter a message or attach a file.")
        }
        val cache = getOrLoadCache(accessToken, accountEmail)
        val targetCh = if (channelId.isNotBlank() && cache.workspace.channels.any { it.id == channelId }) {
            channelId
        } else {
            cache.workspace.defaultChannelId
        }

        var attachId: String? = null
        var attachName: String? = null
        var attachSize: Long? = null
        var attachMime: String? = null

        if (attachment != null) {
            val localFile = File(attachment.localFilePath)
            if (!localFile.exists()) {
                throw IllegalStateException("Staged attachment file is missing. Please re-attach.")
            }
            val attachFolder = ensureAttachmentsFolder(accessToken, cache)
            val uploaded = driveClient.uploadLocalFileWithMeta(
                accessToken = accessToken,
                parentId = attachFolder,
                file = localFile,
                fileName = attachment.name,
                mimeType = attachment.mimeType,
                onProgress = onProgress
            )
            attachId = uploaded.id
            attachName = uploaded.name
            attachSize = uploaded.size
            attachMime = uploaded.mimeType
        }

        val device = Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android"
        val msg = HubMessage(
            id = UUID.randomUUID().toString(),
            channelId = targetCh,
            text = trimmed,
            createdAt = Instant.now().toString(),
            deviceName = device,
            attachmentFileId = attachId,
            attachmentName = attachName,
            attachmentSize = attachSize,
            attachmentMime = attachMime
        )

        val nextMsgs = (cache.workspace.messages + msg).takeLast(800)
        cache.workspace = cache.workspace.copy(
            updatedAt = Instant.now().toString(),
            messages = nextMsgs
        )
        writeWorkspace(accessToken, cache)
        cache.workspace
    }

    suspend fun sendMessage(
        context: Context,
        accessToken: String,
        accountEmail: String,
        channelId: String,
        text: String,
        attachmentUri: Uri?,
        onProgress: (bytesDone: Long, totalBytes: Long, fileName: String) -> Unit
    ): MessagesWorkspace = withContext(Dispatchers.IO) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() && attachmentUri == null) {
            throw IllegalArgumentException("Enter a message or attach a file.")
        }
        val cache = getOrLoadCache(accessToken, accountEmail)
        val targetCh = if (channelId.isNotBlank() && cache.workspace.channels.any { it.id == channelId }) {
            channelId
        } else {
            cache.workspace.defaultChannelId
        }

        var attachId: String? = null
        var attachName: String? = null
        var attachSize: Long? = null
        var attachMime: String? = null

        if (attachmentUri != null) {
            val attachFolder = ensureAttachmentsFolder(accessToken, cache)
            val uploaded = driveClient.uploadUriWithMeta(
                context = context,
                accessToken = accessToken,
                parentId = attachFolder,
                uri = attachmentUri,
                onProgress = onProgress
            )
            attachId = uploaded.id
            attachName = uploaded.name
            attachSize = uploaded.size
            attachMime = uploaded.mimeType
        }

        val device = Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android"
        val msg = HubMessage(
            id = UUID.randomUUID().toString(),
            channelId = targetCh,
            text = trimmed,
            createdAt = Instant.now().toString(),
            deviceName = device,
            attachmentFileId = attachId,
            attachmentName = attachName,
            attachmentSize = attachSize,
            attachmentMime = attachMime
        )

        val nextMsgs = (cache.workspace.messages + msg).takeLast(800)
        cache.workspace = cache.workspace.copy(
            updatedAt = Instant.now().toString(),
            messages = nextMsgs
        )
        writeWorkspace(accessToken, cache)
        cache.workspace
    }

    suspend fun deleteMessage(
        accessToken: String,
        accountEmail: String,
        messageId: String
    ): MessagesWorkspace = withContext(Dispatchers.IO) {
        val cache = getOrLoadCache(accessToken, accountEmail)
        val attachToTrash = cache.workspace.messages.firstOrNull { it.id == messageId }?.attachmentFileId
        cache.workspace = cache.workspace.copy(
            updatedAt = Instant.now().toString(),
            messages = cache.workspace.messages.filterNot { it.id == messageId }
        )
        writeWorkspace(accessToken, cache)
        if (!attachToTrash.isNullOrBlank()) {
            runCatching { driveClient.trashItem(accessToken, attachToTrash) }
        }
        cache.workspace
    }

    suspend fun createChannel(
        accessToken: String,
        accountEmail: String,
        name: String
    ): MessagesWorkspace = withContext(Dispatchers.IO) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) throw IllegalArgumentException("Channel name cannot be empty.")
        val cache = getOrLoadCache(accessToken, accountEmail)
        if (cache.workspace.channels.any { it.name.equals(trimmed, ignoreCase = true) }) {
            throw IllegalArgumentException("Channel '$trimmed' already exists.")
        }
        val ch = MessageChannel(
            id = "ch_${UUID.randomUUID().toString().replace("-", "").take(10)}",
            name = trimmed,
            createdAt = Instant.now().toString()
        )
        cache.workspace = cache.workspace.copy(
            updatedAt = Instant.now().toString(),
            channels = cache.workspace.channels + ch
        )
        writeWorkspace(accessToken, cache)
        cache.workspace
    }

    suspend fun renameChannel(
        accessToken: String,
        accountEmail: String,
        channelId: String,
        newName: String
    ): MessagesWorkspace = withContext(Dispatchers.IO) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) throw IllegalArgumentException("Channel name cannot be empty.")
        val cache = getOrLoadCache(accessToken, accountEmail)
        cache.workspace = cache.workspace.copy(
            updatedAt = Instant.now().toString(),
            channels = cache.workspace.channels.map {
                if (it.id == channelId) it.copy(name = trimmed) else it
            }
        )
        writeWorkspace(accessToken, cache)
        cache.workspace
    }

    suspend fun setDefaultChannel(
        accessToken: String,
        accountEmail: String,
        channelId: String
    ): MessagesWorkspace = withContext(Dispatchers.IO) {
        val cache = getOrLoadCache(accessToken, accountEmail)
        if (cache.workspace.channels.none { it.id == channelId }) {
            throw IllegalArgumentException("Channel not found.")
        }
        cache.workspace = cache.workspace.copy(
            updatedAt = Instant.now().toString(),
            defaultChannelId = channelId
        )
        writeWorkspace(accessToken, cache)
        cache.workspace
    }

    suspend fun deleteChannel(
        accessToken: String,
        accountEmail: String,
        channelId: String
    ): MessagesWorkspace = withContext(Dispatchers.IO) {
        val cache = getOrLoadCache(accessToken, accountEmail)
        if (cache.workspace.channels.size <= 1) {
            throw IllegalArgumentException("You must keep at least one channel.")
        }
        val nextChannels = cache.workspace.channels.filterNot { it.id == channelId }
        val nextDefault = if (cache.workspace.defaultChannelId == channelId) {
            nextChannels.first().id
        } else {
            cache.workspace.defaultChannelId
        }
        cache.workspace = cache.workspace.copy(
            updatedAt = Instant.now().toString(),
            defaultChannelId = nextDefault,
            channels = nextChannels,
            messages = cache.workspace.messages.filterNot { it.channelId == channelId }
        )
        writeWorkspace(accessToken, cache)
        cache.workspace
    }
}

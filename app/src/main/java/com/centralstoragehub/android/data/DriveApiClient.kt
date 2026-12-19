package com.centralstoragehub.android.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.centralstoragehub.android.model.DriveFileItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.Locale

class DriveApiClient(private val http: OkHttpClient) {

    companion object {
        const val DRIVE_API = "https://www.googleapis.com/drive/v3"
        const val DRIVE_UPLOAD = "https://www.googleapis.com/upload/drive/v3"
        const val FOLDER_MIME = "application/vnd.google-apps.folder"
        const val STORE_FOLDER_NAME = ".CentralAppStore"
        const val MESSAGES_FOLDER_NAME = ".CentralHubMessages"
        const val CHUNK_SIZE = 4 * 1024 * 1024 // 4 MiB fast chunked upload
        const val MULTIPART_FAST_LIMIT = 5L * 1024L * 1024L // 5 MiB single-request multipart
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private val OCTET_MEDIA = "application/octet-stream".toMediaType()

        private val EXTRA_MIME_BY_EXT = mapOf(
            "zip" to "application/zip",
            "rar" to "application/vnd.rar",
            "7z" to "application/x-7z-compressed",
            "tar" to "application/x-tar",
            "gz" to "application/gzip",
            "tgz" to "application/gzip",
            "apk" to "application/vnd.android.package-archive",
            "pdf" to "application/pdf",
            "json" to "application/json",
            "md" to "text/markdown",
            "csv" to "text/csv",
            "txt" to "text/plain",
            "xml" to "application/xml",
            "doc" to "application/msword",
            "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "xls" to "application/vnd.ms-excel",
            "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "ppt" to "application/vnd.ms-powerpoint",
            "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "mp4" to "video/mp4",
            "mkv" to "video/x-matroska",
            "mp3" to "audio/mpeg",
            "wav" to "audio/wav",
            "m4a" to "audio/mp4",
            "ogg" to "audio/ogg",
            "png" to "image/png",
            "jpg" to "image/jpeg",
            "jpeg" to "image/jpeg",
            "webp" to "image/webp",
            "gif" to "image/gif",
            "svg" to "image/svg+xml",
            "exe" to "application/octet-stream",
            "msi" to "application/octet-stream",
            "bin" to "application/octet-stream",
            "iso" to "application/octet-stream"
        )

        fun resolveMimeType(fileName: String, rawMime: String?): String {
            val cleaned = rawMime?.trim()?.substringBefore(';')?.trim().orEmpty()
            if (cleaned.isNotEmpty()
                && cleaned != "*/*"
                && !cleaned.endsWith("/*")
                && cleaned != "application/octet-stream"
                && cleaned.contains('/')
                && cleaned.toMediaTypeOrNull() != null
            ) {
                return cleaned
            }
            val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
            if (ext.isNotEmpty()) {
                EXTRA_MIME_BY_EXT[ext]?.let { return it }
                MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                    ?.takeIf { it.isNotBlank() && it.toMediaTypeOrNull() != null }
                    ?.let { return it }
            }
            return if (cleaned.isNotEmpty() && cleaned != "*/*" && cleaned.toMediaTypeOrNull() != null) {
                cleaned
            } else {
                "application/octet-stream"
            }
        }

        fun safeMediaType(mime: String?): MediaType {
            val cleaned = mime?.trim().orEmpty()
            if (cleaned.isEmpty() || cleaned == "*/*") return OCTET_MEDIA
            return cleaned.toMediaTypeOrNull() ?: OCTET_MEDIA
        }
    }

    data class AboutInfo(
        val email: String,
        val displayName: String,
        val storageUsed: Long,
        val storageLimit: Long
    )

    data class HubDiscovery(
        val folderId: String,
        val folderName: String,
        val discoveredExisting: Boolean
    )

    suspend fun fetchUserAndQuota(accessToken: String): AboutInfo = withContext(Dispatchers.IO) {
        val url = "$DRIVE_API/about".toHttpUrl().newBuilder()
            .addQueryParameter("fields", "user(emailAddress,displayName),storageQuota(usage,limit)")
            .build()
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("Drive about failed (${resp.code}): $body")
            val json = JSONObject(body)
            val user = json.optJSONObject("user") ?: JSONObject()
            val quota = json.optJSONObject("storageQuota") ?: JSONObject()
            AboutInfo(
                email = user.optString("emailAddress", "unknown@gmail.com"),
                displayName = user.optString("displayName", "Google Drive"),
                storageUsed = quota.optString("usage", "0").toLongOrNull() ?: 0L,
                storageLimit = quota.optString("limit", "16106127360").toLongOrNull() ?: 16106127360L
            )
        }
    }

    suspend fun discoverOrCreateHub(
        accessToken: String,
        desiredName: String = "Central Hub"
    ): HubDiscovery = withContext(Dispatchers.IO) {
        val hubName = desiredName.trim().ifBlank { "Central Hub" }

        // 1. Search by appProperties central_hub=true
        val qTag = "mimeType = '$FOLDER_MIME' and trashed = false and appProperties has { key='central_hub' and value='true' }"
        querySingleFolder(accessToken, qTag)?.let { (id, name) ->
            return@withContext HubDiscovery(id, name.ifBlank { hubName }, true)
        }

        // 2. Search by name in root
        val escaped = hubName.replace("'", "\\'")
        val qName = "name = '$escaped' and mimeType = '$FOLDER_MIME' and 'root' in parents and trashed = false"
        querySingleFolder(accessToken, qName)?.let { (id, name) ->
            tagAsCentralHub(accessToken, id)
            return@withContext HubDiscovery(id, name, true)
        }

        // 3. Create new Central Hub folder
        val payload = JSONObject().apply {
            put("name", hubName)
            put("mimeType", FOLDER_MIME)
            put("parents", JSONArray(listOf("root")))
            put("appProperties", JSONObject().apply {
                put("central_hub", "true")
                put("hub_version", "1")
            })
        }
        val req = Request.Builder()
            .url("$DRIVE_API/files?fields=id,name")
            .header("Authorization", "Bearer $accessToken")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()
        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("Create hub failed (${resp.code}): $body")
            val v = JSONObject(body)
            HubDiscovery(v.getString("id"), v.optString("name", hubName), false)
        }
    }

    private fun querySingleFolder(accessToken: String, q: String): Pair<String, String>? {
        val url = "$DRIVE_API/files".toHttpUrl().newBuilder()
            .addQueryParameter("q", q)
            .addQueryParameter("fields", "files(id,name)")
            .addQueryParameter("pageSize", "5")
            .build()
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("files") ?: return null
            if (arr.length() == 0) return null
            val first = arr.getJSONObject(0)
            return first.getString("id") to first.optString("name", "Central Hub")
        }
    }

    private fun tagAsCentralHub(accessToken: String, folderId: String) {
        val payload = JSONObject().put(
            "appProperties",
            JSONObject().put("central_hub", "true").put("hub_version", "1")
        )
        val req = Request.Builder()
            .url("$DRIVE_API/files/$folderId")
            .header("Authorization", "Bearer $accessToken")
            .patch(payload.toString().toRequestBody(JSON_MEDIA))
            .build()
        runCatching { http.newCall(req).execute().close() }
    }

    suspend fun listFolderItems(
        accessToken: String,
        folderId: String,
        searchQuery: String? = null
    ): List<DriveFileItem> = withContext(Dispatchers.IO) {
        val q = buildString {
            append("'$folderId' in parents and trashed = false")
            if (!searchQuery.isNullOrBlank()) {
                val safe = searchQuery.trim().replace("'", "\\'")
                append(" and name contains '$safe'")
            }
        }
        val url = "$DRIVE_API/files".toHttpUrl().newBuilder()
            .addQueryParameter("q", q)
            .addQueryParameter("fields", "files(id,name,mimeType,size,modifiedTime,webViewLink,appProperties)")
            .addQueryParameter("orderBy", "folder,name_natural")
            .addQueryParameter("pageSize", "200")
            .build()
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("List folder failed (${resp.code}): $body")
            val files = JSONObject(body).optJSONArray("files") ?: JSONArray()
            val out = mutableListOf<DriveFileItem>()
            for (i in 0 until files.length()) {
                val f = files.getJSONObject(i)
                val name = f.optString("name")
                val props = f.optJSONObject("appProperties")
                // Keep hidden .CentralAppStore & .CentralHubMessages completely invisible in Files mode
                if (name == STORE_FOLDER_NAME || props?.optString("central_app_store") == "true"
                    || name == MESSAGES_FOLDER_NAME || props?.optString("central_hub_messages") == "true"
                ) {
                    continue
                }
                val mime = f.optString("mimeType")
                out.add(
                    DriveFileItem(
                        id = f.getString("id"),
                        name = name,
                        mimeType = mime,
                        isFolder = mime == FOLDER_MIME,
                        size = f.optString("size", "0").toLongOrNull() ?: 0L,
                        modifiedTime = f.optString("modifiedTime", ""),
                        webViewLink = f.optString("webViewLink", "").takeIf { it.isNotBlank() }
                    )
                )
            }
            out
        }
    }

    suspend fun listSubfolders(accessToken: String, parentId: String): List<DriveFileItem> =
        listFolderItems(accessToken, parentId).filter { it.isFolder }

    suspend fun createFolder(accessToken: String, parentId: String, name: String): DriveFileItem =
        withContext(Dispatchers.IO) {
            val payload = JSONObject().apply {
                put("name", name.trim())
                put("mimeType", FOLDER_MIME)
                put("parents", JSONArray(listOf(parentId)))
            }
            val req = Request.Builder()
                .url("$DRIVE_API/files?fields=id,name,mimeType,size,modifiedTime,webViewLink")
                .header("Authorization", "Bearer $accessToken")
                .post(payload.toString().toRequestBody(JSON_MEDIA))
                .build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IllegalStateException("Create folder failed: $body")
                val f = JSONObject(body)
                DriveFileItem(
                    id = f.getString("id"),
                    name = f.optString("name", name),
                    mimeType = FOLDER_MIME,
                    isFolder = true,
                    size = 0L,
                    modifiedTime = f.optString("modifiedTime", ""),
                    webViewLink = f.optString("webViewLink").takeIf { it.isNotBlank() }
                )
            }
        }

    suspend fun renameItem(accessToken: String, fileId: String, newName: String) =
        withContext(Dispatchers.IO) {
            val payload = JSONObject().put("name", newName.trim())
            val req = Request.Builder()
                .url("$DRIVE_API/files/$fileId")
                .header("Authorization", "Bearer $accessToken")
                .patch(payload.toString().toRequestBody(JSON_MEDIA))
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Rename failed: ${resp.body?.string().orEmpty()}")
                }
            }
        }

    suspend fun moveItem(accessToken: String, fileId: String, oldParentId: String, newParentId: String) =
        withContext(Dispatchers.IO) {
            val url = "$DRIVE_API/files/$fileId".toHttpUrl().newBuilder()
                .addQueryParameter("addParents", newParentId)
                .addQueryParameter("removeParents", oldParentId)
                .build()
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $accessToken")
                .patch("{}".toRequestBody(JSON_MEDIA))
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Move failed: ${resp.body?.string().orEmpty()}")
                }
            }
        }

    suspend fun copyItem(accessToken: String, fileId: String, parentId: String, newName: String) =
        withContext(Dispatchers.IO) {
            val payload = JSONObject().apply {
                put("name", newName)
                put("parents", JSONArray(listOf(parentId)))
            }
            val req = Request.Builder()
                .url("$DRIVE_API/files/$fileId/copy?fields=id,name")
                .header("Authorization", "Bearer $accessToken")
                .post(payload.toString().toRequestBody(JSON_MEDIA))
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Copy failed: ${resp.body?.string().orEmpty()}")
                }
            }
        }

    suspend fun trashItem(accessToken: String, fileId: String) = withContext(Dispatchers.IO) {
        val payload = JSONObject().put("trashed", true)
        val req = Request.Builder()
            .url("$DRIVE_API/files/$fileId")
            .header("Authorization", "Bearer $accessToken")
            .patch(payload.toString().toRequestBody(JSON_MEDIA))
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("Trash failed: ${resp.body?.string().orEmpty()}")
            }
        }
    }

    data class UploadedFileMeta(
        val id: String,
        val name: String,
        val size: Long,
        val mimeType: String
    )

    /**
     * Uploads a local cached File of ANY type (ZIP, RAR, 7Z, APK, PDF, media, binary, etc.)
     * using 5 MiB fast multipart or 4 MiB chunked resumable upload.
     * Never fails on unknown MIME types or FileProvider size bugs.
     */
    suspend fun uploadLocalFileWithMeta(
        accessToken: String,
        parentId: String,
        file: File,
        fileName: String,
        mimeType: String,
        onProgress: (bytesDone: Long, totalBytes: Long, fileName: String) -> Unit
    ): UploadedFileMeta = withContext(Dispatchers.IO) {
        val fileSize = file.length()
        val mime = resolveMimeType(fileName, mimeType)
        val mediaType = safeMediaType(mime)

        if (fileSize in 1L..MULTIPART_FAST_LIMIT) {
            onProgress(0L, fileSize, fileName)
            val bytes = file.readBytes()
            val boundary = "shipdeck_mp_${java.util.UUID.randomUUID().toString().replace("-", "")}"
            val metaJson = JSONObject().apply {
                put("name", fileName)
                put("parents", JSONArray(listOf(parentId)))
            }.toString()

            val baos = java.io.ByteArrayOutputStream(bytes.size + metaJson.length + 256)
            baos.write("--$boundary\r\n".toByteArray())
            baos.write("Content-Type: application/json; charset=UTF-8\r\n\r\n".toByteArray())
            baos.write(metaJson.toByteArray(Charsets.UTF_8))
            baos.write("\r\n--$boundary\r\n".toByteArray())
            baos.write("Content-Type: $mime\r\n\r\n".toByteArray())
            baos.write(bytes)
            baos.write("\r\n--$boundary--\r\n".toByteArray())

            val mpReq = Request.Builder()
                .url("$DRIVE_UPLOAD/files?uploadType=multipart&fields=id,name,mimeType,size")
                .header("Authorization", "Bearer $accessToken")
                .post(baos.toByteArray().toRequestBody("multipart/related; boundary=$boundary".toMediaType()))
                .build()

            http.newCall(mpReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IllegalStateException("Upload failed (${resp.code}): $body")
                val f = JSONObject(body)
                val finalSize = f.optString("size", fileSize.toString()).toLongOrNull() ?: fileSize
                onProgress(finalSize, finalSize, fileName)
                return@withContext UploadedFileMeta(
                    id = f.getString("id"),
                    name = f.optString("name", fileName),
                    size = finalSize,
                    mimeType = f.optString("mimeType", mime)
                )
            }
        }

        val meta = JSONObject().apply {
            put("name", fileName)
            put("parents", JSONArray(listOf(parentId)))
        }
        val initReq = Request.Builder()
            .url("$DRIVE_UPLOAD/files?uploadType=resumable&fields=id,name,mimeType,size")
            .header("Authorization", "Bearer $accessToken")
            .header("X-Upload-Content-Type", mime)
            .apply { if (fileSize > 0) header("X-Upload-Content-Length", fileSize.toString()) }
            .post(meta.toString().toRequestBody(JSON_MEDIA))
            .build()

        val uploadUrl = http.newCall(initReq).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("Upload init failed (${resp.code}): ${resp.body?.string().orEmpty()}")
            }
            resp.header("Location") ?: throw IllegalStateException("Missing upload Location header.")
        }

        var lastBody = ""
        FileInputStream(file).use { stream ->
            val buf = ByteArray(CHUNK_SIZE)
            var offset = 0L
            onProgress(0L, fileSize, fileName)

            if (fileSize == 0L) {
                val putReq = Request.Builder()
                    .url(uploadUrl)
                    .header("Content-Type", mime)
                    .put(ByteArray(0).toRequestBody(mediaType))
                    .build()
                http.newCall(putReq).execute().use { r ->
                    lastBody = r.body?.string().orEmpty()
                    if (!r.isSuccessful) throw IllegalStateException("Upload failed (${r.code})")
                }
                onProgress(0L, 0L, fileName)
            } else {
                while (offset < fileSize) {
                    var filled = 0
                    val want = minOf(CHUNK_SIZE.toLong(), fileSize - offset).toInt()
                    while (filled < want) {
                        val read = stream.read(buf, filled, want - filled)
                        if (read <= 0) break
                        filled += read
                    }
                    if (filled == 0) break

                    val endByte = offset + filled - 1
                    val chunkBody = buf.copyOf(filled).toRequestBody(mediaType)
                    val putReq = Request.Builder()
                        .url(uploadUrl)
                        .header("Content-Type", mime)
                        .header("Content-Range", "bytes $offset-$endByte/$fileSize")
                        .put(chunkBody)
                        .build()

                    http.newCall(putReq).execute().use { r ->
                        val code = r.code
                        val txt = r.body?.string().orEmpty()
                        if (code !in listOf(200, 201, 308)) {
                            throw IllegalStateException("Upload chunk failed ($code): $txt")
                        }
                        if (code == 200 || code == 201) lastBody = txt
                    }
                    offset += filled
                    onProgress(offset, fileSize, fileName)
                }
            }
        }
        val f = runCatching { JSONObject(lastBody) }.getOrNull() ?: JSONObject()
        UploadedFileMeta(
            id = f.optString("id"),
            name = f.optString("name", fileName),
            size = f.optString("size", fileSize.toString()).toLongOrNull() ?: fileSize,
            mimeType = f.optString("mimeType", mime)
        )
    }

    /**
     * Uploads an Android content:// Uri returning its Drive file ID & metadata.
     * Uses single-request uploadType=multipart for files <= 5 MiB (2x faster), falling back to chunked resumable upload.
     */
    suspend fun uploadUriWithMeta(
        context: Context,
        accessToken: String,
        parentId: String,
        uri: Uri,
        onProgress: (bytesDone: Long, totalBytes: Long, fileName: String) -> Unit
    ): UploadedFileMeta = withContext(Dispatchers.IO) {
        val (fileName, fileSize) = queryUriNameAndSize(context, uri)
        val mime = resolveMimeType(fileName, context.contentResolver.getType(uri))
        val mediaType = safeMediaType(mime)

        if (fileSize in 1L..MULTIPART_FAST_LIMIT) {
            onProgress(0L, fileSize, fileName)
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: throw IllegalStateException("Cannot read selected file.")
            val boundary = "shipdeck_mp_${java.util.UUID.randomUUID().toString().replace("-", "")}"
            val metaJson = JSONObject().apply {
                put("name", fileName)
                put("parents", JSONArray(listOf(parentId)))
            }.toString()

            val baos = java.io.ByteArrayOutputStream(bytes.size + metaJson.length + 256)
            baos.write("--$boundary\r\n".toByteArray())
            baos.write("Content-Type: application/json; charset=UTF-8\r\n\r\n".toByteArray())
            baos.write(metaJson.toByteArray(Charsets.UTF_8))
            baos.write("\r\n--$boundary\r\n".toByteArray())
            baos.write("Content-Type: $mime\r\n\r\n".toByteArray())
            baos.write(bytes)
            baos.write("\r\n--$boundary--\r\n".toByteArray())

            val mpReq = Request.Builder()
                .url("$DRIVE_UPLOAD/files?uploadType=multipart&fields=id,name,mimeType,size")
                .header("Authorization", "Bearer $accessToken")
                .post(baos.toByteArray().toRequestBody("multipart/related; boundary=$boundary".toMediaType()))
                .build()

            http.newCall(mpReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IllegalStateException("Upload failed (${resp.code}): $body")
                val f = JSONObject(body)
                val finalSize = f.optString("size", fileSize.toString()).toLongOrNull() ?: fileSize
                onProgress(finalSize, finalSize, fileName)
                return@withContext UploadedFileMeta(
                    id = f.getString("id"),
                    name = f.optString("name", fileName),
                    size = finalSize,
                    mimeType = f.optString("mimeType", mime)
                )
            }
        }

        val meta = JSONObject().apply {
            put("name", fileName)
            put("parents", JSONArray(listOf(parentId)))
        }
        val initReq = Request.Builder()
            .url("$DRIVE_UPLOAD/files?uploadType=resumable&fields=id,name,mimeType,size")
            .header("Authorization", "Bearer $accessToken")
            .header("X-Upload-Content-Type", mime)
            .apply { if (fileSize > 0) header("X-Upload-Content-Length", fileSize.toString()) }
            .post(meta.toString().toRequestBody(JSON_MEDIA))
            .build()

        val uploadUrl = http.newCall(initReq).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("Upload init failed (${resp.code}): ${resp.body?.string().orEmpty()}")
            }
            resp.header("Location") ?: throw IllegalStateException("Missing upload Location header.")
        }

        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Cannot read selected file.")

        var lastBody = ""
        input.use { stream ->
            val buf = ByteArray(CHUNK_SIZE)
            var offset = 0L
            onProgress(0L, fileSize, fileName)

            if (fileSize == 0L) {
                val putReq = Request.Builder()
                    .url(uploadUrl)
                    .header("Content-Type", mime)
                    .put(ByteArray(0).toRequestBody(mediaType))
                    .build()
                http.newCall(putReq).execute().use { r ->
                    lastBody = r.body?.string().orEmpty()
                    if (!r.isSuccessful) throw IllegalStateException("Upload failed (${r.code})")
                }
                onProgress(0L, 0L, fileName)
            } else {
                while (offset < fileSize) {
                    var filled = 0
                    val want = minOf(CHUNK_SIZE.toLong(), fileSize - offset).toInt()
                    while (filled < want) {
                        val read = stream.read(buf, filled, want - filled)
                        if (read <= 0) break
                        filled += read
                    }
                    if (filled == 0) break

                    val endByte = offset + filled - 1
                    val chunkBody = buf.copyOf(filled).toRequestBody(mediaType)
                    val putReq = Request.Builder()
                        .url(uploadUrl)
                        .header("Content-Type", mime)
                        .header("Content-Range", "bytes $offset-$endByte/$fileSize")
                        .put(chunkBody)
                        .build()

                    http.newCall(putReq).execute().use { r ->
                        val code = r.code
                        val txt = r.body?.string().orEmpty()
                        if (code !in listOf(200, 201, 308)) {
                            throw IllegalStateException("Upload chunk failed ($code): $txt")
                        }
                        if (code == 200 || code == 201) lastBody = txt
                    }
                    offset += filled
                    onProgress(offset, fileSize, fileName)
                }
            }
        }
        val f = runCatching { JSONObject(lastBody) }.getOrNull() ?: JSONObject()
        UploadedFileMeta(
            id = f.optString("id"),
            name = f.optString("name", fileName),
            size = f.optString("size", fileSize.toString()).toLongOrNull() ?: fileSize,
            mimeType = f.optString("mimeType", mime)
        )
    }

    /**
     * Streams an Android content:// Uri to Google Drive in fast resumable chunks (low RAM).
     */
    suspend fun uploadUriResumable(
        context: Context,
        accessToken: String,
        parentId: String,
        uri: Uri,
        onProgress: (bytesDone: Long, totalBytes: Long, fileName: String) -> Unit
    ): String = withContext(Dispatchers.IO) {
        val (fileName, fileSize) = queryUriNameAndSize(context, uri)
        val mime = resolveMimeType(fileName, context.contentResolver.getType(uri))
        val mediaType = safeMediaType(mime)

        val meta = JSONObject().apply {
            put("name", fileName)
            put("parents", JSONArray(listOf(parentId)))
        }
        val initReq = Request.Builder()
            .url("$DRIVE_UPLOAD/files?uploadType=resumable&fields=id,name")
            .header("Authorization", "Bearer $accessToken")
            .header("X-Upload-Content-Type", mime)
            .apply { if (fileSize > 0) header("X-Upload-Content-Length", fileSize.toString()) }
            .post(meta.toString().toRequestBody(JSON_MEDIA))
            .build()

        val uploadUrl = http.newCall(initReq).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("Upload init failed (${resp.code}): ${resp.body?.string().orEmpty()}")
            }
            resp.header("Location") ?: throw IllegalStateException("Missing upload Location header.")
        }

        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Cannot read selected file.")

        input.use { stream ->
            val buf = ByteArray(CHUNK_SIZE)
            var offset = 0L
            onProgress(0L, fileSize, fileName)

            if (fileSize == 0L) {
                val putReq = Request.Builder()
                    .url(uploadUrl)
                    .header("Content-Type", mime)
                    .put(ByteArray(0).toRequestBody(mediaType))
                    .build()
                http.newCall(putReq).execute().use { r ->
                    if (!r.isSuccessful) throw IllegalStateException("Upload failed (${r.code})")
                }
                onProgress(0L, 0L, fileName)
                return@withContext fileName
            }

            while (offset < fileSize) {
                var filled = 0
                val want = minOf(CHUNK_SIZE.toLong(), fileSize - offset).toInt()
                while (filled < want) {
                    val read = stream.read(buf, filled, want - filled)
                    if (read <= 0) break
                    filled += read
                }
                if (filled == 0) break

                val endByte = offset + filled - 1
                val chunkBody = buf.copyOf(filled).toRequestBody(mediaType)
                val putReq = Request.Builder()
                    .url(uploadUrl)
                    .header("Content-Type", mime)
                    .header("Content-Range", "bytes $offset-$endByte/$fileSize")
                    .put(chunkBody)
                    .build()

                http.newCall(putReq).execute().use { r ->
                    val code = r.code
                    if (code !in listOf(200, 201, 308)) {
                        throw IllegalStateException("Upload chunk failed ($code): ${r.body?.string().orEmpty()}")
                    }
                }
                offset += filled
                onProgress(offset, fileSize, fileName)
            }
        }
        fileName
    }

    /**
     * Streams a Drive file directly to public Downloads/CentralHub/ via Scoped Storage (zero permissions).
     */
    suspend fun downloadToPublicDownloads(
        context: Context,
        accessToken: String,
        fileId: String,
        fileName: String,
        mimeType: String,
        totalBytes: Long,
        onProgress: (bytesDone: Long, totalBytes: Long) -> Unit
    ): Uri = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$DRIVE_API/files/$fileId?alt=media")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("Download failed (${resp.code}): ${resp.body?.string().orEmpty()}")
            }
            val body = resp.body ?: throw IllegalStateException("Empty download stream.")
            val expectedTotal = if (totalBytes > 0) totalBytes else body.contentLength().coerceAtLeast(0L)

            val (destUri, outStream) = openPublicDownloadStream(context, fileName, mimeType)
            outStream.use { out ->
                body.byteStream().use { input ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var lastEmit = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        done += n
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 120L || done == expectedTotal) {
                            onProgress(done, expectedTotal)
                            lastEmit = now
                        }
                    }
                    onProgress(done, expectedTotal.coerceAtLeast(done))
                }
            }
            destUri
        }
    }

    suspend fun downloadToLocalFile(
        accessToken: String,
        fileId: String,
        destFile: File,
        totalBytes: Long,
        onProgress: (bytesDone: Long, totalBytes: Long) -> Unit
    ): File = withContext(Dispatchers.IO) {
        destFile.parentFile?.mkdirs()
        val req = Request.Builder()
            .url("$DRIVE_API/files/$fileId?alt=media")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("Download failed (${resp.code}): ${resp.body?.string().orEmpty()}")
            }
            val body = resp.body ?: throw IllegalStateException("Empty stream.")
            val expectedTotal = if (totalBytes > 0) totalBytes else body.contentLength().coerceAtLeast(0L)
            FileOutputStream(destFile).use { out ->
                body.byteStream().use { input ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var lastEmit = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        done += n
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 120L || done == expectedTotal) {
                            onProgress(done, expectedTotal)
                            lastEmit = now
                        }
                    }
                    onProgress(done, expectedTotal.coerceAtLeast(done))
                }
            }
        }
        destFile
    }

    private fun openPublicDownloadStream(
        context: Context,
        fileName: String,
        mimeType: String
    ): Pair<Uri, OutputStream> {
        val safeMime = resolveMimeType(fileName, mimeType)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, safeMime)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/CentralHub")
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not create file in Downloads/CentralHub.")
            val os = context.contentResolver.openOutputStream(uri)
                ?: throw IllegalStateException("Could not open Downloads output stream.")
            uri to os
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "CentralHub"
            ).apply { mkdirs() }
            val file = File(dir, fileName)
            Uri.fromFile(file) to FileOutputStream(file)
        }
    }

    private fun queryUriNameAndSize(context: Context, uri: Uri): Pair<String, Long> {
        var name = "upload_${System.currentTimeMillis()}"
        var size = 0L
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
            if (c.moveToFirst()) {
                if (nameIdx >= 0) c.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { name = it }
                if (sizeIdx >= 0 && !c.isNull(sizeIdx)) size = c.getLong(sizeIdx)
            }
        }
        if (size <= 0L) {
            runCatching {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    if (afd.length > 0) size = afd.length
                }
            }
        }
        return name to size
    }
}

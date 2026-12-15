package com.centralstoragehub.android.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.centralstoragehub.android.model.InstalledAppRecord
import com.centralstoragehub.android.model.StoreApp
import com.centralstoragehub.android.model.StoreCatalog
import com.centralstoragehub.android.model.StoreRelease
import com.centralstoragehub.android.provider.ApkContentProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.time.Instant

class AppStoreManager(
    private val http: OkHttpClient,
    private val driveClient: DriveApiClient,
    private val configStore: ConfigStore
) {

    suspend fun fetchCatalog(accessToken: String): StoreCatalog = withContext(Dispatchers.IO) {
        val storeFolderId = discoverStoreFolder(accessToken) ?: return@withContext StoreCatalog()
        val catalogFileId = findFileInFolder(accessToken, storeFolderId, "catalog.json")
            ?: return@withContext StoreCatalog()

        val req = Request.Builder()
            .url("${DriveApiClient.DRIVE_API}/files/$catalogFileId?alt=media")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        val raw = http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("Catalog read failed (${resp.code}): $body")
            body
        }

        val root = JSONObject(raw)
        val appsArr = root.optJSONArray("apps") ?: JSONArray()
        val apps = mutableListOf<StoreApp>()

        for (i in 0 until appsArr.length()) {
            val a = appsArr.getJSONObject(i)
            val relArr = a.optJSONArray("releases") ?: JSONArray()
            val releases = (0 until relArr.length()).map { j ->
                val r = relArr.getJSONObject(j)
                StoreRelease(
                    version = r.optString("version"),
                    releaseNotes = r.optString("release_notes"),
                    fileId = r.optString("file_id"),
                    fileName = r.optString("file_name"),
                    size = r.optLong("size", 0L),
                    sha256 = r.optString("sha256"),
                    installType = r.optString("install_type"),
                    publishedAt = r.optString("published_at"),
                    publishedFrom = r.optString("published_from")
                )
            }
            val iconFileId = a.optString("icon_file_id").takeIf { it.isNotBlank() && it != "null" }
            val localIconPath = iconFileId?.let { cacheIcon(accessToken, it) }

            apps.add(
                StoreApp(
                    appId = a.optString("app_id"),
                    name = a.optString("name"),
                    description = a.optString("description"),
                    platform = a.optString("platform", "windows"),
                    executableName = a.optString("executable_name"),
                    latestVersion = a.optString("latest_version"),
                    iconFileId = iconFileId,
                    localIconPath = localIconPath,
                    archived = a.optBoolean("archived", false),
                    releases = releases
                )
            )
        }

        StoreCatalog(
            schemaVersion = root.optInt("schema_version", 2),
            updatedAt = root.optString("updated_at"),
            apps = apps.filterNot { it.archived }
        )
    }

    private fun discoverStoreFolder(accessToken: String): String? {
        val qTag = "mimeType = '${DriveApiClient.FOLDER_MIME}' and trashed = false and appProperties has { key='central_app_store' and value='true' }"
        queryFirstId(accessToken, qTag)?.let { return it }
        val qName = "name = '${DriveApiClient.STORE_FOLDER_NAME}' and mimeType = '${DriveApiClient.FOLDER_MIME}' and 'root' in parents and trashed = false"
        return queryFirstId(accessToken, qName)
    }

    private fun findFileInFolder(accessToken: String, folderId: String, name: String): String? {
        val safe = name.replace("'", "\\'")
        val q = "'$folderId' in parents and name = '$safe' and trashed = false"
        return queryFirstId(accessToken, q)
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

    private fun cacheIcon(accessToken: String, iconFileId: String): String? {
        val cached = File(configStore.iconsCacheDir, "$iconFileId.png")
        if (cached.exists() && cached.length() > 0) return cached.absolutePath
        val req = Request.Builder()
            .url("${DriveApiClient.DRIVE_API}/files/$iconFileId?alt=media")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        return runCatching {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val bytes = resp.body?.bytes() ?: return null
                if (bytes.isEmpty()) return null
                cached.writeBytes(bytes)
                cached.absolutePath
            }
        }.getOrNull()
    }

    /**
     * Resolves installed version live via Android PackageManager (when package name is known)
     * and merges with local installed_apps.json records.
     */
    fun resolveInstalledApps(context: Context, catalogApps: List<StoreApp>): Map<String, InstalledAppRecord> {
        val pm = context.packageManager
        val saved = configStore.loadInstalledApps().associateBy { it.appId }.toMutableMap()

        for (app in catalogApps) {
            if (app.platform != "android") continue
            val candidatePkg = when {
                app.executableName.contains(".") -> app.executableName.trim()
                app.appId.contains("central-storage-hub") || app.appId.contains("shipdeck") || app.appId.contains("ship-deck") -> context.packageName
                else -> saved[app.appId]?.packageName.orEmpty()
            }
            if (candidatePkg.isNotBlank()) {
                val info = getPackageInfoCompat(pm, candidatePkg)
                if (info != null) {
                    saved[app.appId] = InstalledAppRecord(
                        appId = app.appId,
                        name = app.name,
                        packageName = candidatePkg,
                        installedVersion = info.versionName ?: saved[app.appId]?.installedVersion ?: "1.0.0",
                        installedAt = saved[app.appId]?.installedAt ?: Instant.now().toString()
                    )
                }
            }
        }
        return saved
    }

    private fun getPackageInfoCompat(pm: PackageManager, pkg: String): PackageInfo? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, 0)
            }
        } catch (_: Exception) {
            null
        }
    }

    fun canInstallApks(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    /**
     * Downloads APK from Drive, verifies SHA-256, extracts its real Android package name,
     * records installation, and triggers Vivo-safe ApkContentProvider 1-tap install.
     */
    suspend fun downloadAndInstallApk(
        context: Context,
        accessToken: String,
        app: StoreApp,
        release: StoreRelease,
        onProgress: (bytesDone: Long, totalBytes: Long) -> Unit
    ): String = withContext(Dispatchers.IO) {
        val safeName = "${app.appId}-${release.version}.apk".replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val destFile = File(configStore.apksCacheDir, safeName)

        driveClient.downloadToLocalFile(
            accessToken = accessToken,
            fileId = release.fileId,
            destFile = destFile,
            totalBytes = release.size,
            onProgress = onProgress
        )

        if (release.sha256.isNotBlank()) {
            val actual = computeSha256(destFile)
            if (!actual.equals(release.sha256.trim(), ignoreCase = true)) {
                destFile.delete()
                throw IllegalStateException("SHA-256 mismatch! Downloaded APK may be corrupted.")
            }
        }

        // Read actual Android packageName from the APK archive so Launch & Update detection always work!
        val archivePkg = readApkPackageName(context, destFile) ?: app.executableName
        configStore.upsertInstalledApp(
            InstalledAppRecord(
                appId = app.appId,
                name = app.name,
                packageName = archivePkg,
                installedVersion = release.version,
                installedAt = Instant.now().toString()
            )
        )

        withContext(Dispatchers.Main) {
            val uri = ApkContentProvider.buildUri(context.packageName, destFile.name)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }

        "Installer opened for ${app.name} v${release.version} (SHA-256 verified)."
    }

    fun launchAndroidApp(context: Context, record: InstalledAppRecord): Boolean {
        if (record.packageName.isBlank()) return false
        val intent = context.packageManager.getLaunchIntentForPackage(record.packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return true
    }

    private fun readApkPackageName(context: Context, apkFile: File): String? {
        return try {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkFile.absolutePath, 0)
            }
            info?.packageName
        } catch (_: Exception) {
            null
        }
    }

    private fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

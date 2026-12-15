package com.centralstoragehub.android.data

import android.content.Context
import com.centralstoragehub.android.model.DriveAccount
import com.centralstoragehub.android.model.InstalledAppRecord
import com.centralstoragehub.android.model.OAuthConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class ConfigStore(context: Context) {

    private val configFile = File(context.filesDir, "central_hub_config.json")
    private val installedFile = File(context.filesDir, "installed_apps.json")
    val iconsCacheDir: File = File(context.cacheDir, "store_icons").apply { mkdirs() }
    val apksCacheDir: File = File(context.cacheDir, "store_apks").apply { mkdirs() }

    data class PersistedState(
        val oauth: OAuthConfig = OAuthConfig(),
        val accounts: List<DriveAccount> = emptyList()
    )

    @Synchronized
    fun loadState(): PersistedState {
        if (!configFile.exists()) return PersistedState()
        return try {
            val root = JSONObject(configFile.readText())
            val oauthObj = root.optJSONObject("oauth") ?: JSONObject()
            val starterArr = oauthObj.optJSONArray("starter_folders") ?: JSONArray()
            val starters = (0 until starterArr.length()).mapNotNull { starterArr.optString(it).takeIf { s -> s.isNotBlank() } }
            val oauth = OAuthConfig(
                clientId = oauthObj.optString("client_id", ""),
                clientSecret = oauthObj.optString("client_secret", ""),
                hubRootName = oauthObj.optString("hub_root_name", "Central Hub").ifBlank { "Central Hub" },
                starterFolders = starters
            )

            val accArr = root.optJSONArray("accounts") ?: JSONArray()
            val accounts = (0 until accArr.length()).map { idx ->
                val o = accArr.getJSONObject(idx)
                DriveAccount(
                    id = o.optString("id"),
                    email = o.optString("email"),
                    displayName = o.optString("display_name"),
                    accessToken = o.optString("access_token"),
                    refreshToken = o.optString("refresh_token"),
                    expiresAtEpochSec = o.optLong("expires_at", 0L),
                    isDefault = o.optBoolean("is_default", false),
                    hubFolderId = o.optString("hub_folder_id"),
                    hubFolderName = o.optString("hub_folder_name", "Central Hub"),
                    hubDiscoveredExisting = o.optBoolean("hub_discovered_existing", false),
                    storageUsed = o.optLong("storage_used", 0L),
                    storageLimit = o.optLong("storage_limit", 0L),
                    connectedAt = o.optString("connected_at")
                )
            }
            PersistedState(oauth = oauth, accounts = accounts)
        } catch (_: Exception) {
            PersistedState()
        }
    }

    @Synchronized
    fun saveState(state: PersistedState) {
        val oauthObj = JSONObject().apply {
            put("client_id", state.oauth.clientId)
            put("client_secret", state.oauth.clientSecret)
            put("hub_root_name", state.oauth.hubRootName.ifBlank { "Central Hub" })
            put("starter_folders", JSONArray(state.oauth.starterFolders))
        }
        val accArr = JSONArray()
        state.accounts.forEach { acc ->
            accArr.put(JSONObject().apply {
                put("id", acc.id)
                put("email", acc.email)
                put("display_name", acc.displayName)
                put("access_token", acc.accessToken)
                put("refresh_token", acc.refreshToken)
                put("expires_at", acc.expiresAtEpochSec)
                put("is_default", acc.isDefault)
                put("hub_folder_id", acc.hubFolderId)
                put("hub_folder_name", acc.hubFolderName)
                put("hub_discovered_existing", acc.hubDiscoveredExisting)
                put("storage_used", acc.storageUsed)
                put("storage_limit", acc.storageLimit)
                put("connected_at", acc.connectedAt)
            })
        }
        val root = JSONObject().apply {
            put("oauth", oauthObj)
            put("accounts", accArr)
        }
        configFile.writeText(root.toString(2))
    }

    fun exportOAuthJson(oauth: OAuthConfig): String {
        return JSONObject().apply {
            put("client_id", oauth.clientId)
            put("client_secret", oauth.clientSecret)
            put("hub_root_name", oauth.hubRootName.ifBlank { "Central Hub" })
            put("starter_folders", JSONArray(oauth.starterFolders))
        }.toString(2)
    }

    fun parseOAuthJson(raw: String): OAuthConfig {
        val obj = JSONObject(raw.trim())
        val clientId = obj.optString("client_id", "").trim()
        require(clientId.isNotEmpty()) { "Missing client_id in JSON." }
        val startersArr = obj.optJSONArray("starter_folders") ?: JSONArray()
        val starters = (0 until startersArr.length()).mapNotNull { startersArr.optString(it).takeIf { s -> s.isNotBlank() } }
        return OAuthConfig(
            clientId = clientId,
            clientSecret = obj.optString("client_secret", "").trim(),
            hubRootName = obj.optString("hub_root_name", "Central Hub").ifBlank { "Central Hub" },
            starterFolders = starters
        )
    }

    @Synchronized
    fun loadInstalledApps(): List<InstalledAppRecord> {
        if (!installedFile.exists()) return emptyList()
        return try {
            val root = JSONObject(installedFile.readText())
            val arr = root.optJSONArray("apps") ?: JSONArray()
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                InstalledAppRecord(
                    appId = o.optString("app_id"),
                    name = o.optString("name"),
                    packageName = o.optString("package_name"),
                    installedVersion = o.optString("installed_version"),
                    installedAt = o.optString("installed_at")
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun upsertInstalledApp(record: InstalledAppRecord): List<InstalledAppRecord> {
        val list = loadInstalledApps().toMutableList()
        val idx = list.indexOfFirst { it.appId == record.appId }
        if (idx >= 0) list[idx] = record else list.add(record)
        val arr = JSONArray()
        list.forEach { rec ->
            arr.put(JSONObject().apply {
                put("app_id", rec.appId)
                put("name", rec.name)
                put("package_name", rec.packageName)
                put("installed_version", rec.installedVersion)
                put("installed_at", rec.installedAt)
            })
        }
        installedFile.writeText(JSONObject().put("apps", arr).toString(2))
        return list
    }
}

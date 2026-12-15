package com.centralstoragehub.android.data

import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.browser.customtabs.CustomTabsIntent
import com.centralstoragehub.android.model.DriveAccount
import com.centralstoragehub.android.model.OAuthConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

class OAuthManager(private val httpClient: OkHttpClient) {

    data class TokenResult(
        val accessToken: String,
        val refreshToken: String,
        val expiresAtEpochSec: Long
    )

    private fun randomUrlSafe(byteLen: Int): String {
        val bytes = ByteArray(byteLen)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun pkceChallenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    /**
     * Runs Google Desktop OAuth 2.0 PKCE loopback via Chrome Custom Tabs so the user
     * can reuse the EXACT same OAuth JSON exported from their Windows PC!
     */
    suspend fun runGoogleOAuthFlow(
        context: Context,
        config: OAuthConfig
    ): TokenResult = withContext(Dispatchers.IO) {
        val clientId = config.clientId.trim()
        require(clientId.isNotEmpty()) { "Save or Import your Google OAuth Client ID first." }

        val verifier = randomUrlSafe(48)
        val challenge = pkceChallenge(verifier)
        val state = randomUrlSafe(24)

        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        server.soTimeout = 180_000
        val port = server.localPort
        val redirectUri = "http://127.0.0.1:$port/callback"

        val authUrl = buildString {
            append("https://accounts.google.com/o/oauth2/v2/auth?")
            append("client_id=").append(URLEncoder.encode(clientId, "UTF-8"))
            append("&redirect_uri=").append(URLEncoder.encode(redirectUri, "UTF-8"))
            append("&response_type=code")
            append("&scope=").append(URLEncoder.encode("https://www.googleapis.com/auth/drive email profile", "UTF-8"))
            append("&code_challenge=").append(URLEncoder.encode(challenge, "UTF-8"))
            append("&code_challenge_method=S256")
            append("&state=").append(URLEncoder.encode(state, "UTF-8"))
            append("&access_type=offline")
            append("&prompt=consent")
        }

        withContext(Dispatchers.Main) {
            val tabsIntent = CustomTabsIntent.Builder()
                .setShowTitle(true)
                .build()
            tabsIntent.intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            tabsIntent.launchUrl(context, Uri.parse(authUrl))
        }

        val code: String = server.use { srv ->
            val socket = srv.accept()
            socket.use { s ->
                val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                val requestLine = reader.readLine() ?: throw IllegalStateException("Empty OAuth callback.")
                val path = requestLine.split(" ").getOrNull(1) ?: ""
                val query = path.substringAfter("?", "")
                val params = query.split("&").mapNotNull { kv ->
                    val parts = kv.split("=", limit = 2)
                    if (parts.size == 2) {
                        URLDecoder.decode(parts[0], "UTF-8") to URLDecoder.decode(parts[1], "UTF-8")
                    } else null
                }.toMap()

                val html = if (params["error"] != null) {
                    "<html><body style='font-family:sans-serif;text-align:center;padding:48px;background:#F4F6F9;color:#0F172A'><h2>Sign-in Cancelled</h2><p>You can return to Central Storage Hub.</p></body></html>"
                } else {
                    "<html><body style='font-family:sans-serif;text-align:center;padding:48px;background:#0F172A;color:#FFFFFF'><h2>Connected to Central Storage Hub</h2><p style='color:#94A3B8'>You can close this tab and return to the app.</p></body></html>"
                }
                val resp = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${html.toByteArray().size}\r\nConnection: close\r\n\r\n$html"
                s.getOutputStream().write(resp.toByteArray())
                s.getOutputStream().flush()

                params["error"]?.let { err ->
                    throw IllegalStateException("Google OAuth error: $err")
                }
                if (params["state"] != state) {
                    throw IllegalStateException("OAuth state mismatch.")
                }
                params["code"] ?: throw IllegalStateException("Missing authorization code.")
            }
        }

        val formBuilder = FormBody.Builder()
            .add("client_id", clientId)
            .add("code", code)
            .add("code_verifier", verifier)
            .add("grant_type", "authorization_code")
            .add("redirect_uri", redirectUri)
        if (config.clientSecret.isNotBlank()) {
            formBuilder.add("client_secret", config.clientSecret.trim())
        }

        val req = Request.Builder()
            .url("https://oauth2.googleapis.com/token")
            .post(formBuilder.build())
            .build()

        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Token exchange rejected (${resp.code}): $body")
            }
            val json = JSONObject(body)
            val accessToken = json.optString("access_token")
            require(accessToken.isNotBlank()) { "No access_token in OAuth response." }
            val refreshToken = json.optString("refresh_token", "")
            val expiresIn = json.optLong("expires_in", 3600L)
            val expiresAt = (System.currentTimeMillis() / 1000L) + expiresIn - 90L
            TokenResult(accessToken, refreshToken, expiresAt)
        }
    }

    suspend fun ensureValidToken(
        config: OAuthConfig,
        account: DriveAccount,
        onAccountUpdated: (DriveAccount) -> Unit
    ): String = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis() / 1000L
        if (account.accessToken.isNotBlank() && account.expiresAtEpochSec > now) {
            return@withContext account.accessToken
        }
        require(account.refreshToken.isNotBlank()) {
            "Session expired for ${account.email}. Reconnect this drive in Settings."
        }

        val formBuilder = FormBody.Builder()
            .add("client_id", config.clientId.trim())
            .add("refresh_token", account.refreshToken)
            .add("grant_type", "refresh_token")
        if (config.clientSecret.isNotBlank()) {
            formBuilder.add("client_secret", config.clientSecret.trim())
        }

        val req = Request.Builder()
            .url("https://oauth2.googleapis.com/token")
            .post(formBuilder.build())
            .build()

        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Token refresh failed (${resp.code}): $body")
            }
            val json = JSONObject(body)
            val newToken = json.optString("access_token")
            require(newToken.isNotBlank()) { "No access_token in refresh response." }
            val expiresIn = json.optLong("expires_in", 3600L)
            val updated = account.copy(
                accessToken = newToken,
                expiresAtEpochSec = (System.currentTimeMillis() / 1000L) + expiresIn - 90L
            )
            onAccountUpdated(updated)
            newToken
        }
    }
}

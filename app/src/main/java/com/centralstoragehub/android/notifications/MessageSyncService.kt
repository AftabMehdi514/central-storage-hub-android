package com.centralstoragehub.android.notifications

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.centralstoragehub.android.data.ConfigStore
import com.centralstoragehub.android.data.DriveApiClient
import com.centralstoragehub.android.data.MessagesManager
import com.centralstoragehub.android.data.OAuthManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.Locale
import java.util.concurrent.TimeUnit

class MessageSyncService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }
    private val configStore by lazy { ConfigStore(applicationContext) }
    private val oauthManager by lazy { OAuthManager(httpClient) }
    private val driveClient by lazy { DriveApiClient(httpClient) }
    private val messagesManager by lazy { MessagesManager(httpClient, driveClient) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startAsForeground()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForeground()
        if (pollJob == null || pollJob?.isActive != true) {
            pollJob = serviceScope.launch {
                val myDevice = (Build.MODEL?.takeIf { it.isNotBlank() } ?: "Phone").trim().lowercase(Locale.US)
                while (isActive) {
                    runCatching {
                        val persisted = configStore.loadState()
                        val acc = persisted.accounts.firstOrNull { it.isDefault } ?: persisted.accounts.firstOrNull()
                        if (acc != null) {
                            val token = oauthManager.ensureValidToken(persisted.oauth, acc) { updatedAcc ->
                                val nextList = persisted.accounts.map { if (it.id == updatedAcc.id) updatedAcc else it }
                                configStore.saveState(ConfigStore.PersistedState(oauth = persisted.oauth, accounts = nextList))
                            }
                            val ws = messagesManager.listMessages(token, acc.email)
                            val fresh = DownloadNotificationManager.processIncomingMessages(
                                applicationContext,
                                ws.messages,
                                myDevice
                            )
                            fresh.takeLast(3).forEach { msg ->
                                val chName = ws.channels.firstOrNull { it.id == msg.channelId }?.name ?: msg.channelId
                                DownloadNotificationManager.showNewMessageNotification(
                                    context = applicationContext,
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
                    }
                    delay(10_000L)
                }
            }
        }
        return START_STICKY
    }

    private fun startAsForeground() {
        val notif = DownloadNotificationManager.buildBackgroundSyncNotification(applicationContext)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                DownloadNotificationManager.BG_SYNC_NOTIF_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(DownloadNotificationManager.BG_SYNC_NOTIF_ID, notif)
        }
    }

    override fun onDestroy() {
        pollJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        fun start(context: Context) {
            runCatching {
                val intent = Intent(context, MessageSyncService::class.java)
                ContextCompat.startForegroundService(context, intent)
            }
        }
    }
}

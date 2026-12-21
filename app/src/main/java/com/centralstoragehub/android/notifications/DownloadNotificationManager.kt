package com.centralstoragehub.android.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import java.io.File
import java.util.Locale

object DownloadNotificationManager {
    private const val CHANNEL_PROGRESS = "shipdeck_download_progress"
    private const val CHANNEL_COMPLETE = "shipdeck_download_complete"
    private const val CHANNEL_MESSAGES = "shipdeck_messages"
    const val CHANNEL_SYNC_BG = "shipdeck_sync_background"
    const val BG_SYNC_NOTIF_ID = 49999
    private const val PREFS_SEEN_MSGS = "shipdeck_seen_messages_v1"

    const val ACTION_OPEN = "com.centralstoragehub.android.action.DOWNLOAD_OPEN"
    const val ACTION_WHATSAPP = "com.centralstoragehub.android.action.DOWNLOAD_WHATSAPP"
    const val ACTION_SHARE = "com.centralstoragehub.android.action.DOWNLOAD_SHARE"
    const val ACTION_DELETE = "com.centralstoragehub.android.action.DOWNLOAD_DELETE"
    const val ACTION_COPY_TEXT = "com.centralstoragehub.android.action.COPY_MESSAGE_TEXT"

    const val EXTRA_URI = "extra_uri"
    const val EXTRA_MIME = "extra_mime"
    const val EXTRA_FILE_NAME = "extra_file_name"
    const val EXTRA_NOTIF_ID = "extra_notif_id"
    const val EXTRA_COPY_TEXT = "extra_copy_text"
    const val EXTRA_OPEN_TAB = "extra_open_tab"
    const val EXTRA_CHANNEL_ID = "extra_channel_id"
    const val EXTRA_DL_FILE_ID = "extra_dl_file_id"
    const val EXTRA_DL_FILE_NAME = "extra_dl_file_name"
    const val EXTRA_DL_MIME = "extra_dl_mime"
    const val EXTRA_DL_SIZE = "extra_dl_size"

    private val lastUpdateMs = HashMap<Int, Long>()

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val progressChannel = NotificationChannel(
                CHANNEL_PROGRESS,
                "Download Progress",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Live progress bar for ShipDeck file downloads"
                setShowBadge(false)
            }
            val completeChannel = NotificationChannel(
                CHANNEL_COMPLETE,
                "Completed Downloads",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Download completion alerts with Open, WhatsApp, Share, and Delete actions"
            }
            val msgChannel = NotificationChannel(
                CHANNEL_MESSAGES,
                "New Messages",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Incoming ShipDeck messages from your PC and other devices"
            }
            val bgSyncChannel = NotificationChannel(
                CHANNEL_SYNC_BG,
                "Background Sync Status (Safe to Hide)",
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                description = "Silent background listener status — you can turn this channel OFF without affecting New Messages alerts"
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
                enableLights(false)
                lockscreenVisibility = Notification.VISIBILITY_SECRET
            }
            nm.createNotificationChannel(progressChannel)
            nm.createNotificationChannel(completeChannel)
            nm.createNotificationChannel(msgChannel)
            nm.createNotificationChannel(bgSyncChannel)
        }
    }

    private fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    fun notificationIdFor(transferId: String): Int {
        return 40000 + (transferId.hashCode() and 0x0FFF)
    }

    fun showProgress(
        context: Context,
        notifId: Int,
        fileName: String,
        bytesDone: Long,
        totalBytes: Long
    ) {
        if (!canPostNotifications(context)) return
        val now = System.currentTimeMillis()
        val prev = lastUpdateMs[notifId] ?: 0L
        if (now - prev < 450L && bytesDone < totalBytes) return
        lastUpdateMs[notifId] = now

        ensureChannels(context)
        val indeterminate = totalBytes <= 0L
        val pct = if (indeterminate) 0 else ((bytesDone * 100L) / totalBytes).toInt().coerceIn(0, 100)
        val subtitle = if (indeterminate) {
            "Downloading ${formatSize(bytesDone)}..."
        } else {
            "$pct% · ${formatSize(bytesDone)} / ${formatSize(totalBytes)}"
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(fileName)
            .setContentText(subtitle)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(100, pct, indeterminate)

        runCatching {
            NotificationManagerCompat.from(context).notify(notifId, builder.build())
        }
    }

    fun showCompleted(
        context: Context,
        notifId: Int,
        fileName: String,
        fileUri: Uri,
        mimeType: String
    ) {
        lastUpdateMs.remove(notifId)
        if (!canPostNotifications(context)) return
        ensureChannels(context)

        val safeMime = resolveMimeType(fileName, mimeType)

        val openPending = buildActionPendingIntent(context, notifId, 1, ACTION_OPEN, fileUri, safeMime, fileName)
        val whatsappPending = buildActionPendingIntent(context, notifId, 2, ACTION_WHATSAPP, fileUri, safeMime, fileName)
        val sharePending = buildActionPendingIntent(context, notifId, 3, ACTION_SHARE, fileUri, safeMime, fileName)
        val deletePending = buildActionPendingIntent(context, notifId, 4, ACTION_DELETE, fileUri, safeMime, fileName)

        val builder = NotificationCompat.Builder(context, CHANNEL_COMPLETE)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Downloaded: $fileName")
            .setContentText("Tap to open · Saved to Downloads/CentralHub")
            .setSubText("Tap to open")
            .setAutoCancel(false)
            .setOngoing(false)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openPending)
            .addAction(android.R.drawable.ic_menu_send, "WhatsApp", whatsappPending)
            .addAction(android.R.drawable.ic_menu_share, "Share", sharePending)
            .addAction(android.R.drawable.ic_menu_delete, "Delete", deletePending)

        runCatching {
            NotificationManagerCompat.from(context).notify(notifId, builder.build())
        }
    }

    fun showFailed(context: Context, notifId: Int, fileName: String, errorMessage: String) {
        lastUpdateMs.remove(notifId)
        if (!canPostNotifications(context)) return
        ensureChannels(context)

        val builder = NotificationCompat.Builder(context, CHANNEL_COMPLETE)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("Download failed: $fileName")
            .setContentText(errorMessage.ifBlank { "Unable to download file" })
            .setAutoCancel(true)
            .setOngoing(false)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        runCatching {
            NotificationManagerCompat.from(context).notify(notifId, builder.build())
        }
    }

    fun cancel(context: Context, notifId: Int) {
        lastUpdateMs.remove(notifId)
        runCatching {
            NotificationManagerCompat.from(context).cancel(notifId)
        }
    }

    private fun buildActionPendingIntent(
        context: Context,
        notifId: Int,
        slot: Int,
        action: String,
        uri: Uri,
        mime: String,
        fileName: String
    ): PendingIntent {
        val intent = Intent(context, DownloadActionReceiver::class.java).apply {
            this.action = action
            putExtra(EXTRA_URI, uri.toString())
            putExtra(EXTRA_MIME, mime)
            putExtra(EXTRA_FILE_NAME, fileName)
            putExtra(EXTRA_NOTIF_ID, notifId)
        }
        val requestCode = notifId * 10 + slot
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(context, requestCode, intent, flags)
    }

    fun resolveMimeType(fileName: String, providedMime: String?): String {
        val cleaned = providedMime?.trim().orEmpty()
        if (cleaned.isNotEmpty() && cleaned != "*/*" && cleaned != "application/octet-stream") {
            return cleaned
        }
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        if (ext == "apk") return "application/vnd.android.package-archive"
        if (ext == "zip") return "application/zip"
        if (ext == "pdf") return "application/pdf"
        if (ext.isNotEmpty()) {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)?.let { return it }
        }
        return "*/*"
    }

    fun openDownloadedFile(context: Context, uri: Uri, mimeType: String?, fileName: String) {
        val resolvedMime = resolveMimeType(fileName, mimeType)
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, resolvedMime)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val opened = runCatching {
            context.startActivity(viewIntent)
            true
        }.getOrElse {
            // Fallback with wildcard MIME so Android chooser can still offer apps
            runCatching {
                val fallback = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "*/*")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(
                    Intent.createChooser(fallback, "Open $fileName")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                true
            }.getOrDefault(false)
        }
        if (!opened) {
            Toast.makeText(context, "No app found to open $fileName", Toast.LENGTH_SHORT).show()
        }
    }

    fun shareFile(context: Context, uri: Uri, mimeType: String?, fileName: String) {
        val resolvedMime = resolveMimeType(fileName, mimeType)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = resolvedMime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, fileName)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(sendIntent, "Share $fileName").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(chooser)
        }.onFailure {
            Toast.makeText(context, "Could not open share sheet for $fileName", Toast.LENGTH_SHORT).show()
        }
    }

    fun shareToWhatsApp(context: Context, uri: Uri, mimeType: String?, fileName: String) {
        val resolvedMime = resolveMimeType(fileName, mimeType)
        val pm = context.packageManager
        val whatsappPkg = listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull { pkg ->
            runCatching { pm.getPackageInfo(pkg, 0) }.isSuccess
        }

        if (whatsappPkg != null) {
            val waIntent = Intent(Intent.ACTION_SEND).apply {
                type = resolvedMime
                setPackage(whatsappPkg)
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val ok = runCatching {
                context.startActivity(waIntent)
                true
            }.getOrDefault(false)
            if (ok) return
        }

        // Fallback to system share sheet if WhatsApp isn't installed or rejects MIME
        Toast.makeText(context, "Opening Share Sheet for WhatsApp...", Toast.LENGTH_SHORT).show()
        shareFile(context, uri, resolvedMime, fileName)
    }

    fun deleteDownloadedFile(context: Context, uri: Uri, fileName: String): Boolean {
        val deleted = runCatching {
            if (uri.scheme == "content") {
                context.contentResolver.delete(uri, null, null) > 0
            } else if (uri.scheme == "file") {
                val path = uri.path ?: return false
                File(path).delete()
            } else {
                false
            }
        }.getOrDefault(false)

        Toast.makeText(
            context,
            if (deleted) "Deleted $fileName" else "File already removed or cannot be deleted",
            Toast.LENGTH_SHORT
        ).show()
        return deleted
    }


    private fun createBrandAvatarBitmap(label: String): Bitmap {
        val size = 128
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF0F172A.toInt()
            style = Paint.Style.FILL
        }
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF10B981.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textSize = 48f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val r = size / 2f
        canvas.drawCircle(r, r, r - 3f, bgPaint)
        canvas.drawCircle(r, r, r - 5f, ringPaint)
        val initial = label.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "S"
        val yPos = r - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(initial, r, yPos, textPaint)
        return bmp
    }

    fun showNewMessageNotification(
        context: Context,
        messageId: String,
        channelId: String,
        channelName: String,
        deviceName: String,
        text: String,
        attachmentFileId: String?,
        attachmentName: String?,
        attachmentMime: String?,
        attachmentSize: Long?
    ) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)

        val notifId = 50000 + (messageId.hashCode() and 0x0FFF)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

        val openIntent = Intent(context, com.centralstoragehub.android.MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(EXTRA_OPEN_TAB, "messages")
            putExtra(EXTRA_CHANNEL_ID, channelId)
        }
        val openPending = PendingIntent.getActivity(context, notifId * 10 + 1, openIntent, flags)

        val senderLabel = deviceName.trim().ifBlank { "ShipDeck Device" }
        val body = when {
            text.isNotBlank() && !attachmentName.isNullOrBlank() -> "$text\nAttachment: $attachmentName"
            text.isNotBlank() -> text
            !attachmentName.isNullOrBlank() -> "Sent an attachment: $attachmentName"
            else -> "New message received"
        }

        val avatarBmp = createBrandAvatarBitmap(channelName.ifBlank { senderLabel })
        val senderPerson = Person.Builder()
            .setName(senderLabel)
            .setIcon(IconCompat.createWithBitmap(avatarBmp))
            .build()
        val mePerson = Person.Builder()
            .setName("You")
            .build()

        val messagingStyle = NotificationCompat.MessagingStyle(mePerson)
            .setConversationTitle("ShipDeck · #$channelName")
            .setGroupConversation(true)
            .addMessage(body, System.currentTimeMillis(), senderPerson)

        val builder = NotificationCompat.Builder(context, CHANNEL_MESSAGES)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setLargeIcon(avatarBmp)
            .setColor(0xFF10B981.toInt())
            .setSubText("ShipDeck · #$channelName")
            .setContentTitle("$senderLabel · #$channelName")
            .setContentText(body)
            .setStyle(messagingStyle)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openPending)
            .addAction(android.R.drawable.ic_menu_view, "Open Chat", openPending)

        if (!attachmentFileId.isNullOrBlank() && !attachmentName.isNullOrBlank()) {
            val dlIntent = Intent(context, com.centralstoragehub.android.MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                putExtra(EXTRA_OPEN_TAB, "messages")
                putExtra(EXTRA_CHANNEL_ID, channelId)
                putExtra(EXTRA_DL_FILE_ID, attachmentFileId)
                putExtra(EXTRA_DL_FILE_NAME, attachmentName)
                putExtra(EXTRA_DL_MIME, attachmentMime ?: "application/octet-stream")
                putExtra(EXTRA_DL_SIZE, attachmentSize ?: 0L)
            }
            val dlPending = PendingIntent.getActivity(context, notifId * 10 + 2, dlIntent, flags)
            builder.addAction(android.R.drawable.stat_sys_download, "Download", dlPending)
        }

        if (text.isNotBlank()) {
            val copyIntent = Intent(context, DownloadActionReceiver::class.java).apply {
                action = ACTION_COPY_TEXT
                putExtra(EXTRA_COPY_TEXT, text)
                putExtra(EXTRA_NOTIF_ID, notifId)
            }
            val copyPending = PendingIntent.getBroadcast(context, notifId * 10 + 3, copyIntent, flags)
            builder.addAction(android.R.drawable.ic_menu_edit, "Copy", copyPending)
        }

        runCatching {
            NotificationManagerCompat.from(context).notify(notifId, builder.build())
        }
    }

    fun buildBackgroundSyncNotification(context: Context): android.app.Notification {
        ensureChannels(context)
        val openIntent = Intent(context, com.centralstoragehub.android.MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(EXTRA_OPEN_TAB, "messages")
        }
        val pi = PendingIntent.getActivity(
            context,
            BG_SYNC_NOTIF_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, CHANNEL_SYNC_BG)
            .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
            .setColor(0xFF10B981.toInt())
            .setContentTitle("ShipDeck Sync")
            .setContentText("Swipe to dismiss or hide in Settings")
            .setOngoing(false)
            .setSilent(true)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setContentIntent(pi)
            .build()
    }

    @Synchronized
    fun processIncomingMessages(
        context: Context,
        messages: List<com.centralstoragehub.android.model.HubMessage>,
        myDeviceLower: String
    ): List<com.centralstoragehub.android.model.HubMessage> {
        val prefs = context.getSharedPreferences(PREFS_SEEN_MSGS, Context.MODE_PRIVATE)
        val initialized = prefs.getBoolean("initialized", false)
        val existing = prefs.getStringSet("ids", emptySet())?.toMutableSet() ?: mutableSetOf()
        if (!initialized) {
            messages.forEach { existing.add(it.id) }
            val trimmed = existing.toList().takeLast(500).toSet()
            prefs.edit().putBoolean("initialized", true).putStringSet("ids", trimmed).apply()
            return emptyList()
        }
        val fresh = messages.filter { msg ->
            !msg.pending &&
                msg.id !in existing &&
                msg.deviceName.trim().lowercase(Locale.US) != myDeviceLower
        }
        messages.forEach { existing.add(it.id) }
        val trimmed = existing.toList().takeLast(500).toSet()
        prefs.edit().putStringSet("ids", trimmed).apply()
        return fresh
    }

    private fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB")
        var v = bytes.toDouble()
        var i = 0
        while (v >= 1024.0 && i < units.lastIndex) {
            v /= 1024.0
            i++
        }
        return if (i == 0) "$bytes B" else String.format(Locale.US, "%.1f %s", v, units[i])
    }
}

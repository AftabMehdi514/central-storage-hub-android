package com.centralstoragehub.android.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri

class DownloadActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == DownloadNotificationManager.ACTION_COPY_TEXT) {
            val text = intent.getStringExtra(DownloadNotificationManager.EXTRA_COPY_TEXT).orEmpty()
            val notifId = intent.getIntExtra(DownloadNotificationManager.EXTRA_NOTIF_ID, -1)
            if (text.isNotBlank()) {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("ShipDeck Message", text))
                android.widget.Toast.makeText(context, "Copied message to clipboard", android.widget.Toast.LENGTH_SHORT).show()
            }
            if (notifId >= 0) DownloadNotificationManager.cancel(context, notifId)
            return
        }
        val uriStr = intent.getStringExtra(DownloadNotificationManager.EXTRA_URI) ?: return
        val fileName = intent.getStringExtra(DownloadNotificationManager.EXTRA_FILE_NAME) ?: "file"
        val mime = intent.getStringExtra(DownloadNotificationManager.EXTRA_MIME)
        val notifId = intent.getIntExtra(DownloadNotificationManager.EXTRA_NOTIF_ID, -1)
        val uri = Uri.parse(uriStr)

        when (intent.action) {
            DownloadNotificationManager.ACTION_OPEN -> {
                DownloadNotificationManager.openDownloadedFile(context, uri, mime, fileName)
            }
            DownloadNotificationManager.ACTION_WHATSAPP -> {
                DownloadNotificationManager.shareToWhatsApp(context, uri, mime, fileName)
            }
            DownloadNotificationManager.ACTION_SHARE -> {
                DownloadNotificationManager.shareFile(context, uri, mime, fileName)
            }
            DownloadNotificationManager.ACTION_DELETE -> {
                DownloadNotificationManager.deleteDownloadedFile(context, uri, fileName)
                if (notifId >= 0) {
                    DownloadNotificationManager.cancel(context, notifId)
                }
            }
        }
    }
}

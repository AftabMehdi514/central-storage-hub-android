package com.centralstoragehub.android.provider

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/**
 * Serves staged APK files via content:// URI for Vivo V2331 & Android 8-15
 * without triggering OEM PackageInstaller.Session staging blocks.
 */
class ApkContentProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    private fun resolveFile(uri: Uri): File {
        val ctx = context ?: throw FileNotFoundException("No context")
        val segments = uri.pathSegments
        if (segments.size != 2 || segments[0] != "apks") {
            throw FileNotFoundException("Invalid APK URI: $uri")
        }
        val safeName = File(segments[1]).name
        val dir = File(ctx.cacheDir, "store_apks")
        val file = File(dir, safeName)
        if (!file.canonicalPath.startsWith(dir.canonicalPath) || !file.exists()) {
            throw FileNotFoundException("APK not found: $safeName")
        }
        return file
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val file = resolveFile(uri)
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val file = resolveFile(uri)
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val cursor = MatrixCursor(cols, 1)
        val row = arrayOfNulls<Any>(cols.size)
        for (i in cols.indices) {
            when (cols[i]) {
                OpenableColumns.DISPLAY_NAME -> row[i] = file.name
                OpenableColumns.SIZE -> row[i] = file.length()
            }
        }
        cursor.addRow(row)
        return cursor
    }

    override fun getType(uri: Uri): String = "application/vnd.android.package-archive"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0

    companion object {
        fun buildUri(packageName: String, fileName: String): Uri =
            Uri.Builder()
                .scheme("content")
                .authority("$packageName.apkprovider")
                .appendPath("apks")
                .appendPath(fileName)
                .build()
    }
}

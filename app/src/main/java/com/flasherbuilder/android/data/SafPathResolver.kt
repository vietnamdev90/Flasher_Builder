package com.flasherbuilder.android.data

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.flasherbuilder.android.R
import java.io.File
import java.io.FileOutputStream

sealed class SafResolveResult {
    data class DirectPath(val path: String) : SafResolveResult()
    data class CopiedPath(val path: String, val displayName: String) : SafResolveResult()
    data class Error(val message: String) : SafResolveResult()
}

/**
 * Resolves Android Storage Access Framework (SAF) document & tree URIs into
 * direct POSIX paths (/storage/emulated/0/...) whenever possible so multi-GB
 * OTA ZIPs are read zero-copy. Falls back to copying into app-private storage
 * only for non-local providers (e.g. cloud storage).
 */
object SafPathResolver {

    fun resolveTreeUriToPath(uri: Uri): String? {
        return try {
            val docId = DocumentsContract.getTreeDocumentId(uri)
            resolveExternalStorageDocId(docId)
        } catch (_: Throwable) {
            null
        }
    }

    fun resolveDocumentUri(
        context: Context,
        uri: Uri,
        allowCopyFallback: Boolean = true,
    ): SafResolveResult {
        tryDirectPath(context, uri)?.let { path ->
            if (File(path).exists()) {
                return SafResolveResult.DirectPath(path)
            }
        }

        if (!allowCopyFallback) {
            return SafResolveResult.Error(context.getString(R.string.fb_saf_no_local_map))
        }

        return try {
            val displayName = queryDisplayName(context, uri) ?: "selected_ota.zip"
            val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val importDir = File(context.filesDir, "imported_ota").apply { mkdirs() }
            val target = File(importDir, safeName)
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(target).use { output ->
                    input.copyTo(output, bufferSize = 256 * 1024)
                }
            } ?: return SafResolveResult.Error(context.getString(R.string.fb_saf_no_stream))
            SafResolveResult.CopiedPath(target.absolutePath, displayName)
        } catch (e: Throwable) {
            SafResolveResult.Error(
                context.getString(R.string.fb_saf_read_error, e.message ?: "")
            )
        }
    }

    private fun tryDirectPath(context: Context, uri: Uri): String? {
        if ("file".equals(uri.scheme, ignoreCase = true)) {
            return uri.path
        }
        if (!DocumentsContract.isDocumentUri(context, uri)) {
            return queryDataColumn(context, uri)
        }
        val authority = uri.authority.orEmpty()
        val docId = DocumentsContract.getDocumentId(uri)

        return when (authority) {
            "com.android.externalstorage.documents" -> resolveExternalStorageDocId(docId)
            "com.android.providers.downloads.documents" -> {
                if (docId.startsWith("raw:")) {
                    docId.removePrefix("raw:")
                } else {
                    queryDataColumn(context, uri)
                }
            }
            else -> queryDataColumn(context, uri)
        }
    }

    private fun resolveExternalStorageDocId(docId: String): String? {
        val parts = docId.split(":", limit = 2)
        if (parts.isEmpty()) return null
        val volume = parts[0]
        val relPath = parts.getOrNull(1).orEmpty().trimStart('/')
        val baseDir = if ("primary".equals(volume, ignoreCase = true)) {
            Environment.getExternalStorageDirectory().absolutePath
        } else {
            "/storage/$volume"
        }
        return if (relPath.isEmpty()) baseDir else "$baseDir/$relPath"
    }

    private fun queryDataColumn(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf("_data"), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex("_data")
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        } catch (_: Throwable) {
            null
        }
    }
}

package com.flasherbuilder.android.data

import android.content.Context
import com.flasherbuilder.android.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

/**
 * Extracts bundled upstream Flasher_Builder repo assets (assets/repo_assets.zip)
 * into app-private POSIX storage (/data/user/0/<pkg>/files/repo) on first launch
 * or after an app version upgrade.
 */
object RepoAssetExtractor {
    private const val ASSET_ZIP = "repo_assets.zip"
    private const val VERSION_STAMP = ".extracted_version"

    fun ensureExtracted(context: Context): File {
        val repoDir = File(context.filesDir, "repo")
        val stampFile = File(repoDir, VERSION_STAMP)
        val expectedStamp = "${BuildConfig.VERSION_NAME}_${BuildConfig.VERSION_CODE}"

        if (stampFile.isFile && stampFile.readText().trim() == expectedStamp) {
            return repoDir
        }

        if (repoDir.exists()) {
            repoDir.deleteRecursively()
        }
        repoDir.mkdirs()

        val hasAsset = context.assets.list("")?.contains(ASSET_ZIP) == true
        if (!hasAsset) {
            throw IllegalStateException(
                "Thiếu assets/$ASSET_ZIP. Hãy chạy scripts/sync_upstream.sh trước khi build APK."
            )
        }

        context.assets.open(ASSET_ZIP).use { raw ->
            ZipInputStream(raw.buffered()).use { zis ->
                val canonicalRoot = repoDir.canonicalPath + File.separator
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val outFile = File(repoDir, entry.name)
                    if (!outFile.canonicalPath.startsWith(canonicalRoot)) {
                        throw SecurityException("Zip slip detected: ${entry.name}")
                    }
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { fos ->
                            zis.copyTo(fos, bufferSize = 64 * 1024)
                        }
                    }
                    zis.closeEntry()
                }
            }
        }

        stampFile.writeText(expectedStamp)
        return repoDir
    }
}

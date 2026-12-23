package com.flasherbuilder.android.util

import android.content.Context
import android.system.Os
import com.flasherbuilder.android.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader

data class BundledToolInfo(
    val command: String,
    val libName: String,
    val descriptionRes: Int,
    val path: String,
    val available: Boolean,
    val sizeBytes: Long,
)

data class CommandExecutionResult(
    val exitCode: Int,
    val output: String,
)

object BundledToolsManager {
    private data class ToolSpec(
        val command: String,
        val libName: String,
        val descriptionRes: Int,
    )

    private val SPECS = listOf(
        ToolSpec("lpmake", "liblpmake.so", R.string.tools_desc_lpmake),
        ToolSpec("lpunpack", "liblpunpack.so", R.string.tools_desc_lpunpack),
        ToolSpec("lpdump", "liblpdump.so", R.string.tools_desc_lpdump),
        ToolSpec("simg2img", "libsimg2img.so", R.string.tools_desc_simg2img),
        ToolSpec("img2simg", "libimg2simg.so", R.string.tools_desc_img2simg),
        ToolSpec("otaripper", "libotaripper.so", R.string.tools_desc_otaripper),
        ToolSpec("aria2c", "libaria2c.so", R.string.tools_desc_aria2c),
        ToolSpec("fastzip", "libfastzip.so", R.string.tools_desc_fastzip),
        ToolSpec("otaworker", "libotaworker.so", R.string.tools_desc_otaworker),
        ToolSpec("mke2fs", "libmke2fs.so", R.string.tools_desc_mke2fs),
        ToolSpec("e2fsck", "libe2fsck.so", R.string.tools_desc_e2fsck),
        ToolSpec("selinuxlabel", "libselinuxlabel.so", R.string.tools_desc_selinuxlabel),
    )

    fun listTools(context: Context): List<BundledToolInfo> {
        val nativeDir = File(context.applicationInfo.nativeLibraryDir)
        return SPECS.map { spec ->
            val file = File(nativeDir, spec.libName)
            val exists = file.isFile
            BundledToolInfo(
                command = spec.command,
                libName = spec.libName,
                descriptionRes = spec.descriptionRes,
                path = file.absolutePath,
                available = exists,
                sizeBytes = if (exists) file.length() else 0L,
            )
        }
    }

    /**
     * Creates W^X-compliant symlinks inside filesDir/rom_tools_bin pointing to
     * nativeLibraryDir/lib<tool>.so so every bundled binary can be invoked by its
     * standard CLI name (lpmake, lpunpack, otaripper, aria2c, otaworker, ...).
     */
    fun ensureBinDir(context: Context): File {
        val binDir = File(context.filesDir, "rom_tools_bin")
        if (!binDir.exists()) {
            binDir.mkdirs()
        }
        val nativeDir = File(context.applicationInfo.nativeLibraryDir)
        for (spec in SPECS) {
            val target = File(nativeDir, spec.libName)
            val link = File(binDir, spec.command)
            if (target.isFile) {
                try {
                    val needsCreate = !link.exists() ||
                        (try { Os.readlink(link.absolutePath) != target.absolutePath } catch (_: Exception) { true })
                    if (needsCreate) {
                        link.delete()
                        Os.symlink(target.absolutePath, link.absolutePath)
                    }
                } catch (_: Exception) {
                    // Fallback: nativeLibraryDir is still on PATH
                }
            }
        }
        return binDir
    }

    suspend fun runCommand(
        context: Context,
        command: String,
        asRoot: Boolean,
    ): CommandExecutionResult = withContext(Dispatchers.IO) {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) {
            return@withContext CommandExecutionResult(0, "")
        }
        val binDir = ensureBinDir(context)
        val nativeDir = context.applicationInfo.nativeLibraryDir
        val lang = LocaleHelper.getLanguage(context)
        val pathPrefix = "${binDir.absolutePath}:$nativeDir"

        val wrapped = "export PATH=\"$pathPrefix:\$PATH\"; export OTASLOT_LANG=\"$lang\"; $trimmed"
        val argv = if (asRoot) {
            listOf("su", "-c", wrapped)
        } else {
            listOf("/system/bin/sh", "-c", wrapped)
        }

        try {
            val pb = ProcessBuilder(argv)
            pb.redirectErrorStream(true)
            pb.environment()["PATH"] = "$pathPrefix:${System.getenv("PATH") ?: "/system/bin:/system/xbin"}"
            pb.environment()["OTASLOT_LANG"] = lang
            val process = pb.start()
            val out = StringBuilder()
            BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                var line = reader.readLine()
                var count = 0
                while (line != null) {
                    if (count < 400) {
                        out.append(line).append('\n')
                    }
                    count++
                    line = reader.readLine()
                }
                if (count > 400) {
                    out.append("... (").append(count - 400).append(" more lines truncated)\n")
                }
            }
            val code = process.waitFor()
            CommandExecutionResult(code, out.toString().trimEnd())
        } catch (e: Exception) {
            CommandExecutionResult(-1, e.message ?: e.toString())
        }
    }

    fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kib = bytes / 1024.0
        if (kib < 1024.0) return String.format("%.1f KiB", kib)
        return String.format("%.2f MiB", kib / 1024.0)
    }
}

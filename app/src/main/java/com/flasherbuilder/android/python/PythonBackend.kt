package com.flasherbuilder.android.python

import android.content.Context
import com.chaquo.python.Python
import com.flasherbuilder.android.data.RepoAssetExtractor
import org.json.JSONObject

interface LogCallback {
    fun onLog(line: String)
}

data class RegionMeta(
    val superSize: Long,
    val needsBaseOta: Boolean,
    val needsMatchedOdm: Boolean,
)

data class KindInfo(
    val name: String,
    val regions: List<String>,
    val regionMeta: Map<String, RegionMeta>,
)

data class DeviceInfo(
    val name: String,
    val code: String,
    val needsAblChoice: Boolean,
    val kinds: List<KindInfo>,
)

data class CatalogData(
    val totalCombinations: Int,
    val devices: List<DeviceInfo>,
)

data class BloatStatus(
    val ready: Boolean,
    val total: Int,
    val present: Int,
    val missing: Int,
    val missingFiles: List<String>,
)

data class OtaRelease(
    val id: String,
    val version: String,
    val model: String,
    val size: String,
    val patch: String,
    val isLatest: Boolean = false,
    val packageType: String = "",
    val targetDevice: String = "",
    val targetRegion: String = "",
)

data class TaskResult(
    val status: String,
    val code: Int,
    val message: String,
)

object PythonBackend {
    @Volatile
    private var initialized = false

    private fun bridge() = Python.getInstance().getModule("android_bridge")

    @Synchronized
    fun ensureInitialized(context: Context) {
        if (initialized) return
        val repoDir = RepoAssetExtractor.ensureExtracted(context)
        val nativeLibDir = context.applicationInfo.nativeLibraryDir
        bridge().callAttr("init_env", repoDir.absolutePath, nativeLibDir)
        initialized = true
    }

    fun getCatalog(context: Context): CatalogData {
        ensureInitialized(context)
        val raw = bridge().callAttr("get_catalog").toString()
        val obj = JSONObject(raw)
        val devicesArr = obj.getJSONArray("devices")
        val devices = buildList {
            for (i in 0 until devicesArr.length()) {
                val d = devicesArr.getJSONObject(i)
                val kindsArr = d.getJSONArray("kinds")
                val kinds = buildList {
                    for (j in 0 until kindsArr.length()) {
                        val k = kindsArr.getJSONObject(j)
                        val regionsArr = k.getJSONArray("regions")
                        val regions = buildList {
                            for (r in 0 until regionsArr.length()) {
                                add(regionsArr.getString(r))
                            }
                        }
                        val metaObj = k.getJSONObject("regionMeta")
                        val metaMap = buildMap {
                            for (reg in regions) {
                                val m = metaObj.getJSONObject(reg)
                                put(
                                    reg,
                                    RegionMeta(
                                        superSize = m.optLong("superSize", 0L),
                                        needsBaseOta = m.optBoolean("needsBaseOta", false),
                                        needsMatchedOdm = m.optBoolean("needsMatchedOdm", false),
                                    )
                                )
                            }
                        }
                        add(KindInfo(k.getString("name"), regions, metaMap))
                    }
                }
                add(
                    DeviceInfo(
                        name = d.getString("name"),
                        code = d.getString("code"),
                        needsAblChoice = d.optBoolean("needsAblChoice", false),
                        kinds = kinds,
                    )
                )
            }
        }
        return CatalogData(obj.getInt("totalCombinations"), devices)
    }

    fun checkBloatStatus(
        context: Context,
        device: String,
        kind: String,
        region: String,
        bloatDir: String,
    ): BloatStatus {
        ensureInitialized(context)
        val raw = bridge().callAttr("check_bloat_status", device, kind, region, bloatDir).toString()
        val obj = JSONObject(raw)
        val missingArr = obj.getJSONArray("missingFiles")
        val missingFiles = buildList {
            for (i in 0 until missingArr.length()) {
                add(missingArr.getString(i))
            }
        }
        return BloatStatus(
            ready = obj.getBoolean("ready"),
            total = obj.getInt("total"),
            present = obj.getInt("present"),
            missing = obj.getInt("missing"),
            missingFiles = missingFiles,
        )
    }

    fun fetchOtaCatalog(
        context: Context,
        device: String,
        kind: String,
        region: String,
        cacheDir: String,
        force: Boolean = false,
        role: String = "ota",
    ): List<OtaRelease> {
        ensureInitialized(context)
        val raw = bridge()
            .callAttr("fetch_ota_catalog", device, kind, region, cacheDir, force, role)
            .toString()
        val obj = JSONObject(raw)
        val arr = obj.getJSONArray("releases")
        return buildList {
            for (i in 0 until arr.length()) {
                val r = arr.getJSONObject(i)
                add(
                    OtaRelease(
                        id = r.getString("id"),
                        version = r.getString("version"),
                        model = r.optString("model", ""),
                        size = r.optString("size", ""),
                        patch = r.optString("patch", ""),
                        isLatest = r.optBoolean("isLatest", false),
                        packageType = r.optString("packageType", ""),
                        targetDevice = r.optString("targetDevice", ""),
                        targetRegion = r.optString("targetRegion", ""),
                    )
                )
            }
        }
    }

    fun runTask(
        context: Context,
        action: String,
        paramsJson: String,
        cancelFilePath: String,
        callback: LogCallback,
    ): TaskResult {
        ensureInitialized(context)
        val raw = bridge()
            .callAttr("run_task", action, paramsJson, cancelFilePath, callback)
            .toString()
        val obj = JSONObject(raw)
        return TaskResult(
            status = obj.optString("status", "error"),
            code = obj.optInt("code", 1),
            message = obj.optString("message", ""),
        )
    }
}

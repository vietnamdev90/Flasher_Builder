package com.flasherbuilder.android.ui

import android.app.Application
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.flasherbuilder.android.R
import com.flasherbuilder.android.data.SafPathResolver
import com.flasherbuilder.android.data.SafResolveResult
import com.flasherbuilder.android.python.BloatStatus
import com.flasherbuilder.android.python.CatalogData
import com.flasherbuilder.android.python.DeviceInfo
import com.flasherbuilder.android.python.KindInfo
import com.flasherbuilder.android.python.OtaRelease
import com.flasherbuilder.android.python.PythonBackend
import com.flasherbuilder.android.service.BuildForegroundService
import com.flasherbuilder.android.service.BuildStateHolder
import com.flasherbuilder.android.util.LocaleHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

data class SetupUiState(
    val loadingCatalog: Boolean = true,
    val initError: String? = null,
    val catalog: CatalogData? = null,
    val selectedDevice: String = "",
    val selectedKind: String = "",
    val selectedRegion: String = "",
    val bloatDir: String = "",
    val outputDir: String = "",
    val bloatStatus: BloatStatus? = null,
    val checkingBloat: Boolean = false,
    val otaSourceInput: String = "",
    val otaCatalogId: String = "",
    val otaCatalogVersion: String = "",
    val baseSourceInput: String = "",
    val baseCatalogId: String = "",
    val baseCatalogVersion: String = "",
    val otaReleases: List<OtaRelease> = emptyList(),
    val loadingOtaReleases: Boolean = false,
    val otaCatalogError: String? = null,
    val activeCatalogRole: String = "ota",
    val zipOutput: Boolean = true,
    val vulnerableAbl: Boolean? = null,
    val freeSpaceGiB: Double = 0.0,
    val importingSafFile: Boolean = false,
    val safNotice: String? = null,
) {
    val currentDevice: DeviceInfo?
        get() = catalog?.devices?.firstOrNull { it.name == selectedDevice }

    val currentKind: KindInfo?
        get() = currentDevice?.kinds?.firstOrNull { it.name == selectedKind }

    val needsBaseOta: Boolean
        get() = currentKind?.regionMeta?.get(selectedRegion)?.needsBaseOta == true

    val needsMatchedOdm: Boolean
        get() = currentKind?.regionMeta?.get(selectedRegion)?.needsMatchedOdm == true

    val needsAblChoice: Boolean
        get() = currentDevice?.needsAblChoice == true
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(SetupUiState())
    val uiState: StateFlow<SetupUiState> = _uiState.asStateFlow()
    val buildState = BuildStateHolder.state

    private fun localizedContext() = LocaleHelper.wrap(getApplication())

    init {
        val defaultBase = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "FlasherBuilder",
        )
        val defaultBloat = File(application.filesDir, "bloat_store").absolutePath
        val defaultOut = File(defaultBase, "builds").absolutePath

        _uiState.update {
            it.copy(
                bloatDir = defaultBloat,
                outputDir = defaultOut,
                freeSpaceGiB = queryFreeGiB(application.filesDir),
            )
        }
        loadCatalog()
    }

    private fun queryFreeGiB(dir: File): Double {
        return try {
            val stat = StatFs(dir.absolutePath)
            stat.availableBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
        } catch (_: Throwable) {
            0.0
        }
    }

    fun loadCatalog() {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(loadingCatalog = true, initError = null) }
            try {
                val cat = PythonBackend.getCatalog(getApplication())
                val firstDev = cat.devices.firstOrNull()
                val firstKind = firstDev?.kinds?.firstOrNull()
                val firstRegion = firstKind?.regions?.firstOrNull().orEmpty()
                _uiState.update {
                    it.copy(
                        loadingCatalog = false,
                        catalog = cat,
                        selectedDevice = firstDev?.name.orEmpty(),
                        selectedKind = firstKind?.name.orEmpty(),
                        selectedRegion = firstRegion,
                    )
                }
                recheckBloat()
            } catch (e: Throwable) {
                val ctx = localizedContext()
                _uiState.update {
                    it.copy(
                        loadingCatalog = false,
                        initError = e.message ?: ctx.getString(R.string.fb_init_error_default),
                    )
                }
            }
        }
    }

    fun selectDevice(device: String) {
        val dev = _uiState.value.catalog?.devices?.firstOrNull { it.name == device } ?: return
        val firstKind = dev.kinds.firstOrNull()
        val firstRegion = firstKind?.regions?.firstOrNull().orEmpty()
        _uiState.update {
            it.copy(
                selectedDevice = device,
                selectedKind = firstKind?.name.orEmpty(),
                selectedRegion = firstRegion,
                otaCatalogId = "",
                otaCatalogVersion = "",
                baseCatalogId = "",
                baseCatalogVersion = "",
                otaReleases = emptyList(),
                otaCatalogError = null,
                vulnerableAbl = null,
            )
        }
        recheckBloat()
    }

    fun selectKind(kind: String) {
        val k = _uiState.value.currentDevice?.kinds?.firstOrNull { it.name == kind } ?: return
        val firstRegion = k.regions.firstOrNull().orEmpty()
        _uiState.update {
            it.copy(
                selectedKind = kind,
                selectedRegion = firstRegion,
                otaCatalogId = "",
                otaCatalogVersion = "",
                baseCatalogId = "",
                baseCatalogVersion = "",
                otaReleases = emptyList(),
                otaCatalogError = null,
            )
        }
        recheckBloat()
    }

    fun selectRegion(region: String) {
        _uiState.update {
            it.copy(
                selectedRegion = region,
                otaCatalogId = "",
                otaCatalogVersion = "",
                baseCatalogId = "",
                baseCatalogVersion = "",
                otaReleases = emptyList(),
                otaCatalogError = null,
            )
        }
        recheckBloat()
    }

    fun setOtaSource(value: String) {
        _uiState.update { it.copy(otaSourceInput = value, otaCatalogId = "", otaCatalogVersion = "") }
    }

    fun setOtaCatalogRelease(release: OtaRelease, role: String = "ota") {
        val label = if (release.model.isNotBlank()) "${release.version} (${release.model})" else release.version
        _uiState.update {
            if (role == "base") {
                it.copy(
                    baseCatalogId = release.id,
                    baseCatalogVersion = release.version,
                    baseSourceInput = label,
                )
            } else {
                it.copy(
                    otaCatalogId = release.id,
                    otaCatalogVersion = release.version,
                    otaSourceInput = label,
                )
            }
        }
    }

    fun setBaseSource(value: String) {
        _uiState.update { it.copy(baseSourceInput = value, baseCatalogId = "", baseCatalogVersion = "") }
    }

    fun setOutputDir(path: String) {
        _uiState.update { it.copy(outputDir = path) }
    }

    fun onOtaUriSelected(uri: Uri) {
        resolveSafOtaUri(uri, isBase = false)
    }

    fun onBaseUriSelected(uri: Uri) {
        resolveSafOtaUri(uri, isBase = true)
    }

    fun onOutputTreeUriSelected(uri: Uri) {
        val ctx = localizedContext()
        val resolved = SafPathResolver.resolveTreeUriToPath(uri)
        if (resolved != null) {
            _uiState.update {
                it.copy(outputDir = resolved, safNotice = ctx.getString(R.string.fb_saf_output_selected, resolved))
            }
        } else {
            _uiState.update {
                it.copy(safNotice = ctx.getString(R.string.fb_saf_output_error))
            }
        }
    }

    private fun resolveSafOtaUri(uri: Uri, isBase: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = localizedContext()
            _uiState.update {
                it.copy(importingSafFile = true, safNotice = ctx.getString(R.string.fb_saf_reading))
            }
            when (val res = SafPathResolver.resolveDocumentUri(ctx, uri)) {
                is SafResolveResult.DirectPath -> {
                    _uiState.update {
                        if (isBase) {
                            it.copy(
                                baseSourceInput = res.path,
                                baseCatalogId = "",
                                baseCatalogVersion = "",
                                importingSafFile = false,
                                safNotice = ctx.getString(R.string.fb_saf_base_direct),
                            )
                        } else {
                            it.copy(
                                otaSourceInput = res.path,
                                otaCatalogId = "",
                                otaCatalogVersion = "",
                                importingSafFile = false,
                                safNotice = ctx.getString(R.string.fb_saf_ota_direct),
                            )
                        }
                    }
                }
                is SafResolveResult.CopiedPath -> {
                    val notice = ctx.getString(R.string.fb_saf_imported, res.displayName)
                    _uiState.update {
                        if (isBase) {
                            it.copy(
                                baseSourceInput = res.path,
                                baseCatalogId = "",
                                baseCatalogVersion = "",
                                importingSafFile = false,
                                safNotice = notice,
                            )
                        } else {
                            it.copy(
                                otaSourceInput = res.path,
                                otaCatalogId = "",
                                otaCatalogVersion = "",
                                importingSafFile = false,
                                safNotice = notice,
                            )
                        }
                    }
                }
                is SafResolveResult.Error -> {
                    _uiState.update {
                        it.copy(importingSafFile = false, safNotice = res.message)
                    }
                }
            }
        }
    }

    fun setZipOutput(enabled: Boolean) {
        _uiState.update { it.copy(zipOutput = enabled) }
    }

    fun setVulnerableAbl(value: Boolean) {
        _uiState.update { it.copy(vulnerableAbl = value) }
    }

    fun recheckBloat() {
        val s = _uiState.value
        if (s.selectedDevice.isBlank() || s.selectedKind.isBlank() || s.selectedRegion.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(checkingBloat = true) }
            try {
                File(s.bloatDir).mkdirs()
                val status = PythonBackend.checkBloatStatus(
                    context = getApplication(),
                    device = s.selectedDevice,
                    kind = s.selectedKind,
                    region = s.selectedRegion,
                    bloatDir = s.bloatDir,
                )
                _uiState.update { it.copy(checkingBloat = false, bloatStatus = status) }
            } catch (_: Throwable) {
                _uiState.update { it.copy(checkingBloat = false) }
            }
        }
    }

    fun fetchOtaReleases(force: Boolean = false, role: String = "ota") {
        val s = _uiState.value
        if (s.selectedDevice.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update {
                it.copy(
                    loadingOtaReleases = true,
                    otaCatalogError = null,
                    activeCatalogRole = role,
                )
            }
            try {
                val cacheDir = File(getApplication<Application>().cacheDir, "ota_catalog").apply { mkdirs() }
                val releases = PythonBackend.fetchOtaCatalog(
                    context = getApplication(),
                    device = s.selectedDevice,
                    kind = s.selectedKind,
                    region = s.selectedRegion,
                    cacheDir = cacheDir.absolutePath,
                    force = force,
                    role = role,
                )
                _uiState.update {
                    it.copy(
                        loadingOtaReleases = false,
                        otaReleases = releases,
                        otaCatalogError = null,
                    )
                }
            } catch (e: Throwable) {
                BuildStateHolder.appendLog("[OTA Catalog] ${e.message}")
                _uiState.update {
                    it.copy(
                        loadingOtaReleases = false,
                        otaReleases = emptyList(),
                        otaCatalogError = e.message ?: localizedContext().getString(R.string.fb_catalog_error_default),
                    )
                }
            }
        }
    }

    fun runDownloadCatalogOta(release: OtaRelease, role: String = "ota") {
        setOtaCatalogRelease(release, role)
        runDownloadSelectedOta(role)
    }

    fun runDownloadSelectedOta(role: String = "ota") {
        val s = _uiState.value
        val catalogId = if (role == "base") s.baseCatalogId else s.otaCatalogId
        if (catalogId.isBlank()) return
        val versionLabel = (if (role == "base") s.baseCatalogVersion else s.otaCatalogVersion)
            .ifBlank { catalogId }

        val otaDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "FlasherBuilder/ota",
        ).apply { mkdirs() }

        val safeName = "${s.selectedDevice}_${s.selectedRegion}_$versionLabel"
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .replace(Regex("_+"), "_")
            .trim('_')
        var target = File(otaDir, "$safeName.zip")
        var suffix = 1
        while (target.exists()) {
            target = File(otaDir, "${safeName}_$suffix.zip")
            suffix++
        }

        val json = JSONObject().apply {
            put("device", s.selectedDevice)
            put("kind", s.selectedKind)
            put("region", s.selectedRegion)
            put("downloadRole", role)
            put("downloadPath", target.absolutePath)
            if (role == "base") {
                put("baseCatalogId", catalogId)
            } else {
                put("otaCatalogId", catalogId)
            }
        }
        BuildForegroundService.startTask(getApplication(), "ota", json.toString())
    }

    fun onDownloadedOtaReady(role: String, filePath: String) {
        val ctx = localizedContext()
        _uiState.update {
            if (role == "base") {
                it.copy(
                    baseSourceInput = filePath,
                    baseCatalogId = "",
                    safNotice = ctx.getString(R.string.fb_ota_downloaded_notice, filePath),
                )
            } else {
                it.copy(
                    otaSourceInput = filePath,
                    otaCatalogId = "",
                    safNotice = ctx.getString(R.string.fb_ota_downloaded_notice, filePath),
                )
            }
        }
    }

    fun runCheckEnvironment() {
        BuildForegroundService.startTask(getApplication(), "check", "{}")
    }

    fun runSelfTest() {
        val json = JSONObject().apply {
            put("output", File(getApplication<Application>().filesDir, "selftest_out").absolutePath)
        }
        BuildForegroundService.startTask(getApplication(), "test", json.toString())
    }

    fun runDownloadBloat() {
        val s = _uiState.value
        File(s.bloatDir).mkdirs()
        val json = JSONObject().apply {
            put("device", s.selectedDevice)
            put("kind", s.selectedKind)
            put("region", s.selectedRegion)
            put("bloatDir", s.bloatDir)
        }
        BuildForegroundService.startTask(getApplication(), "bloat", json.toString())
    }

    fun runBuildPackage() {
        val s = _uiState.value
        File(s.outputDir).mkdirs()
        val json = JSONObject().apply {
            put("device", s.selectedDevice)
            put("kind", s.selectedKind)
            put("region", s.selectedRegion)
            put("bloatDir", s.bloatDir)
            put("output", s.outputDir)
            put("zipOutput", s.zipOutput)
            if (s.otaCatalogId.isNotBlank()) {
                put("otaCatalogId", s.otaCatalogId)
            } else {
                put("ota", s.otaSourceInput.trim())
            }
            if (s.needsBaseOta) {
                if (s.baseCatalogId.isNotBlank()) {
                    put("baseCatalogId", s.baseCatalogId)
                } else if (s.baseSourceInput.isNotBlank()) {
                    put("base", s.baseSourceInput.trim())
                }
            }
            if (s.needsAblChoice && s.vulnerableAbl != null) {
                put("vulnerableAbl", s.vulnerableAbl)
            }
        }
        BuildForegroundService.startTask(getApplication(), "build", json.toString())
    }

    fun cancelActiveTask() {
        BuildForegroundService.cancelTask(getApplication())
    }
}

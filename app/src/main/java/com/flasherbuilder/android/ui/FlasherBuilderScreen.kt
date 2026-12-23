package com.flasherbuilder.android.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flasherbuilder.android.R
import com.flasherbuilder.android.python.OtaRelease
import com.flasherbuilder.android.service.BuildRuntimeState
import com.flasherbuilder.android.service.BuildStateHolder
import com.flasherbuilder.android.service.JobStatus
import com.flasherbuilder.android.util.LocaleHelper
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FlasherBuilderScreen(
    viewModel: MainViewModel,
    currentLanguage: String,
    hasStoragePermission: Boolean,
    onRequestStoragePermission: () -> Unit,
    onToggleLanguage: () -> Unit,
    onNavigateBack: () -> Unit,
) {
    val ui by viewModel.uiState.collectAsState()
    val build by viewModel.buildState.collectAsState()
    var showCatalogDialog by remember { mutableStateOf(false) }
    var showErrorLogDialog by remember { mutableStateOf(false) }

    val otaFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? -> uri?.let(viewModel::onOtaUriSelected) }

    val baseFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? -> uri?.let(viewModel::onBaseUriSelected) }

    val outputFolderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? -> uri?.let(viewModel::onOutputTreeUriSelected) }

    LaunchedEffect(build.status, build.downloadedOtaPath) {
        when (build.status) {
            JobStatus.RUNNING -> {
                showErrorLogDialog = false
            }
            JobStatus.SUCCESS -> {
                if (build.activeAction == "bloat") {
                    viewModel.recheckBloat()
                } else if (build.activeAction == "ota" && !build.downloadedOtaPath.isNullOrBlank()) {
                    viewModel.onDownloadedOtaReady(
                        role = build.downloadedOtaRole.ifBlank { "ota" },
                        filePath = build.downloadedOtaPath!!,
                    )
                }
            }
            JobStatus.ERROR -> {
                showErrorLogDialog = true
            }
            else -> Unit
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.nav_back),
                        )
                    }
                },
                title = {
                    Column {
                        Text(stringResource(R.string.fb_title), fontWeight = FontWeight.Bold)
                        Text(
                            text = String.format(
                                Locale.US,
                                stringResource(R.string.fb_subtitle_format),
                                ui.freeSpaceGiB,
                                ui.catalog?.totalCombinations ?: 0,
                            ),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                },
                actions = {
                    TextButton(
                        onClick = { viewModel.runCheckEnvironment() },
                        enabled = build.status != JobStatus.RUNNING,
                    ) {
                        Text(stringResource(R.string.fb_action_check))
                    }
                    TextButton(
                        onClick = { viewModel.runSelfTest() },
                        enabled = build.status != JobStatus.RUNNING,
                    ) {
                        Text(stringResource(R.string.fb_action_selftest))
                    }
                    TextButton(onClick = onToggleLanguage) {
                        Text(
                            text = if (currentLanguage == LocaleHelper.LANG_VI) {
                                stringResource(R.string.lang_switch_to_en)
                            } else {
                                stringResource(R.string.lang_switch_to_vi)
                            },
                            fontWeight = FontWeight.Bold,
                        )
                    }
                },
            )
        },
        bottomBar = {
            if (build.status != JobStatus.IDLE) {
                BottomProgressBar(
                    build = build,
                    onCancel = viewModel::cancelActiveTask,
                    onOpenErrorLog = { showErrorLogDialog = true },
                    onDismiss = { BuildStateHolder.dismissStatus() },
                )
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            SetupTab(
                ui = ui,
                isRunning = build.status == JobStatus.RUNNING,
                hasStoragePermission = hasStoragePermission,
                onRequestStoragePermission = onRequestStoragePermission,
                onSelectDevice = viewModel::selectDevice,
                onSelectKind = viewModel::selectKind,
                onSelectRegion = viewModel::selectRegion,
                onRecheckBloat = viewModel::recheckBloat,
                onDownloadBloat = viewModel::runDownloadBloat,
                onOtaChange = viewModel::setOtaSource,
                onBaseChange = viewModel::setBaseSource,
                onOutputChange = viewModel::setOutputDir,
                onZipToggle = viewModel::setZipOutput,
                onAblSelect = viewModel::setVulnerableAbl,
                onOpenOtaCatalog = {
                    showCatalogDialog = true
                    viewModel.fetchOtaReleases(force = false, role = "ota")
                },
                onOpenBaseCatalog = {
                    showCatalogDialog = true
                    viewModel.fetchOtaReleases(force = false, role = "base")
                },
                onDownloadFullOta = {
                    if (ui.otaCatalogId.isNotBlank()) {
                        viewModel.runDownloadSelectedOta(role = "ota")
                    } else {
                        showCatalogDialog = true
                        viewModel.fetchOtaReleases(force = false, role = "ota")
                    }
                },
                onPickOtaFile = {
                    otaFilePicker.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
                },
                onPickBaseFile = {
                    baseFilePicker.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
                },
                onPickOutputFolder = {
                    outputFolderPicker.launch(null)
                },
                onStartBuild = viewModel::runBuildPackage,
            )
        }
    }

    if (showCatalogDialog) {
        OtaCatalogDialog(
            loading = ui.loadingOtaReleases,
            errorMessage = ui.otaCatalogError,
            releases = ui.otaReleases,
            onRefresh = { viewModel.fetchOtaReleases(force = true, role = ui.activeCatalogRole) },
            onSelect = {
                viewModel.setOtaCatalogRelease(it, role = ui.activeCatalogRole)
                showCatalogDialog = false
            },
            onDownload = {
                viewModel.runDownloadCatalogOta(it, role = ui.activeCatalogRole)
                showCatalogDialog = false
            },
            onDismiss = { showCatalogDialog = false },
        )
    }

    if (showErrorLogDialog && build.status == JobStatus.ERROR) {
        ErrorLogDialog(
            build = build,
            onDismiss = { showErrorLogDialog = false },
        )
    }
}

@Composable
private fun BottomProgressBar(
    build: BuildRuntimeState,
    onCancel: () -> Unit,
    onOpenErrorLog: () -> Unit,
    onDismiss: () -> Unit,
) {
    val containerColor = when (build.status) {
        JobStatus.ERROR -> MaterialTheme.colorScheme.errorContainer
        JobStatus.SUCCESS -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = when (build.status) {
        JobStatus.ERROR -> MaterialTheme.colorScheme.onErrorContainer
        JobStatus.SUCCESS -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        tonalElevation = 6.dp,
        shadowElevation = 6.dp,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (build.status == JobStatus.ERROR) {
                        Icon(
                            imageVector = Icons.Default.Error,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    } else if (build.status == JobStatus.SUCCESS) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Text(
                        text = build.summaryMessage.ifBlank { stringResource(R.string.fb_no_active_task) },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(Modifier.width(8.dp))

                when (build.status) {
                    JobStatus.RUNNING -> {
                        val pctText = if (build.progressPercent in 0..100) {
                            "${build.progressPercent}%"
                        } else {
                            "…"
                        }
                        Text(
                            text = pctText,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.width(8.dp))
                        FilledTonalButton(
                            onClick = onCancel,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Cancel,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.common_cancel))
                        }
                    }
                    JobStatus.ERROR -> {
                        TextButton(onClick = onOpenErrorLog) {
                            Text(stringResource(R.string.fb_view_error_log))
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.common_close))
                        }
                    }
                    else -> {
                        if (build.status == JobStatus.SUCCESS) {
                            Text(
                                text = "100%",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.common_close))
                        }
                    }
                }
            }

            if (build.status == JobStatus.RUNNING) {
                if (build.progressPercent in 0..100) {
                    LinearProgressIndicator(
                        progress = { build.progressPercent / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                if (build.currentStepText.isNotBlank() && build.currentStepText != build.summaryMessage) {
                    Text(
                        text = build.currentStepText,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = contentColor.copy(alpha = 0.85f),
                    )
                }
            }
        }
    }
}

@Composable
private fun ErrorLogDialog(
    build: BuildRuntimeState,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()

    LaunchedEffect(build.logs.size) {
        if (build.logs.isNotEmpty()) {
            listState.scrollToItem(build.logs.lastIndex)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.fb_error_log_title),
                    fontWeight = FontWeight.Bold,
                )
                IconButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("FlasherErrorLog", build.logs.joinToString("\n")))
                    },
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = stringResource(R.string.fb_copy_log))
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (build.summaryMessage.isNotBlank()) {
                    Text(
                        text = build.summaryMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Medium,
                    )
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 360.dp)
                        .background(Color(0xFF111318), shape = MaterialTheme.shapes.medium)
                        .padding(10.dp),
                ) {
                    items(build.logs) { line ->
                        Text(
                            text = line,
                            color = Color(0xFFE2E8F0),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_close))
            }
        },
    )
}

@Composable
private fun SetupTab(
    ui: SetupUiState,
    isRunning: Boolean,
    hasStoragePermission: Boolean,
    onRequestStoragePermission: () -> Unit,
    onSelectDevice: (String) -> Unit,
    onSelectKind: (String) -> Unit,
    onSelectRegion: (String) -> Unit,
    onRecheckBloat: () -> Unit,
    onDownloadBloat: () -> Unit,
    onOtaChange: (String) -> Unit,
    onBaseChange: (String) -> Unit,
    onOutputChange: (String) -> Unit,
    onZipToggle: (Boolean) -> Unit,
    onAblSelect: (Boolean) -> Unit,
    onOpenOtaCatalog: () -> Unit,
    onOpenBaseCatalog: () -> Unit,
    onDownloadFullOta: () -> Unit,
    onPickOtaFile: () -> Unit,
    onPickBaseFile: () -> Unit,
    onPickOutputFolder: () -> Unit,
    onStartBuild: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!hasStoragePermission) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        stringResource(R.string.perm_all_files_notice),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = onRequestStoragePermission) {
                        Text(stringResource(R.string.perm_grant))
                    }
                }
            }
        }

        if (ui.loadingCatalog) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(stringResource(R.string.fb_loading_catalog))
            return
        }

        if (ui.initError != null) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Text(
                    stringResource(R.string.fb_init_error_format, ui.initError),
                    modifier = Modifier.padding(12.dp),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            return
        }

        // Step 1: Device / Kind / Region
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.fb_step1_title), fontWeight = FontWeight.SemiBold)
                DropdownField(
                    label = stringResource(R.string.fb_label_device),
                    selected = ui.selectedDevice,
                    options = ui.catalog?.devices?.map { it.name }.orEmpty(),
                    onSelect = onSelectDevice,
                )
                DropdownField(
                    label = stringResource(R.string.fb_label_kind),
                    selected = ui.selectedKind,
                    options = ui.currentDevice?.kinds?.map { it.name }.orEmpty(),
                    onSelect = onSelectKind,
                )
                DropdownField(
                    label = stringResource(R.string.fb_label_region),
                    selected = ui.selectedRegion,
                    options = ui.currentKind?.regions.orEmpty(),
                    onSelect = onSelectRegion,
                )
                if (ui.needsMatchedOdm) {
                    Text(
                        stringResource(R.string.fb_matched_odm_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (ui.needsAblChoice) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.fb_abl_label), style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.width(8.dp))
                        FilterChip(
                            selected = ui.vulnerableAbl == true,
                            onClick = { onAblSelect(true) },
                            label = { Text(stringResource(R.string.fb_abl_vulnerable)) },
                        )
                        Spacer(Modifier.width(8.dp))
                        FilterChip(
                            selected = ui.vulnerableAbl == false,
                            onClick = { onAblSelect(false) },
                            label = { Text(stringResource(R.string.fb_abl_stock)) },
                        )
                    }
                }
            }
        }

        // Step 2: Bloat files
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.fb_step2_title), fontWeight = FontWeight.SemiBold)
                    IconButton(onClick = onRecheckBloat, enabled = !isRunning && !ui.checkingBloat) {
                        Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.fb_recheck_bloat))
                    }
                }
                val statusText = when {
                    ui.checkingBloat -> stringResource(R.string.fb_bloat_checking)
                    ui.bloatStatus == null -> stringResource(R.string.fb_bloat_unchecked)
                    ui.bloatStatus.ready -> stringResource(
                        R.string.fb_bloat_ready_format,
                        ui.bloatStatus.present,
                        ui.bloatStatus.total,
                    )
                    else -> stringResource(
                        R.string.fb_bloat_missing_format,
                        ui.bloatStatus.missing,
                        ui.bloatStatus.total,
                    )
                }
                Text(statusText, style = MaterialTheme.typography.bodySmall)
                OutlinedButton(
                    onClick = onDownloadBloat,
                    enabled = !isRunning,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.CloudDownload, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.fb_download_bloat))
                }
            }
        }

        // Step 3: OTA Source
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.fb_step3_title), fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    value = ui.otaSourceInput,
                    onValueChange = onOtaChange,
                    label = { Text(stringResource(R.string.fb_ota_input_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onPickOtaFile,
                        enabled = !isRunning && !ui.importingSafFile,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.fb_pick_zip))
                    }
                    OutlinedButton(
                        onClick = onOpenOtaCatalog,
                        enabled = !isRunning && !ui.importingSafFile,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.fb_ota_catalog))
                    }
                }
                FilledTonalButton(
                    onClick = onDownloadFullOta,
                    enabled = !isRunning && !ui.importingSafFile,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.Download, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (ui.otaCatalogId.isNotBlank()) {
                            stringResource(R.string.fb_download_full_ota_selected)
                        } else {
                            stringResource(R.string.fb_download_full_ota)
                        }
                    )
                }
                if (ui.importingSafFile) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                if (!ui.safNotice.isNullOrBlank()) {
                    Text(
                        ui.safNotice,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (ui.needsBaseOta) {
                    OutlinedTextField(
                        value = ui.baseSourceInput,
                        onValueChange = onBaseChange,
                        label = { Text(stringResource(R.string.fb_base_input_label)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = onPickBaseFile,
                            enabled = !isRunning && !ui.importingSafFile,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.fb_pick_base_zip))
                        }
                        OutlinedButton(
                            onClick = onOpenBaseCatalog,
                            enabled = !isRunning && !ui.importingSafFile,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.fb_ota_catalog))
                        }
                    }
                }
            }
        }

        // Step 4: Output & Build
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.fb_step4_title), fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = ui.outputDir,
                        onValueChange = onOutputChange,
                        label = { Text(stringResource(R.string.fb_output_dir_label)) },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                    )
                    FilledTonalIconButton(
                        onClick = onPickOutputFolder,
                        enabled = !isRunning,
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = stringResource(R.string.fb_pick_output_dir))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = ui.zipOutput, onCheckedChange = onZipToggle)
                    Text(stringResource(R.string.fb_zip_output_checkbox))
                }
                val canBuild = !isRunning &&
                    ui.bloatStatus?.ready == true &&
                    (ui.otaCatalogId.isNotBlank() || ui.otaSourceInput.isNotBlank()) &&
                    (!ui.needsAblChoice || ui.vulnerableAbl != null)

                Button(
                    onClick = onStartBuild,
                    enabled = canBuild,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.Build, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.fb_build_package))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DropdownField(
    label: String,
    selected: String,
    options: List<String>,
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = !expanded }) {
        OutlinedTextField(
            value = selected,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option) },
                    onClick = {
                        onSelect(option)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun OtaCatalogDialog(
    loading: Boolean,
    errorMessage: String?,
    releases: List<OtaRelease>,
    onRefresh: () -> Unit,
    onSelect: (OtaRelease) -> Unit,
    onDownload: (OtaRelease) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.fb_catalog_title))
                    Text(
                        text = stringResource(R.string.fb_catalog_source_subtitle),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onRefresh, enabled = !loading) {
                    Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.common_refresh))
                }
            }
        },
        text = {
            if (loading) {
                Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else if (!errorMessage.isNullOrBlank()) {
                Text(
                    text = errorMessage,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            } else if (releases.isEmpty()) {
                Text(stringResource(R.string.fb_catalog_empty))
            } else {
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(releases) { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(item) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(item.version, fontWeight = FontWeight.SemiBold)
                                    if (item.isLatest) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                            shape = MaterialTheme.shapes.extraSmall,
                                        ) {
                                            Text(
                                                text = stringResource(R.string.fb_catalog_latest),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                            )
                                        }
                                    }
                                }
                                Text(
                                    stringResource(R.string.fb_catalog_meta_format, item.model, item.size, item.patch),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { onDownload(item) }) {
                                Icon(
                                    imageVector = Icons.Default.Download,
                                    contentDescription = stringResource(R.string.fb_download_full_ota),
                                )
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
        },
    )
}

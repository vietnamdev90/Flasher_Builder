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
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flasherbuilder.android.python.OtaRelease
import com.flasherbuilder.android.service.BuildRuntimeState
import com.flasherbuilder.android.service.JobStatus
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FlasherBuilderScreen(
    viewModel: MainViewModel,
    hasStoragePermission: Boolean,
    onRequestStoragePermission: () -> Unit,
) {
    val ui by viewModel.uiState.collectAsState()
    val build by viewModel.buildState.collectAsState()
    var selectedTab by remember { mutableIntStateOf(0) }
    var showCatalogDialog by remember { mutableStateOf(false) }

    val otaFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? -> uri?.let(viewModel::onOtaUriSelected) }

    val baseFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? -> uri?.let(viewModel::onBaseUriSelected) }

    val outputFolderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? -> uri?.let(viewModel::onOutputTreeUriSelected) }

    LaunchedEffect(build.status) {
        if (build.status == JobStatus.RUNNING) {
            selectedTab = 1
        } else if (build.status == JobStatus.SUCCESS && build.activeAction == "bloat") {
            viewModel.recheckBloat()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Flasher Builder", fontWeight = FontWeight.Bold)
                        Text(
                            text = String.format(
                                Locale.US,
                                "Trống: %.1f GiB • %d tổ hợp",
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
                        Text("Check")
                    }
                    TextButton(
                        onClick = { viewModel.runSelfTest() },
                        enabled = build.status != JobStatus.RUNNING,
                    ) {
                        Text("Self-test")
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Build, contentDescription = null) },
                    label = { Text("Cấu hình") },
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Terminal, contentDescription = null) },
                    label = {
                        val suffix = if (build.status == JobStatus.RUNNING) " ●" else ""
                        Text("Log build$suffix")
                    },
                )
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (selectedTab == 0) {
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
                        viewModel.fetchOtaReleases(force = false)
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
            } else {
                LogsTab(
                    build = build,
                    onCancel = viewModel::cancelActiveTask,
                )
            }
        }
    }

    if (showCatalogDialog) {
        OtaCatalogDialog(
            loading = ui.loadingOtaReleases,
            releases = ui.otaReleases,
            onRefresh = { viewModel.fetchOtaReleases(force = true) },
            onSelect = {
                viewModel.setOtaCatalogRelease(it)
                showCatalogDialog = false
            },
            onDismiss = { showCatalogDialog = false },
        )
    }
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
                        "Cần quyền truy cập toàn bộ bộ nhớ để đọc OTA và xuất ZIP vào /sdcard.",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = onRequestStoragePermission) { Text("Cấp quyền") }
                }
            }
        }

        if (ui.loadingCatalog) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text("Đang khởi tạo Python backend & tải bảng thiết bị...")
            return
        }

        if (ui.initError != null) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Text(
                    "Lỗi khởi tạo: ${ui.initError}",
                    modifier = Modifier.padding(12.dp),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            return
        }

        // Step 1: Device / Kind / Region
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("1. Thiết bị & Gói Flasher", fontWeight = FontWeight.SemiBold)
                DropdownField(
                    label = "Thiết bị",
                    selected = ui.selectedDevice,
                    options = ui.catalog?.devices?.map { it.name }.orEmpty(),
                    onSelect = onSelectDevice,
                )
                DropdownField(
                    label = "Loại Flasher",
                    selected = ui.selectedKind,
                    options = ui.currentDevice?.kinds?.map { it.name }.orEmpty(),
                    onSelect = onSelectKind,
                )
                DropdownField(
                    label = "Khu vực (Region)",
                    selected = ui.selectedRegion,
                    options = ui.currentKind?.regions.orEmpty(),
                    onSelect = onSelectRegion,
                )
                if (ui.needsMatchedOdm) {
                    Text(
                        "Tổ hợp này tự động stream odm.img khớp bản vá bảo mật từ donor OTA.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (ui.needsAblChoice) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("OPPO Find X9 Ultra ABL:", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.width(8.dp))
                        FilterChip(
                            selected = ui.vulnerableAbl == true,
                            onClick = { onAblSelect(true) },
                            label = { Text("Vulnerable 16.0.6") },
                        )
                        Spacer(Modifier.width(8.dp))
                        FilterChip(
                            selected = ui.vulnerableAbl == false,
                            onClick = { onAblSelect(false) },
                            label = { Text("Stock ABL") },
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
                    Text("2. Bloat assets", fontWeight = FontWeight.SemiBold)
                    IconButton(onClick = onRecheckBloat, enabled = !isRunning && !ui.checkingBloat) {
                        Icon(Icons.Default.Refresh, contentDescription = "Kiểm tra lại")
                    }
                }
                val statusText = when {
                    ui.checkingBloat -> "Đang kiểm tra SHA-256..."
                    ui.bloatStatus == null -> "Chưa kiểm tra"
                    ui.bloatStatus.ready -> "Đã sẵn sàng (${ui.bloatStatus.present}/${ui.bloatStatus.total} tệp hợp lệ)"
                    else -> "Thiếu ${ui.bloatStatus.missing}/${ui.bloatStatus.total} tệp"
                }
                Text(statusText, style = MaterialTheme.typography.bodySmall)
                OutlinedButton(
                    onClick = onDownloadBloat,
                    enabled = !isRunning,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.CloudDownload, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Tải Bloat cho lựa chọn hiện tại")
                }
            }
        }

        // Step 3: OTA Source
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("3. Nguồn Full OTA", fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    value = ui.otaSourceInput,
                    onValueChange = onOtaChange,
                    label = { Text("Đường dẫn file ZIP (/sdcard/...) hoặc URL HTTP(S)") },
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
                        Text("Chọn file ZIP")
                    }
                    OutlinedButton(
                        onClick = onOpenOtaCatalog,
                        enabled = !isRunning && !ui.importingSafFile,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("OTA Catalog")
                    }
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
                        label = { Text("Base OTA (ZIP hoặc URL)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedButton(
                        onClick = onPickBaseFile,
                        enabled = !isRunning && !ui.importingSafFile,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Chọn Base OTA ZIP (SAF)")
                    }
                }
            }
        }

        // Step 4: Output & Build
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("4. Thư mục xuất & Đóng gói", fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = ui.outputDir,
                        onValueChange = onOutputChange,
                        label = { Text("Thư mục đầu ra") },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                    )
                    FilledTonalIconButton(
                        onClick = onPickOutputFolder,
                        enabled = !isRunning,
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = "Chọn thư mục đầu ra")
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = ui.zipOutput, onCheckedChange = onZipToggle)
                    Text("Nén thành gói ZIP (bắt buộc nếu flash qua Recovery)")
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
                    Text("Build Package")
                }
            }
        }
    }
}

@Composable
private fun LogsTab(
    build: BuildRuntimeState,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()

    LaunchedEffect(build.logs.size) {
        if (build.logs.isNotEmpty()) {
            listState.animateScrollToItem(build.logs.lastIndex)
        }
    }

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = build.summaryMessage.ifBlank { "Chưa có tác vụ nào." },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("FlasherLog", build.logs.joinToString("\n")))
                },
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = "Sao chép log")
            }
            if (build.status == JobStatus.RUNNING) {
                FilledTonalButton(onClick = onCancel) {
                    Icon(Icons.Default.Cancel, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Hủy")
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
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
    releases: List<OtaRelease>,
    onRefresh: () -> Unit,
    onSelect: (OtaRelease) -> Unit,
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
                Text("OTA Version Catalog")
                IconButton(onClick = onRefresh, enabled = !loading) {
                    Icon(Icons.Default.Refresh, contentDescription = "Tải lại")
                }
            }
        },
        text = {
            if (loading) {
                Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else if (releases.isEmpty()) {
                Text("Không tìm thấy bản OTA nào cho lựa chọn này.")
            } else {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(releases) { item ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(item) }
                                .padding(vertical = 8.dp),
                        ) {
                            Text(item.version, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${item.model} • ${item.size} • Patch: ${item.patch}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Đóng") }
        },
    )
}

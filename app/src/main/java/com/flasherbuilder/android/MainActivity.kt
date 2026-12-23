package com.flasherbuilder.android

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.flasherbuilder.android.ui.BundledToolsScreen
import com.flasherbuilder.android.ui.FlasherBuilderScreen
import com.flasherbuilder.android.ui.HomeScreen
import com.flasherbuilder.android.ui.MainViewModel
import com.flasherbuilder.android.util.LocaleHelper
import vn.otaslot.OtaSlotActivity

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()
    private val hasAllFilesAccess = mutableStateOf(false)
    private var activeLanguage: String = LocaleHelper.LANG_EN

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Notification permission result */ }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        activeLanguage = LocaleHelper.getLanguage(this)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        refreshStoragePermission()

        setContent {
            var activeScreen by rememberSaveable {
                mutableStateOf(
                    if (intent?.getBooleanExtra(EXTRA_OPEN_FLASHER, false) == true) "flasher" else "home"
                )
            }

            MaterialTheme {
                when (activeScreen) {
                    "flasher" -> {
                        BackHandler { activeScreen = "home" }
                        FlasherBuilderScreen(
                            viewModel = viewModel,
                            currentLanguage = activeLanguage,
                            hasStoragePermission = hasAllFilesAccess.value,
                            onRequestStoragePermission = ::requestAllFilesPermission,
                            onToggleLanguage = ::toggleLanguageAndRecreate,
                            onNavigateBack = { activeScreen = "home" },
                        )
                    }
                    "tools" -> {
                        BackHandler { activeScreen = "home" }
                        BundledToolsScreen(
                            currentLanguage = activeLanguage,
                            onToggleLanguage = ::toggleLanguageAndRecreate,
                            onNavigateBack = { activeScreen = "home" },
                        )
                    }
                    else -> {
                        HomeScreen(
                            currentLanguage = activeLanguage,
                            hasStoragePermission = hasAllFilesAccess.value,
                            onRequestStoragePermission = ::requestAllFilesPermission,
                            onToggleLanguage = ::toggleLanguageAndRecreate,
                            onOpenFlasherBuilder = { activeScreen = "flasher" },
                            onOpenOtaSlot = {
                                startActivity(Intent(this, OtaSlotActivity::class.java))
                            },
                            onOpenBundledTools = { activeScreen = "tools" },
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStoragePermission()
        val latestLang = LocaleHelper.getLanguage(this)
        if (latestLang != activeLanguage) {
            recreate()
        }
    }

    private fun toggleLanguageAndRecreate() {
        LocaleHelper.toggleLanguage(this)
        recreate()
    }

    private fun refreshStoragePermission() {
        hasAllFilesAccess.value = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            true
        }
    }

    private fun requestAllFilesPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        }
    }

    companion object {
        const val EXTRA_OPEN_FLASHER = "open_flasher"
    }
}

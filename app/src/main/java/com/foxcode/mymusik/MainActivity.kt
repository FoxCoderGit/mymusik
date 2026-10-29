package com.foxcode.mymusik

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            AiMusicAppTheme {
                val uiState by viewModel.uiState.collectAsState()

                val audioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Manifest.permission.READ_MEDIA_AUDIO
                } else {
                    Manifest.permission.READ_EXTERNAL_STORAGE
                }
                val audioGranted = ContextCompat.checkSelfPermission(
                    this, audioPermission
                ) == PackageManager.PERMISSION_GRANTED

                val storageGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Environment.isExternalStorageManager()
                } else true

                val audioPermissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { granted ->
                    viewModel.onPermissionChanged(granted)
                }

                // Opens system settings for MANAGE_EXTERNAL_STORAGE, then syncs on return
                val manageStorageLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.StartActivityForResult()
                ) {
                    if (audioGranted) viewModel.onSyncLibrary()
                }

                LaunchedEffect(audioGranted) {
                    viewModel.onPermissionChanged(audioGranted)
                    if (!audioGranted) {
                        audioPermissionLauncher.launch(audioPermission)
                    }
                }

                MainScreen(
                    state = uiState,
                    onDownloadAndIndexClick = {
                        when {
                            !audioGranted -> audioPermissionLauncher.launch(audioPermission)
                            !storageGranted -> manageStorageLauncher.launch(
                                Intent(
                                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                    Uri.parse("package:$packageName")
                                )
                            )
                            else -> viewModel.onSyncLibrary()
                        }
                    },
                    onPrevTrackClick = viewModel::onPrevious,
                    onPlayPauseClick = viewModel::onPlayPause,
                    onNextTrackClick = viewModel::onNext,
                    onLikeClick = viewModel::onToggleFavorite,
                    onDislikeClick = viewModel::onDislike,
                    onMoodChange = viewModel::onMoodChange,
                    onToggleShuffle = viewModel::onToggleShuffle,
                    onCycleRepeatMode = viewModel::onCycleRepeatMode,
                    onTrackMoodOverrideChange = viewModel::onSetTrackMoodOverride
                )
            }
        }
    }
}

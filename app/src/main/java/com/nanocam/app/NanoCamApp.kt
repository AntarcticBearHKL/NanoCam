package com.nanocam.app

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun NanoCamApp(viewModel: NanoCamViewModel) {
    val state by viewModel.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(viewModel) {
        viewModel.events.collect { message ->
            Toast.makeText(context.applicationContext, message, Toast.LENGTH_SHORT).show()
        }
    }

    val pickLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) viewModel.importFromUri(uri)
    }
    val launchPicker: () -> Unit = {
        runCatching {
            pickLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        }.onFailure {
            viewModel.notify("无法打开系统相册")
        }
    }

    val lutLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.importLut(uri)
    }
    val launchLutPicker: () -> Unit = {
        runCatching {
            lutLauncher.launch(arrayOf("*/*"))
        }.onFailure {
            viewModel.notify("无法打开文件选择器")
        }
    }

    BackHandler(
        enabled = !state.settingsOpen && (state.screen != Screen.Camera || state.studio != null),
    ) {
        when (state.screen) {
            Screen.Works -> viewModel.closeWorks()
            Screen.Studio -> viewModel.leaveStudio()
            Screen.Darkroom -> viewModel.closeDarkroom()
            Screen.Coach -> viewModel.closeCoach()
            else -> Unit
        }
    }

    Box(Modifier.fillMaxSize().background(Ink)) {
        AnimatedContent(
            targetState = state.screen,
            transitionSpec = {
                (fadeIn(tween(260)) + slideInVertically(tween(300)) { it / 16 }) togetherWith fadeOut(tween(180))
            },
            label = "screenTransition",
        ) { screen ->
            when (screen) {
                Screen.Camera -> CameraScreen(
                    viewModel = viewModel,
                    state = state,
                    onOpenSettings = { viewModel.openSettings() },
                    onOpenWorks = { viewModel.openWorks() },
                    onOpenCoach = { viewModel.openCoach() },
                    onPickImage = launchPicker,
                )
                Screen.Works -> WorksScreen(
                    state = state,
                    onBack = { viewModel.closeWorks() },
                    onPickImage = launchPicker,
                    onOpenArtwork = { viewModel.openArtwork(it) },
                )
                Screen.Studio -> StudioScreen(
                    viewModel = viewModel,
                    state = state,
                )
                Screen.Darkroom -> {
                    val session = state.darkroom
                    if (session != null) {
                        DarkroomScreen(
                            session = session,
                            savedLuts = state.savedLuts,
                            exporting = state.darkroomExporting,
                            onBack = { viewModel.closeDarkroom() },
                            onImportLut = launchLutPicker,
                            onExport = { recipe, summary ->
                                viewModel.exportGradedDarkroom(recipe, summary)
                            },
                            loadLut = { id -> viewModel.loadLut(id) },
                        )
                    }
                }
                Screen.Coach -> CoachScreen(onBack = { viewModel.closeCoach() })
            }
        }

        if (state.preparingPhoto) {
            PreparingOverlay()
        }
    }

    if (state.settingsOpen) {
        SettingsSheet(
            config = state.config,
            connection = state.connection,
            agent = state.agent,
            onSave = { viewModel.saveApiKey(it) },
            onClear = { viewModel.clearApiKey() },
            onOpenCoach = { viewModel.openCoach() },
            onToggleAgentBridge = { viewModel.setAgentBridgeEnabled(it) },
            onDismiss = { viewModel.closeSettings() },
        )
    }
}

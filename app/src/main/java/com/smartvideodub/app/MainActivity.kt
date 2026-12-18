package com.smartvideodub.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartvideodub.app.player.PlayerRegistry
import com.smartvideodub.app.ui.EditorScreen
import com.smartvideodub.app.ui.HomeScreen
import com.smartvideodub.app.ui.ModelsScreen
import com.smartvideodub.app.ui.ResultScreen
import com.smartvideodub.app.ui.SettingsScreen
import com.smartvideodub.app.ui.SmartDubTheme
import com.smartvideodub.app.ui.VoiceScreen

class MainActivity : ComponentActivity() {
    private val vm: DubViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent { SmartDubTheme { AppRoot(vm) } }
    }
}

@Composable
fun AppRoot(vm: DubViewModel) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.pickVideo(uri)
    }
    val view = LocalView.current
    DisposableEffect(ui.busy) {
        view.keepScreenOn = ui.busy
        onDispose { view.keepScreenOn = false }
    }
    BackHandler(enabled = ui.screen != Screen.HOME) {
        if (PlayerRegistry.current?.handleBack() != true) vm.back()
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Crossfade(ui.screen, label = "screen") { screen ->
            when (screen) {
                Screen.HOME -> HomeScreen(
                    ui,
                    onPick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
                    onContinue = { vm.go(Screen.EDITOR) },
                    onSettings = { vm.go(Screen.SETTINGS) },
                    onModels = { vm.go(Screen.MODELS) },
                    onVoice = { vm.go(Screen.VOICE) }
                )
                Screen.EDITOR -> EditorScreen(ui, vm)
                Screen.RESULT -> ResultScreen(ui, vm)
                Screen.SETTINGS -> SettingsScreen(ui, vm)
                Screen.MODELS -> ModelsScreen(ui, vm)
                Screen.VOICE -> VoiceScreen(ui, vm)
            }
        }
    }
}

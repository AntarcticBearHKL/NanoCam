package com.nanocam.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val viewModel: NanoCamViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Must run before the ViewModel is first touched so a seeded key is picked up.
        val seeded = SecureConfig(applicationContext).seedFromIntent(intent)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )

        setContent {
            NanoCamTheme {
                NanoCamApp(viewModel)
            }
        }

        if (seeded) viewModel.reloadConfigAndValidate()
        handleDeepLink(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val seeded = SecureConfig(applicationContext).seedFromIntent(intent)
        if (seeded) viewModel.reloadConfigAndValidate()
        handleDeepLink(intent)
    }

    /**
     * Deep links for users and agents:
     *   nanocam://open?screen=camera|works|studio|darkroom|coach|settings
     * Optional seed extras for local automation:
     *   --es seed_key_b64 <key>   --es seed_agent_bridge 1 (also enables the bridge)
     */
    private fun handleDeepLink(intent: Intent?) {
        if (intent?.getBooleanExtra("seed_agent_bridge", false) == true) {
            viewModel.setAgentBridgeEnabled(true)
        }
        val data = intent?.data ?: return
        if (!data.scheme.equals("nanocam", ignoreCase = true)) return
        val target = when {
            data.host.equals("open", ignoreCase = true) -> data.getQueryParameter("screen")
            data.host.equals("camera", ignoreCase = true) -> "camera"
            data.host.equals("works", ignoreCase = true) -> "works"
            data.host.equals("studio", ignoreCase = true) -> "studio"
            data.host.equals("darkroom", ignoreCase = true) -> "darkroom"
            data.host.equals("coach", ignoreCase = true) -> "coach"
            data.host.equals("settings", ignoreCase = true) -> "settings"
            else -> null
        } ?: return
        viewModel.viewModelScope.launch(Dispatchers.Main.immediate) {
            runCatching { viewModel.agentOpenScreen(target) }
                .onFailure { viewModel.notify(it.message ?: "无法打开指定页面") }
        }
    }
}

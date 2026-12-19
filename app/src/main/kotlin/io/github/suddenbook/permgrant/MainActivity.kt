package io.github.suddenbook.permgrant

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.suddenbook.permgrant.ui.navigation.PermGrantScaffold
import io.github.suddenbook.permgrant.ui.state.PermGrantViewModel
import io.github.suddenbook.permgrant.ui.state.PermGrantViewModelFactory
import io.github.suddenbook.permgrant.ui.theme.PermGrantTheme

/**
 * Single-activity Compose entry point configured for full Material 3 edge-to-edge rendering.
 */
class MainActivity : ComponentActivity() {
    private val viewModel: PermGrantViewModel by viewModels {
        PermGrantViewModelFactory(applicationContext)
    }

    /**
     * Enables edge-to-edge display and attaches the Material 3 PermGrant Compose hierarchy.
     *
     * @param savedInstanceState Saved Android activity state bundle or null on cold start (shape: nullable scalar Bundle, units: Android Bundle).
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.isNavigationBarContrastEnforced = false

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            PermGrantTheme(dynamicColor = uiState.settings.useDynamicColor) {
                PermGrantScaffold(viewModel = viewModel)
            }
        }
    }
}

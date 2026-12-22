package com.pixelpods.app.ui

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixelpods.app.MainActivity
import com.pixelpods.app.PixelPodsApp
import com.pixelpods.app.ui.theme.PixelPodsTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Translucent Activity fallback opened when the user taps the case-open heads-up
 * notification (when "Display over other apps" is not granted). Reuses the exact
 * same [CaseOpenSheetCard] surface as [CaseOpenOverlayController].
 */
class CaseOpenSheetActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        CaseOpenOverlayController.dismissImmediate()

        val repo = (application as PixelPodsApp).repository

        setContent {
            val darkTheme = isSystemInDarkTheme()
            DisposableEffect(darkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { darkTheme },
                    navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { darkTheme },
                )
                onDispose {}
            }

            PixelPodsTheme(darkTheme = darkTheme) {
                val uiState by repo.uiState.collectAsStateWithLifecycle()
                val scope = rememberCoroutineScope()
                var visible by remember { mutableStateOf(false) }
                var closing by remember { mutableStateOf(false) }

                val dismissSheet: () -> Unit = {
                    if (!closing) {
                        closing = true
                        visible = false
                        scope.launch {
                            delay(EXIT_ANIMATION_DURATION_MS)
                            if (!isFinishing && !isDestroyed) {
                                finish()
                            }
                        }
                    }
                }

                LaunchedEffect(Unit) {
                    visible = true
                }

                LaunchedEffect(repo) {
                    repo.caseCloseEvents.collect {
                        dismissSheet()
                    }
                }

                BackHandler(enabled = !closing, onBack = dismissSheet)

                CaseOpenSheetBackdrop(
                    visible = visible,
                    uiState = uiState,
                    onAction = repo::dispatch,
                    onOpenApp = {
                        startActivity(
                            Intent(this@CaseOpenSheetActivity, MainActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                            },
                        )
                        finish()
                    },
                    onDismiss = dismissSheet,
                )
            }
        }
    }

    private companion object {
        const val EXIT_ANIMATION_DURATION_MS = 200L
    }
}

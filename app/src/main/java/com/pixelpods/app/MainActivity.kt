package com.pixelpods.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixelpods.app.bluetooth.BluetoothPermissions
import com.pixelpods.app.ui.icons.PixelPodsIcons
import com.pixelpods.app.ui.screens.AudioDeviceScreen
import com.pixelpods.app.ui.screens.ControlsScreen
import com.pixelpods.app.ui.screens.EqualizerScreen
import com.pixelpods.app.ui.screens.HomeScreen
import com.pixelpods.app.ui.screens.ProtocolLabScreen
import com.pixelpods.app.ui.theme.PixelPodsTheme

enum class PixelPodsRoute {
    HOME,
    EQUALIZER,
    CONTROLS,
    AUDIO_DEVICE,
    PROTOCOL_LAB,
}

private val RouteBackStackSaver = listSaver<List<PixelPodsRoute>, String>(
    save = { stack -> stack.map { it.name } },
    restore = { names ->
        names
            .mapNotNull { name -> PixelPodsRoute.entries.firstOrNull { it.name == name } }
            .ifEmpty { listOf(PixelPodsRoute.HOME) }
    },
)

class MainActivity : ComponentActivity() {

    private var pendingCdmAddress: String? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        repository().refreshPermissionsAndDevices()
    }

    private val cdmLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val address = pendingCdmAddress
        pendingCdmAddress = null
        if (result.resultCode == RESULT_OK && address != null) {
            repository().onCompanionAssociated(address)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        pendingCdmAddress = savedInstanceState?.getString(KEY_PENDING_CDM_ADDRESS)
        val repo = repository()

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
                val protocolLog by repo.protocolLog.collectAsStateWithLifecycle()
                var backStack by rememberSaveable(stateSaver = RouteBackStackSaver) {
                    mutableStateOf(listOf(PixelPodsRoute.HOME))
                }
                val currentRoute = backStack.lastOrNull() ?: PixelPodsRoute.HOME
                val isTopLevelTab = currentRoute == PixelPodsRoute.HOME ||
                    currentRoute == PixelPodsRoute.EQUALIZER
                val selectTopLevelTab: (PixelPodsRoute) -> Unit = { tab ->
                    backStack = when (tab) {
                        PixelPodsRoute.HOME -> listOf(PixelPodsRoute.HOME)
                        PixelPodsRoute.EQUALIZER -> listOf(PixelPodsRoute.HOME, PixelPodsRoute.EQUALIZER)
                        else -> backStack
                    }
                }
                val navigateTo: (PixelPodsRoute) -> Unit = { route ->
                    if (backStack.lastOrNull() != route) {
                        backStack = backStack + route
                    }
                }
                val popBack: () -> Unit = {
                    if (backStack.size > 1) {
                        backStack = backStack.dropLast(1)
                    }
                }

                BackHandler(enabled = backStack.size > 1, onBack = popBack)

                Scaffold(
                    bottomBar = {
                        if (isTopLevelTab) {
                            NavigationBar {
                                NavigationBarItem(
                                    selected = currentRoute == PixelPodsRoute.HOME,
                                    onClick = { selectTopLevelTab(PixelPodsRoute.HOME) },
                                    icon = {
                                        Icon(
                                            imageVector = PixelPodsIcons.Headphones,
                                            contentDescription = null,
                                        )
                                    },
                                    label = { Text("Pods") },
                                )
                                NavigationBarItem(
                                    selected = currentRoute == PixelPodsRoute.EQUALIZER,
                                    onClick = { selectTopLevelTab(PixelPodsRoute.EQUALIZER) },
                                    icon = {
                                        Icon(
                                            imageVector = PixelPodsIcons.Equalizer,
                                            contentDescription = null,
                                        )
                                    },
                                    label = { Text("Equalizer") },
                                )
                            }
                        }
                    },
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                ) { outerPadding ->
                    val tabBottomPadding = outerPadding.calculateBottomPadding()
                    AnimatedContent(
                        targetState = currentRoute,
                        transitionSpec = {
                            fadeIn(animationSpec = tween(durationMillis = ROUTE_FADE_MS)) togetherWith
                                fadeOut(animationSpec = tween(durationMillis = ROUTE_FADE_MS))
                        },
                        label = "pixelPodsRoute",
                    ) { route ->
                        when (route) {
                            PixelPodsRoute.HOME -> HomeScreen(
                                uiState = uiState,
                                onRequestPermissions = ::requestRequiredPermissions,
                                onAction = repo::dispatch,
                                onOpenControls = { navigateTo(PixelPodsRoute.CONTROLS) },
                                onOpenAudioDevice = { navigateTo(PixelPodsRoute.AUDIO_DEVICE) },
                                onOpenProtocolLab = { navigateTo(PixelPodsRoute.PROTOCOL_LAB) },
                                bottomPadding = tabBottomPadding,
                            )

                            PixelPodsRoute.EQUALIZER -> EqualizerScreen(
                                uiState = uiState,
                                onEqAction = repo::dispatchEq,
                                bottomPadding = tabBottomPadding,
                            )

                            PixelPodsRoute.CONTROLS -> ControlsScreen(
                                uiState = uiState,
                                onBack = popBack,
                                onAction = repo::dispatch,
                            )

                            PixelPodsRoute.AUDIO_DEVICE -> AudioDeviceScreen(
                                uiState = uiState,
                                onBack = popBack,
                                onAction = repo::dispatch,
                            )

                            PixelPodsRoute.PROTOCOL_LAB -> ProtocolLabScreen(
                                uiState = uiState,
                                protocolLog = protocolLog,
                                onBack = popBack,
                                onRefreshDevices = { repo.refreshPermissionsAndDevices() },
                                onAction = repo::dispatch,
                                onEqAction = repo::dispatchEq,
                                onAssociateCdm = { address ->
                                    pendingCdmAddress = address
                                    repo.requestCompanionAssociation(address) { sender ->
                                        if (!isFinishing && !isDestroyed && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                                            runCatching {
                                                cdmLauncher.launch(IntentSenderRequest.Builder(sender).build())
                                            }
                                        }
                                    }
                                },
                                copyableLogs = { repo.copyableLogsText() },
                                onSetLabVisible = repo::setProtocolLabVisible,
                                onPreviewPopup = repo::triggerCaseOpenPopupPreview,
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        repository().setAppForeground(true)
    }

    override fun onStop() {
        repository().setAppForeground(false)
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_PENDING_CDM_ADDRESS, pendingCdmAddress)
    }

    override fun onResume() {
        super.onResume()
        repository().refreshPermissionsAndDevices()
    }

    private fun requestRequiredPermissions() {
        val permissions = BluetoothPermissions.requiredBluetoothPermissions +
            BluetoothPermissions.optionalNotificationPermission
        permissionLauncher.launch(permissions)
    }

    private fun repository() = (application as PixelPodsApp).repository

    private companion object {
        const val KEY_PENDING_CDM_ADDRESS = "pending_cdm_address"
        const val ROUTE_FADE_MS = 180
    }
}

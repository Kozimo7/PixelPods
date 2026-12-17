package com.pixelpods.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.pixelpods.app.bluetooth.BluetoothPermissions
import com.pixelpods.app.ui.screens.AudioDeviceScreen
import com.pixelpods.app.ui.screens.ControlsScreen
import com.pixelpods.app.ui.screens.HomeScreen
import com.pixelpods.app.ui.screens.ProtocolLabScreen
import com.pixelpods.app.ui.theme.PixelPodsTheme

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
                val navController = rememberNavController()

                NavHost(
                    navController = navController,
                    startDestination = ROUTE_HOME,
                ) {
                    composable(ROUTE_HOME) {
                        HomeScreen(
                            uiState = uiState,
                            onRequestPermissions = ::requestRequiredPermissions,
                            onAction = repo::dispatch,
                            onOpenControls = { navController.navigate(ROUTE_CONTROLS) },
                            onOpenAudioDevice = { navController.navigate(ROUTE_AUDIO_DEVICE) },
                            onOpenProtocolLab = { navController.navigate(ROUTE_PROTOCOL_LAB) },
                        )
                    }

                    composable(ROUTE_CONTROLS) {
                        ControlsScreen(
                            uiState = uiState,
                            onBack = { navController.popBackStack() },
                            onAction = repo::dispatch,
                        )
                    }

                    composable(ROUTE_AUDIO_DEVICE) {
                        AudioDeviceScreen(
                            uiState = uiState,
                            onBack = { navController.popBackStack() },
                            onAction = repo::dispatch,
                        )
                    }

                    composable(ROUTE_PROTOCOL_LAB) {
                        ProtocolLabScreen(
                            uiState = uiState,
                            protocolLog = protocolLog,
                            onBack = { navController.popBackStack() },
                            onRefreshDevices = { repo.refreshPermissionsAndDevices() },
                            onAction = repo::dispatch,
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
                        )
                    }
                }
            }
        }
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
        const val ROUTE_HOME = "home"
        const val ROUTE_CONTROLS = "controls"
        const val ROUTE_AUDIO_DEVICE = "audio_device"
        const val ROUTE_PROTOCOL_LAB = "protocol_lab"
        const val KEY_PENDING_CDM_ADDRESS = "pending_cdm_address"
    }
}

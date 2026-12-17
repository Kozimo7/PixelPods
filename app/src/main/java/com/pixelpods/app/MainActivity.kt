package com.pixelpods.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.pixelpods.app.bluetooth.BluetoothPermissions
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
        val repo = repository()
        repo.refreshPermissionsAndDevices()

        setContent {
            PixelPodsTheme {
                val state by repo.state.collectAsStateWithLifecycle()
                val navController = rememberNavController()

                NavHost(
                    navController = navController,
                    startDestination = ROUTE_HOME,
                ) {
                    composable(ROUTE_HOME) {
                        HomeScreen(
                            state = state,
                            onRequestPermissions = ::requestRequiredPermissions,
                            onConnectNow = { repo.connectAssociatedDevice() },
                            onSelectListeningMode = { repo.setListeningMode(it) },
                            onAdaptiveNoiseLevelChange = { repo.setAdaptiveNoiseLevel(it) },
                            onOneBudAncChange = { repo.setOneBudAnc(it) },
                            onConversationAwarenessChange = { repo.setConversationAwareness(it) },
                            onAutoPauseChange = { repo.setAutoPauseEnabled(it) },
                            onAutoResumeGraceChange = { repo.setAutoResumeGraceSeconds(it) },
                            onAutoConnectLidChange = { repo.setAutoConnectOnLidOpen(it) },
                            onOpenProtocolLab = { navController.navigate(ROUTE_PROTOCOL_LAB) },
                        )
                    }

                    composable(ROUTE_PROTOCOL_LAB) {
                        ProtocolLabScreen(
                            state = state,
                            onBack = { navController.popBackStack() },
                            onRefreshDevices = { repo.refreshPermissionsAndDevices() },
                            onSelectAndConnect = { address, name ->
                                repo.selectDeviceAndConnect(address, name)
                            },
                            onAssociateCdm = { address ->
                                pendingCdmAddress = address
                                repo.requestCompanionAssociation(address) { sender ->
                                    cdmLauncher.launch(IntentSenderRequest.Builder(sender).build())
                                }
                            },
                            onResendHandshake = { repo.resendHandshake() },
                            onSelectMode = { repo.setListeningMode(it) },
                            onToggleOneBudAnc = { repo.setOneBudAnc(!state.oneBudAncEnabled) },
                            onDisconnect = { repo.disconnect() },
                            onClearLogs = { repo.clearLogs() },
                            copyableLogs = { repo.copyableLogsText() },
                        )
                    }
                }
            }
        }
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
        const val ROUTE_PROTOCOL_LAB = "protocol_lab"
    }
}

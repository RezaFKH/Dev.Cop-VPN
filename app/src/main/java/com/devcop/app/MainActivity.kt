package com.devcop.app

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.devcop.app.ui.components.VpnScreen
import com.devcop.app.ui.screens.AboutScreen
import com.devcop.app.ui.screens.EndpointScannerScreen
import com.devcop.app.ui.screens.KeyGeneratorScreen
import com.devcop.app.ui.screens.MainVpnScreen
import com.devcop.app.ui.screens.SettingsScreen
import com.devcop.app.ui.theme.DevCopTheme
import com.devcop.app.ui.theme.getStrings
import com.devcop.app.ui.viewmodel.VpnViewModel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: VpnViewModel = viewModel()
            val settings by viewModel.settings.collectAsState()

            val layoutDirection = if (settings.language == "Persian") LayoutDirection.Rtl else LayoutDirection.Ltr

            CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                DevCopTheme(
                    themeMode = settings.themeMode,
                    accentColor = settings.accentColor
                ) {
                    PattNgApp(viewModel = viewModel)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PattNgApp(viewModel: VpnViewModel = viewModel()) {
    val context = LocalContext.current
    val pagerState = rememberPagerState(pageCount = { 5 })
    val coroutineScope = rememberCoroutineScope()

    val isConnected by viewModel.isConnected.collectAsState()
    val isConnecting by viewModel.isConnecting.collectAsState()
    val connectionTime by viewModel.connectionTime.collectAsState()
    val trafficStats by viewModel.trafficStats.collectAsState()
    val currentPing by viewModel.currentPing.collectAsState()
    val activeProtocolUsed by viewModel.activeProtocolUsed.collectAsState()
    val statusError by viewModel.statusError.collectAsState()
    val currentKey by viewModel.currentKey.collectAsState()
    val isGeneratingKey by viewModel.isGeneratingKey.collectAsState()
    val keyGenError by viewModel.keyGenError.collectAsState()
    val scannedEndpoints by viewModel.scannedEndpoints.collectAsState()
    val isScanning by viewModel.isScanning.collectAsState()
    val scanProgress by viewModel.scanProgress.collectAsState()
    val scanError by viewModel.scanError.collectAsState()
    val scanLog by viewModel.scanLog.collectAsState()
    val settings by viewModel.settings.collectAsState()

    val strings = getStrings(settings.language)

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.startVpnConnection()
        } else {
            viewModel.setStatusError(strings.vpnPermissionDenied)
        }
    }

    val proceedWithVpnConsent: () -> Unit = {
        val prepareIntent = VpnService.prepare(context)
        if (prepareIntent != null) {
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            viewModel.startVpnConnection()
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        // Proceed to VPN tunnel consent regardless of notification choice
        proceedWithVpnConsent()
    }

    val onToggleVpn: () -> Unit = {
        if (isConnected || isConnecting) {
            viewModel.stopVpnConnection()
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                proceedWithVpnConsent()
            }
        }
    }

    val items = listOf(
        Pair(VpnScreen.Home, strings.home),
        Pair(VpnScreen.Generator, strings.keyGen),
        Pair(VpnScreen.Scanner, strings.endpoints),
        Pair(VpnScreen.Settings, strings.settings),
        Pair(VpnScreen.About, strings.about)
    )

    Scaffold(
        bottomBar = {
            NavigationBar(
                modifier = Modifier.fillMaxWidth()
            ) {
                items.forEachIndexed { index, (screen, title) ->
                    val selected = pagerState.currentPage == index
                    NavigationBarItem(
                        icon = { Icon(screen.icon, contentDescription = title) },
                        label = { Text(title, maxLines = 1) },
                        selected = selected,
                        onClick = {
                            coroutineScope.launch {
                                pagerState.animateScrollToPage(index)
                            }
                        },
                        modifier = Modifier.testTag("nav_${screen.route}")
                    )
                }
            }
        }
    ) { innerPadding ->
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) { page ->
            when (page) {
                0 -> MainVpnScreen(
                    isConnected = isConnected,
                    isConnecting = isConnecting,
                    connectionTime = connectionTime,
                    trafficStats = trafficStats,
                    currentPing = currentPing,
                    protocolVersion = settings.protocolVersion,
                    activeProtocolUsed = activeProtocolUsed,
                    activeEndpoint = currentKey.endpoint,
                    statusError = statusError,
                    language = settings.language,
                    onToggleConnection = onToggleVpn,
                    onProtocolChange = { newProto ->
                        viewModel.updateSettings(settings.copy(protocolVersion = newProto))
                    },
                    onDismissError = { viewModel.clearStatusError() }
                )
                1 -> KeyGeneratorScreen(
                    currentKey = currentKey,
                    isGenerating = isGeneratingKey,
                    errorMessage = keyGenError,
                    language = settings.language,
                    onGenerateKey = { viewModel.generateNewKey() }
                )
                2 -> EndpointScannerScreen(
                    endpoints = scannedEndpoints,
                    selectedEndpoint = currentKey.endpoint,
                    isScanning = isScanning,
                    scanProgress = scanProgress,
                    scanMode = settings.scanMode,
                    scanIpVersion = settings.scanIpVersion,
                    scanTransport = settings.scanTransport,
                    scanAddress = settings.scanAddress,
                    scanPort = settings.scanPort,
                    masqueSni = settings.masqueSni,
                    scanLog = scanLog,
                    errorMessage = scanError,
                    language = settings.language,
                    onStartScan = { viewModel.startScanning() },
                    onCancelScan = { viewModel.cancelScanning() },
                    onSelectEndpoint = { ep -> viewModel.selectEndpoint(ep) },
                    onScanModeChange = { nextMode ->
                        viewModel.updateSettings(settings.copy(scanMode = nextMode))
                    },
                    onScanIpVersionChange = { nextIp ->
                        viewModel.updateSettings(settings.copy(scanIpVersion = nextIp))
                    },
                    onScanTransportChange = { nextTransport ->
                        viewModel.updateSettings(settings.copy(scanTransport = nextTransport))
                    },
                    onScanAddressChange = { address ->
                        viewModel.updateSettings(settings.copy(scanAddress = address))
                    },
                    onScanPortChange = { port ->
                        viewModel.updateSettings(settings.copy(scanPort = port))
                    },
                    onMasqueSniChange = { sni ->
                        viewModel.updateSettings(settings.copy(masqueSni = sni))
                    }
                )
                3 -> SettingsScreen(
                    settings = settings,
                    onUpdateSettings = { newSettings -> viewModel.updateSettings(newSettings) }
                )
                4 -> AboutScreen(language = settings.language)
            }
        }
    }
}

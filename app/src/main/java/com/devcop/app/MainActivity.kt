package com.devcop.app

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.devcop.app.service.VpnStateHolder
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
            val isDark = when (settings.themeMode) {
                "Dark" -> true
                "Light" -> false
                else -> isSystemInDarkTheme()
            }

            LaunchedEffect(isDark) {
                enableEdgeToEdge(
                    statusBarStyle = if (isDark) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.argb(0x80, 0x1b, 0x1b, 0x1b)
                        )
                    },
                    navigationBarStyle = if (isDark) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.argb(0x80, 0x1b, 0x1b, 0x1b)
                        )
                    }
                )
            }

            CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                DevCopTheme(
                    themeMode = settings.themeMode,
                    accentColor = settings.accentColor
                ) {
                    DevCopApp(viewModel = viewModel)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        VpnStateHolder.setUiVisible(true)
    }

    override fun onStop() {
        VpnStateHolder.setUiVisible(false)
        super.onStop()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DevCopApp(viewModel: VpnViewModel = viewModel()) {
    val context = LocalContext.current
    val pagerState = rememberPagerState(pageCount = { 5 })
    val coroutineScope = rememberCoroutineScope()

    val isConnected by viewModel.isConnected.collectAsStateWithLifecycle()
    val isConnecting by viewModel.isConnecting.collectAsStateWithLifecycle()
    val activeProtocolUsed by viewModel.activeProtocolUsed.collectAsStateWithLifecycle()
    val activeEndpointUsed by viewModel.activeEndpointUsed.collectAsStateWithLifecycle()
    val statusError by viewModel.statusError.collectAsStateWithLifecycle()
    val currentKey by viewModel.currentKey.collectAsStateWithLifecycle()
    val isGeneratingKey by viewModel.isGeneratingKey.collectAsStateWithLifecycle()
    val keyGenError by viewModel.keyGenError.collectAsStateWithLifecycle()
    val scannedEndpoints by viewModel.scannedEndpoints.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
    val scanProgress by viewModel.scanProgress.collectAsStateWithLifecycle()
    val scanError by viewModel.scanError.collectAsStateWithLifecycle()
    val scanLog by viewModel.scanLog.collectAsStateWithLifecycle()
    val probingEndpointKey by viewModel.probingEndpointKey.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val protocolConflict by viewModel.protocolConflict.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()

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

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp
        val isCompactWidth = maxWidth < 380.dp

        val pagerContent: @Composable (Modifier) -> Unit = { pagerModifier ->
            HorizontalPager(
                state = pagerState,
                modifier = pagerModifier
            ) { page ->
                when (page) {
                    0 -> MainVpnScreen(
                        isConnected = isConnected,
                        isConnecting = isConnecting,
                        isPageVisible = pagerState.currentPage == 0,
                        connectionTimeFlow = viewModel.connectionTime,
                        trafficStatsFlow = viewModel.trafficStats,
                        currentPingFlow = viewModel.currentPing,
                        protocolVersion = settings.protocolVersion,
                        activeProtocolUsed = activeProtocolUsed,
                        activeEndpoint = currentKey.endpoint,
                        connectedEndpoint = activeEndpointUsed,
                        statusError = statusError,
                        language = settings.language,
                        protocolConflict = protocolConflict,
                        onToggleConnection = onToggleVpn,
                        onProtocolChange = { newProto ->
                            viewModel.clearStatusError()
                            viewModel.updateSettings(settings.copy(protocolVersion = newProto))
                        },
                        onSwitchProtocolAndConnect = { resolvedProto ->
                            viewModel.clearStatusError()
                            viewModel.updateSettings(settings.copy(protocolVersion = resolvedProto))
                            onToggleVpn()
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
                        tunnelProtocol = settings.protocolVersion,
                        probingEndpointKey = probingEndpointKey,
                        onSwitchTunnelProtocol = { resolvedProto ->
                            viewModel.updateSettings(settings.copy(protocolVersion = resolvedProto))
                        },
                        onStartScan = { viewModel.startScanning() },
                        onCancelScan = { viewModel.cancelScanning() },
                        onSelectEndpoint = { ep -> viewModel.selectEndpoint(ep) },
                        onToggleFavorite = { ep -> viewModel.toggleFavoriteEndpoint(ep) },
                        onAddCustomEndpoint = { addr, port, proto -> viewModel.addCustomEndpoint(addr, port, proto) },
                        onRemoveEndpoint = { ep -> viewModel.removeEndpoint(ep) },
                        onRepingEndpoint = { ep -> viewModel.repingEndpoint(ep) },
                        onDismissError = { viewModel.clearScanError() }
                    )
                    3 -> SettingsScreen(
                        settings = settings,
                        isVpnActive = isConnected || isConnecting,
                        onReconnectVpn = proceedWithVpnConsent,
                        onUpdateSettings = { newSettings -> viewModel.updateSettings(newSettings) }
                    )
                    4 -> AboutScreen(
                        language = settings.language,
                        updateState = updateState,
                        onCheckForUpdate = { viewModel.checkForUpdate() },
                        onStartUpdateDownload = { info -> viewModel.startUpdateDownload(info) },
                        onCancelUpdateDownload = { viewModel.cancelUpdateDownload() },
                        onDismissUpdateDialog = { viewModel.dismissUpdateDialog() },
                        onRefreshInstallPermission = { viewModel.refreshInstallPermissionState() }
                    )
                }
            }
        }

        if (useNavRail) {
            Scaffold(
                contentWindowInsets = WindowInsets(0, 0, 0, 0)
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceColorAtElevation(3.dp),
                        tonalElevation = 3.dp,
                        border = BorderStroke(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                        ),
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        NavigationRail(
                            containerColor = Color.Transparent,
                            windowInsets = WindowInsets.safeDrawing.only(
                                WindowInsetsSides.Vertical + WindowInsetsSides.Start
                            )
                        ) {
                            Spacer(modifier = Modifier.height(8.dp))
                            items.forEachIndexed { index, (screen, title) ->
                                val selected = pagerState.currentPage == index
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = {
                                        coroutineScope.launch {
                                            pagerState.animateScrollToPage(index)
                                        }
                                    },
                                    icon = { Icon(screen.icon, contentDescription = title) },
                                    label = {
                                        Text(
                                            text = title,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    },
                                    alwaysShowLabel = true,
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                                        selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        indicatorColor = MaterialTheme.colorScheme.primary,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                                    ),
                                    modifier = Modifier.testTag("nav_${screen.route}")
                                )
                            }
                        }
                    }

                    pagerContent(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .windowInsetsPadding(
                                WindowInsets.safeDrawing.only(
                                    WindowInsetsSides.Vertical + WindowInsetsSides.End
                                )
                            )
                    )
                }
            }
        } else {
            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                ),
                bottomBar = {
                    Surface(
                        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                        color = MaterialTheme.colorScheme.surfaceColorAtElevation(3.dp),
                        tonalElevation = 3.dp,
                        shadowElevation = 8.dp,
                        border = BorderStroke(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                        )
                    ) {
                        NavigationBar(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            containerColor = Color.Transparent,
                            tonalElevation = 0.dp,
                            windowInsets = NavigationBarDefaults.windowInsets
                        ) {
                            items.forEachIndexed { index, (screen, title) ->
                                val selected = pagerState.currentPage == index
                                NavigationBarItem(
                                    icon = { Icon(screen.icon, contentDescription = title) },
                                    label = {
                                        Text(
                                            text = title,
                                            fontSize = if (isCompactWidth) 10.sp else 11.sp,
                                            letterSpacing = if (isCompactWidth) (-0.2).sp else 0.sp,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    },
                                    selected = selected,
                                    onClick = {
                                        coroutineScope.launch {
                                            pagerState.animateScrollToPage(index)
                                        }
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                                        selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        indicatorColor = MaterialTheme.colorScheme.primary,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                                    ),
                                    modifier = Modifier.testTag("nav_${screen.route}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                pagerContent(
                    Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                )
            }
        }
    }
}

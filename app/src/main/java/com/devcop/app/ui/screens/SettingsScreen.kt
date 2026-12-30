package com.devcop.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.devcop.app.data.InstalledAppsProvider
import com.devcop.app.data.VpnSettings
import com.devcop.app.masque.AetherEndpoint
import com.devcop.app.masque.IpScan
import com.devcop.app.masque.MasqueTlsConfig
import com.devcop.app.masque.Nat64Config
import com.devcop.app.masque.ScanMode
import com.devcop.app.masque.SplitTunnelConfig
import com.devcop.app.ui.dialogs.SplitTunnelAppsDialog
import com.devcop.app.ui.theme.formatLocalized
import com.devcop.app.ui.theme.getStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TRANSPORT_H2 = "HTTP/2 MASQUE"
private const val TRANSPORT_H3 = "HTTP/3 MASQUE"
private const val TRANSPORT_AUTO = "HTTP/3 & HTTP/2"

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: VpnSettings,
    isVpnActive: Boolean = false,
    onReconnectVpn: () -> Unit = {},
    onUpdateSettings: (VpnSettings) -> Unit
) {
    val strings = getStrings(settings.language)
    var themeMode by remember(settings.themeMode) { mutableStateOf(settings.themeMode) }
    var accentColor by remember(settings.accentColor) { mutableStateOf(settings.accentColor) }
    var language by remember(settings.language) { mutableStateOf(settings.language) }
    var sniInput by remember { mutableStateOf(settings.masqueSni) }
    var sniError by remember { mutableStateOf(false) }

    LaunchedEffect(settings.masqueSni) {
        if (!sniError && sniInput != settings.masqueSni) {
            sniInput = settings.masqueSni
        }
    }

    var appearanceExpanded by remember { mutableStateOf(true) }
    var scannerConfigExpanded by remember { mutableStateOf(false) }
    var networkConfigExpanded by remember { mutableStateOf(false) }
    var splitTunnelExpanded by remember { mutableStateOf(false) }
    var showSplitAppsDialog by remember { mutableStateOf(false) }
    var splitSettingsDirtyWhileActive by remember { mutableStateOf(false) }
    var networkSettingsDirtyWhileActive by remember { mutableStateOf(false) }
    var mtuInput by remember { mutableStateOf(settings.mtu.toString()) }
    var mtuError by remember { mutableStateOf(false) }
    var nat64Input by remember { mutableStateOf(settings.nat64Prefix) }
    var nat64Error by remember { mutableStateOf(false) }

    LaunchedEffect(settings.mtu) {
        if (!mtuError && mtuInput != settings.mtu.toString()) {
            mtuInput = settings.mtu.toString()
        }
    }

    LaunchedEffect(settings.nat64Prefix) {
        if (!nat64Error && nat64Input != settings.nat64Prefix) {
            nat64Input = settings.nat64Prefix
        }
    }

    LaunchedEffect(isVpnActive) {
        if (!isVpnActive) {
            splitSettingsDirtyWhileActive = false
            networkSettingsDirtyWhileActive = false
        }
    }

    val preferredPeer = AetherEndpoint.of(settings.scanAddress, settings.scanPort)?.toString()
    val preferredPeerInvalid = settings.scanAddress.isNotBlank() && preferredPeer == null

    val colorOptions = listOf(
        "Indigo" to Color(0xFF6366F1),
        "Emerald" to Color(0xFF10B981),
        "Crimson" to Color(0xFFEF4444),
        "Amber" to Color(0xFFF59E0B),
        "Blue" to Color(0xFF3B82F6)
    )

    val modeOptions = listOf(
        ScanMode.BALANCED to "Balanced",
        ScanMode.TURBO to "Turbo",
        ScanMode.VERIFIED to "Verified",
        ScanMode.THOROUGH to "Thorough",
        ScanMode.IRONCLAD to "Ironclad"
    )
    val ipOptions = listOf(
        IpScan.V4 to "IPv4",
        IpScan.V6 to "IPv6",
        IpScan.BOTH to "IPv4 + IPv6"
    )
    val transportOptions = listOf(
        TRANSPORT_H2 to strings.scanTransportH2,
        TRANSPORT_H3 to strings.scanTransportH3,
        TRANSPORT_AUTO to strings.scanTransportAuto
    )

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExtraNarrow = maxWidth < 340.dp
        val isCompactWidth = maxWidth < 360.dp
        val horizontalPadding = when {
            maxWidth >= 600.dp -> ((maxWidth - 680.dp) / 2).coerceAtLeast(24.dp)
            isCompactWidth -> 14.dp
            else -> 18.dp
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Unified Page Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primary,
                        shadowElevation = 4.dp,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.2f)),
                        modifier = Modifier.size(42.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = strings.settings,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = strings.settingsSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // 1. Collapsible Section: Appearance & Language
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { appearanceExpanded = !appearanceExpanded }
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.Palette,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = strings.appearanceTitle,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "$themeMode • $accentColor • ${if (language == "Persian") "فارسی" else "English"}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(8.dp))

                            IconButton(onClick = { appearanceExpanded = !appearanceExpanded }) {
                                Icon(
                                    imageVector = if (appearanceExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = "Toggle Appearance"
                                )
                            }
                        }

                        AnimatedVisibility(
                            visible = appearanceExpanded,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .padding(bottom = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                                // Theme Mode
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = strings.themeMode,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        listOf("System Default", "Dark", "Light").forEach { mode ->
                                            FilterChip(
                                                selected = themeMode == mode,
                                                onClick = {
                                                    themeMode = mode
                                                    onUpdateSettings(settings.copy(themeMode = mode))
                                                },
                                                label = { Text(mode) },
                                                modifier = Modifier.testTag("chip_theme_$mode")
                                            )
                                        }
                                    }
                                }

                                // App Color Swatches
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = strings.appColor,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        colorOptions.forEach { (name, color) ->
                                            val isSelected = accentColor == name
                                            Box(
                                                modifier = Modifier
                                                    .size(48.dp)
                                                    .clip(CircleShape)
                                                    .clickable {
                                                        accentColor = name
                                                        onUpdateSettings(settings.copy(accentColor = name))
                                                    }
                                                    .testTag("color_swatch_$name"),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(38.dp)
                                                        .clip(CircleShape)
                                                        .background(color)
                                                        .then(
                                                            if (isSelected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                                            else Modifier
                                                        ),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    if (isSelected) {
                                                        Icon(
                                                            Icons.Default.Check,
                                                            contentDescription = "Selected",
                                                            tint = Color.White,
                                                            modifier = Modifier.size(18.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                // Language
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = strings.language,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        listOf("English", "Persian").forEach { lang ->
                                            FilterChip(
                                                selected = language == lang,
                                                onClick = {
                                                    language = lang
                                                    onUpdateSettings(settings.copy(language = lang))
                                                },
                                                label = { Text(if (lang == "Persian") "فارسی" else "English") },
                                                modifier = Modifier.testTag("chip_lang_$lang")
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 2. Section: Scanner Configuration
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { scannerConfigExpanded = !scannerConfigExpanded }
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.Radar,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = strings.scanConfigTitle,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${ScanMode.parse(settings.scanMode).type.replaceFirstChar { it.uppercase() }} • ${if (IpScan.parse(settings.scanIpVersion) == IpScan.BOTH) "Dual" else settings.scanIpVersion.uppercase()} • ${settings.scanTransport.substringBefore(" ")}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(8.dp))

                            IconButton(onClick = { scannerConfigExpanded = !scannerConfigExpanded }) {
                                Icon(
                                    imageVector = if (scannerConfigExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = "Toggle Scanner Configuration"
                                )
                            }
                        }

                        AnimatedVisibility(
                            visible = scannerConfigExpanded,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .padding(bottom = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                                // Scan Mode
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = strings.scanModeLabel,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        val activeMode = ScanMode.parse(settings.scanMode)
                                        modeOptions.forEach { (mode, label) ->
                                            FilterChip(
                                                selected = activeMode == mode,
                                                onClick = { onUpdateSettings(settings.copy(scanMode = mode.type)) },
                                                label = { Text(label) },
                                                modifier = Modifier.testTag("settings_chip_mode_${mode.type}")
                                            )
                                        }
                                    }
                                }

                                // IP Version
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = strings.scanIpVersionLabel,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        val activeIp = IpScan.parse(settings.scanIpVersion)
                                        ipOptions.forEach { (ipOpt, label) ->
                                            FilterChip(
                                                selected = activeIp == ipOpt,
                                                onClick = { onUpdateSettings(settings.copy(scanIpVersion = ipOpt.type)) },
                                                label = { Text(label) },
                                                modifier = Modifier.testTag("settings_chip_ip_${ipOpt.type}")
                                            )
                                        }
                                    }
                                }

                                // Transport Protocol
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = strings.scanTransportLabel,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        transportOptions.forEach { (transport, label) ->
                                            FilterChip(
                                                selected = settings.scanTransport == transport,
                                                onClick = { onUpdateSettings(settings.copy(scanTransport = transport)) },
                                                label = { Text(label) },
                                                modifier = Modifier.testTag("settings_chip_transport_${transport}")
                                            )
                                        }
                                    }
                                }

                                // Target Peer & Port
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = strings.scanTargetTitle,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    if (isExtraNarrow) {
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedTextField(
                                                value = settings.scanAddress,
                                                onValueChange = { address -> onUpdateSettings(settings.copy(scanAddress = address)) },
                                                singleLine = true,
                                                isError = preferredPeerInvalid,
                                                label = { Text(strings.scanAddressLabel) },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag("scanner_address")
                                            )
                                            OutlinedTextField(
                                                value = settings.scanPort,
                                                onValueChange = { raw ->
                                                    val digits = raw.filter(Char::isDigit).take(5)
                                                    onUpdateSettings(settings.copy(scanPort = digits))
                                                },
                                                singleLine = true,
                                                isError = preferredPeerInvalid,
                                                keyboardOptions = KeyboardOptions(
                                                    keyboardType = KeyboardType.Number,
                                                    imeAction = ImeAction.Done
                                                ),
                                                label = { Text(strings.scanPortLabel) },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag("scanner_port")
                                            )
                                        }
                                    } else {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalAlignment = Alignment.Top
                                        ) {
                                            OutlinedTextField(
                                                value = settings.scanAddress,
                                                onValueChange = { address -> onUpdateSettings(settings.copy(scanAddress = address)) },
                                                singleLine = true,
                                                isError = preferredPeerInvalid,
                                                label = { Text(strings.scanAddressLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .testTag("scanner_address")
                                            )
                                            OutlinedTextField(
                                                value = settings.scanPort,
                                                onValueChange = { raw ->
                                                    val digits = raw.filter(Char::isDigit).take(5)
                                                    onUpdateSettings(settings.copy(scanPort = digits))
                                                },
                                                singleLine = true,
                                                isError = preferredPeerInvalid,
                                                keyboardOptions = KeyboardOptions(
                                                    keyboardType = KeyboardType.Number,
                                                    imeAction = ImeAction.Done
                                                ),
                                                label = { Text(strings.scanPortLabel, maxLines = 1) },
                                                modifier = Modifier
                                                    .weight(0.38f)
                                                    .testTag("scanner_port")
                                            )
                                        }
                                    }
                                    Text(
                                        text = if (preferredPeerInvalid) strings.scanPeerInvalid else strings.scanPeerHint,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (preferredPeerInvalid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                // MASQUE SNI
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedTextField(
                                        value = sniInput,
                                        onValueChange = { next ->
                                            sniInput = next
                                            if (next.isEmpty()) {
                                                sniError = false
                                                onUpdateSettings(settings.copy(masqueSni = ""))
                                            } else {
                                                val validated = MasqueTlsConfig.masqueSniOf(next)
                                                if (next.isNotBlank() && validated.isSuccess) {
                                                    sniError = false
                                                    onUpdateSettings(settings.copy(masqueSni = validated.getOrThrow()))
                                                } else {
                                                    sniError = true
                                                }
                                            }
                                        },
                                        label = { Text(strings.masqueSniLabel) },
                                        singleLine = true,
                                        isError = sniError,
                                        keyboardOptions = KeyboardOptions(
                                            keyboardType = KeyboardType.Uri,
                                            imeAction = ImeAction.Done,
                                            autoCorrectEnabled = false
                                        ),
                                        supportingText = if (sniError) {
                                            { Text(strings.masqueSniInvalid) }
                                        } else null,
                                        trailingIcon = {
                                            if (sniInput.isNotEmpty()) {
                                                IconButton(
                                                    onClick = {
                                                        sniInput = ""
                                                        sniError = false
                                                        onUpdateSettings(settings.copy(masqueSni = ""))
                                                    },
                                                    modifier = Modifier.testTag("btn_clear_masque_sni")
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.Clear,
                                                        contentDescription = "Clear MASQUE SNI"
                                                    )
                                                }
                                            }
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("input_masque_sni")
                                    )
                                }

                                // Zero Trust Pools Switch
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 12.dp)
                                    ) {
                                        Text(
                                            text = strings.zeroTrustScanLabel,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = strings.zeroTrustScanHint,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = settings.zeroTrustScan,
                                        onCheckedChange = { checked ->
                                            onUpdateSettings(settings.copy(zeroTrustScan = checked))
                                        },
                                        modifier = Modifier.testTag("switch_zero_trust_scan")
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3. Section: Tunnel & Network (MTU & IPv6)
            item {
                val mtuPresets = listOf(1280, 1360, 1420, 1500)
                val ipv6Summary = if (settings.enableIPv6) "IPv6 On" else "IPv4 Only"
                val nat64Summary = if (settings.nat64Enabled) " • NAT64" else ""
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { networkConfigExpanded = !networkConfigExpanded }
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.Tune,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = strings.networkConfigTitle,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "MTU ${settings.mtu} • $ipv6Summary$nat64Summary",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(8.dp))

                            IconButton(onClick = { networkConfigExpanded = !networkConfigExpanded }) {
                                Icon(
                                    imageVector = if (networkConfigExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = "Toggle Tunnel & Network"
                                )
                            }
                        }

                        AnimatedVisibility(
                            visible = networkConfigExpanded,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .padding(bottom = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                                // MTU Size
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = strings.mtuLabel,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        mtuPresets.forEach { preset ->
                                            FilterChip(
                                                selected = !mtuError && settings.mtu == preset,
                                                onClick = {
                                                    mtuInput = preset.toString()
                                                    mtuError = false
                                                    if (isVpnActive && settings.mtu != preset) {
                                                        networkSettingsDirtyWhileActive = true
                                                    }
                                                    onUpdateSettings(settings.copy(mtu = preset))
                                                },
                                                label = { Text(preset.toString()) },
                                                modifier = Modifier.testTag("settings_chip_mtu_$preset")
                                            )
                                        }
                                    }
                                    OutlinedTextField(
                                        value = mtuInput,
                                        onValueChange = { raw ->
                                            val digits = raw.filter(Char::isDigit).take(4)
                                            mtuInput = digits
                                            val parsed = digits.toIntOrNull()
                                            if (parsed != null && parsed in 1280..1500) {
                                                mtuError = false
                                                if (isVpnActive && settings.mtu != parsed) {
                                                    networkSettingsDirtyWhileActive = true
                                                }
                                                onUpdateSettings(settings.copy(mtu = parsed))
                                            } else {
                                                mtuError = true
                                            }
                                        },
                                        singleLine = true,
                                        isError = mtuError,
                                        label = { Text(strings.mtuLabel) },
                                        keyboardOptions = KeyboardOptions(
                                            keyboardType = KeyboardType.Number,
                                            imeAction = ImeAction.Done
                                        ),
                                        supportingText = {
                                            Text(if (mtuError) strings.mtuInvalid else strings.mtuHint)
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("input_mtu")
                                    )
                                }

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))

                                // IPv6 Routing Toggle
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 12.dp)
                                    ) {
                                        Text(
                                            text = strings.ipv6RoutingLabel,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = strings.ipv6RoutingHint,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = settings.enableIPv6,
                                        onCheckedChange = { checked ->
                                            if (isVpnActive && settings.enableIPv6 != checked) {
                                                networkSettingsDirtyWhileActive = true
                                            }
                                            onUpdateSettings(settings.copy(enableIPv6 = checked))
                                        },
                                        modifier = Modifier.testTag("switch_enable_ipv6")
                                    )
                                }

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))

                                // NAT64 for MASQUE
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(end = 12.dp)
                                        ) {
                                            Text(
                                                text = strings.nat64Title,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = strings.nat64Hint,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Switch(
                                            checked = settings.nat64Enabled,
                                            onCheckedChange = { checked ->
                                                if (isVpnActive && settings.nat64Enabled != checked) {
                                                    networkSettingsDirtyWhileActive = true
                                                }
                                                val safePrefix = Nat64Config.normalizePrefix(settings.nat64Prefix)
                                                    ?: Nat64Config.WELL_KNOWN_PREFIX
                                                onUpdateSettings(
                                                    settings.copy(
                                                        nat64Enabled = checked,
                                                        nat64Prefix = safePrefix
                                                    )
                                                )
                                            },
                                            modifier = Modifier.testTag("switch_nat64_enabled")
                                        )
                                    }

                                    AnimatedVisibility(
                                        visible = settings.nat64Enabled,
                                        enter = expandVertically() + fadeIn(),
                                        exit = shrinkVertically() + fadeOut()
                                    ) {
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            FlowRow(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Nat64Config.PRESET_PREFIXES.forEach { preset ->
                                                    FilterChip(
                                                        selected = !nat64Error && settings.nat64Prefix == preset,
                                                        onClick = {
                                                            nat64Input = preset
                                                            nat64Error = false
                                                            if (isVpnActive && settings.nat64Prefix != preset) {
                                                                networkSettingsDirtyWhileActive = true
                                                            }
                                                            onUpdateSettings(settings.copy(nat64Prefix = preset))
                                                        },
                                                        label = { Text(preset, maxLines = 1, softWrap = false) },
                                                        modifier = Modifier.testTag("settings_chip_nat64_$preset")
                                                    )
                                                }
                                            }

                                            val previewTarget = Nat64Config.previewSynthesis(nat64Input)
                                            OutlinedTextField(
                                                value = nat64Input,
                                                onValueChange = { raw ->
                                                    nat64Input = raw
                                                    val normalized = Nat64Config.normalizePrefix(raw)
                                                    if (normalized != null) {
                                                        nat64Error = false
                                                        if (isVpnActive && settings.nat64Prefix != normalized) {
                                                            networkSettingsDirtyWhileActive = true
                                                        }
                                                        onUpdateSettings(settings.copy(nat64Prefix = normalized))
                                                    } else {
                                                        nat64Error = true
                                                    }
                                                },
                                                singleLine = true,
                                                isError = nat64Error,
                                                label = { Text(strings.nat64PrefixLabel) },
                                                keyboardOptions = KeyboardOptions(
                                                    keyboardType = KeyboardType.Ascii,
                                                    imeAction = ImeAction.Done,
                                                    autoCorrectEnabled = false
                                                ),
                                                supportingText = {
                                                    if (nat64Error || previewTarget == null) {
                                                        Text(strings.nat64PrefixInvalid)
                                                    } else {
                                                        Text(
                                                            formatLocalized(
                                                                settings.language,
                                                                strings.nat64PreviewFormat,
                                                                Nat64Config.PREVIEW_IPV4,
                                                                previewTarget
                                                            )
                                                        )
                                                    }
                                                },
                                                trailingIcon = {
                                                    if (nat64Input != Nat64Config.WELL_KNOWN_PREFIX) {
                                                        IconButton(
                                                            onClick = {
                                                                nat64Input = Nat64Config.WELL_KNOWN_PREFIX
                                                                nat64Error = false
                                                                if (isVpnActive && settings.nat64Prefix != Nat64Config.WELL_KNOWN_PREFIX) {
                                                                    networkSettingsDirtyWhileActive = true
                                                                }
                                                                onUpdateSettings(settings.copy(nat64Prefix = Nat64Config.WELL_KNOWN_PREFIX))
                                                            },
                                                            modifier = Modifier.testTag("btn_reset_nat64_prefix")
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Default.Clear,
                                                                contentDescription = strings.resetDefault
                                                            )
                                                        }
                                                    }
                                                },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag("input_nat64_prefix")
                                            )
                                        }
                                    }
                                }

                                if (isVpnActive && networkSettingsDirtyWhileActive) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Info,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(
                                                    text = strings.networkReconnectNotice,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(8.dp))
                                            TextButton(
                                                onClick = {
                                                    networkSettingsDirtyWhileActive = false
                                                    onReconnectVpn()
                                                },
                                                modifier = Modifier.testTag("btn_reconnect_network")
                                            ) {
                                                Text(
                                                    text = strings.splitTunnelReconnectButton,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 4. Section: Split Tunneling
            item {
                val activeMode = SplitTunnelConfig.normalizeMode(settings.splitTunnelMode)
                val appCount = settings.splitTunnelApps.size
                val summaryText = if (!settings.splitTunnelEnabled) {
                    strings.splitTunnelDisabledSummary
                } else {
                    val modeName = if (activeMode == SplitTunnelConfig.MODE_ONLY) {
                        strings.splitTunnelOnlyLabel
                    } else {
                        strings.splitTunnelBypassLabel
                    }
                    "$modeName • ${formatLocalized(settings.language, strings.splitTunnelSelectedCountFormat, appCount)}"
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { splitTunnelExpanded = !splitTunnelExpanded }
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.CallSplit,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = strings.splitTunnelTitle,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = summaryText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(8.dp))

                            IconButton(onClick = { splitTunnelExpanded = !splitTunnelExpanded }) {
                                Icon(
                                    imageVector = if (splitTunnelExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = "Toggle Split Tunneling"
                                )
                            }
                        }

                        AnimatedVisibility(
                            visible = splitTunnelExpanded,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .padding(bottom = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                                // Enable Switch
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 12.dp)
                                    ) {
                                        Text(
                                            text = strings.splitTunnelEnableLabel,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = strings.splitTunnelEnableHint,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = settings.splitTunnelEnabled,
                                        onCheckedChange = { checked ->
                                            if (isVpnActive) splitSettingsDirtyWhileActive = true
                                            onUpdateSettings(settings.copy(splitTunnelEnabled = checked))
                                        },
                                        modifier = Modifier.testTag("switch_split_tunnel")
                                    )
                                }

                                // Routing Mode
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = strings.splitTunnelModeLabel,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        FilterChip(
                                            selected = activeMode == SplitTunnelConfig.MODE_BYPASS,
                                            onClick = {
                                                if (isVpnActive && activeMode != SplitTunnelConfig.MODE_BYPASS) {
                                                    splitSettingsDirtyWhileActive = true
                                                }
                                                onUpdateSettings(settings.copy(splitTunnelMode = SplitTunnelConfig.MODE_BYPASS))
                                            },
                                            label = { Text(strings.splitTunnelBypassLabel) },
                                            modifier = Modifier.testTag("chip_split_mode_bypass")
                                        )
                                        FilterChip(
                                            selected = activeMode == SplitTunnelConfig.MODE_ONLY,
                                            onClick = {
                                                if (isVpnActive && activeMode != SplitTunnelConfig.MODE_ONLY) {
                                                    splitSettingsDirtyWhileActive = true
                                                }
                                                onUpdateSettings(settings.copy(splitTunnelMode = SplitTunnelConfig.MODE_ONLY))
                                            },
                                            label = { Text(strings.splitTunnelOnlyLabel) },
                                            modifier = Modifier.testTag("chip_split_mode_only")
                                        )
                                    }
                                    Text(
                                        text = if (activeMode == SplitTunnelConfig.MODE_ONLY) {
                                            strings.splitTunnelOnlyHint
                                        } else {
                                            strings.splitTunnelBypassHint
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                // App Picker Trigger + Selected Summary
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        FilledTonalButton(
                                            onClick = { showSplitAppsDialog = true },
                                            modifier = Modifier
                                                .align(Alignment.CenterVertically)
                                                .testTag("btn_choose_split_apps")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Apps,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(strings.splitTunnelChooseApps)
                                        }

                                        if (appCount > 0) {
                                            TextButton(
                                                onClick = {
                                                    if (isVpnActive) splitSettingsDirtyWhileActive = true
                                                    onUpdateSettings(settings.copy(splitTunnelApps = emptySet()))
                                                },
                                                modifier = Modifier
                                                    .align(Alignment.CenterVertically)
                                                    .testTag("btn_clear_split_apps")
                                            ) {
                                                Text(strings.splitTunnelClearAll)
                                            }
                                        }
                                    }

                                    if (appCount == 0) {
                                        Text(
                                            text = strings.splitTunnelEmptyAppsHint,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        Text(
                                            text = formatLocalized(settings.language, strings.splitTunnelSelectedCountFormat, appCount),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        FlowRow(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .defaultMinSize(minHeight = 48.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .clickable { showSplitAppsDialog = true }
                                                .padding(vertical = 4.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            val sortedPkgs = settings.splitTunnelApps.sorted()
                                            val maxPreviewIcons = 8
                                            sortedPkgs.take(maxPreviewIcons).forEach { pkg ->
                                                SplitTunnelAppIconBadge(packageName = pkg)
                                            }
                                            if (sortedPkgs.size > maxPreviewIcons) {
                                                Surface(
                                                    shape = RoundedCornerShape(10.dp),
                                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                                    modifier = Modifier.height(36.dp)
                                                ) {
                                                    Box(
                                                        contentAlignment = Alignment.Center,
                                                        modifier = Modifier.padding(horizontal = 10.dp)
                                                    ) {
                                                        Text(
                                                            text = "+${sortedPkgs.size - maxPreviewIcons}",
                                                            style = MaterialTheme.typography.labelMedium,
                                                            fontWeight = FontWeight.Bold,
                                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                            maxLines = 1,
                                                            softWrap = false
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                // Active VPN Reconnect Banner
                                if (isVpnActive && splitSettingsDirtyWhileActive) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Info,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(
                                                    text = strings.splitTunnelReconnectNotice,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(8.dp))
                                            TextButton(
                                                onClick = {
                                                    splitSettingsDirtyWhileActive = false
                                                    onReconnectVpn()
                                                },
                                                modifier = Modifier.testTag("btn_reconnect_split_tunnel")
                                            ) {
                                                Text(
                                                    text = strings.splitTunnelReconnectButton,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSplitAppsDialog) {
        SplitTunnelAppsDialog(
            initialSelectedPackages = settings.splitTunnelApps,
            splitMode = settings.splitTunnelMode,
            strings = strings,
            language = settings.language,
            onDismiss = { showSplitAppsDialog = false },
            onSave = { updatedPackages ->
                if (isVpnActive && updatedPackages != settings.splitTunnelApps) {
                    splitSettingsDirtyWhileActive = true
                }
                val autoEnable = updatedPackages.isNotEmpty() || settings.splitTunnelEnabled
                onUpdateSettings(
                    settings.copy(
                        splitTunnelApps = updatedPackages,
                        splitTunnelEnabled = autoEnable
                    )
                )
                showSplitAppsDialog = false
            }
        )
    }
}

@Composable
private fun SplitTunnelAppIconBadge(packageName: String) {
    val context = LocalContext.current
    val appVisual by produceState<Pair<ImageBitmap?, String>>(
        initialValue = null to packageName,
        key1 = packageName
    ) {
        value = withContext(Dispatchers.IO) {
            val bitmap = runCatching {
                InstalledAppsProvider.loadAppIcon(context, packageName)
                    ?.toBitmap(width = 96, height = 96)
                    ?.asImageBitmap()
            }.getOrNull()
            val label = runCatching {
                val pm = context.packageManager
                @Suppress("DEPRECATION")
                val info = pm.getApplicationInfo(packageName, 0)
                pm.getApplicationLabel(info).toString().trim().takeIf { it.isNotEmpty() }
            }.getOrNull() ?: packageName
            bitmap to label
        }
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier
            .size(36.dp)
            .testTag("split_app_icon_$packageName")
    ) {
        Box(contentAlignment = Alignment.Center) {
            val (bitmap, label) = appVisual
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = label,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(4.dp)
                        .clip(RoundedCornerShape(7.dp))
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Android,
                    contentDescription = label,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

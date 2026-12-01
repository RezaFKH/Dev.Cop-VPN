package com.devcop.app.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.vector.ImageVector

sealed class VpnScreen(val route: String, val title: String, val icon: ImageVector) {
    object Home : VpnScreen("home", "Home", Icons.Default.Home)
    object Generator : VpnScreen("generator", "Key Gen", Icons.Default.VpnKey)
    object Scanner : VpnScreen("scanner", "Endpoints", Icons.Default.NetworkCheck)
    object Settings : VpnScreen("settings", "Settings", Icons.Default.Settings)
    object About : VpnScreen("about", "About", Icons.Default.Info)
}

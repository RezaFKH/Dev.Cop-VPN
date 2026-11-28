package app.devcop.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.activity.compose.BackHandler
import app.devcop.app.data.Prefs
import app.devcop.app.ui.AboutScreen
import app.devcop.app.ui.DevCopTheme
import app.devcop.app.ui.EndpointsScreen
import app.devcop.app.ui.HomeScreen
import app.devcop.app.ui.KeysScreen
import app.devcop.app.ui.LocaleHelper
import app.devcop.app.ui.SettingsScreen
import kotlinx.coroutines.launch

private enum class AppScreen { Home, Keys, Endpoints, Settings, About }

class MainActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase, Prefs.get(newBase).language))
    }

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* Android 13+: denial just hides the VPN notification */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            DevCopTheme {
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        // Includes status/navigation bars and display cutouts, including notches.
                        .windowInsetsPadding(WindowInsets.safeDrawing),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    AppRoot()
                }
            }
        }
    }
}

@Composable
private fun AppRoot() {
    var screen by remember { mutableStateOf(AppScreen.Home) }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val openDrawer: () -> Unit = { scope.launch { drawerState.open() } }

    BackHandler(enabled = drawerState.isOpen || screen != AppScreen.Home) {
        if (drawerState.isOpen) scope.launch { drawerState.close() }
        else screen = AppScreen.Home
    }

    val contentLayoutDirection = LocalLayoutDirection.current
    // Keep the navigation rail on the physical right, matching the app bar's hamburger,
    // while restoring the user's language direction inside both the sheet and screen content.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
                CompositionLocalProvider(LocalLayoutDirection provides contentLayoutDirection) {
                    ModalDrawerSheet {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 24.dp),
                        )
                        DrawerItem(AppScreen.Home, screen, R.string.menu_home) { screen = it; scope.launch { drawerState.close() } }
                        DrawerItem(AppScreen.Keys, screen, R.string.menu_keys) { screen = it; scope.launch { drawerState.close() } }
                        DrawerItem(AppScreen.Endpoints, screen, R.string.menu_endpoints) { screen = it; scope.launch { drawerState.close() } }
                        DrawerItem(AppScreen.Settings, screen, R.string.menu_settings) { screen = it; scope.launch { drawerState.close() } }
                        DrawerItem(AppScreen.About, screen, R.string.menu_about) { screen = it; scope.launch { drawerState.close() } }
                    }
                }
            },
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides contentLayoutDirection) {
                when (screen) {
                    AppScreen.Home -> HomeScreen(onMenu = openDrawer)
                    AppScreen.Keys -> KeysScreen(onBack = { screen = AppScreen.Home }, onMenu = openDrawer)
                    AppScreen.Endpoints -> EndpointsScreen(onBack = { screen = AppScreen.Home }, onMenu = openDrawer)
                    AppScreen.Settings -> SettingsScreen(onBack = { screen = AppScreen.Home }, onMenu = openDrawer)
                    AppScreen.About -> AboutScreen(onBack = { screen = AppScreen.Home }, onMenu = openDrawer)
                }
            }
        }
    }
}

@Composable
private fun DrawerItem(
    destination: AppScreen,
    current: AppScreen,
    label: Int,
    onSelect: (AppScreen) -> Unit,
) {
    NavigationDrawerItem(
        label = { Text(stringResource(label)) },
        selected = current == destination,
        onClick = { onSelect(destination) },
        modifier = Modifier.padding(horizontal = 12.dp),
    )
}

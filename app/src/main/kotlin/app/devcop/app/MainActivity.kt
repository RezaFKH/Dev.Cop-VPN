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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.activity.compose.BackHandler
import app.devcop.app.data.Prefs
import app.devcop.app.ui.AboutScreen
import app.devcop.app.ui.DevCopTheme
import app.devcop.app.ui.EndpointsScreen
import app.devcop.app.ui.HomeScreen
import app.devcop.app.ui.LocaleHelper
import app.devcop.app.ui.SettingsScreen

private enum class AppScreen { Home, Settings, About, Endpoints }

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
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    AppRoot()
                }
            }
        }
    }
}

@Composable
private fun AppRoot() {
    var screen by remember { mutableStateOf(AppScreen.Home) }
    BackHandler(enabled = screen != AppScreen.Home) { screen = AppScreen.Home }

    when (screen) {
        AppScreen.Home -> HomeScreen(
            onSettings = { screen = AppScreen.Settings },
            onAbout = { screen = AppScreen.About },
            onEndpoints = { screen = AppScreen.Endpoints },
        )
        AppScreen.Settings -> SettingsScreen(onBack = { screen = AppScreen.Home })
        AppScreen.About -> AboutScreen(onBack = { screen = AppScreen.Home })
        AppScreen.Endpoints -> EndpointsScreen(onBack = { screen = AppScreen.Home })
    }
}

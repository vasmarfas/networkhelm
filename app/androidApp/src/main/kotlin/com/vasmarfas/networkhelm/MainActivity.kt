package com.vasmarfas.networkhelm

import android.Manifest
import android.app.UiModeManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.view.WindowCompat
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.app.androidServices
import com.vasmarfas.networkhelm.app.localNetworkAllowed
import com.vasmarfas.networkhelm.transport.MemoryTrustStore
import com.vasmarfas.networkhelm.ui.terminal.AndroidTerminal
import com.vasmarfas.networkhelm.ui.terminal.LocalTerminal
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.dialogs.init

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        FileKit.init(this)
        val services = androidServices(applicationContext)
        setContent {
            val scope = rememberCoroutineScope()
            val shell = remember { Shell(services, scope) }
            // the process outlives the activity, so the sessions end here: a router in Safe Mode rolls its changes back
            DisposableEffect(shell) { onDispose { shell.routers.toList().forEach(shell::disconnect) } }
            val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
            LaunchedEffect(Unit) { if (!localNetworkAllowed(this@MainActivity)) ask.launch(Manifest.permission.ACCESS_LOCAL_NETWORK) }
            BackHandler(enabled = shell.canGoBack) { shell.back() }
            val configuration = LocalConfiguration.current
            val night = configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            val dark = shell.settings.theme.isDark(shell.settings.current.dark, night)
            // Android 12 and later draw the splash before the app runs, in the night mode they keep for it: the one of the system while
            // the theme follows it, otherwise the one of the workspace the app draws
            if (shell.settings.loaded && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val follows = shell.settings.current.dark == null && shell.settings.theme.followsSystem
                val mode = when {
                    follows -> UiModeManager.MODE_NIGHT_AUTO
                    shell.settings.theme.palette(dark).workspace.luminance() < 0.5f -> UiModeManager.MODE_NIGHT_YES
                    else -> UiModeManager.MODE_NIGHT_NO
                }
                LaunchedEffect(mode) { getSystemService(UiModeManager::class.java)?.setApplicationNightMode(mode) }
            }
            val touch = LocalViewConfiguration.current
            // on a Quest the ray of a controller drifts up to 22 dp while the trigger is held, and a press lasts up to 420 ms
            val pointer = remember(touch, configuration.touchscreen) {
                if (configuration.touchscreen != Configuration.TOUCHSCREEN_NOTOUCH) touch
                else object : ViewConfiguration by touch {
                    override val touchSlop = touch.touchSlop * 4
                    override val longPressTimeoutMillis = touch.longPressTimeoutMillis * 2
                }
            }
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            CompositionLocalProvider(LocalTerminal provides { channel, modifier -> AndroidTerminal(channel, modifier) }, LocalViewConfiguration provides pointer) {
                App(shell)
            }
        }
    }
}

@Preview
@Composable
fun AppAndroidPreview() {
    App(Services(MemoryStorage(), MemoryTrustStore(), neighbors = null))
}

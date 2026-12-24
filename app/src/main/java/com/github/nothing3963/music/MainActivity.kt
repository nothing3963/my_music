package com.github.nothing3963.music

import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.core.view.WindowCompat
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.github.nothing3963.music.constants.Settings
import com.github.nothing3963.music.playback.MusicService
import com.github.nothing3963.music.playback.StreamResolver
import com.github.nothing3963.music.ui.DEFAULT_SEED_COLOR
import com.github.nothing3963.music.ui.MainScreen
import com.github.nothing3963.music.ui.dominantColorOf
import com.github.nothing3963.music.ui.tonalSchemeFromSeed
import com.github.nothing3963.music.utils.AppLocale
import com.github.nothing3963.music.utils.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.util.Locale

class MainActivity : ComponentActivity() {
    /**
     * Applies the persisted language to the base context so popup/dialog
     * windows (dropdown menus, bottom sheets) inherit it too - a pure
     * Compose-level LocalContext override does not reach them.
     */
    override fun attachBaseContext(newBase: Context) {
        val stored = try {
            Prefs.read(newBase, Settings.Language, "").uppercase()
        } catch (e: Exception) {
            ""
        }
        val effective = AppLocale.from(stored, newBase.resources.configuration.locales[0])
        val cfg = Configuration(newBase.resources.configuration).apply { setLocale(effective) }
        super.attachBaseContext(newBase.createConfigurationContext(cfg))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Edge-to-edge so the layout reaches the display cutout / waterdrop
        // area; the Compose shell insets its interactive content via
        // WindowInsets.safeDrawing (see MainScreen). System bars follow
        // the current dark/light theme.
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        enableEdgeToEdge(
            statusBarStyle = if (night == Configuration.UI_MODE_NIGHT_YES) {
                SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
            },
            navigationBarStyle = if (night == Configuration.UI_MODE_NIGHT_YES) {
                SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
            }
        )
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = night != Configuration.UI_MODE_NIGHT_YES
            isAppearanceLightNavigationBars = night != Configuration.UI_MODE_NIGHT_YES
        }
        // Reconcile launcher icon alias with the persisted selection.
        Thread {
            val pref = runBlocking(Dispatchers.IO) { Prefs.readAsync(this@MainActivity, Settings.AppIcon, "DEFAULT") }
            applyAppIconAlias(this@MainActivity, pref)
        }.start()
        setContent {
            val ctx = LocalContext.current
            val dynamic by Prefs.flow(ctx, Settings.DynamicTheme, true).collectAsState(initial = true)
            val darkMode by Prefs.flow(ctx, Settings.DarkMode, "AUTO").collectAsState(initial = "AUTO")
            val pureBlack by Prefs.flow(ctx, Settings.PureBlack, false).collectAsState(initial = false)
            val disableScreenshot by Prefs.flow(ctx, Settings.DisableScreenshot, false).collectAsState(initial = false)
            val screenOrientation by Prefs.flow(ctx, Settings.ScreenOrientation, "SYSTEM").collectAsState(initial = "SYSTEM")
            LaunchedEffect(screenOrientation) {
                requestedOrientation = when (screenOrientation.uppercase()) {
                    "PORTRAIT" -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    "LANDSCAPE" -> ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
                    else -> ActivityInfo.SCREEN_ORIENTATION_FULL_USER
                }
            }
            LaunchedEffect(disableScreenshot) {
                if (disableScreenshot) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }
            val systemDark = isSystemInDarkTheme()
            val dark = when (darkMode.uppercase()) {
                "ON" -> true
                "OFF" -> false
                else -> systemDark
            }
            // Dynamic theme: while enabled, the playing
            // song's artwork dominant color seeds the whole tonal scheme.
            val artworkUri by StreamResolver.nowArtworkUri.collectAsState()
            var seed by remember { mutableStateOf(DEFAULT_SEED_COLOR) }
            LaunchedEffect(dynamic, artworkUri) {
                seed = if (dynamic && !artworkUri.isNullOrBlank()) {
                    dominantColorOf(ctx, artworkUri!!) ?: DEFAULT_SEED_COLOR
                } else {
                    DEFAULT_SEED_COLOR
                }
            }
            val scheme = remember(seed, dark) { tonalSchemeFromSeed(seed, dark) }
            // Unset language follows the system locale (zh -> Chinese, otherwise English).
            val language by Prefs.flow(ctx, Settings.Language, "").collectAsState(initial = null as String?)
            // Recreate when the persisted language changes so attachBaseContext
            // (and popup windows) pick it up; null = first DataStore emission pending.
            LaunchedEffect(language) {
                val lang = language ?: return@LaunchedEffect
                val wanted = if (lang.isNullOrBlank()) Locale.getDefault() else AppLocale.from(lang, Locale.getDefault())
                if (AppLocale.codeOf(resources.configuration.locales[0]) != AppLocale.codeOf(wanted)) recreate()
            }
            val baseConfig = LocalConfiguration.current
            val localizedContext = remember(language) {
                val effective = AppLocale.from(language ?: "", baseConfig.locales[0])
                val cfg = Configuration(baseConfig).apply { setLocale(effective) }
                ctx.createConfigurationContext(cfg)
            }
            val finalScheme = if (pureBlack && dark) {
                scheme.copy(background = Color.Black, surface = Color.Black)
            } else scheme
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedContext.resources.configuration,
                // Activity-compose no longer provides this itself; without it
                // rememberLauncherForActivityResult (e.g. permission requests)
                // crashes because the localized context hides the activity.
                LocalActivityResultRegistryOwner provides this@MainActivity
            ) {
                MaterialTheme(colorScheme = finalScheme) {
                    MainScreen()
                }
            }
        }
    }
}

private val APP_ICON_ALIASES = mapOf(
    "DEFAULT" to "DefaultIconActivity",
    "WHITE" to "WhiteIconActivity",
    "TEAL" to "TealIconActivity",
    "PURPLE" to "PurpleIconActivity",
    "BLUE" to "BlueIconActivity",
    "CREAM" to "CreamIconActivity"
)

/** Enable exactly one launcher icon alias, disabling the rest.
 *  The selected alias is enabled first so the app never vanishes from the launcher. */
fun applyAppIconAlias(ctx: Context, key: String) {
    val pm = ctx.packageManager
    val target = APP_ICON_ALIASES[key.uppercase()] ?: APP_ICON_ALIASES.getValue("DEFAULT")
    try {
        pm.setComponentEnabledSetting(
            ComponentName(ctx, "${ctx.packageName}.$target"),
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP
        )
    } catch (e: Exception) { }
    APP_ICON_ALIASES.values.filter { it != target }.forEach { simple ->
        try {
            pm.setComponentEnabledSetting(
                ComponentName(ctx, "${ctx.packageName}.$simple"),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP
            )
        } catch (e: Exception) { }
    }
    StreamResolver.notificationIconRes = StreamResolver.iconResForKey(key)
    MusicService.instance?.refreshNotificationIcon()
}

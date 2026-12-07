package watch.katsodi.app

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.core.os.ConfigurationCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import watch.katsodi.app.data.bundled.Language
import watch.katsodi.app.data.prefs.ResourceMode
import watch.katsodi.app.domain.DeepLink
import watch.katsodi.app.ui.ShellViewModel
import watch.katsodi.app.ui.shell.AppShell
import watch.katsodi.app.ui.theme.KatsodiTheme

/** True while the activity is shown as Picture-in-Picture: the room shows only its player. */
val LocalInPip = androidx.compose.runtime.staticCompositionLocalOf { false }

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val vm: ShellViewModel by viewModels()
    private var inPip by androidx.compose.runtime.mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handle(intent)
        if (Build.VERSION.SDK_INT >= 31) {
            // Auto-enter Picture-in-Picture only while a room video plays.
            lifecycleScope.launch {
                watch.katsodi.app.media.PipState.wanted.collect { wanted ->
                    setPictureInPictureParams(
                        android.app.PictureInPictureParams.Builder()
                            .setAspectRatio(android.util.Rational(16, 9))
                            .setAutoEnterEnabled(wanted)
                            .build(),
                    )
                }
            }
        }
        setContent {
            val settings by vm.settings.collectAsStateWithLifecycle()
            KatsodiTheme(
                bundled = vm.bundled,
                theme = settings.theme,
                language = settings.language ?: deviceLanguage(),
                interfaceScale = settings.interfaceScale,
                lowResources = when (settings.resourceMode) {
                    ResourceMode.Low -> true
                    ResourceMode.Standard -> false
                    ResourceMode.Auto -> autoLowResources(this)
                },
            ) {
                androidx.compose.runtime.CompositionLocalProvider(LocalInPip provides inPip) {
                    AppShell(vm)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    /** Leaving the app while a room video plays: Picture-in-Picture (spec §6.4). */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Android 12+ enters by itself (setAutoEnterEnabled below); older versions here.
        if (watch.katsodi.app.media.PipState.wanted.value && Build.VERSION.SDK_INT < 31) {
            try {
                enterPictureInPictureMode(
                    android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(16, 9)).build(),
                )
            } catch (_: IllegalStateException) {
                // PiP turned off for the app in system settings.
            }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
    }

    override fun onResume() {
        super.onResume()
        vm.session.resume()
    }

    /** Only validated katsodi:// links get through (domain/DeepLink.kt). */
    private fun handle(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_VIEW -> DeepLink.parse(intent.dataString)?.let(vm::handleLink)
            // Shared text is untrusted: only one public https link is taken from it.
            Intent.ACTION_SEND -> if (intent.type == "text/plain") {
                vm.handleShare(intent.getStringExtra(Intent.EXTRA_TEXT)?.take(4096))
            }
        }
    }

    private fun deviceLanguage(): Language {
        val locale = ConfigurationCompat.getLocales(resources.configuration)[0]
        return if (locale?.language == "ru") Language.Ru else Language.En
    }

    companion object {
        /** Auto = Low with Battery Saver, on a low-RAM device, or at severe thermal status. */
        fun autoLowResources(context: Context): Boolean {
            val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            val activity = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val hot = Build.VERSION.SDK_INT >= 29 && power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
            return power.isPowerSaveMode || activity.isLowRamDevice || hot
        }
    }
}

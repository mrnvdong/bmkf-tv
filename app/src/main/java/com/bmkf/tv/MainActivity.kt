package com.bmkf.tv

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.bmkf.tv.player.LiveTvActivity
import com.bmkf.tv.player.TvPlayerActivity
import com.bmkf.tv.ui.navigation.BmkfTvRoot
import com.bmkf.tv.ui.theme.BmkfTvTheme
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private var searchShortcutTick by mutableIntStateOf(0)
    private var voiceTriggerTick by mutableIntStateOf(0)
    private var homeResetTick by mutableIntStateOf(0)
    private var xsmbOpenTick by mutableIntStateOf(0)
    private var weatherOpenTick by mutableIntStateOf(0)
    private var familyGlanceOpenTick by mutableIntStateOf(0)

    @Volatile
    private var isSearchScreenOpen: Boolean = false
    @Volatile
    private var isModalOverlayOpen: Boolean = false
    @Volatile
    private var launcherKeyHandler: ((KeyEvent) -> Boolean)? = null
    private var pendingAfterAudioPermission: (() -> Unit)? = null

    private fun isVoiceLaunchIntent(intent: Intent?): Boolean {
        if (intent == null) return false
        return intent.action == Intent.ACTION_ASSIST ||
            intent.action == Intent.ACTION_VOICE_COMMAND ||
            intent.action == Intent.ACTION_SEARCH_LONG_PRESS ||
            intent.getBooleanExtra(EXTRA_TRIGGER_VOICE, false)
    }

    private val audioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        val action = pendingAfterAudioPermission
        pendingAfterAudioPermission = null
        action?.invoke()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hideSystemBars()

        val app = application as BmkfTvApp
        app.updateManager.attachActivity(this)

        val launchedByVoice = savedInstanceState == null && isVoiceLaunchIntent(intent)
        val launchedForXsmb = savedInstanceState == null && intent?.getBooleanExtra(EXTRA_OPEN_XSMB, false) == true
        val launchedForWeather = savedInstanceState == null && intent?.getBooleanExtra(EXTRA_OPEN_WEATHER, false) == true
        val launchedForFamily = savedInstanceState == null && intent?.getBooleanExtra(EXTRA_OPEN_FAMILY_DAILY, false) == true
        if (launchedByVoice) {
            intent?.removeExtra(EXTRA_TRIGGER_VOICE)
            voiceTriggerTick++
        }
        if (launchedForXsmb) {
            intent?.removeExtra(EXTRA_OPEN_XSMB)
            xsmbOpenTick++
        }
        if (launchedForWeather) {
            intent?.removeExtra(EXTRA_OPEN_WEATHER)
            weatherOpenTick++
        }
        if (launchedForFamily) {
            intent?.removeExtra(EXTRA_OPEN_FAMILY_DAILY)
            familyGlanceOpenTick++
        }

        // Optional elderly-friendly Auto-Start Live TV on cold boot
        if (savedInstanceState == null && !launchedByVoice && !launchedForXsmb && !launchedForWeather && !launchedForFamily &&
            !app.hasAutoStartedLiveTv && app.storage.settings.value.autoStartLiveTv
        ) {
            app.hasAutoStartedLiveTv = true
            val defaultCh = app.liveTvRepository.defaultStartChannel()
            startActivity(LiveTvActivity.createIntent(this, defaultCh?.id))
        }

        // Dispatch Phone HTTPS/LAN QR Remote D-Pad & Channel keys while BMKF TV is in foreground
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                app.incomingRemoteKeys.collect { key ->
                    handlePhoneRemoteKey(app, key)
                }
            }
        }

        setContent {
            BmkfTvTheme {
                BmkfTvRoot(
                    app = app,
                    searchShortcutTick = searchShortcutTick,
                    voiceTriggerTick = voiceTriggerTick,
                    homeResetTick = homeResetTick,
                    xsmbOpenTick = xsmbOpenTick,
                    weatherOpenTick = weatherOpenTick,
                    familyGlanceOpenTick = familyGlanceOpenTick,
                    onSearchOpenChanged = { open -> isSearchScreenOpen = open },
                    onModalOverlayOpenChanged = { open -> isModalOverlayOpen = open },
                    onRegisterKeyHandler = { handler -> launcherKeyHandler = handler },
                    onRequestAudioPermission = { onGrantedOrFallback ->
                        val hasAudio = ContextCompat.checkSelfPermission(
                            this,
                            Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasAudio) {
                            onGrantedOrFallback()
                        } else {
                            pendingAfterAudioPermission = onGrantedOrFallback
                            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    onExitApp = { finish() },
                    onLaunchPlayer = { payload ->
                        startActivity(TvPlayerActivity.createIntent(this, payload))
                    },
                    onLaunchLiveTv = { channel ->
                        startActivity(LiveTvActivity.createIntent(this, channel.id))
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        when {
            isVoiceLaunchIntent(intent) -> {
                intent.removeExtra(EXTRA_TRIGGER_VOICE)
                voiceTriggerTick++
            }
            intent.getBooleanExtra(EXTRA_OPEN_XSMB, false) -> {
                intent.removeExtra(EXTRA_OPEN_XSMB)
                xsmbOpenTick++
            }
            intent.getBooleanExtra(EXTRA_OPEN_WEATHER, false) -> {
                intent.removeExtra(EXTRA_OPEN_WEATHER)
                weatherOpenTick++
            }
            intent.getBooleanExtra(EXTRA_OPEN_FAMILY_DAILY, false) -> {
                intent.removeExtra(EXTRA_OPEN_FAMILY_DAILY)
                familyGlanceOpenTick++
            }
            intent.hasCategory(Intent.CATEGORY_HOME) || intent.action == Intent.ACTION_MAIN -> {
                homeResetTick++
            }
        }
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        (application as BmkfTvApp).let {
            it.updateRemoteNowPlaying("BMKF TV")
            it.updateManager.onActivityResumed(this)
        }
    }

    override fun onDestroy() {
        (application as BmkfTvApp).updateManager.detachActivity(this)
        super.onDestroy()
    }

    private fun handlePhoneRemoteKey(app: BmkfTvApp, key: String) {
        when (key) {
            "HOME" -> homeResetTick++
            "VOICE" -> voiceTriggerTick++
            "LIVE_TV" -> {
                if (isModalOverlayOpen) return
                val defaultCh = app.liveTvRepository.defaultStartChannel()
                startActivity(LiveTvActivity.createIntent(this, defaultCh?.id))
            }
            "CH_UP", "CH_DOWN" -> {
                if (isModalOverlayOpen) return
                val list = app.liveTvRepository.visibleChannels()
                if (list.isNotEmpty()) {
                    val delta = if (key == "CH_UP") -1 else 1
                    val curIdx = list.indexOfFirst { it.id == app.storage.lastChannelId.value }.takeIf { it >= 0 } ?: 0
                    val next = list[(curIdx + delta + list.size) % list.size]
                    startActivity(LiveTvActivity.createIntent(this, next.id))
                }
            }
            else -> {
                val code = when {
                    key.startsWith("DIGIT_") && key.length == 7 && key[6] in '0'..'9' ->
                        KeyEvent.KEYCODE_0 + (key[6] - '0')
                    key == "UP" -> KeyEvent.KEYCODE_DPAD_UP
                    key == "DOWN" -> KeyEvent.KEYCODE_DPAD_DOWN
                    key == "LEFT" -> KeyEvent.KEYCODE_DPAD_LEFT
                    key == "RIGHT" -> KeyEvent.KEYCODE_DPAD_RIGHT
                    key == "OK" -> KeyEvent.KEYCODE_DPAD_CENTER
                    key == "BACK" -> KeyEvent.KEYCODE_BACK
                    key == "MENU" -> KeyEvent.KEYCODE_MENU
                    key == "PLAY_PAUSE" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                    else -> return
                }
                val root = window?.decorView ?: return
                val now = SystemClock.uptimeMillis()
                val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0)
                val up = KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0)
                if (launcherKeyHandler?.invoke(down) == true) {
                    launcherKeyHandler?.invoke(up)
                } else {
                    root.dispatchKeyEvent(down)
                    root.dispatchKeyEvent(up)
                }
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        when (event.keyCode) {
            KeyEvent.KEYCODE_HOME -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    homeResetTick++
                }
                return true
            }
            KeyEvent.KEYCODE_SEARCH -> {
                if (!isSearchScreenOpen) {
                    if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                        searchShortcutTick++
                    }
                    return true
                }
            }
            KeyEvent.KEYCODE_VOICE_ASSIST,
            KeyEvent.KEYCODE_ASSIST -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    voiceTriggerTick++
                }
                return true
            }
        }
        if (launcherKeyHandler?.invoke(event) == true) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    companion object {
        const val EXTRA_TRIGGER_VOICE = "extra_trigger_voice"
        const val EXTRA_OPEN_XSMB = "extra_open_xsmb"
        const val EXTRA_OPEN_WEATHER = "extra_open_weather"
        const val EXTRA_OPEN_FAMILY_DAILY = "extra_open_family_daily"

        fun createOpenXsmbIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                putExtra(EXTRA_OPEN_XSMB, true)
            }

        fun createOpenWeatherIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                putExtra(EXTRA_OPEN_WEATHER, true)
            }

        fun createOpenFamilyDailyIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                putExtra(EXTRA_OPEN_FAMILY_DAILY, true)
            }
    }
}

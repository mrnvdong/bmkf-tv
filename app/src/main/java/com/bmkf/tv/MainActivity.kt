package com.bmkf.tv

import android.Manifest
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

    @Volatile
    private var isSearchScreenOpen: Boolean = false
    private var pendingAfterAudioPermission: (() -> Unit)? = null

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

        // Optional elderly-friendly Auto-Start Live TV on cold boot
        if (savedInstanceState == null && !app.hasAutoStartedLiveTv && app.storage.settings.value.autoStartLiveTv) {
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
                    onSearchOpenChanged = { open -> isSearchScreenOpen = open },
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
                val defaultCh = app.liveTvRepository.defaultStartChannel()
                startActivity(LiveTvActivity.createIntent(this, defaultCh?.id))
            }
            "CH_UP", "CH_DOWN" -> {
                val list = app.liveTvRepository.visibleChannels()
                if (list.isNotEmpty()) {
                    val delta = if (key == "CH_UP") -1 else 1
                    val curIdx = list.indexOfFirst { it.id == app.storage.lastChannelId.value }.takeIf { it >= 0 } ?: 0
                    val next = list[(curIdx + delta + list.size) % list.size]
                    startActivity(LiveTvActivity.createIntent(this, next.id))
                }
            }
            else -> {
                val code = when (key) {
                    "UP" -> KeyEvent.KEYCODE_DPAD_UP
                    "DOWN" -> KeyEvent.KEYCODE_DPAD_DOWN
                    "LEFT" -> KeyEvent.KEYCODE_DPAD_LEFT
                    "RIGHT" -> KeyEvent.KEYCODE_DPAD_RIGHT
                    "OK" -> KeyEvent.KEYCODE_DPAD_CENTER
                    "BACK" -> KeyEvent.KEYCODE_BACK
                    "MENU" -> KeyEvent.KEYCODE_MENU
                    "PLAY_PAUSE" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                    else -> return
                }
                val root = window?.decorView ?: return
                val now = SystemClock.uptimeMillis()
                root.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
                root.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        when (event.keyCode) {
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
        return super.dispatchKeyEvent(event)
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}

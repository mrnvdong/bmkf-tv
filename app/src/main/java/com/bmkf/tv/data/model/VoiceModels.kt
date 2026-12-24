package com.bmkf.tv.data.model

import androidx.compose.runtime.Immutable

@Immutable
data class InstalledTvApp(
    val packageName: String,
    val label: String,
    val isLeanback: Boolean = true
)

@Immutable
sealed interface VoiceIntent {
    data class OpenChannel(val channel: LiveChannel, val confidence: Float = 0.95f) : VoiceIntent
    data class OpenChannelNumber(val number: Int) : VoiceIntent
    data object OpenLiveTvHub : VoiceIntent
    data class SearchMovies(val query: String) : VoiceIntent
    data object OpenMoviesHub : VoiceIntent
    data class OpenSportMatch(val query: String) : VoiceIntent
    data object OpenSportHub : VoiceIntent
    data class LaunchApp(val packageName: String, val label: String) : VoiceIntent
    data object OpenLibrary : VoiceIntent
    data object OpenSettings : VoiceIntent
    data object OpenFamilyGlance : VoiceIntent
    data object OpenXsmbLottery : VoiceIntent
    data object OpenWeather : VoiceIntent
    data object CheckOtaUpdate : VoiceIntent
    data class ChannelStep(val delta: Int) : VoiceIntent
    data class VolumeStep(val delta: Int) : VoiceIntent
    data object GoHome : VoiceIntent
    data class Unknown(val transcript: String) : VoiceIntent
}

@Immutable
data class VoiceUiState(
    val visible: Boolean = false,
    val isListening: Boolean = false,
    val partialText: String = "",
    val finalText: String = "",
    val statusHint: String = "Đang lắng nghe… Nói \"Mở VTV3\", \"Tìm phim...\", \"Xem bóng đá\"",
    val errorText: String? = null,
    val matchedIntent: VoiceIntent? = null,
    val matchedTitle: String = "",
    val matchedSubtitle: String = "",
    val matchedBadge: String = "",
    val autoExecuteCountdownMs: Long = 0L,
    val audioLevel: Float = 0f,
    val lanBridgeUrl: String? = null
)

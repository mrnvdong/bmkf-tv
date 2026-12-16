package com.bmkf.tv.data.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Immutable
@Serializable
data class ClearKeySpec(
    val keyIdHex: String = "",
    val keyHex: String = "",
    val rawJwkJson: String = "",
    val extraKeys: Map<String, String> = emptyMap()
) {
    val isValid: Boolean
        get() = rawJwkJson.isNotBlank() ||
            (keyIdHex.length == 32 && keyHex.length == 32) ||
            extraKeys.any { (k, v) -> k.length == 32 && v.length == 32 }

    fun mergedWith(other: ClearKeySpec?): ClearKeySpec {
        if (other == null || !other.isValid) return this
        val combined = LinkedHashMap<String, String>()
        if (keyIdHex.length == 32 && keyHex.length == 32) {
            combined[keyIdHex.lowercase()] = keyHex.lowercase()
        }
        extraKeys.forEach { (k, v) ->
            if (k.length == 32 && v.length == 32) combined[k.lowercase()] = v.lowercase()
        }
        if (other.keyIdHex.length == 32 && other.keyHex.length == 32) {
            combined[other.keyIdHex.lowercase()] = other.keyHex.lowercase()
        }
        other.extraKeys.forEach { (k, v) ->
            if (k.length == 32 && v.length == 32) combined[k.lowercase()] = v.lowercase()
        }
        val first = combined.entries.firstOrNull()
        return ClearKeySpec(
            keyIdHex = first?.key ?: keyIdHex,
            keyHex = first?.value ?: keyHex,
            rawJwkJson = rawJwkJson.ifBlank { other.rawJwkJson },
            extraKeys = combined
        )
    }
}

@Immutable
@Serializable
data class LiveStreamMirror(
    val url: String,
    val sourceLabel: String = "vmttv",
    val userAgent: String = "",
    val referrer: String = "",
    val clearKey: ClearKeySpec? = null,
    val isDash: Boolean = false,
    val priority: Int = 50
)

@Immutable
@Serializable
data class LiveChannel(
    val id: String,
    val number: Int,
    val name: String,
    val groupTitle: String,
    val curatedGroup: String,
    val tvgId: String = "",
    val logoUrl: String = "",
    val streamUrl: String,
    val userAgent: String = "",
    val referrer: String = "",
    val clearKey: ClearKeySpec? = null,
    val isDash: Boolean = false,
    val isRadio: Boolean = false,
    val isDuplicateContent: Boolean = false,
    val mirrors: List<LiveStreamMirror> = emptyList()
) {
    val effectiveMirrors: List<LiveStreamMirror>
        get() = if (mirrors.isNotEmpty()) {
            mirrors
        } else {
            listOf(
                LiveStreamMirror(
                    url = streamUrl,
                    sourceLabel = "vmttv",
                    userAgent = userAgent,
                    referrer = referrer,
                    clearKey = clearKey,
                    isDash = isDash
                )
            )
        }

    val qualityBadge: String
        get() = when {
            isRadio -> "RADIO"
            effectiveMirrors.size > 1 -> "${effectiveMirrors.size} NGUỒN"
            clearKey != null -> "DRM"
            isDash -> "DASH"
            name.contains("4K", ignoreCase = true) -> "4K"
            name.contains("FHD", ignoreCase = true) || name.contains("HD", ignoreCase = true) -> "HD"
            else -> "LIVE"
        }
}

@Immutable
data class LiveChannelGroup(
    val id: String,
    val title: String,
    val channels: List<LiveChannel>
)

@Immutable
@Serializable
data class EpgProgram(
    val channelId: String,
    val title: String,
    val description: String = "",
    val startEpochMs: Long,
    val endEpochMs: Long
) {
    fun progressFraction(nowMs: Long = System.currentTimeMillis()): Float {
        val duration = (endEpochMs - startEpochMs).coerceAtLeast(1L)
        return ((nowMs - startEpochMs).toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    }

    fun formatStartTime(): String = formatHm(startEpochMs)

    fun formatTimeRange(): String = "${formatHm(startEpochMs)} – ${formatHm(endEpochMs)}"

    companion object {
        private val hmFormatter = ThreadLocal.withInitial {
            SimpleDateFormat("HH:mm", Locale.getDefault())
        }

        fun formatHm(epochMs: Long): String = hmFormatter.get()?.format(Date(epochMs)) ?: ""
    }
}

@Immutable
data class ChannelNowNext(
    val now: EpgProgram? = null,
    val next: EpgProgram? = null
)

@Immutable
data class ParsedVmtPlaylist(
    val epgUrl: String?,
    val channels: List<LiveChannel>
)

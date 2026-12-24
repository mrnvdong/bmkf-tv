package com.bmkf.tv.data.voice

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * Lightweight wrapper around Android TV's native `SpeechRecognizer` (`KatnissRecognitionService` on VINATV 4K).
 * Streams partial Vietnamese (`vi-VN`) transcripts into our Siri-style floating dock without
 * launching a full-screen Google Assistant overlay.
 */
class TvVoiceRecognizer(
    context: Context,
    private val onReady: () -> Unit,
    private val onRmsChanged: (Float) -> Unit,
    private val onPartial: (String) -> Unit,
    private val onResult: (String) -> Unit,
    private val onError: (String) -> Unit
) {
    private val appContext = context.applicationContext
    private var recognizer: SpeechRecognizer? = null

    private fun resolveFallbackRecognitionService(): ComponentName? {
        val services = runCatching {
            appContext.packageManager.queryIntentServices(
                Intent(RecognitionService.SERVICE_INTERFACE),
                0
            )
        }.getOrNull().orEmpty()
        // Strict allowlist of official Android TV / Google recognition packages (never send mic audio to untrusted packages)
        val trustedPackages = listOf(
            "com.google.android.katniss",
            "com.google.android.tts",
            "com.google.android.googlequicksearchbox",
            "com.google.android.as"
        )
        for (pkg in trustedPackages) {
            val hit = services.firstOrNull { it.serviceInfo?.packageName == pkg }
            if (hit?.serviceInfo != null) {
                return ComponentName(hit.serviceInfo.packageName, hit.serviceInfo.name)
            }
        }
        return null
    }

    fun isAvailable(): Boolean =
        SpeechRecognizer.isRecognitionAvailable(appContext) || resolveFallbackRecognitionService() != null

    fun startListening() {
        stopListening()
        val fallbackComp = resolveFallbackRecognitionService()
        if (!SpeechRecognizer.isRecognitionAvailable(appContext) && fallbackComp == null) {
            onError("TV chưa bật dịch vụ nhận diện giọng nói. Hãy quét mã QR dùng Mic điện thoại!")
            return
        }

        val sr = runCatching {
            if (SpeechRecognizer.isRecognitionAvailable(appContext)) {
                SpeechRecognizer.createSpeechRecognizer(appContext)
            } else {
                SpeechRecognizer.createSpeechRecognizer(appContext, fallbackComp)
            }
        }.getOrNull() ?: fallbackComp?.let { comp ->
            runCatching { SpeechRecognizer.createSpeechRecognizer(appContext, comp) }.getOrNull()
        }
        if (sr == null) {
            onError("Không khởi tạo được Micro TV. Hãy dùng Mic điện thoại qua mã QR bên phải.")
            return
        }
        recognizer = sr

        sr.setRecognitionListener(
            buildRecognitionListener(
                onReadyCallback = onReady,
                onAudioLevelCallback = onRmsChanged,
                onPartialCallback = onPartial,
                onResultCallback = onResult,
                onErrorCallback = onError
            )
        )

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "vi-VN")
            putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1300L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1000L)
        }

        runCatching { sr.startListening(intent) }
            .onFailure {
                onError("Không mở được Micro TV (${it.message.orEmpty()}). Hãy dùng Mic điện thoại qua QR!")
            }
    }

    fun stopListening() {
        runCatching {
            recognizer?.stopListening()
            recognizer?.cancel()
            recognizer?.destroy()
        }
        recognizer = null
    }

    internal companion object {
        fun buildRecognitionListener(
            onReadyCallback: () -> Unit,
            onAudioLevelCallback: (Float) -> Unit,
            onPartialCallback: (String) -> Unit,
            onResultCallback: (String) -> Unit,
            onErrorCallback: (String) -> Unit
        ): RecognitionListener = object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                onReadyCallback()
            }

            override fun onBeginningOfSpeech() = Unit

            override fun onRmsChanged(rmsdB: Float) {
                val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                onAudioLevelCallback(normalized)
            }

            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() = Unit

            override fun onError(error: Int) {
                val msg = when (error) {
                    SpeechRecognizer.ERROR_AUDIO -> "Không thu được âm thanh từ micro remote."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Chưa cấp quyền Micro (RECORD_AUDIO)."
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Lỗi mạng khi nhận diện giọng nói."
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Chưa nghe rõ lệnh. Nhấn OK để thử lại hoặc dùng Mic điện thoại."
                    else -> "Micro remote chưa sẵn sàng (mã $error). Quét QR để nói bằng điện thoại."
                }
                onErrorCallback(msg)
            }

            override fun onResults(results: Bundle?) {
                val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val top = list?.firstOrNull()?.trim().orEmpty()
                if (top.isNotEmpty()) {
                    onResultCallback(top)
                } else {
                    onErrorCallback("Không nhận diện được câu lệnh. Thử nói lại nhé!")
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val list = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val top = list?.firstOrNull()?.trim().orEmpty()
                if (top.isNotEmpty()) {
                    onPartialCallback(top)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        }
    }
}

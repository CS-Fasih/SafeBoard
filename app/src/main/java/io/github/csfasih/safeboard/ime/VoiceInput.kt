package io.github.csfasih.safeboard.ime

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import io.github.csfasih.safeboard.R

/**
 * Voice typing with the phone's on-device recogniser. Recognisers that would send audio to a server
 * are never used: without an on-device one, voice typing is simply not available.
 */
class VoiceInput(private val context: Context, private val listener: Listener) {
    interface Listener {
        fun onVoicePartial(text: String)
        fun onVoiceFinal(text: String)
        fun onVoiceLevel(level: Float)
        fun onVoiceError(message: String)
    }

    private var recognizer: SpeechRecognizer? = null
    val active: Boolean get() = recognizer != null

    val permitted: Boolean get() = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    val available: Boolean get() = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    @SuppressLint("MissingPermission")
    fun start(languageTag: String) {
        stop()
        if (Build.VERSION.SDK_INT < 31 || !available) {
            listener.onVoiceError(context.getString(R.string.voice_unavailable))
            return
        }
        val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(type: Int, params: Bundle?) = Unit
            override fun onRmsChanged(rms: Float) = listener.onVoiceLevel(rms / 10f)
            override fun onPartialResults(results: Bundle?) {
                best(results)?.let(listener::onVoicePartial)
            }

            override fun onResults(results: Bundle?) {
                release()
                best(results)?.let(listener::onVoiceFinal) ?: listener.onVoiceError(context.getString(R.string.voice_failed))
            }

            override fun onError(error: Int) {
                release()
                val missing = error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED || error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE
                listener.onVoiceError(context.getString(if (missing) R.string.voice_language_missing else R.string.voice_failed))
            }
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        })
    }

    private fun best(results: Bundle?): String? = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }

    /** Ends listening; what was said so far still arrives as final result. */
    fun finish() { recognizer?.stopListening() }

    fun stop() {
        recognizer?.cancel()
        release()
    }

    private fun release() {
        recognizer?.destroy()
        recognizer = null
    }
}

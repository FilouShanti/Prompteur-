package app.singprompter

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * Écoute continue avec la reconnaissance vocale du téléphone (sans internet quand c'est possible).
 * Android coupe l'écoute après chaque phrase : on la relance aussitôt, en coupant le bip.
 */
class Listener(private val ctx: Context, private val onWords: (List<String>) -> Unit, private val onLive: (Boolean) -> Unit) {
    var lang = "fr-FR"
        set(v) { if (v != field) { field = v; drop() } }
    private var sr: SpeechRecognizer? = null
    private var want = false
    private var onDeviceFailed = false
    private var finals = listOf<String>()
    private val h = Handler(Looper.getMainLooper())
    private val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var muted = false

    val available get() = SpeechRecognizer.isRecognitionAvailable(ctx) ||
        (Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx))

    fun start() { if (want) return; want = true; finals = emptyList(); mute(true); onLive(true); begin() }

    fun stop() { want = false; h.removeCallbacksAndMessages(null); drop(); mute(false); onLive(false) }

    fun resetHeard() { finals = emptyList() }

    private fun drop() { try { sr?.cancel(); sr?.destroy() } catch (_: Exception) {}; sr = null }

    private fun create(): SpeechRecognizer {
        val r = if (Build.VERSION.SDK_INT >= 33 && !onDeviceFailed && SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx))
            SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx) else SpeechRecognizer.createSpeechRecognizer(ctx)
        r.setRecognitionListener(object : RecognitionListener {
            override fun onPartialResults(b: Bundle?) {
                val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                onWords((finals + Lyrics.words(t)).takeLast(30))
            }
            override fun onResults(b: Bundle?) {
                val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                finals = (finals + Lyrics.words(t)).takeLast(30)
                onWords(finals)
                again(60)
            }
            override fun onError(error: Int) {
                when (error) {
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> { stop(); return }
                    12, 13 -> { onDeviceFailed = true; drop() } // langue absente du téléphone : on repasse par le service normal
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> { drop(); again(400); return }
                    SpeechRecognizer.ERROR_CLIENT, SpeechRecognizer.ERROR_SERVER, SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> drop()
                }
                again(120)
            }
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(t: Int, p: Bundle?) {}
        })
        return r
    }

    private fun again(ms: Long) { h.removeCallbacksAndMessages(null); if (want) h.postDelayed({ begin() }, ms) }

    private fun begin() {
        if (!want) return
        val r = sr ?: create().also { sr = it }
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 8000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 8000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 30000L)
            putExtra("android.speech.extra.DICTATION_MODE", true)
        }
        try { r.startListening(i) } catch (_: Exception) { drop(); again(500) }
    }

    /** Coupe le bip de démarrage que certains téléphones jouent à chaque relance. */
    private fun mute(on: Boolean) {
        if (on == muted) return
        muted = on
        for (s in intArrayOf(AudioManager.STREAM_MUSIC, AudioManager.STREAM_SYSTEM)) try {
            am.adjustStreamVolume(s, if (on) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE, 0)
        } catch (_: Exception) {}
    }
}

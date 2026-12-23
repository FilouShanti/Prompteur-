package app.singprompter

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log

/** L'oreille du vrai téléphone : son service de reconnaissance vocale, ses minuteurs et son volume. */
class PhoneEar(private val ctx: Context) : Ear {
    private val main = Handler(Looper.getMainLooper())
    private val audio = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val prefs = ctx.getSharedPreferences("ear", Context.MODE_PRIVATE)

    init {
        // l'appli a été tuée pendant qu'elle coupait le son des bips : on le remet
        for (s in STREAMS) if (prefs.getBoolean("muted$s", false)) unmute(s)
    }

    override fun has(way: Ear.Way): Boolean = try {
        if (way == Ear.Way.EMBEDDED) Build.VERSION.SDK_INT >= 33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx) else SpeechRecognizer.isRecognitionAvailable(ctx)
    } catch (_: Exception) { false }

    override fun open(way: Ear.Way, to: Ear.Events): Ear.Engine {
        val r = if (way == Ear.Way.EMBEDDED && Build.VERSION.SDK_INT >= 33) SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx) else SpeechRecognizer.createSpeechRecognizer(ctx)
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) = to.alive()
            override fun onBeginningOfSpeech() = to.alive()
            override fun onRmsChanged(v: Float) = to.alive()
            override fun onPartialResults(b: Bundle?) = to.words(text(b), false)
            override fun onResults(b: Bundle?) = to.words(text(b), true)
            override fun onEndOfSpeech() = to.endOfSpeech()
            override fun onError(error: Int) { Log.i(TAG, "écoute $way : erreur $error"); to.error(error) }
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEvent(t: Int, p: Bundle?) {}
        })
        return object : Ear.Engine {
            override fun listen(lang: String) { Log.i(TAG, "écoute $way en $lang"); r.startListening(request(lang, offline = way != Ear.Way.ONLINE)) }
            override fun close() {
                try { r.cancel() } catch (_: Exception) {}
                try { r.destroy() } catch (_: Exception) {}
            }
        }
    }

    private fun text(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()

    /**
     * Dictée longue, résultats au fil de l'eau. [offline] : on demande au service de se passer d'internet. Certains
     * refusent alors net une langue qu'ils n'ont pas en mémoire, au lieu de passer par internet : d'où [Ear.Way.ONLINE].
     */
    private fun request(lang: String, offline: Boolean) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        if (offline) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 8000L)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 8000L)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 30000L)
        putExtra("android.speech.extra.DICTATION_MODE", true)
    }

    override fun later(ms: Long, what: () -> Unit): () -> Unit {
        val r = Runnable(what)
        main.postDelayed(r, ms)
        return { main.removeCallbacks(r) }
    }

    override fun now() = SystemClock.elapsedRealtime()

    override fun musicPlaying() = audio.isMusicActive

    override fun quiet(beeps: Boolean, music: Boolean) {
        if (beeps) mute(AudioManager.STREAM_SYSTEM) else unmute(AudioManager.STREAM_SYSTEM)
        if (music) mute(AudioManager.STREAM_MUSIC) else unmute(AudioManager.STREAM_MUSIC)
    }

    /** On ne coupe qu'un son qui ne l'était pas, et on ne remet que celui qu'on a coupé nous-mêmes. */
    private fun mute(stream: Int) {
        if (prefs.getBoolean("muted$stream", false)) return
        try {
            if (audio.isStreamMute(stream)) return
            audio.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, 0)
            prefs.edit().putBoolean("muted$stream", true).apply()
        } catch (_: Exception) {}
    }

    private fun unmute(stream: Int) {
        if (!prefs.getBoolean("muted$stream", false)) return
        try { audio.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, 0) } catch (_: Exception) {}
        prefs.edit().putBoolean("muted$stream", false).apply()
    }

    private companion object {
        val STREAMS = intArrayOf(AudioManager.STREAM_SYSTEM, AudioManager.STREAM_MUSIC)
        /** Dans le journal du téléphone : la façon d'écouter, la langue et les refus du service. Jamais ce qui est chanté. */
        const val TAG = "SingerPrompter"
    }
}

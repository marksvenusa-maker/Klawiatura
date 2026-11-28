package pl.klawiatura

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log

/**
 * Ciągłe dyktowanie oparte o SpeechRecognizer (Google), język polski, wyniki częściowe.
 * Działa jak przełącznik: po [start] rozpoznawanie jest wznawiane po każdym zakończeniu
 * oraz po błędach ciszy / braku dopasowania / timeoutu – aż do wywołania [stop].
 */
class Dictation(private val context: Context, private val cb: Callback) {

    interface Callback {
        fun onDictationState(active: Boolean)
        fun onPartial(text: String)
        fun onFinal(text: String)
        /** Sesja skończyła się bez wyniku końcowego – zatwierdź to, co było częściowe. */
        fun onSegmentEnd()
        fun onLevel(level: Float)
        fun onDictationError(message: String)
    }

    var active = false
        private set

    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var hardErrors = 0
    private val restartRunnable = Runnable { startListening() }

    fun start() {
        if (active) return
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            cb.onDictationError("Brak usługi rozpoznawania mowy. Zainstaluj lub włącz aplikację Google.")
            return
        }
        active = true
        hardErrors = 0
        cb.onDictationState(true)
        startListening()
    }

    fun stop() {
        if (!active) return
        active = false
        handler.removeCallbacks(restartRunnable)
        destroyRecognizer()
        cb.onSegmentEnd()
        cb.onDictationState(false)
    }

    private fun startListening() {
        if (!active) return
        try {
            val r = recognizer ?: createRecognizer().also { recognizer = it }
            r.startListening(buildIntent())
        } catch (e: Exception) {
            Log.w(TAG, "startListening failed", e)
            scheduleRestart(500, recreate = true)
        }
    }

    private fun scheduleRestart(delayMs: Long, recreate: Boolean = false) {
        if (!active) return
        handler.removeCallbacks(restartRunnable)
        if (recreate) destroyRecognizer()
        handler.postDelayed(restartRunnable, delayMs)
    }

    private fun createRecognizer(): SpeechRecognizer {
        val component = preferredGoogleService()
        val r = if (component != null) SpeechRecognizer.createSpeechRecognizer(context, component)
        else SpeechRecognizer.createSpeechRecognizer(context)
        r.setRecognitionListener(listener)
        return r
    }

    private fun destroyRecognizer() {
        recognizer?.let {
            try { it.cancel() } catch (_: Exception) {}
            try { it.destroy() } catch (_: Exception) {}
        }
        recognizer = null
    }

    /**
     * Jeśli domyślną usługą rozpoznawania nie jest Google, a usługa Google jest zainstalowana,
     * używamy jej wprost. W przeciwnym razie – usługa domyślna (zwykle i tak Google).
     */
    private fun preferredGoogleService(): ComponentName? {
        val default = try {
            Settings.Secure.getString(context.contentResolver, "voice_recognition_service")
        } catch (_: Exception) { null }
        if (default != null && default.contains("google", ignoreCase = true)) return null
        val services = try {
            context.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
        } catch (_: Exception) { emptyList() }
        val google = services.firstOrNull { it.serviceInfo.packageName == GOOGLE_APP }
            ?: services.firstOrNull { it.serviceInfo.packageName.startsWith("com.google.android") }
            ?: return null
        return ComponentName(google.serviceInfo.packageName, google.serviceInfo.name)
    }

    private fun buildIntent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, LANGUAGE)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, LANGUAGE)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() { cb.onLevel(0f) }
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onRmsChanged(rmsdB: Float) {
            // rmsdB zwykle w zakresie ok. -2..10
            cb.onLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (!active) return
            val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull().orEmpty()
            if (text.isNotBlank()) cb.onPartial(text)
        }

        override fun onResults(results: Bundle?) {
            if (!active) return
            hardErrors = 0
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull().orEmpty()
            if (text.isNotBlank()) cb.onFinal(text) else cb.onSegmentEnd()
            // Rozpoznawanie samo się zakończyło – natychmiast wznów.
            scheduleRestart(0)
        }

        override fun onError(error: Int) {
            if (!active) return
            Log.d(TAG, "onError $error")
            cb.onLevel(0f)
            cb.onSegmentEnd()
            when (error) {
                // Cisza, brak dopasowania, timeout – wznów od razu.
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    hardErrors = 0
                    scheduleRestart(0)
                }
                SpeechRecognizer.ERROR_CLIENT -> scheduleRestart(100, recreate = true)
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> scheduleRestart(300, recreate = true)
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    cb.onDictationError("Brak uprawnienia do mikrofonu – nadaj je w aplikacji Klawiatura.")
                    stop()
                }
                ERROR_LANGUAGE_NOT_SUPPORTED, ERROR_LANGUAGE_UNAVAILABLE -> {
                    cb.onDictationError("Język polski nie jest dostępny w usłudze rozpoznawania mowy.")
                    stop()
                }
                else -> {
                    // Sieć, serwer, audio itp. – kilka prób z rosnącym opóźnieniem.
                    hardErrors++
                    if (hardErrors > MAX_HARD_ERRORS) {
                        cb.onDictationError("Rozpoznawanie mowy nie działa (błąd $error). Sprawdź internet.")
                        stop()
                    } else {
                        scheduleRestart((400L * hardErrors).coerceAtMost(3000L), recreate = true)
                    }
                }
            }
        }
    }

    companion object {
        private const val TAG = "Dictation"
        private const val LANGUAGE = "pl-PL"
        private const val GOOGLE_APP = "com.google.android.googlequicksearchbox"
        private const val MAX_HARD_ERRORS = 8
        // Stałe z API 31+, wpisane liczbowo dla zgodności z Androidem 8.
        private const val ERROR_LANGUAGE_NOT_SUPPORTED = 12
        private const val ERROR_LANGUAGE_UNAVAILABLE = 13
    }
}

package pl.klawiatura

import android.content.Context
import android.content.SharedPreferences

/** Ustawienia aplikacji zapisane w SharedPreferences. */
class Prefs(context: Context) {
    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Wysokość klawiatury w procentach wysokości ekranu. */
    var heightPercent: Int
        get() = sp.getInt(KEY_HEIGHT, DEFAULT_HEIGHT).coerceIn(MIN_HEIGHT, MAX_HEIGHT)
        set(v) = sp.edit().putInt(KEY_HEIGHT, v.coerceIn(MIN_HEIGHT, MAX_HEIGHT)).apply()

    var vibrate: Boolean
        get() = sp.getBoolean(KEY_VIBRATE, true)
        set(v) = sp.edit().putBoolean(KEY_VIBRATE, v).apply()

    /** Długość wibracji w milisekundach. */
    var vibrateMs: Int
        get() = sp.getInt(KEY_VIBRATE_MS, DEFAULT_VIBRATE_MS).coerceIn(MIN_VIBRATE_MS, MAX_VIBRATE_MS)
        set(v) = sp.edit().putInt(KEY_VIBRATE_MS, v.coerceIn(MIN_VIBRATE_MS, MAX_VIBRATE_MS)).apply()

    /** Maksymalna liczba wpisów w schowku. */
    var clipLimit: Int
        get() = sp.getInt(KEY_CLIP_LIMIT, DEFAULT_CLIP_LIMIT).coerceIn(MIN_CLIP_LIMIT, MAX_CLIP_LIMIT)
        set(v) = sp.edit().putInt(KEY_CLIP_LIMIT, v.coerceIn(MIN_CLIP_LIMIT, MAX_CLIP_LIMIT)).apply()

    /** Czy pokazywać rząd cyfr (zapamiętywane między otwarciami klawiatury). */
    var showNumbers: Boolean
        get() = sp.getBoolean(KEY_NUMBERS, false)
        set(v) = sp.edit().putBoolean(KEY_NUMBERS, v).apply()

    /** Wersja 2 układu: litery w 4 rzędach (domyślnie włączona). */
    var fourRows: Boolean
        get() = sp.getBoolean(KEY_FOUR_ROWS, true)
        set(v) = sp.edit().putBoolean(KEY_FOUR_ROWS, v).apply()

    /** Tryb terminala: znaki wysyłane jako zdarzenia klawiszy zamiast commitText. */
    var keyEventsMode: Boolean
        get() = sp.getBoolean(KEY_KEY_EVENTS, false)
        set(v) = sp.edit().putBoolean(KEY_KEY_EVENTS, v).apply()

    var micPermissionAsked: Boolean
        get() = sp.getBoolean(KEY_MIC_ASKED, false)
        set(v) = sp.edit().putBoolean(KEY_MIC_ASKED, v).apply()

    companion object {
        private const val KEY_HEIGHT = "height_percent"
        private const val KEY_VIBRATE = "vibrate"
        private const val KEY_VIBRATE_MS = "vibrate_ms"
        private const val KEY_CLIP_LIMIT = "clip_limit"
        private const val KEY_NUMBERS = "show_numbers"
        private const val KEY_MIC_ASKED = "mic_asked"
        private const val KEY_FOUR_ROWS = "four_rows"
        private const val KEY_KEY_EVENTS = "key_events_mode"

        const val MIN_HEIGHT = 25
        const val MAX_HEIGHT = 70
        const val DEFAULT_HEIGHT = 42

        const val MIN_VIBRATE_MS = 5
        const val MAX_VIBRATE_MS = 100
        const val DEFAULT_VIBRATE_MS = 25

        const val MIN_CLIP_LIMIT = 10
        const val MAX_CLIP_LIMIT = 10000
        const val DEFAULT_CLIP_LIMIT = 500
    }
}

package pl.klawiatura

import android.Manifest
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.text.InputType
import android.text.TextUtils
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale

class KeyboardService : InputMethodService(), KeyboardUi.Listener, Dictation.Callback {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val polish = Locale("pl", "PL")

    private lateinit var prefs: Prefs
    private lateinit var repo: ClipRepository
    private lateinit var clipboard: ClipboardManager
    private lateinit var dictation: Dictation
    private var vibrator: Vibrator? = null

    private var ui: KeyboardUi? = null
    private var clips: List<ClipItem> = emptyList()
    private var lastCapturedClip: String? = null

    private var shift = ShiftState.OFF
    private var lastShiftTap = 0L
    private val mainHandler = Handler(Looper.getMainLooper())
    private val capsCheck = Runnable { updateAutoShift() }

    // Ostatni wynik częściowy dyktowania – widoczny w pasku klawiatury,
    // do pola trafia dopiero jako gotowy tekst (bez setComposingText).
    private var pendingPartial = ""
    private val keyMap: KeyCharacterMap by lazy { KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD) }

    private val pasteMutex = Mutex()

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { captureClipboard(force = true) }

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        repo = ClipRepository(this)
        clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.addPrimaryClipChangedListener(clipListener)
        dictation = Dictation(this, this)
        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        scope.launch {
            repo.observe().collectLatest { list ->
                clips = list
                ui?.setClips(list)
            }
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        dictation.stop()
        clipboard.removePrimaryClipChangedListener(clipListener)
        ui?.release()
        scope.cancel()
        super.onDestroy()
    }

    override fun onCreateInputView(): View {
        ui?.release()
        val u = KeyboardUi(this, this)
        ui = u
        u.setClips(clips)
        u.micActive = dictation.active
        return u.root
    }

    /** Bez trybu pełnoekranowego w poziomie – klawiatura zawsze wygląda tak samo. */
    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        val u = ui ?: return
        u.fourRows = prefs.fourRows
        u.showNumbers = prefs.showNumbers
        u.setHeight(keyboardHeightPx())
        u.enterLabel = enterLabelFor(info)
        u.micActive = dictation.active
        if (!restarting) u.hideClipboard()
        shift = ShiftState.OFF
        updateAutoShift()
        captureClipboard(force = false)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        flushPendingDictation()
        super.onFinishInputView(finishingInput)
    }

    override fun onWindowHidden() {
        // Klawiatura schowana – nie nagrywamy "w tle".
        dictation.stop()
        super.onWindowHidden()
    }

    // ------------------------------------------------------------- klawisze

    override fun onKey(key: Key) {
        when (key.code) {
            KeyCode.CHAR -> commitTyped(key.text, applyShift = true)
            KeyCode.SPACE -> commitTyped(" ", applyShift = false)
            KeyCode.BACKSPACE -> backspace()
            KeyCode.ENTER -> enter()
            KeyCode.SHIFT -> toggleShift()
            KeyCode.NUMBERS -> {
                val v = !prefs.showNumbers
                prefs.showNumbers = v
                ui?.showNumbers = v
            }
            KeyCode.MIC -> toggleMic()
            KeyCode.CLIPBOARD -> {
                captureClipboard(force = false)
                ui?.showClipboard()
            }
            KeyCode.SPACER -> Unit
        }
    }

    override fun onPopupText(text: String) = commitTyped(text, applyShift = true)

    override fun onFeedback() = vibrate()

    override fun onSpaceLongPress() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showInputMethodPicker()
    }

    private fun commitTyped(text: String, applyShift: Boolean) {
        mainHandler.removeCallbacks(capsCheck)
        val out = if (applyShift && shift != ShiftState.OFF) text.uppercase(polish) else text
        sendText(out)
        if (shift != ShiftState.LOCKED) shift = ShiftState.OFF
        ui?.shift = shift
        // Po literze w środku słowa nie pytamy aplikacji o początek zdania: część aplikacji
        // (Chrome, Claude) odpowiada jeszcze starym stanem i druga litera też była wielka.
        // Pytamy tylko po spacji / znaku końca zdania, z małym opóźnieniem.
        val last = out.lastOrNull()
        if (last != null && (last.isWhitespace() || last in ".!?")) scheduleAutoShift()
    }

    /** Sprawdza początek zdania chwilę później, gdy aplikacja już przyjęła wpisany tekst. */
    private fun scheduleAutoShift() {
        mainHandler.removeCallbacks(capsCheck)
        mainHandler.postDelayed(capsCheck, CAPS_CHECK_DELAY_MS)
    }

    /**
     * Wysyła tekst od razu, bez składania słowa (bez podkreślenia).
     * Zwykle przez commitText; w trybie terminala (lub gdy pole nie obsługuje tekstu,
     * TYPE_NULL) – jako zdarzenia klawiszy, jeśli dany znak da się tak wysłać.
     */
    private fun sendText(text: String) {
        val ic = currentInputConnection ?: return
        if (useKeyEvents()) {
            val events = keyMap.getEvents(text.toCharArray())
            if (events != null) {
                for (e in events) ic.sendKeyEvent(KeyEvent.changeFlags(e, e.flags or KEY_FLAGS))
                return
            }
        }
        ic.commitText(text, 1)
    }

    private fun useKeyEvents(): Boolean =
        prefs.keyEventsMode || (currentInputEditorInfo?.inputType ?: 0) == InputType.TYPE_NULL

    /** Prawdziwe naciśnięcie i puszczenie klawisza przez InputConnection.sendKeyEvent. */
    private fun sendKey(keyCode: Int) {
        val ic = currentInputConnection ?: return
        val t = SystemClock.uptimeMillis()
        ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, keyCode, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KEY_FLAGS))
        ic.sendKeyEvent(KeyEvent(t, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, keyCode, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KEY_FLAGS))
    }

    private fun backspace() {
        sendKey(KeyEvent.KEYCODE_DEL)
        scheduleAutoShift()
    }

    /** Enter zawsze jako KEYCODE_ENTER – pola z akcją (Szukaj, Wyślij) same ją wykonują. */
    private fun enter() {
        sendKey(KeyEvent.KEYCODE_ENTER)
        scheduleAutoShift()
    }

    /**
     * Ustawienie wysokości dotyczy układu z 3 rzędami liter (4 rzędy razem z dolnym).
     * Przy 4 rzędach liter klawiatura rośnie o 1/4, żeby każdy klawisz miał tę samą wysokość.
     */
    private fun keyboardHeightPx(): Int {
        val screen = resources.displayMetrics.heightPixels
        val rows = if (prefs.fourRows) 5 else 4
        val px = screen * prefs.heightPercent / 100 * rows / 4
        return px.coerceAtMost(screen * MAX_TOTAL_PERCENT / 100)
    }

    private fun enterLabelFor(info: EditorInfo?): String? {
        info ?: return null
        if ((info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) return null
        return when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_GO -> "Idź"
            EditorInfo.IME_ACTION_SEARCH -> "Szukaj"
            EditorInfo.IME_ACTION_SEND -> "Wyślij"
            EditorInfo.IME_ACTION_NEXT -> "Dalej"
            EditorInfo.IME_ACTION_DONE -> "OK"
            else -> null
        }
    }

    private fun toggleShift() {
        mainHandler.removeCallbacks(capsCheck)
        val now = System.currentTimeMillis()
        shift = when (shift) {
            ShiftState.OFF -> ShiftState.ONCE
            ShiftState.ONCE -> if (now - lastShiftTap < DOUBLE_TAP_MS) ShiftState.LOCKED else ShiftState.OFF
            ShiftState.LOCKED -> ShiftState.OFF
        }
        lastShiftTap = now
        ui?.shift = shift
    }

    /** Wielka litera na początku zdania – zgodnie z ustawieniami pola tekstowego. */
    private fun updateAutoShift() {
        if (shift != ShiftState.LOCKED) {
            val ic = currentInputConnection
            val info = currentInputEditorInfo
            val caps = if (ic != null && info != null && info.inputType != InputType.TYPE_NULL) {
                ic.getCursorCapsMode(info.inputType) != 0
            } else false
            shift = if (caps) ShiftState.ONCE else ShiftState.OFF
        }
        ui?.shift = shift
    }

    private fun vibrate() {
        if (!prefs.vibrate) return
        val v = vibrator ?: return
        try {
            v.vibrate(VibrationEffect.createOneShot(prefs.vibrateMs.toLong(), VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: Exception) {
        }
    }

    // -------------------------------------------------------------- schowek

    private fun captureClipboard(force: Boolean) {
        val text = try {
            val clip = clipboard.primaryClip ?: return
            if (clip.itemCount == 0) return
            if (Build.VERSION.SDK_INT >= 33 &&
                clip.description?.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true
            ) return // hasła i inne dane oznaczone jako poufne nie są zapisywane
            clip.getItemAt(0).coerceToText(this)?.toString()
        } catch (_: Exception) {
            null
        } ?: return
        if (text.isBlank()) return
        if (!force && text == lastCapturedClip) return
        lastCapturedClip = text
        val limit = prefs.clipLimit
        scope.launch { repo.add(text, limit) }
    }

    override fun onClipPaste(item: ClipItem) {
        val field = currentField() ?: return
        ui?.hideClipboard()
        scope.launch {
            // Drugie wklejenie czeka na koniec pierwszego, żeby teksty się nie wymieszały
            pasteMutex.withLock {
                val text = repo.fullText(item.id)
                if (text != null && !paste(text, field)) {
                    Toast.makeText(this@KeyboardService, "Nie udało się wkleić całego tekstu", Toast.LENGTH_LONG).show()
                }
            }
            scheduleAutoShift()
        }
    }

    /** Pole, w którym jest kursor. Null, gdy klawiatura nie ma do czego pisać. */
    private fun currentField(): Pair<String?, Int>? {
        currentInputConnection ?: return null
        return currentInputEditorInfo?.let { it.packageName to it.fieldId }
    }

    /** Długi tekst idzie po kawałku, bo Android przekazuje aplikacji najwyżej około 1 MB naraz. */
    private suspend fun paste(text: String, field: Pair<String?, Int>): Boolean {
        var start = 0
        while (start < text.length) {
            var end = minOf(start + PASTE_PART, text.length)
            // Nie rozcinamy emoji na pół
            if (end < text.length && text[end - 1].isHighSurrogate()) end--
            if (!pastePart(text.substring(start, end), field, last = end == text.length)) return false
            start = end
        }
        return true
    }

    private suspend fun pastePart(part: String, field: Pair<String?, Int>, last: Boolean): Boolean {
        repeat(PASTE_TRIES) {
            if (currentField() != field) return false // użytkownik przeszedł gdzie indziej
            val ic = currentInputConnection ?: return false
            if (ic.commitText(part, 1)) {
                // Odpowiedź na pytanie o tekst przychodzi dopiero, gdy aplikacja przyjmie ten kawałek
                if (!last) withContext(Dispatchers.Default) { ic.getTextBeforeCursor(1, 0) }
                return true
            }
            delay(PASTE_RETRY_MS)
        }
        return false
    }

    override fun onClipTogglePin(item: ClipItem) {
        val limit = prefs.clipLimit
        scope.launch { repo.setPinned(item.id, !item.pinned, limit) }
    }

    override fun onClipDelete(item: ClipItem) {
        scope.launch { repo.delete(item.id) }
    }

    // ----------------------------------------------------------- dyktowanie

    private fun toggleMic() {
        if (dictation.active) {
            dictation.stop()
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            Toast.makeText(this, "Zezwól aplikacji Klawiatura na użycie mikrofonu", Toast.LENGTH_LONG).show()
            startActivity(
                Intent(this, SettingsActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(SettingsActivity.EXTRA_REQUEST_MIC, true)
            )
            return
        }
        dictation.start()
    }

    override fun onDictationState(active: Boolean) {
        ui?.micActive = active
    }

    override fun onLevel(level: Float) {
        ui?.setMicLevel(level)
    }

    override fun onDictationError(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    override fun onPartial(text: String) {
        pendingPartial = text
        ui?.setDictationPreview(text)
    }

    override fun onFinal(text: String) {
        pendingPartial = ""
        ui?.setDictationPreview("")
        commitDictation(text)
    }

    /** Sesja skończyła się bez wyniku końcowego – wstaw ostatni wynik częściowy. */
    override fun onSegmentEnd() = flushPendingDictation()

    private fun flushPendingDictation() {
        val t = pendingPartial
        pendingPartial = ""
        ui?.setDictationPreview("")
        if (t.isNotBlank()) commitDictation(t)
    }

    private fun commitDictation(raw: String) {
        val ic = currentInputConnection ?: return
        val t = raw.trim()
        if (t.isEmpty()) return
        val before = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
        val prefix = if (before.isNotEmpty() && !before.last().isWhitespace()) " " else ""
        val body = if (shouldCapitalizeDictation(ic)) t.replaceFirstChar { it.titlecase(polish) } else t
        sendText(prefix + body)
        scheduleAutoShift()
    }

    private fun shouldCapitalizeDictation(ic: InputConnection): Boolean {
        val type = currentInputEditorInfo?.inputType ?: return false
        if ((type and InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT) return false
        when (type and InputType.TYPE_MASK_VARIATION) {
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_URI,
            InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_FILTER -> return false
        }
        return ic.getCursorCapsMode(TextUtils.CAP_MODE_SENTENCES) != 0
    }

    companion object {
        private const val DOUBLE_TAP_MS = 400L
        private const val CAPS_CHECK_DELAY_MS = 80L
        private const val KEY_FLAGS = KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE
        private const val MAX_TOTAL_PERCENT = 85
        private const val PASTE_PART = 50_000
        private const val PASTE_TRIES = 100
        private const val PASTE_RETRY_MS = 100L
    }
}

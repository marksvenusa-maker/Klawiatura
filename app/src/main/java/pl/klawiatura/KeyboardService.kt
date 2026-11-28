package pl.klawiatura

import android.Manifest
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.text.InputType
import android.text.TextUtils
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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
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
    private var clips: List<ClipEntry> = emptyList()
    private var lastCapturedClip: String? = null

    private var shift = ShiftState.OFF
    private var lastShiftTap = 0L

    // Stan bieżącej wypowiedzi w dyktowaniu.
    private var dictComposing = false
    private var dictPrefix = ""
    private var dictCapitalize = false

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
        dictComposing = false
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
        finishDictationSegment()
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
        val ic = currentInputConnection ?: return
        finishDictationSegment()
        val out = if (applyShift && shift != ShiftState.OFF) text.uppercase(polish) else text
        ic.commitText(out, 1)
        if (shift == ShiftState.ONCE) shift = ShiftState.OFF
        updateAutoShift()
    }

    private fun backspace() {
        val ic = currentInputConnection ?: return
        finishDictationSegment()
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        }
        updateAutoShift()
    }

    private fun enter() {
        val ic = currentInputConnection ?: return
        finishDictationSegment()
        val info = currentInputEditorInfo
        val action = (info?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        val noEnterAction = ((info?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        if (info != null && !noEnterAction &&
            action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED
        ) {
            ic.performEditorAction(action)
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }
        updateAutoShift()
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

    override fun onClipPaste(entry: ClipEntry) {
        val ic = currentInputConnection ?: return
        finishDictationSegment()
        ic.commitText(entry.text, 1)
        ui?.hideClipboard()
        updateAutoShift()
    }

    override fun onClipTogglePin(entry: ClipEntry) {
        val limit = prefs.clipLimit
        scope.launch { repo.setPinned(entry.id, !entry.pinned, limit) }
    }

    override fun onClipDelete(entry: ClipEntry) {
        scope.launch { repo.delete(entry.id) }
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

    private fun beginSegment(ic: InputConnection) {
        if (dictComposing) return
        val before = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
        dictPrefix = if (before.isNotEmpty() && !before.last().isWhitespace()) " " else ""
        dictCapitalize = shouldCapitalizeDictation(ic)
        dictComposing = true
    }

    private fun format(text: String): String {
        val t = text.trim()
        val body = if (dictCapitalize) t.replaceFirstChar { it.titlecase(polish) } else t
        return dictPrefix + body
    }

    override fun onPartial(text: String) {
        val ic = currentInputConnection ?: return
        beginSegment(ic)
        ic.setComposingText(format(text), 1)
    }

    override fun onFinal(text: String) {
        val ic = currentInputConnection ?: return
        beginSegment(ic)
        ic.commitText(format(text), 1)
        dictComposing = false
        updateAutoShift()
    }

    override fun onSegmentEnd() = finishDictationSegment()

    private fun finishDictationSegment() {
        if (!dictComposing) return
        dictComposing = false
        currentInputConnection?.finishComposingText()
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
        private const val MAX_TOTAL_PERCENT = 85
    }
}

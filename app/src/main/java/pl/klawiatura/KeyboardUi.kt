package pl.klawiatura

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.text.TextUtils
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.Locale
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/** Buduje i obsługuje widok klawiatury. Logika wpisywania jest w [KeyboardService]. */
@SuppressLint("ClickableViewAccessibility", "SetTextI18n")
class KeyboardUi(private val context: Context, private val listener: Listener) {

    interface Listener {
        fun onKey(key: Key)
        fun onPopupText(text: String)
        fun onFeedback()
        fun onSpaceLongPress()
        fun onClipPaste(entry: ClipEntry)
        fun onClipTogglePin(entry: ClipEntry)
        fun onClipDelete(entry: ClipEntry)
    }

    private val density = context.resources.displayMetrics.density
    private fun dp(v: Float) = (v * density).roundToInt()
    private val handler = Handler(Looper.getMainLooper())
    private val polish = Locale("pl", "PL")

    val root = FrameLayout(context)
    private val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    /** Pasek nad klawiszami: cienki gdy mikrofon wyłączony, z podglądem dyktowania gdy włączony. */
    private val micBar = TextView(context).apply {
        setSingleLine(true)
        ellipsize = TextUtils.TruncateAt.START
        gravity = Gravity.CENTER_VERTICAL
        setTextColor(Palette.TEXT)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
    }
    private var dictationPreview = ""
    private val keysContainer = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val clipPanel = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
    }
    private val clipTitle = TextView(context)
    private val clipEmpty = TextView(context)
    private val clipList = RecyclerView(context)
    private val clipAdapter = ClipAdapter(object : ClipAdapter.Callbacks {
        override fun onPaste(entry: ClipEntry) = listener.onClipPaste(entry)
        override fun onTogglePin(entry: ClipEntry) = listener.onClipTogglePin(entry)
        override fun onDelete(entry: ClipEntry) = listener.onClipDelete(entry)
        override fun onFeedback() = listener.onFeedback()
    })

    private val popup = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        visibility = View.GONE
        elevation = 8f * density
    }
    private var popupOwner: KeyView? = null
    private var popupItems: List<String> = emptyList()
    private var popupCellW = 0
    private var popupIndex = 0

    private val keyViews = mutableListOf<KeyView>()
    private val touch = KeyTouch()

    var showNumbers = false
        set(v) { if (field != v) { field = v; buildKeys() } }
    var fourRows = true
        set(v) { if (field != v) { field = v; buildKeys() } }
    var shift = ShiftState.OFF
        set(v) { field = v; refreshKeys() }
    var micActive = false
        set(v) { field = v; refreshKeys() }
    var enterLabel: String? = null
        set(v) { field = v; refreshKeys() }

    val isClipboardVisible get() = clipPanel.visibility == View.VISIBLE

    init {
        root.setBackgroundColor(Palette.BACKGROUND)
        column.addView(micBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(5f)))
        column.addView(keysContainer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(260f)))
        buildClipPanel()
        column.addView(clipPanel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(260f)))
        root.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(popup, FrameLayout.LayoutParams(0, 0, Gravity.TOP or Gravity.START))
        buildKeys()
    }

    /** Wysokość części z klawiszami (oraz panelu schowka) w pikselach. */
    fun setHeight(px: Int) {
        for (v in listOf(keysContainer, clipPanel)) {
            val lp = v.layoutParams
            if (lp.height != px) { lp.height = px; v.layoutParams = lp }
        }
    }

    // ---------------------------------------------------------------- klawisze

    private fun buildKeys() {
        hidePopup()
        keysContainer.removeAllViews()
        keyViews.clear()
        val letters = if (fourRows) Layouts.lettersFourRows else Layouts.letters
        val base = if (showNumbers) listOf(Layouts.numbers) + letters else letters
        // Schowek zawsze w prawym górnym rogu (w rzędzie cyfr albo w pierwszym rzędzie liter).
        val rows = listOf(base.first() + Key(KeyCode.CLIPBOARD)) + base.drop(1)
        for (row in rows) {
            val rowView = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for (key in row) {
                val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, key.weight)
                if (key.code == KeyCode.SPACER) {
                    rowView.addView(View(context), lp)
                    continue
                }
                val kv = KeyView(context, key)
                kv.setOnTouchListener(touch)
                kv.contentDescription = describe(key)
                rowView.addView(kv, lp)
                keyViews.add(kv)
            }
            keysContainer.addView(rowView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        keysContainer.setPadding(dp(2f), 0, dp(2f), dp(2f))
        refreshKeys()
    }

    private fun describe(key: Key) = when (key.code) {
        KeyCode.SHIFT -> "Shift"
        KeyCode.BACKSPACE -> "Usuń"
        KeyCode.ENTER -> "Enter"
        KeyCode.SPACE -> "Spacja"
        KeyCode.NUMBERS -> "Cyfry"
        KeyCode.MIC -> "Mikrofon"
        KeyCode.CLIPBOARD -> "Schowek"
        else -> key.text
    }

    private fun cased(s: String) = if (shift != ShiftState.OFF) s.uppercase(polish) else s

    private fun refreshKeys() {
        refreshMicBar()
        for (kv in keyViews) {
            val k = kv.key
            when (k.code) {
                KeyCode.CHAR -> {
                    kv.label = cased(k.text)
                    if (k.text[0].isLetter()) {
                        kv.hint = k.popup.firstOrNull { it[0].isLetter() }?.let { cased(it) }
                        kv.symbolHint = k.popup.firstOrNull { !it[0].isLetter() }
                    } else {
                        kv.hint = k.popup.firstOrNull()
                    }
                }
                KeyCode.SHIFT -> {
                    kv.icon = drawable(
                        when (shift) {
                            ShiftState.OFF -> R.drawable.ic_shift
                            ShiftState.ONCE -> R.drawable.ic_shift_on
                            ShiftState.LOCKED -> R.drawable.ic_caps_lock
                        }
                    )
                    kv.active = shift != ShiftState.OFF
                }
                KeyCode.BACKSPACE -> kv.icon = drawable(R.drawable.ic_backspace)
                KeyCode.ENTER -> {
                    val l = enterLabel
                    if (l == null) { kv.icon = drawable(R.drawable.ic_enter); kv.label = "" }
                    else { kv.icon = null; kv.label = l }
                    kv.active = l != null
                }
                KeyCode.SPACE -> {
                    kv.label = if (micActive) "● Słucham…" else "Polski"
                    kv.active = micActive
                    kv.activeColor = Palette.MIC_ACTIVE
                }
                KeyCode.NUMBERS -> {
                    kv.label = "123"
                    kv.active = showNumbers
                }
                KeyCode.MIC -> {
                    kv.icon = drawable(R.drawable.ic_mic)
                    kv.active = micActive
                    kv.activeColor = Palette.MIC_ACTIVE
                    if (!micActive) kv.level = 0f
                }
                KeyCode.CLIPBOARD -> kv.icon = drawable(R.drawable.ic_clipboard)
                KeyCode.SPACER -> Unit
            }
        }
    }

    fun setDictationPreview(text: String) {
        dictationPreview = text
        refreshMicBar()
    }

    private fun refreshMicBar() {
        val lp = micBar.layoutParams
        val h = if (micActive) dp(40f) else dp(5f)
        if (lp.height != h) { lp.height = h; micBar.layoutParams = lp }
        if (micActive) {
            micBar.setBackgroundColor(Palette.MIC_ACTIVE)
            micBar.setPadding(dp(12f), 0, dp(12f), 0)
            micBar.text = if (dictationPreview.isBlank()) "🎤  Słucham… mów" else "🎤  $dictationPreview"
        } else {
            micBar.setBackgroundColor(Palette.MIC_STRIP_IDLE)
            micBar.setPadding(0, 0, 0, 0)
            micBar.text = ""
            dictationPreview = ""
        }
    }

    fun setMicLevel(level: Float) {
        if (!micActive) return
        keyViews.firstOrNull { it.key.code == KeyCode.MIC }?.level = level
    }

    private fun drawable(res: Int) = ContextCompat.getDrawable(context, res)

    // ------------------------------------------------------------------ dotyk

    private inner class KeyTouch : View.OnTouchListener {
        override fun onTouch(v: View, ev: MotionEvent): Boolean {
            val kv = v as KeyView
            val key = kv.key
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    cancelPending(kv)
                    kv.isDown = true
                    kv.longFired = false
                    kv.repeatCount = 0
                    kv.downRawX = ev.rawX
                    listener.onFeedback()
                    if (key.repeatable) {
                        listener.onKey(key)
                        schedule(kv, REPEAT_START_MS) { repeat(kv) }
                    } else if (key.popup.isNotEmpty() || key.code == KeyCode.SPACE) {
                        schedule(kv, LONG_PRESS_MS) { longPress(kv) }
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    if (popupOwner === kv) updatePopupSelection(ev.rawX)
                }
                MotionEvent.ACTION_UP -> {
                    cancelPending(kv)
                    if (popupOwner === kv) {
                        val picked = popupItems.getOrNull(popupIndex)
                        hidePopup()
                        if (picked != null) listener.onPopupText(picked)
                    } else if (!key.repeatable && !kv.longFired) {
                        listener.onKey(key)
                    }
                    kv.isDown = false
                }
                MotionEvent.ACTION_CANCEL -> {
                    cancelPending(kv)
                    if (popupOwner === kv) hidePopup()
                    kv.isDown = false
                }
            }
            return true
        }
    }

    private fun schedule(kv: KeyView, delay: Long, block: () -> Unit) {
        val r = Runnable { kv.pending = null; block() }
        kv.pending = r
        handler.postDelayed(r, delay)
    }

    private fun cancelPending(kv: KeyView) {
        kv.pending?.let { handler.removeCallbacks(it) }
        kv.pending = null
    }

    private fun repeat(kv: KeyView) {
        if (!kv.isDown) return
        listener.onKey(kv.key)
        kv.repeatCount++
        schedule(kv, if (kv.repeatCount > 15) REPEAT_FAST_MS else REPEAT_MS) { repeat(kv) }
    }

    private fun longPress(kv: KeyView) {
        if (!kv.isDown) return
        kv.longFired = true
        listener.onFeedback()
        if (kv.key.code == KeyCode.SPACE) listener.onSpaceLongPress() else showPopup(kv)
    }

    // -------------------------------------------------- popup polskich znaków

    private fun showPopup(kv: KeyView) {
        val isLetter = kv.key.text.firstOrNull()?.isLetter() == true
        popupItems = kv.key.popup.map { if (isLetter) cased(it) else it }
        popup.removeAllViews()
        val cellW = max(kv.width, dp(52f))
        val cellH = kv.height
        popupCellW = cellW
        for (s in popupItems) {
            val tv = TextView(context).apply {
                text = s
                gravity = Gravity.CENTER
                setTextColor(Palette.TEXT)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, cellH * 0.5f)
            }
            popup.addView(tv, LinearLayout.LayoutParams(cellW, cellH))
        }
        val totalW = cellW * popupItems.size

        val keyLoc = IntArray(2).also { kv.getLocationInWindow(it) }
        val rootLoc = IntArray(2).also { root.getLocationInWindow(it) }
        val kx = keyLoc[0] - rootLoc[0]
        val ky = keyLoc[1] - rootLoc[1]
        var x = kx + (kv.width - cellW) / 2
        x = x.coerceAtMost(root.width - totalW).coerceAtLeast(0)
        val y = (ky - cellH).coerceAtLeast(0)

        val lp = FrameLayout.LayoutParams(totalW, cellH, Gravity.TOP or Gravity.START)
        lp.leftMargin = x
        lp.topMargin = y
        popup.layoutParams = lp
        popup.background = GradientDrawable().apply {
            setColor(Palette.POPUP)
            cornerRadius = 12f * density
        }
        popup.visibility = View.VISIBLE
        popupOwner = kv
        popupX = x
        updatePopupSelection(kv.downRawX)
    }

    private var popupX = 0

    private fun updatePopupSelection(rawX: Float) {
        if (popupItems.isEmpty()) return
        val rootScreen = IntArray(2).also { root.getLocationOnScreen(it) }
        val rel = rawX - rootScreen[0] - popupX
        popupIndex = floor(rel / popupCellW).toInt().coerceIn(0, popupItems.size - 1)
        for (i in 0 until popup.childCount) {
            val child = popup.getChildAt(i)
            child.background = if (i == popupIndex) GradientDrawable().apply {
                setColor(Palette.ACCENT)
                cornerRadius = 12f * density
            } else null
        }
    }

    private fun hidePopup() {
        popup.visibility = View.GONE
        popup.removeAllViews()
        popupOwner = null
        popupItems = emptyList()
    }

    // ---------------------------------------------------------------- schowek

    private fun buildClipPanel() {
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6f), dp(4f), dp(6f), dp(4f))
        }
        val back = TextView(context).apply {
            text = "⌨  ABC"
            gravity = Gravity.CENTER
            setTextColor(Palette.TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setPadding(dp(20f), 0, dp(20f), 0)
            background = GradientDrawable().apply {
                setColor(Palette.ACCENT)
                cornerRadius = 10f * density
            }
            setOnClickListener { listener.onFeedback(); hideClipboard() }
        }
        header.addView(back, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(52f)))
        clipTitle.apply {
            setTextColor(Palette.TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setPadding(dp(16f), 0, dp(8f), 0)
        }
        header.addView(clipTitle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        clipPanel.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val frame = FrameLayout(context)
        clipList.layoutManager = LinearLayoutManager(context)
        clipList.adapter = clipAdapter
        clipList.itemAnimator = null
        frame.addView(clipList, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        clipEmpty.apply {
            text = "Schowek jest pusty.\nSkopiuj dowolny tekst, a pojawi się tutaj."
            gravity = Gravity.CENTER
            setTextColor(Palette.HINT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        }
        frame.addView(clipEmpty, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        clipPanel.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setClips(emptyList())
    }

    fun setClips(list: List<ClipEntry>) {
        clipAdapter.submitList(list)
        clipEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        val pinned = list.count { it.pinned }
        clipTitle.text = "Schowek: ${list.size}" + if (pinned > 0) " (przypięte: $pinned)" else ""
    }

    fun showClipboard() {
        hidePopup()
        clipAdapter.collapse()
        keysContainer.visibility = View.GONE
        clipPanel.visibility = View.VISIBLE
        clipList.scrollToPosition(0)
    }

    fun hideClipboard() {
        clipAdapter.collapse()
        clipPanel.visibility = View.GONE
        keysContainer.visibility = View.VISIBLE
    }

    fun release() {
        handler.removeCallbacksAndMessages(null)
    }

    companion object {
        private const val LONG_PRESS_MS = 350L
        private const val REPEAT_START_MS = 400L
        private const val REPEAT_MS = 70L
        private const val REPEAT_FAST_MS = 35L
    }
}

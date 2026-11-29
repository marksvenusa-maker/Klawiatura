package pl.klawiatura

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.View
import kotlin.math.min

object Palette {
    val BACKGROUND = Color.parseColor("#1B1D21")
    val KEY = Color.parseColor("#3C4048")
    val KEY_FUNCTION = Color.parseColor("#2A2D33")
    val KEY_PRESSED = Color.parseColor("#6B7280")
    val TEXT = Color.WHITE
    val HINT = Color.parseColor("#AEB4BF")
    val ACCENT = Color.parseColor("#2F7DF6")
    val MIC_ACTIVE = Color.parseColor("#E53935")
    val MIC_STRIP_IDLE = Color.parseColor("#2A2D33")
    val POPUP = Color.parseColor("#50555F")
    val SYMBOL_HINT = Color.parseColor("#F2B84B")
}

/** Pojedynczy, rysowany ręcznie klawisz (duży napis + mała podpowiedź polskiego znaku). */
@SuppressLint("ViewConstructor")
class KeyView(context: Context, val key: Key) : View(context) {

    var label: String = ""
        set(v) { field = v; invalidate() }
    var hint: String? = null
        set(v) { field = v; invalidate() }
    /** Symbol dostępny pod przytrzymaniem (np. minus) – rysowany w lewym górnym rogu. */
    var symbolHint: String? = null
        set(v) { field = v; invalidate() }
    var icon: Drawable? = null
        set(v) { field = v?.mutate()?.apply { setTint(Palette.TEXT) }; invalidate() }
    var active: Boolean = false
        set(v) { field = v; invalidate() }
    var activeColor: Int = Palette.ACCENT
        set(v) { field = v; invalidate() }
    var isDown: Boolean = false
        set(v) { field = v; invalidate() }
    /** Poziom dźwięku 0..1 – pulsująca obwódka mikrofonu. */
    var level: Float = 0f
        set(v) { field = v; invalidate() }

    // Stan dotyku (obsługiwany przez KeyboardUi).
    internal var pending: Runnable? = null
    internal var longFired = false
    internal var repeatCount = 0
    internal var downRawX = 0f

    private val density = resources.displayMetrics.density
    private val gap = 3f * density
    private val radius = 10f * density
    private val rect = RectF()
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Palette.TEXT
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Palette.HINT
        textAlign = Paint.Align.RIGHT
    }
    private val symbolPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Palette.SYMBOL_HINT
        textAlign = Paint.Align.LEFT
    }

    override fun onDraw(canvas: Canvas) {
        rect.set(gap, gap, width - gap, height - gap)
        bgPaint.color = when {
            isDown -> Palette.KEY_PRESSED
            active -> activeColor
            key.isFunction -> Palette.KEY_FUNCTION
            else -> Palette.KEY
        }
        canvas.drawRoundRect(rect, radius, radius, bgPaint)

        if (active && level > 0.05f) {
            ringPaint.strokeWidth = (2f + 4f * level) * density
            ringPaint.alpha = (90 + 165 * level).toInt().coerceAtMost(255)
            val inset = ringPaint.strokeWidth / 2
            canvas.drawRoundRect(
                rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset,
                radius, radius, ringPaint
            )
        }

        icon?.let { d ->
            val size = (min(rect.width(), rect.height()) * 0.5f).toInt()
            val l = (rect.centerX() - size / 2f).toInt()
            val t = (rect.centerY() - size / 2f).toInt()
            d.setBounds(l, t, l + size, t + size)
            d.draw(canvas)
        }

        if (label.isNotEmpty()) {
            val base = if (label.length == 1) 0.52f else 0.34f
            textPaint.textSize = rect.height() * base
            val maxW = rect.width() * 0.88f
            val w = textPaint.measureText(label)
            if (w > maxW) textPaint.textSize *= maxW / w
            val y = rect.centerY() - (textPaint.ascent() + textPaint.descent()) / 2f
            canvas.drawText(label, rect.centerX(), y, textPaint)
        }

        hint?.let { h ->
            hintPaint.textSize = rect.height() * 0.24f
            canvas.drawText(h, rect.right - 6f * density, rect.top + hintPaint.textSize + 2f * density, hintPaint)
        }

        symbolHint?.let { h ->
            symbolPaint.textSize = rect.height() * 0.24f
            canvas.drawText(h, rect.left + 6f * density, rect.top + symbolPaint.textSize + 2f * density, symbolPaint)
        }
    }
}

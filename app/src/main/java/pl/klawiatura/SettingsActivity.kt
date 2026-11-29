package pl.klawiatura

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class SettingsActivity : Activity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var prefs: Prefs
    private lateinit var repo: ClipRepository

    private lateinit var micStatus: TextView
    private lateinit var btnMic: Button
    private lateinit var imeStatus: TextView
    private lateinit var btnPickIme: Button
    private lateinit var clipStats: TextView
    private lateinit var clipLimitEdit: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        prefs = Prefs(this)
        repo = ClipRepository(this)

        micStatus = findViewById(R.id.micStatus)
        btnMic = findViewById(R.id.btnMic)
        imeStatus = findViewById(R.id.imeStatus)
        btnPickIme = findViewById(R.id.btnPickIme)
        clipStats = findViewById(R.id.clipStats)
        clipLimitEdit = findViewById(R.id.clipLimitEdit)

        btnMic.setOnClickListener { requestMic() }
        findViewById<Button>(R.id.btnEnableIme).setOnClickListener {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        btnPickIme.setOnClickListener {
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
        }

        setupLayout()
        setupHeight()
        setupVibration()
        setupClipboard()

        if (intent?.getBooleanExtra(EXTRA_REQUEST_MIC, false) == true) requestMic()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent?.getBooleanExtra(EXTRA_REQUEST_MIC, false) == true) requestMic()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Po zamknięciu okna wyboru klawiatury aktywność nie przechodzi przez onResume.
        if (hasFocus) refreshStatus()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    // ------------------------------------------------------------ mikrofon

    private fun hasMic() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun requestMic() {
        if (hasMic()) {
            Toast.makeText(this, "Mikrofon jest już dozwolony", Toast.LENGTH_SHORT).show()
            return
        }
        val permanentlyDenied = prefs.micPermissionAsked &&
            !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
        if (permanentlyDenied) {
            Toast.makeText(this, "Włącz „Mikrofon” w Uprawnieniach aplikacji", Toast.LENGTH_LONG).show()
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
            )
        } else {
            prefs.micPermissionAsked = true
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_MIC) refreshStatus()
    }

    // ------------------------------------------------------------- status

    private fun refreshStatus() {
        if (hasMic()) {
            micStatus.text = "✅ Mikrofon dozwolony – dyktowanie działa."
            btnMic.isEnabled = false
        } else {
            micStatus.text = "❌ Brak dostępu do mikrofonu. Dyktowanie nie zadziała."
            btnMic.isEnabled = true
        }

        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val enabled = imm.enabledInputMethodList.any { it.packageName == packageName }
        val current = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
        val selected = current.startsWith("$packageName/")
        imeStatus.text = when {
            selected -> "✅ Klawiatura jest włączona i aktywna."
            enabled -> "⚠️ Klawiatura jest włączona, ale nieaktywna – naciśnij „Ustaw jako aktywną”."
            else -> "❌ Klawiatura nie jest włączona – naciśnij przycisk poniżej i włącz „Duża Klawiatura”."
        }
        btnPickIme.isEnabled = enabled
        refreshClipStats()
    }

    // ----------------------------------------------------------- ustawienia

    private fun setupLayout() {
        val sw = findViewById<Switch>(R.id.fourRowsSwitch)
        sw.isChecked = prefs.fourRows
        sw.setOnCheckedChangeListener { _, checked -> prefs.fourRows = checked }
        val term = findViewById<Switch>(R.id.keyEventsSwitch)
        term.isChecked = prefs.keyEventsMode
        term.setOnCheckedChangeListener { _, checked -> prefs.keyEventsMode = checked }
    }

    private fun setupHeight() {
        val label = findViewById<TextView>(R.id.heightLabel)
        val seek = findViewById<SeekBar>(R.id.heightSeek)
        seek.max = Prefs.MAX_HEIGHT - Prefs.MIN_HEIGHT
        seek.progress = prefs.heightPercent - Prefs.MIN_HEIGHT
        fun show(v: Int) { label.text = "Wysokość klawiszy: $v (domyślnie ${Prefs.DEFAULT_HEIGHT})" }
        show(prefs.heightPercent)
        seek.setOnSeekBarChangeListener(object : SimpleSeek() {
            override fun onProgressChanged(s: SeekBar?, progress: Int, fromUser: Boolean) {
                val v = progress + Prefs.MIN_HEIGHT
                prefs.heightPercent = v
                show(v)
            }
        })
    }

    private fun setupVibration() {
        val sw = findViewById<Switch>(R.id.vibrateSwitch)
        val label = findViewById<TextView>(R.id.vibrateLabel)
        val seek = findViewById<SeekBar>(R.id.vibrateSeek)
        sw.isChecked = prefs.vibrate
        seek.isEnabled = prefs.vibrate
        sw.setOnCheckedChangeListener { _, checked ->
            prefs.vibrate = checked
            seek.isEnabled = checked
        }
        seek.max = Prefs.MAX_VIBRATE_MS - Prefs.MIN_VIBRATE_MS
        seek.progress = prefs.vibrateMs - Prefs.MIN_VIBRATE_MS
        fun show(v: Int) { label.text = "Siła (długość) wibracji: $v ms" }
        show(prefs.vibrateMs)
        seek.setOnSeekBarChangeListener(object : SimpleSeek() {
            override fun onProgressChanged(s: SeekBar?, progress: Int, fromUser: Boolean) {
                val v = progress + Prefs.MIN_VIBRATE_MS
                prefs.vibrateMs = v
                show(v)
            }
        })
    }

    private fun setupClipboard() {
        clipLimitEdit.setText(prefs.clipLimit.toString())
        findViewById<Button>(R.id.btnSaveLimit).setOnClickListener {
            val value = clipLimitEdit.text.toString().toIntOrNull()
            if (value == null || value < Prefs.MIN_CLIP_LIMIT || value > Prefs.MAX_CLIP_LIMIT) {
                Toast.makeText(
                    this,
                    "Podaj liczbę od ${Prefs.MIN_CLIP_LIMIT} do ${Prefs.MAX_CLIP_LIMIT}",
                    Toast.LENGTH_LONG
                ).show()
                return@setOnClickListener
            }
            prefs.clipLimit = value
            scope.launch {
                repo.trim(value)
                refreshClipStats()
                Toast.makeText(this@SettingsActivity, "Zapisano limit: $value", Toast.LENGTH_SHORT).show()
            }
        }
        findViewById<Button>(R.id.btnClearClips).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Wyczyścić schowek?")
                .setMessage("Zostaną usunięte wszystkie nieprzypięte wpisy. Przypięte zostaną.")
                .setPositiveButton("Usuń") { _, _ ->
                    scope.launch { repo.clearUnpinned(); refreshClipStats() }
                }
                .setNegativeButton("Anuluj", null)
                .show()
        }
    }

    private fun refreshClipStats() {
        scope.launch {
            val total = repo.count()
            val pinned = repo.pinnedCount()
            clipStats.text = "W schowku: $total wpisów (przypiętych: $pinned), limit: ${prefs.clipLimit}"
        }
    }

    private abstract class SimpleSeek : SeekBar.OnSeekBarChangeListener {
        override fun onStartTrackingTouch(seekBar: SeekBar?) {}
        override fun onStopTrackingTouch(seekBar: SeekBar?) {}
    }

    companion object {
        const val EXTRA_REQUEST_MIC = "request_mic"
        private const val REQ_MIC = 1
    }
}

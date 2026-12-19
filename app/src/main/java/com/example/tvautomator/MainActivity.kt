package com.example.tvautomator

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.KeyEvent
import android.widget.*

class MainActivity : Activity() {

    private data class AppItem(val pkg: String, val label: String)

    private val handler = Handler(Looper.getMainLooper())
    private var countdown = -1 // -1 = sin cuenta regresiva

    private var pkgA = ""
    private var pkgB = ""
    private lateinit var summary: TextView
    private lateinit var btnRun: Button
    private lateinit var btnA: Button
    private lateinit var btnB: Button
    private lateinit var etSeq: EditText
    private lateinit var etKeyDelay: EditText
    private lateinit var etOpenDelay: EditText
    private lateinit var etAfterDelay: EditText
    private lateinit var etCloseDelay: EditText
    private lateinit var cbForce: CheckBox
    private lateinit var cbAuto: CheckBox
    private lateinit var logView: TextView

    private val tick = object : Runnable {
        override fun run() {
            if (countdown < 0) return
            if (countdown == 0) { countdown = -1; refresh(); startSequence(); return }
            summary.text = "⏱ Se ejecuta solo en $countdown s…  (tocá cualquier botón del control para cancelar)"
            countdown--
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val cfg = Config.load(this)
        pkgA = cfg.pkgA; pkgB = cfg.pkgB

        // ---------- Parte de arriba: un solo botón ----------
        summary = TextView(this).apply { textSize = 18f; setPadding(0, 16, 0, 16) }
        btnRun = Button(this).apply {
            text = "▶  EJECUTAR"
            textSize = 26f
            setPadding(0, 40, 0, 40)
            setOnClickListener { startSequence() }
        }

        // ---------- Configuración ----------
        btnA = Button(this).apply { setOnClickListener { pick("Elegí la app 1 (se abre primero)") { pkgA = it.pkg; refresh() } } }
        btnB = Button(this).apply { setOnClickListener { pick("Elegí la app 2 (se abre después)") { pkgB = it.pkg; refresh() } } }

        etSeq = EditText(this).apply {
            hint = "Teclas: UP, DOWN, LEFT, RIGHT, OK, BACK. DOWN*6-7 = 6 o 7 veces al azar"
            setText(cfg.sequence); setSingleLine()
        }
        etKeyDelay = num("Pausa entre teclas (ms)", cfg.keyDelayMs)
        etOpenDelay = num("Espera tras abrir la app 1 (ms)", cfg.openDelayMs)
        etAfterDelay = num("Espera tras la secuencia, antes de abrir la app 2 (ms)", cfg.afterSeqDelayMs)
        etCloseDelay = num("Espera tras abrir la app 2, antes de cerrar la app 1 (ms)", cfg.closeDelayMs)
        cbForce = CheckBox(this).apply { text = "Forzar cierre de la app 1"; isChecked = cfg.forceStopA }
        cbAuto = CheckBox(this).apply { text = "Ejecutar solo al abrir esta app (cuenta regresiva de 5 s)"; isChecked = cfg.autoRun }

        val btnAcc = Button(this).apply {
            text = "Activar servicio de accesibilidad (solo una vez)"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        val btnSave = Button(this).apply {
            text = "Guardar configuración"
            setOnClickListener {
                currentConfig().save(this@MainActivity)
                Toast.makeText(this@MainActivity, "Configuración guardada", Toast.LENGTH_SHORT).show()
                refresh()
            }
        }

        logView = TextView(this).apply { textSize = 14f }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(96, 48, 96, 48)
            addView(TextView(context).apply { text = "TV Automator"; textSize = 28f })
            addView(summary)
            addView(btnRun)
            addView(TextView(context).apply { text = "\n— Configuración —"; textSize = 20f })
            addView(btnA); addView(btnB)
            addView(TextView(context).apply { text = "Secuencia del control remoto:" })
            addView(etSeq); addView(etKeyDelay); addView(etOpenDelay); addView(etAfterDelay); addView(etCloseDelay)
            addView(cbForce); addView(cbAuto)
            addView(btnAcc); addView(btnSave)
            addView(TextView(context).apply { text = "\n— Registro de la última ejecución —"; textSize = 20f })
            addView(logView)
        }
        setContentView(ScrollView(this).apply { addView(col) })
        refresh()
        btnRun.requestFocus()

        // Ejecución automática al abrir la app (solo en un inicio nuevo)
        if (savedInstanceState == null && cfg.autoRun && cfg.pkgA.isNotEmpty() &&
            cfg.pkgB.isNotEmpty() && AutomationService.instance != null) {
            countdown = 5
            handler.post(tick)
        }
    }

    override fun onResume() {
        super.onResume()
        logView.text = RunLog.get(this).ifEmpty { "(todavía no se ejecutó nada)" }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // Cualquier tecla del control cancela la cuenta regresiva
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (countdown >= 0 && event.action == KeyEvent.ACTION_DOWN) {
            countdown = -1
            handler.removeCallbacks(tick)
            refresh()
        }
        return super.dispatchKeyEvent(event)
    }

    private fun num(hint: String, v: Long) = EditText(this).apply {
        this.hint = hint; setText(v.toString()); setSingleLine()
        inputType = InputType.TYPE_CLASS_NUMBER
    }

    private fun labelOf(pkg: String): String = if (pkg.isEmpty()) "(sin elegir)" else try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) { pkg }

    private fun refresh() {
        btnA.text = "App 1: ${labelOf(pkgA)}  (cambiar)"
        btnB.text = "App 2: ${labelOf(pkgB)}  (cambiar)"
        if (countdown >= 0) return
        summary.text = if (pkgA.isEmpty() || pkgB.isEmpty())
            "Primero configurá las dos apps (abajo)."
        else "${labelOf(pkgA)}  →  ${labelOf(pkgB)}"
    }

    private fun installedApps(): List<AppItem> {
        val map = LinkedHashMap<String, AppItem>()
        for (cat in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
            val i = Intent(Intent.ACTION_MAIN).addCategory(cat)
            for (ri in packageManager.queryIntentActivities(i, 0)) {
                val p = ri.activityInfo.packageName
                if (p != packageName) map.getOrPut(p) { AppItem(p, ri.loadLabel(packageManager).toString()) }
            }
        }
        return map.values.sortedBy { it.label.lowercase() }
    }

    private fun pick(title: String, onPick: (AppItem) -> Unit) {
        val apps = installedApps()
        AlertDialog.Builder(this).setTitle(title)
            .setItems(apps.map { it.label }.toTypedArray()) { _, which -> onPick(apps[which]) }
            .show()
    }

    private fun currentConfig() = Config(
        pkgA, pkgB, etSeq.text.toString(),
        etKeyDelay.text.toString().toLongOrNull() ?: 700,
        etOpenDelay.text.toString().toLongOrNull() ?: 5000,
        etAfterDelay.text.toString().toLongOrNull() ?: 3000,
        etCloseDelay.text.toString().toLongOrNull() ?: 10000,
        cbForce.isChecked,
        cbAuto.isChecked
    )

    private fun startSequence() {
        val cfg = currentConfig()
        if (cfg.pkgA.isEmpty() || cfg.pkgB.isEmpty()) {
            Toast.makeText(this, "Elegí las dos apps (abajo, en Configuración)", Toast.LENGTH_LONG).show(); return
        }
        if (AutomationService.parseSequence(cfg.sequence).isEmpty()) {
            Toast.makeText(this, "La secuencia de teclas es inválida", Toast.LENGTH_LONG).show(); return
        }
        cfg.save(this)
        val svc = AutomationService.instance
        if (svc == null) {
            Toast.makeText(this, "Activá el servicio de accesibilidad (abajo, una sola vez)", Toast.LENGTH_LONG).show(); return
        }
        svc.runSequence(cfg)
        finish() // cierra esta pantalla para no estorbar mientras corre la secuencia
    }
}

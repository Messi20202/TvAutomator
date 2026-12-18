package com.example.tvautomator

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.*

class MainActivity : Activity() {

    private data class AppItem(val pkg: String, val label: String)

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
    private lateinit var cbForce: CheckBox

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
            setOnClickListener { run() }
        }

        // ---------- Configuración (solo la primera vez o para cambiar algo) ----------
        btnA = Button(this).apply { setOnClickListener { pick("Elegí la app 1 (se abre primero)") { pkgA = it.pkg; refresh() } } }
        btnB = Button(this).apply { setOnClickListener { pick("Elegí la app 2 (se abre después)") { pkgB = it.pkg; refresh() } } }

        etSeq = EditText(this).apply {
            hint = "Teclas: UP, DOWN, LEFT, RIGHT, OK, BACK. DOWN*6-7 = 6 o 7 veces al azar"
            setText(cfg.sequence); setSingleLine()
        }
        etKeyDelay = num("Pausa entre teclas (ms)", cfg.keyDelayMs)
        etOpenDelay = num("Espera al abrir cada app (ms)", cfg.openDelayMs)
        etAfterDelay = num("Espera tras la secuencia, antes de abrir la app 2 (ms)", cfg.afterSeqDelayMs)
        cbForce = CheckBox(this).apply { text = "Forzar cierre de la app 1 al final"; isChecked = cfg.forceStopA }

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

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(96, 48, 96, 48)
            addView(TextView(context).apply { text = "TV Automator"; textSize = 28f })
            addView(summary)
            addView(btnRun)
            addView(TextView(context).apply {
                text = "\n— Configuración —"; textSize = 20f
            })
            addView(btnA); addView(btnB)
            addView(TextView(context).apply { text = "Secuencia del control remoto:" })
            addView(etSeq); addView(etKeyDelay); addView(etOpenDelay); addView(etAfterDelay); addView(cbForce)
            addView(btnAcc); addView(btnSave)
        }
        setContentView(ScrollView(this).apply { addView(col) })
        refresh()
        btnRun.requestFocus() // el control remoto cae directo en EJECUTAR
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
        cbForce.isChecked
    )

    private fun run() {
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
    }
}

package com.example.tvautomator

import android.accessibilityservice.AccessibilityService
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class AutomationService : AccessibilityService() {

    companion object {
        @Volatile var instance: AutomationService? = null
        private val FORCE_STOP_LABELS = listOf("Forzar detención", "Forzar detencion", "Forzar cierre", "Forzar parada", "Force stop")
        private val CONFIRM_LABELS = listOf("Aceptar", "OK", "Sí", "Forzar detención", "Force stop")

        private val KEYCODES = mapOf(
            "UP" to KeyEvent.KEYCODE_DPAD_UP, "DOWN" to KeyEvent.KEYCODE_DPAD_DOWN,
            "LEFT" to KeyEvent.KEYCODE_DPAD_LEFT, "RIGHT" to KeyEvent.KEYCODE_DPAD_RIGHT,
            "OK" to KeyEvent.KEYCODE_DPAD_CENTER, "BACK" to KeyEvent.KEYCODE_BACK,
            "HOME" to KeyEvent.KEYCODE_HOME
        )

        /**
         * "DOWN,OK,UP,DOWN*6-7,OK" -> DOWN, OK, UP, (DOWN x 6 o 7 al azar), OK
         * "DOWN*6" = exactamente 6 veces. "DOWN*6-7" = 6 o 7 veces al azar.
         */
        fun parseSequence(s: String): List<String> = s.split(",").map { it.trim().uppercase() }
            .filter { it.isNotEmpty() }
            .flatMap { tok ->
                if (tok.contains("*")) {
                    val (k, n) = tok.split("*", limit = 2)
                    val parts = n.trim().split("-")
                    val lo = parts[0].trim().toIntOrNull() ?: 1
                    val hi = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: lo
                    val count = if (hi > lo) (lo..hi).random() else lo
                    List(count) { k.trim() }
                } else listOf(tok)
            }
            .filter { it in KEYCODES }
    }

    @Volatile private var running = false
    private var rootOk: Boolean? = null

    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onDestroy() { instance = null; super.onDestroy() }

    private fun log(m: String) = RunLog.add(applicationContext, m)

    /**
     * Abre A -> espera 5 s -> teclas del control -> espera 3 s -> abre B
     * -> espera 10 s -> fuerza cierre de A -> vuelve a B (sin abrirla de nuevo).
     */
    fun runSequence(cfg: Config) {
        if (running) return
        running = true
        Thread {
            try {
                RunLog.clear(applicationContext)
                log("Inicio: ${cfg.pkgA} -> ${cfg.pkgB}")
                if (!launch(cfg.pkgA)) { log("ERROR: no pude abrir la app 1"); return@Thread }
                Thread.sleep(cfg.openDelayMs)

                val keys = parseSequence(cfg.sequence)
                log("Teclas (${keys.size}): ${keys.joinToString(" ")}")
                for (key in keys) {
                    val how = pressKey(key)
                    log("  tecla $key [$how]")
                    Thread.sleep(cfg.keyDelayMs)
                }
                Thread.sleep(cfg.afterSeqDelayMs)

                if (!launch(cfg.pkgB)) { log("ERROR: no pude abrir la app 2"); return@Thread }
                log("App 2 abierta")

                if (cfg.forceStopA) {
                    Thread.sleep(cfg.closeDelayMs)
                    forceStop(cfg.pkgA, cfg.pkgB)
                }
                log("Fin")
            } catch (e: Exception) {
                log("ERROR: ${e.message}")
            } finally {
                running = false
            }
        }.start()
    }

    private fun launch(pkg: String): Boolean {
        val i = packageManager.getLeanbackLaunchIntentForPackage(pkg)
            ?: packageManager.getLaunchIntentForPackage(pkg) ?: return false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(i)
        return true
    }

    // ---------- Simulación del control remoto ----------

    private fun pressKey(name: String): String {
        val code = KEYCODES[name] ?: return "?"
        // 1) Root: input keyevent
        if (rootOk != false) {
            rootOk = try {
                Runtime.getRuntime().exec(arrayOf("su", "-c", "input keyevent $code")).waitFor() == 0
            } catch (e: Exception) { false }
            if (rootOk == true) return "root"
        }
        // 2) Acciones globales de accesibilidad (D-pad en Android 13+)
        val global: Int? = when (name) {
            "BACK" -> GLOBAL_ACTION_BACK
            "HOME" -> GLOBAL_ACTION_HOME
            else -> if (Build.VERSION.SDK_INT >= 33) when (name) {
                "UP" -> GLOBAL_ACTION_DPAD_UP
                "DOWN" -> GLOBAL_ACTION_DPAD_DOWN
                "LEFT" -> GLOBAL_ACTION_DPAD_LEFT
                "RIGHT" -> GLOBAL_ACTION_DPAD_RIGHT
                "OK" -> GLOBAL_ACTION_DPAD_CENTER
                else -> null
            } else null
        }
        if (global != null) { performGlobalAction(global); return "global" }
        // 3) Android 12 o menor: mover el foco / hacer clic por accesibilidad
        moveFocus(name)
        return "foco"
    }

    private fun moveFocus(name: String) {
        val root = rootInActiveWindow ?: return
        val current = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: root.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
        if (name == "OK") {
            var n: AccessibilityNodeInfo? = current
            while (n != null && !n.isClickable) n = n.parent
            n?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            return
        }
        val dir = when (name) {
            "UP" -> View.FOCUS_UP; "DOWN" -> View.FOCUS_DOWN
            "LEFT" -> View.FOCUS_LEFT; else -> View.FOCUS_RIGHT
        }
        val target = if (current != null) current.focusSearch(dir) else firstFocusable(root)
        target?.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
    }

    private fun firstFocusable(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (n.isFocusable && n.isVisibleToUser) return n
        for (i in 0 until n.childCount) {
            val c = n.getChild(i) ?: continue
            firstFocusable(c)?.let { return it }
        }
        return null
    }

    // ---------- Cierre forzado ----------

    private fun forceStop(pkg: String, backTo: String) {
        log("Cerrando $pkg ...")
        try {
            if (Runtime.getRuntime().exec(arrayOf("su", "-c", "am force-stop $pkg")).waitFor() == 0) {
                log("Cerrada con root"); return
            }
        } catch (e: Exception) { /* sin root */ }

        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        Thread.sleep(2500)

        var closed = false
        if (clickByText(FORCE_STOP_LABELS, 10000, scroll = true)) {
            log("Pulsé 'Forzar detención'")
            Thread.sleep(1000)
            closed = clickByText(CONFIRM_LABELS, 5000, scroll = false)
            log(if (closed) "Confirmado" else "No encontré el botón para confirmar")
            Thread.sleep(1000)
        } else {
            log("NO encontré 'Forzar detención'. En pantalla: " + visibleTexts())
        }

        if (!closed) {
            // Plan B: matar procesos en segundo plano (no funciona con servicios en primer plano, como una VPN activa)
            try {
                (getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).killBackgroundProcesses(pkg)
                log("Plan B: killBackgroundProcesses")
            } catch (e: Exception) { log("Plan B falló: ${e.message}") }
        }
        returnTo(backTo)
    }

    /** Vuelve a la app 2 con BACK desde Ajustes, sin abrirla otra vez. */
    private fun returnTo(pkg: String) {
        repeat(5) {
            val cur = rootInActiveWindow?.packageName?.toString()
            if (cur == pkg) { log("De vuelta en la app 2"); return }
            if (cur != null && cur.contains("settings", ignoreCase = true)) {
                performGlobalAction(GLOBAL_ACTION_BACK)
            } else if (cur != null) {
                launch(pkg); Thread.sleep(1500); log("Volví a la app 2 (plan B)"); return
            }
            Thread.sleep(1000)
        }
        if (rootInActiveWindow?.packageName?.toString() != pkg) { launch(pkg); log("Volví a la app 2 (plan B)") }
    }

    private fun clickByText(labels: List<String>, timeoutMs: Long, scroll: Boolean): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        var scrolls = 0
        while (System.currentTimeMillis() < end) {
            val root = rootInActiveWindow
            if (root != null) {
                if (tryClick(root, labels)) return true
                if (scroll && scrolls < 8) {
                    val sc = findScrollable(root)
                    if (sc != null && sc.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) scrolls++
                }
            }
            Thread.sleep(500)
        }
        return false
    }

    private fun tryClick(root: AccessibilityNodeInfo, labels: List<String>): Boolean {
        for (label in labels) {
            for (n in root.findAccessibilityNodeInfosByText(label)) {
                var cur: AccessibilityNodeInfo? = n
                while (cur != null && !cur.isClickable) cur = cur.parent
                if (cur != null && cur.isEnabled && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
                if (cur == null && n.isEnabled && n.performAction(AccessibilityNodeInfo.ACTION_FOCUS)) {
                    Thread.sleep(300)
                    pressKey("OK")
                    return true
                }
            }
        }
        return false
    }

    private fun findScrollable(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (n.isScrollable) return n
        for (i in 0 until n.childCount) {
            val c = n.getChild(i) ?: continue
            findScrollable(c)?.let { return it }
        }
        return null
    }

    private fun visibleTexts(): String {
        val out = LinkedHashSet<String>()
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || out.size >= 30) return
            n.text?.toString()?.takeIf { it.isNotBlank() }?.let { out.add(it) }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(rootInActiveWindow)
        return out.joinToString(" | ")
    }
}

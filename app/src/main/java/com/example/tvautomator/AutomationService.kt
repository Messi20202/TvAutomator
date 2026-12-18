package com.example.tvautomator

import android.accessibilityservice.AccessibilityService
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
        private val FORCE_STOP_LABELS = listOf("Forzar detención", "Forzar cierre", "Forzar parada", "Force stop")
        private val CONFIRM_LABELS = listOf("Aceptar", "OK", "Forzar detención", "Force stop")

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

    /** Abre A -> manda teclas del control -> abre B -> (opcional) fuerza cierre de A. */
    fun runSequence(cfg: Config) {
        if (running) return
        running = true
        Thread {
            try {
                launch(cfg.pkgA)
                Thread.sleep(cfg.openDelayMs)

                for (key in parseSequence(cfg.sequence)) {
                    pressKey(key)
                    Thread.sleep(cfg.keyDelayMs)
                }
                Thread.sleep(cfg.afterSeqDelayMs)

                launch(cfg.pkgB)
                Thread.sleep(cfg.openDelayMs)

                if (cfg.forceStopA) {
                    forceStop(cfg.pkgA)
                    launch(cfg.pkgB)
                }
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

    private fun pressKey(name: String) {
        val code = KEYCODES[name] ?: return
        // 1) Root: input keyevent
        if (rootOk != false) {
            rootOk = try {
                Runtime.getRuntime().exec(arrayOf("su", "-c", "input keyevent $code")).waitFor() == 0
            } catch (e: Exception) { false }
            if (rootOk == true) return
        }
        // 2) Acciones globales de accesibilidad (Android 13+ para el D-pad)
        val global = when (name) {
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
        if (global != null) { performGlobalAction(global); return }
        // 3) Android 12 o menor: mover el foco / hacer clic por accesibilidad
        moveFocus(name)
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

    private fun forceStop(pkg: String) {
        try {
            if (Runtime.getRuntime().exec(arrayOf("su", "-c", "am force-stop $pkg")).waitFor() == 0) return
        } catch (e: Exception) { /* sin root */ }

        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        Thread.sleep(2000)
        if (clickByText(FORCE_STOP_LABELS, 6000)) {
            Thread.sleep(800)
            clickByText(CONFIRM_LABELS, 4000)
            Thread.sleep(800)
        }
    }

    private fun clickByText(labels: List<String>, timeoutMs: Long): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            val root = rootInActiveWindow
            if (root != null) {
                for (label in labels) {
                    for (n in root.findAccessibilityNodeInfosByText(label)) {
                        var cur: AccessibilityNodeInfo? = n
                        while (cur != null && !cur.isClickable) cur = cur.parent
                        if (cur != null && cur.isEnabled &&
                            cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
                    }
                }
            }
            Thread.sleep(300)
        }
        return false
    }
}

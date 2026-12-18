package com.example.tvautomator

import android.content.Context

data class Config(
    val pkgA: String,                                   // App que se abre primero
    val pkgB: String,                                   // App que se abre después
    val sequence: String = "DOWN,OK,UP,DOWN*6-7,OK",    // Teclas del control remoto (6-7 = al azar entre 6 y 7)
    val keyDelayMs: Long = 700,                         // Pausa entre teclas
    val openDelayMs: Long = 5000,                       // Espera a que cargue una app (5 s)
    val afterSeqDelayMs: Long = 3000,                   // Espera tras la secuencia, antes de abrir la app 2 (3 s)
    val forceStopA: Boolean = true                      // Forzar cierre de la app 1 al final
) {
    fun save(ctx: Context) = ctx.getSharedPreferences("cfg2", Context.MODE_PRIVATE).edit()
        .putString("a", pkgA).putString("b", pkgB).putString("seq", sequence)
        .putLong("kd", keyDelayMs).putLong("od", openDelayMs).putLong("ad", afterSeqDelayMs)
        .putBoolean("fs", forceStopA).apply()

    companion object {
        const val DEFAULT_SEQ = "DOWN,OK,UP,DOWN*6-7,OK"

        fun load(ctx: Context): Config {
            val p = ctx.getSharedPreferences("cfg2", Context.MODE_PRIVATE)
            return Config(
                p.getString("a", "") ?: "",
                p.getString("b", "") ?: "",
                p.getString("seq", DEFAULT_SEQ) ?: DEFAULT_SEQ,
                p.getLong("kd", 700), p.getLong("od", 5000), p.getLong("ad", 3000),
                p.getBoolean("fs", true)
            )
        }
    }
}

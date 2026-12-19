package com.example.tvautomator

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Registro simple de la última ejecución, para ver qué pasó paso a paso. */
object RunLog {
    private const val KEY = "log"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("runlog", Context.MODE_PRIVATE)

    @Synchronized fun clear(ctx: Context) { prefs(ctx).edit().remove(KEY).apply() }

    @Synchronized fun add(ctx: Context, msg: String) {
        val t = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val cur = prefs(ctx).getString(KEY, "") ?: ""
        prefs(ctx).edit().putString(KEY, (cur + "$t  $msg\n").takeLast(6000)).apply()
    }

    fun get(ctx: Context): String = prefs(ctx).getString(KEY, "") ?: ""
}

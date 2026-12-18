package com.termuxlite.app.terminal

import android.content.ClipboardManager
import android.content.Context
import org.json.JSONArray

object ClipboardHistoryManager {
    private const val PREFS = "termuxlite_clipboard"
    private const val KEY = "history_json"
    private const val MAX_ITEMS = 10
    private const val MAX_CHARS = 4000

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun getHistory(context: Context): List<String> {
        val raw = prefs(context).getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.optString(i)
                    if (!item.isNullOrBlank()) add(item)
                }
            }
        }.getOrElse { emptyList() }
    }

    @Synchronized
    fun add(context: Context, text: String) {
        val normalized = text.take(MAX_CHARS)
        if (normalized.isBlank()) return
        val current = getHistory(context).toMutableList()
        current.removeAll { it == normalized }
        current.add(0, normalized)
        val trimmed = current.take(MAX_ITEMS)
        prefs(context).edit().putString(KEY, JSONArray(trimmed).toString()).apply()
    }

    @Synchronized
    fun remove(context: Context, text: String) {
        val current = getHistory(context).toMutableList()
        val changed = current.removeAll { it == text }
        if (changed) {
            prefs(context).edit().putString(KEY, JSONArray(current.take(MAX_ITEMS)).toString()).apply()
        }
    }

    @Synchronized
    fun clear(context: Context) {
        prefs(context).edit().remove(KEY).apply()
    }

    fun captureSystemClipboard(context: Context) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = runCatching {
            cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
        }.getOrNull() ?: return
        add(context, clip)
    }
}

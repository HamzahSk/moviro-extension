package com.moviro

import android.app.AlertDialog
import android.content.Context
import com.moviro.lib.xvideosextractor.XvideosMode
import com.moviro.lib.xvideosextractor.XvideosSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Persists the chosen content mode and the site session cookies in app-private
 * storage. The cookies belong to xvideos.com only; nothing is sent to the CDN.
 */
class XvideosPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var mode: XvideosMode
        get() = XvideosMode.fromId(prefs.getString(KEY_MODE, null))
        set(value) {
            prefs.edit().putString(KEY_MODE, value.id).apply()
        }

    var cookies: String
        get() = prefs.getString(KEY_COOKIES, "").orEmpty()
        set(value) {
            prefs.edit().putString(KEY_COOKIES, value).apply()
        }

    fun show(context: Context, session: () -> XvideosSession) {
        val modes = XvideosMode.entries
        val labels = modes.map { it.label }.toTypedArray()
        val selected = modes.indexOf(mode).coerceAtLeast(0)
        AlertDialog.Builder(context)
            .setTitle("XVideos content mode")
            .setMessage(
                "The mode is applied through the xvideos.com session cookie, so new, " +
                    "search, tags and related videos follow it. If the site cannot switch " +
                    "the session, the saved choice is retried on the next request.",
            )
            .setSingleChoiceItems(labels, selected) { dialog, which ->
                val chosen = modes[which]
                mode = chosen
                dialog.dismiss()
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    val current = session()
                    runCatching { current.ensureMode(chosen) }
                    runCatching { cookies = current.exportedCookies() }
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    companion object {
        private const val PREFS = "XVideos"
        private const val KEY_MODE = "mode"
        private const val KEY_COOKIES = "cookies"
    }
}

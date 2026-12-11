package com.moviro

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import com.lagradost.cloudstream3.MainActivity
import com.moviro.lib.xvideosextractor.XvideosMode
import com.moviro.lib.xvideosextractor.XvideosSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class XvideosSyncStatus { APPLIED, RETRY }

/**
 * Persists the chosen content mode and the site session cookies in app-private
 * storage. The cookies belong to xvideos.com only; nothing is sent to the CDN.
 */
class XvideosPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Plugin-lifetime scope: a dismissed dialog must not cancel a pending sync. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncMutex = Mutex()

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

    /**
     * Orientation of the persisted cookie session. Lesbian never becomes an
     * orientation, so a stored value that does not switch is ignored.
     */
    val storedOrientation: XvideosMode?
        get() = prefs.getString(KEY_ORIENTATION, null)
            ?.let { XvideosMode.fromId(it) }
            ?.takeIf { it.switchesOrientation }

    /**
     * Applies the saved preference to the site session. A newer choice made while
     * a switch is in flight wins: the loop re-reads the preference and switches
     * again, and [XvideosSession] keeps a stale response from overwriting cookies.
     */
    suspend fun syncSession(sessionProvider: () -> XvideosSession): XvideosSyncStatus =
        syncMutex.withLock {
            repeat(MAX_SYNC_ATTEMPTS) {
                val requested = mode
                val session = sessionProvider()
                val applied = runCatching { session.ensureMode(requested) }
                // Keep whatever the site accepted so a restart can reuse it.
                runCatching { cookies = session.exportedCookies() }
                runCatching {
                    prefs.edit().putString(KEY_ORIENTATION, session.orientationMode.id).apply()
                }
                if (applied.isFailure) return@withLock XvideosSyncStatus.RETRY
                if (mode == requested) return@withLock XvideosSyncStatus.APPLIED
            }
            // The user kept changing the choice while switching: report honestly so
            // the next request (and the UI) retries instead of claiming success.
            XvideosSyncStatus.RETRY
        }

    /**
     * Opens the one-page settings sheet. Returns false when no activity-backed
     * context is available so the caller can show a visible error instead of
     * failing silently.
     */
    fun show(context: Context, session: () -> XvideosSession): Boolean {
        val host = context.findActivity() ?: return false
        val density = host.resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()
        fun rounded(color: Int, radius: Int): GradientDrawable = GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius * density
        }

        val dialog = Dialog(host)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(SURFACE, 18)
            setPadding(dp(20), dp(18), dp(20), dp(12))
        }

        root.addView(
            TextView(host).apply {
                text = "Preferensi konten"
                textSize = 20f
                setTextColor(TEXT)
                setTypeface(typeface, Typeface.BOLD)
            },
        )
        root.addView(
            TextView(host).apply {
                text = "Pilih konten yang ditampilkan XVideos. Pilihan ini juga dipakai untuk " +
                    "beranda, pencarian, dan rekomendasi berikutnya. Lesbian memakai daftar " +
                    "tag, jadi hasil pencarian tetap mengikuti pengaturan situs."
                textSize = 13f
                setTextColor(SUBTEXT)
                setPadding(0, dp(8), 0, dp(14))
            },
        )

        val current = mode
        val group = RadioGroup(host).apply { orientation = RadioGroup.VERTICAL }
        val options = LinkedHashMap<Int, XvideosMode>()
        XvideosMode.entries.forEach { option ->
            val id = View.generateViewId()
            options[id] = option
            group.addView(
                RadioButton(host).apply {
                    this.id = id
                    text = option.label
                    textSize = 16f
                    setTextColor(TEXT)
                    isFocusable = true
                    minHeight = dp(48)
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            if (option == current) group.check(id)
        }
        root.addView(group)

        val actions = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(14), 0, 0)
        }
        fun actionButton(label: String, primary: Boolean, onClick: () -> Unit): Button =
            Button(host).apply {
                text = label
                isAllCaps = false
                textSize = 14f
                minWidth = dp(96)
                setTextColor(if (primary) ON_ACCENT else TEXT)
                background = rounded(if (primary) ACCENT else SURFACE_HIGH, 12)
                setOnClickListener { onClick() }
            }

        actions.addView(
            actionButton("Tutup", primary = false) { dialog.dismiss() },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(48),
            ).apply { rightMargin = dp(8) },
        )
        actions.addView(
            actionButton("Simpan", primary = true) {
                val chosen = options[group.checkedRadioButtonId]
                if (chosen != null) {
                    mode = chosen
                    dialog.dismiss()
                    syncAfterChange(host, session)
                }
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)),
        )
        root.addView(actions)

        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(
                (host.resources.displayMetrics.widthPixels * 0.92f).toInt(),
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        dialog.setOnShowListener {
            group.findViewById<RadioButton>(group.checkedRadioButtonId)?.requestFocus()
        }
        dialog.show()
        return true
    }

    private fun syncAfterChange(context: Context, session: () -> XvideosSession) {
        val appContext = context.applicationContext
        scope.launch {
            val status = runCatching { syncSession(session) }
                .getOrDefault(XvideosSyncStatus.RETRY)
            withContext(Dispatchers.Main) {
                val message = when (status) {
                    XvideosSyncStatus.APPLIED -> "Preferensi konten disimpan"
                    XvideosSyncStatus.RETRY ->
                        "Preferensi disimpan, tetapi sesi situs belum tersinkron. " +
                            "Akan dicoba lagi saat konten dimuat."
                }
                runCatching { Toast.makeText(appContext, message, Toast.LENGTH_LONG).show() }
                if (status == XvideosSyncStatus.APPLIED) {
                    runCatching { MainActivity.reloadHomeEvent.invoke(true) }
                }
            }
        }
    }

    companion object {
        private const val MAX_SYNC_ATTEMPTS = 3

        private const val SURFACE = 0xFF1C1C1E.toInt()
        private const val SURFACE_HIGH = 0xFF2C2C2E.toInt()
        private const val TEXT = 0xFFFFFFFF.toInt()
        private const val SUBTEXT = 0xFFB0B0B5.toInt()
        private const val ACCENT = 0xFF0A84FF.toInt()
        private const val ON_ACCENT = 0xFFFFFFFF.toInt()

        private const val PREFS = "XVideos"
        private const val KEY_MODE = "mode"
        private const val KEY_COOKIES = "cookies"
        private const val KEY_ORIENTATION = "orientation"
    }
}

/** Walks wrappers so the dialog is hosted by the activity window, not the app context. */
private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}

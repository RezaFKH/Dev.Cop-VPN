package app.devcop.app.data

import android.content.Context
import app.devcop.app.ui.AppLanguage

/** Non-secret UI preferences. Aether identity secrets live in its mode-0600 app-private file. */
class Prefs private constructor(context: Context) {

    private val prefs =
        context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    var deviceName: String
        get() = prefs.getString(KEY_DEVICE_NAME, "") ?: ""
        set(value) = prefs.edit().putString(KEY_DEVICE_NAME, value.trim()).apply()

    var tosAccepted: Boolean
        get() = prefs.getBoolean(KEY_TOS_ACCEPTED, false)
        set(value) = prefs.edit().putBoolean(KEY_TOS_ACCEPTED, value).apply()

    /** Manual endpoint override, e.g. "162.159.198.1". Empty = registered endpoint. */
    var endpointOverride: String
        get() = prefs.getString(KEY_ENDPOINT_OVERRIDE, "") ?: ""
        set(value) = prefs.edit().putString(KEY_ENDPOINT_OVERRIDE, value.trim()).apply()

    var language: AppLanguage
        get() = AppLanguage.fromTag(prefs.getString(KEY_LANGUAGE, AppLanguage.SYSTEM.tag)!!)
        set(value) = prefs.edit().putString(KEY_LANGUAGE, value.tag).apply()

    var lastScannedBest: String?
        get() = prefs.getString(KEY_LAST_BEST, null)
        set(value) = prefs.edit().putString(KEY_LAST_BEST, value).apply()

    companion object {
        private const val FILE_NAME = "devcop_prefs"
        private const val KEY_DEVICE_NAME = "device_name"
        private const val KEY_TOS_ACCEPTED = "tos_accepted"
        private const val KEY_ENDPOINT_OVERRIDE = "endpoint_override"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_LAST_BEST = "last_scanned_best"

        @Volatile private var instance: Prefs? = null

        fun get(context: Context): Prefs =
            instance ?: synchronized(this) {
                instance ?: Prefs(context).also { instance = it }
            }
    }
}

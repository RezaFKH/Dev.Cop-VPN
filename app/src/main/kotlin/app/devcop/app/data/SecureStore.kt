package app.devcop.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONObject
import app.devcop.app.model.WarpDeviceConfig

/**
 * Keystore-backed storage for registration secrets (device private key, id,
 * access token). Values are encrypted with AES-256-GCM; the file is excluded
 * from backups (see res/xml/backup_rules.xml and AndroidManifest allowBackup).
 */
class SecureStore private constructor(context: Context) {

    private val prefs: SharedPreferences = EncryptedSharedPreferences.create(
        context.applicationContext,
        FILE_NAME,
        MasterKey.Builder(context.applicationContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    fun save(config: WarpDeviceConfig) {
        prefs.edit().putString(KEY_CONFIG, config.toJson().toString()).apply()
    }

    fun load(): WarpDeviceConfig? {
        val raw = prefs.getString(KEY_CONFIG, null) ?: return null
        return try {
            WarpDeviceConfig.fromJson(JSONObject(raw))
        } catch (_: Exception) {
            null
        }
    }

    fun hasIdentity(): Boolean = prefs.contains(KEY_CONFIG)

    fun clear() {
        prefs.edit().remove(KEY_CONFIG).apply()
    }

    companion object {
        private const val FILE_NAME = "secure_registration"
        private const val KEY_CONFIG = "warp_device_config"

        @Volatile private var instance: SecureStore? = null

        fun get(context: Context): SecureStore =
            instance ?: synchronized(this) {
                instance ?: SecureStore(context).also { instance = it }
            }
    }
}

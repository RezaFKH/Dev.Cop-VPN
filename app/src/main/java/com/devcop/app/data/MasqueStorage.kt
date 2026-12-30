package com.devcop.app.data

import android.content.Context
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class MasqueStorage(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    private val accountFile: File get() = File(context.filesDir, "masque_account.json")
    private val settingsFile: File get() = File(context.filesDir, "vpn_settings.json")
    private val endpointsFile: File get() = File(context.filesDir, "scanned_endpoints.json")

    @Synchronized
    fun loadAccount(): MasqueAccount? {
        return runCatching {
            if (!accountFile.exists()) return null
            val raw = accountFile.readText()
            if (raw.isBlank()) return null
            if (SecureAccountCipher.isEncrypted(raw)) {
                val decrypted = SecureAccountCipher.decrypt(raw)
                json.decodeFromString<MasqueAccount>(decrypted)
            } else {
                val legacy = json.decodeFromString<MasqueAccount>(raw)
                // Migrate legacy plaintext credentials to Android Keystore-encrypted storage
                runCatching { saveAccount(legacy) }
                legacy
            }
        }.getOrNull()
    }

    @Synchronized
    fun saveAccount(account: MasqueAccount) {
        val plaintext = json.encodeToString(account)
        val encrypted = SecureAccountCipher.encrypt(plaintext)
        val tmpFile = File(context.filesDir, "masque_account.json.tmp")
        tmpFile.writeText(encrypted)
        if (!tmpFile.renameTo(accountFile)) {
            accountFile.writeText(encrypted)
            runCatching { tmpFile.delete() }
        }
    }

    @Synchronized
    fun loadSettings(): VpnSettings {
        return runCatching {
            if (!settingsFile.exists()) return VpnSettings()
            val loaded = json.decodeFromString<VpnSettings>(settingsFile.readText())
            loaded.copy(
                protocolVersion = if (loaded.protocolVersion == "HTTP/3 & HTTP/2 MASQUE") {
                    "HTTP/3 & HTTP/2"
                } else {
                    loaded.protocolVersion
                },
                masqueSni = loaded.masqueSni.ifBlank { com.devcop.app.masque.MasqueTlsConfig.DEFAULT_MASQUE_SNI },
                nat64Prefix = com.devcop.app.masque.Nat64Config.normalizePrefix(loaded.nat64Prefix)
                    ?: com.devcop.app.masque.Nat64Config.WELL_KNOWN_PREFIX
            )
        }.getOrElse { VpnSettings() }
    }

    @Synchronized
    fun saveSettings(settings: VpnSettings) {
        settingsFile.writeText(json.encodeToString(settings))
    }

    @Synchronized
    fun loadEndpoints(): List<ScannedEndpoint> {
        return runCatching {
            if (!endpointsFile.exists()) return emptyList()
            json.decodeFromString<List<ScannedEndpoint>>(endpointsFile.readText())
        }.getOrElse { emptyList() }
    }

    @Synchronized
    fun saveEndpoints(endpoints: List<ScannedEndpoint>) {
        endpointsFile.writeText(json.encodeToString(endpoints))
    }
}

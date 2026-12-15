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
            json.decodeFromString<MasqueAccount>(accountFile.readText())
        }.getOrNull()
    }

    @Synchronized
    fun saveAccount(account: MasqueAccount) {
        accountFile.writeText(json.encodeToString(account))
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
                masqueSni = loaded.masqueSni.ifBlank { com.devcop.app.masque.MasqueTlsConfig.DEFAULT_MASQUE_SNI }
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

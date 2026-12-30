package com.devcop.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.devcop.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.net.URL
import java.util.Locale
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.coroutineContext

@Serializable
data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String = "",
    @SerialName("name") val name: String = "",
    @SerialName("body") val body: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    @SerialName("draft") val draft: Boolean = false,
    @SerialName("prerelease") val prerelease: Boolean = false,
    @SerialName("assets") val assets: List<GitHubAssetDto> = emptyList()
)

@Serializable
data class GitHubAssetDto(
    @SerialName("name") val name: String = "",
    @SerialName("browser_download_url") val browserDownloadUrl: String = "",
    @SerialName("size") val size: Long = 0L,
    @SerialName("content_type") val contentType: String = ""
)

data class AppUpdateInfo(
    val versionName: String,
    val tagName: String,
    val releaseTitle: String,
    val releaseNotes: String,
    val apkDownloadUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long,
    val releasePageUrl: String
)

sealed class UpdateCheckResult {
    data class UpdateAvailable(val info: AppUpdateInfo) : UpdateCheckResult()
    data class UpToDate(val currentVersion: String) : UpdateCheckResult()
}

object AppUpdateManager {

    const val GITHUB_OWNER = "RezaFKH"
    const val GITHUB_REPO = "Dev.Cop-VPN"
    const val LATEST_RELEASE_API_URL =
        "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"
    const val RELEASES_PAGE_URL =
        "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"

    private const val UPDATES_SUBDIR = "updates"
    private const val CONNECT_TIMEOUT_MS = 12_000
    private const val READ_TIMEOUT_MS = 20_000
    private const val DOWNLOAD_READ_TIMEOUT_MS = 30_000
    private const val MAX_REDIRECTS = 5
    private const val COPY_BUFFER_SIZE = 16 * 1024
    private const val PROGRESS_EMIT_INTERVAL_MS = 80L

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val allowedHosts = setOf(
        "api.github.com",
        "github.com"
    )

    private val knownAbiTokens = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")

    suspend fun checkLatestRelease(
        currentVersion: String = BuildConfig.VERSION_NAME
    ): Result<UpdateCheckResult> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = openGitHubHttpsConnection(
                rawUrl = LATEST_RELEASE_API_URL,
                readTimeoutMs = READ_TIMEOUT_MS,
                headers = mapOf(
                    "Accept" to "application/vnd.github+json",
                    "X-GitHub-Api-Version" to "2022-11-28"
                )
            )
            try {
                val code = conn.responseCode
                if (code == 404) {
                    return@runCatching UpdateCheckResult.UpToDate(normalizeVersion(currentVersion))
                }
                if (code == 403 || code == 429) {
                    throw IOException("GitHub rate limit reached. Please try again later.")
                }
                if (code !in 200..299) {
                    throw IOException("Failed to check updates (HTTP $code).")
                }
                val payload = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val release = parseReleaseJson(payload)
                if (release.draft || release.prerelease) {
                    return@runCatching UpdateCheckResult.UpToDate(normalizeVersion(currentVersion))
                }

                val remoteVersion = normalizeVersion(release.tagName.ifBlank { release.name })
                if (remoteVersion.isBlank() || compareVersions(remoteVersion, currentVersion) <= 0) {
                    return@runCatching UpdateCheckResult.UpToDate(normalizeVersion(currentVersion))
                }

                val apkAsset = selectBestApkAsset(release.assets, Build.SUPPORTED_ABIS.toList())
                    ?: throw IOException("Release $remoteVersion does not include an APK download.")

                UpdateCheckResult.UpdateAvailable(
                    AppUpdateInfo(
                        versionName = remoteVersion,
                        tagName = release.tagName.ifBlank { remoteVersion },
                        releaseTitle = release.name.ifBlank { "v$remoteVersion" },
                        releaseNotes = formatReleaseNotes(release.body),
                        apkDownloadUrl = apkAsset.browserDownloadUrl,
                        apkFileName = sanitizeFileName(apkAsset.name, remoteVersion),
                        apkSizeBytes = apkAsset.size,
                        releasePageUrl = release.htmlUrl.takeIf { isTrustedGitHubHttpsUrl(it) } ?: RELEASES_PAGE_URL
                    )
                )
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun downloadApk(
        context: Context,
        info: AppUpdateInfo,
        onProgress: (bytesDownloaded: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val updatesDir = File(context.cacheDir, UPDATES_SUBDIR).apply { mkdirs() }
        // Clean up any stale APK or partial downloads before starting a fresh one.
        updatesDir.listFiles()?.forEach { old ->
            runCatching { old.delete() }
        }

        val finalFile = File(updatesDir, info.apkFileName)
        val partFile = File(updatesDir, "${info.apkFileName}.part")

        var activeConn: HttpsURLConnection? = null
        try {
            val conn = openGitHubHttpsConnection(
                rawUrl = info.apkDownloadUrl,
                readTimeoutMs = DOWNLOAD_READ_TIMEOUT_MS,
                headers = mapOf("Accept" to "application/octet-stream")
            )
            activeConn = conn

            val code = conn.responseCode
            if (code !in 200..299) {
                throw IOException("Download failed (HTTP $code).")
            }

            val headerLength = conn.contentLengthLong
            val totalBytes = when {
                headerLength > 0L -> headerLength
                info.apkSizeBytes > 0L -> info.apkSizeBytes
                else -> -1L
            }

            var downloaded = 0L
            var lastEmitMs = 0L
            onProgress(0L, totalBytes)

            conn.inputStream.use { input ->
                FileOutputStream(partFile).use { output ->
                    val buffer = ByteArray(COPY_BUFFER_SIZE)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmitMs >= PROGRESS_EMIT_INTERVAL_MS || (totalBytes > 0L && downloaded >= totalBytes)) {
                            lastEmitMs = now
                            onProgress(downloaded, totalBytes)
                        }
                    }
                    output.fd.sync()
                }
            }

            if (downloaded <= 0L) {
                throw IOException("Downloaded file is empty.")
            }
            if (headerLength > 0L && downloaded < headerLength) {
                throw IOException("Download incomplete ($downloaded / $headerLength bytes).")
            }
            if (!isValidApkZipHeader(partFile)) {
                throw IOException("Downloaded file is not a valid Android APK.")
            }

            onProgress(downloaded, if (totalBytes > 0L) totalBytes else downloaded)

            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }

            Result.success(finalFile)
        } catch (t: Throwable) {
            runCatching { partFile.delete() }
            runCatching { finalFile.delete() }
            if (t is kotlinx.coroutines.CancellationException) throw t
            Result.failure(t)
        } finally {
            runCatching { activeConn?.disconnect() }
        }
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return context.packageManager.canRequestPackageInstalls()
    }

    fun createUnknownSourcesSettingsIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        )
    }

    fun createInstallIntent(context: Context, apkFile: File): Intent {
        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    internal fun parseReleaseJson(rawJson: String): GitHubReleaseDto =
        json.decodeFromString(GitHubReleaseDto.serializer(), rawJson)

    internal fun isTrustedGitHubHttpsUrl(rawUrl: String): Boolean {
        if (rawUrl.isBlank()) return false
        return runCatching {
            val uri = URI(rawUrl.trim())
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            val host = uri.host?.lowercase(Locale.ROOT) ?: return false
            scheme == "https" && (host in allowedHosts || host.endsWith(".githubusercontent.com"))
        }.getOrDefault(false)
    }

    internal fun selectBestApkAsset(
        assets: List<GitHubAssetDto>,
        supportedAbis: List<String> = emptyList()
    ): GitHubAssetDto? {
        val candidates = assets.filter { asset ->
            asset.name.trim().lowercase(Locale.ROOT).endsWith(".apk") &&
                isTrustedGitHubHttpsUrl(asset.browserDownloadUrl)
        }
        if (candidates.isEmpty()) return null
        if (candidates.size == 1) return candidates.first()

        // Prefer ABI-specific APK matching device priority order.
        for (abi in supportedAbis) {
            val normalizedAbi = abi.lowercase(Locale.ROOT)
            val match = candidates.firstOrNull { it.name.lowercase(Locale.ROOT).contains(normalizedAbi) }
            if (match != null) return match
        }
        // Next prefer universal APK (either named universal or mentioning no specific ABI token).
        candidates.firstOrNull { it.name.lowercase(Locale.ROOT).contains("universal") }?.let { return it }
        candidates.firstOrNull { asset ->
            val lower = asset.name.lowercase(Locale.ROOT)
            knownAbiTokens.none { token -> lower.contains(token) }
        }?.let { return it }

        return candidates.first()
    }

    internal fun normalizeVersion(raw: String): String {
        return raw.trim().removePrefix("v").removePrefix("V").trim()
    }

    /**
     * Semantic-style version comparator supporting optional leading 'v', multi-segment numeric versions,
     * build metadata (+...), and prerelease tags (-beta.1).
     * Returns > 0 if [remote] is newer than [current].
     */
    internal fun compareVersions(remote: String, current: String): Int {
        val rParsed = parseVersionParts(remote)
        val cParsed = parseVersionParts(current)

        val maxLen = maxOf(rParsed.numbers.size, cParsed.numbers.size)
        for (i in 0 until maxLen) {
            val rv = rParsed.numbers.getOrElse(i) { 0 }
            val cv = cParsed.numbers.getOrElse(i) { 0 }
            if (rv != cv) return rv.compareTo(cv)
        }

        val rPre = rParsed.prerelease
        val cPre = cParsed.prerelease
        if (rPre == cPre) return 0
        if (rPre == null) return 1 // release > prerelease
        if (cPre == null) return -1
        return rPre.compareTo(cPre, ignoreCase = true)
    }

    private data class ParsedVersion(val numbers: List<Int>, val prerelease: String?)

    private fun parseVersionParts(raw: String): ParsedVersion {
        val cleaned = normalizeVersion(raw).substringBefore('+')
        val dashIdx = cleaned.indexOf('-')
        val core = if (dashIdx >= 0) cleaned.substring(0, dashIdx) else cleaned
        val prerelease = if (dashIdx >= 0) cleaned.substring(dashIdx + 1).takeIf { it.isNotBlank() } else null
        val nums = core.split('.').map { segment ->
            segment.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }
        return ParsedVersion(if (nums.isEmpty()) listOf(0) else nums, prerelease)
    }

    internal fun formatReleaseNotes(rawBody: String?): String {
        val trimmed = rawBody?.replace("\r\n", "\n")?.trim().orEmpty()
        if (trimmed.isBlank()) return ""
        return trimmed.replace(Regex("\n{3,}"), "\n\n")
    }

    internal fun sanitizeFileName(rawName: String, version: String): String {
        val safe = rawName.trim()
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
        return if (safe.lowercase(Locale.ROOT).endsWith(".apk") && safe.length > 4) {
            safe
        } else {
            "DevCop-VPN-${version.replace(Regex("[^A-Za-z0-9._-]"), "_")}.apk"
        }
    }

    private fun isValidApkZipHeader(file: File): Boolean {
        if (!file.exists() || file.length() < 4L) return false
        return runCatching {
            val magic = ByteArray(4)
            FileInputStream(file).use { it.read(magic) } == 4 &&
                magic[0] == 0x50.toByte() && // 'P'
                magic[1] == 0x4B.toByte() && // 'K'
                magic[2] == 0x03.toByte() &&
                magic[3] == 0x04.toByte()
        }.getOrDefault(false)
    }

    private fun openGitHubHttpsConnection(
        rawUrl: String,
        readTimeoutMs: Int,
        headers: Map<String, String> = emptyMap()
    ): HttpsURLConnection {
        var currentUrl = rawUrl
        repeat(MAX_REDIRECTS + 1) {
            if (!isTrustedGitHubHttpsUrl(currentUrl)) {
                throw IOException("Blocked untrusted update URL.")
            }
            val conn = (URL(currentUrl).openConnection() as? HttpsURLConnection)
                ?: throw IOException("HTTPS connection required.")
            conn.instanceFollowRedirects = false
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = readTimeoutMs
            conn.setRequestProperty("User-Agent", "DevCopVPN/${BuildConfig.VERSION_NAME}")
            for ((k, v) in headers) {
                conn.setRequestProperty(k, v)
            }
            conn.requestMethod = "GET"

            val status = conn.responseCode
            if (status in setOf(301, 302, 303, 307, 308)) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IOException("Redirect response missing Location header.")
                }
                currentUrl = URI(currentUrl).resolve(location).toString()
            } else {
                return conn
            }
        }
        throw IOException("Too many redirects while contacting GitHub.")
    }
}

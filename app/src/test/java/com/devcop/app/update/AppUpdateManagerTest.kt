package com.devcop.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateManagerTest {

    @Test
    fun compareVersions_handlesLeadingVAndMultiSegmentNumbers() {
        assertTrue(AppUpdateManager.compareVersions("v1.0.1", "1.0.0") > 0)
        assertTrue(AppUpdateManager.compareVersions("V1.2", "1.1.9") > 0)
        assertTrue(AppUpdateManager.compareVersions("2.0.0", "1.99.99") > 0)
        assertTrue(AppUpdateManager.compareVersions("1.0.0.1", "1.0.0") > 0)
        assertEquals(0, AppUpdateManager.compareVersions("v1.0.0", "1.0.0"))
        assertEquals(0, AppUpdateManager.compareVersions("1.2", "1.2.0"))
        assertTrue(AppUpdateManager.compareVersions("0.9.9", "1.0.0") < 0)
        assertTrue(AppUpdateManager.compareVersions("1.0.0", "1.0.1") < 0)
    }

    @Test
    fun compareVersions_handlesPrereleaseAndBuildMetadata() {
        assertTrue(AppUpdateManager.compareVersions("1.1.0", "1.1.0-beta.1") > 0)
        assertTrue(AppUpdateManager.compareVersions("1.1.0-beta.1", "1.1.0") < 0)
        assertEquals(0, AppUpdateManager.compareVersions("1.2.0+build12", "1.2.0"))
    }

    @Test
    fun isTrustedGitHubHttpsUrl_allowsOnlyGitHubHttpsHosts() {
        assertTrue(AppUpdateManager.isTrustedGitHubHttpsUrl("https://api.github.com/repos/RezaFKH/Dev.Cop-VPN/releases/latest"))
        assertTrue(AppUpdateManager.isTrustedGitHubHttpsUrl("https://github.com/RezaFKH/Dev.Cop-VPN/releases/download/v1.1.0/app.apk"))
        assertTrue(AppUpdateManager.isTrustedGitHubHttpsUrl("https://objects.githubusercontent.com/github-production-release-asset/1234"))

        assertFalse(AppUpdateManager.isTrustedGitHubHttpsUrl("http://github.com/RezaFKH/Dev.Cop-VPN/releases/download/v1.1.0/app.apk"))
        assertFalse(AppUpdateManager.isTrustedGitHubHttpsUrl("https://github.com.evil.example/app.apk"))
        assertFalse(AppUpdateManager.isTrustedGitHubHttpsUrl("https://evil.example/github.com/app.apk"))
        assertFalse(AppUpdateManager.isTrustedGitHubHttpsUrl(""))
    }

    @Test
    fun selectBestApkAsset_prefersMatchingAbiThenUniversalAndIgnoresNonApk() {
        val assets = listOf(
            GitHubAssetDto(
                name = "checksums.sha256",
                browserDownloadUrl = "https://github.com/RezaFKH/Dev.Cop-VPN/releases/download/v1.1.0/checksums.sha256",
                size = 128L
            ),
            GitHubAssetDto(
                name = "DevCop-armeabi-v7a.apk",
                browserDownloadUrl = "https://github.com/RezaFKH/Dev.Cop-VPN/releases/download/v1.1.0/DevCop-armeabi-v7a.apk",
                size = 10_000_000L
            ),
            GitHubAssetDto(
                name = "DevCop-arm64-v8a.apk",
                browserDownloadUrl = "https://github.com/RezaFKH/Dev.Cop-VPN/releases/download/v1.1.0/DevCop-arm64-v8a.apk",
                size = 12_000_000L
            ),
            GitHubAssetDto(
                name = "DevCop-universal.apk",
                browserDownloadUrl = "https://github.com/RezaFKH/Dev.Cop-VPN/releases/download/v1.1.0/DevCop-universal.apk",
                size = 20_000_000L
            )
        )

        val arm64 = AppUpdateManager.selectBestApkAsset(assets, listOf("arm64-v8a", "armeabi-v7a"))
        assertEquals("DevCop-arm64-v8a.apk", arm64?.name)

        val unknownAbi = AppUpdateManager.selectBestApkAsset(assets, listOf("riscv64"))
        assertEquals("DevCop-universal.apk", unknownAbi?.name)

        val untrustedOnly = listOf(
            GitHubAssetDto(
                name = "DevCop.apk",
                browserDownloadUrl = "http://example.com/DevCop.apk",
                size = 5_000_000L
            )
        )
        assertNull(AppUpdateManager.selectBestApkAsset(untrustedOnly, listOf("arm64-v8a")))
    }

    @Test
    fun parseReleaseJson_deserializesGitHubReleaseAndIgnoresUnknownFields() {
        val sampleJson = """
            {
              "id": 42,
              "tag_name": "v1.2.0",
              "name": "Dev.Cop VPN 1.2.0",
              "body": "### What's New\r\n- Faster HTTP/2 reconnects\r\n\r\n\r\n- Bug fixes",
              "html_url": "https://github.com/RezaFKH/Dev.Cop-VPN/releases/tag/v1.2.0",
              "draft": false,
              "prerelease": false,
              "assets": [
                {
                  "name": "DevCop-VPN-v1.2.0.apk",
                  "browser_download_url": "https://github.com/RezaFKH/Dev.Cop-VPN/releases/download/v1.2.0/DevCop-VPN-v1.2.0.apk",
                  "size": 14500000,
                  "content_type": "application/vnd.android.package-archive",
                  "download_count": 120
                }
              ]
            }
        """.trimIndent()

        val dto = AppUpdateManager.parseReleaseJson(sampleJson)
        assertEquals("v1.2.0", dto.tagName)
        assertEquals("Dev.Cop VPN 1.2.0", dto.name)
        assertFalse(dto.draft)
        assertFalse(dto.prerelease)
        assertEquals(1, dto.assets.size)
        val notes = AppUpdateManager.formatReleaseNotes(dto.body)
        assertTrue(notes.contains("Faster HTTP/2 reconnects"))
        assertFalse(notes.contains("\r"))
        assertFalse(notes.contains("\n\n\n"))
        assertNotNull(AppUpdateManager.selectBestApkAsset(dto.assets))
    }

    @Test
    fun sanitizeFileName_handlesInvalidCharactersAndMissingExtension() {
        assertEquals("DevCop_1.2.0.apk", AppUpdateManager.sanitizeFileName("../DevCop 1.2.0.apk", "1.2.0"))
        assertEquals("DevCop-VPN-1.2.0.apk", AppUpdateManager.sanitizeFileName("release.bin", "1.2.0"))
    }
}

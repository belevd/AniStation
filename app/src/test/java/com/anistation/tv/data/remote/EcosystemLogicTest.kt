package com.anistation.tv.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EcosystemLogicTest {

    @Test
    fun compareSemVer_detectsUpdateAvailable() {
        assertTrue(GitHubUpdateChecker.compareSemVer("1.2.0", "1.3.0") < 0)
        assertTrue(GitHubUpdateChecker.compareSemVer("1.2.0", "v1.3.0") < 0)
        assertTrue(GitHubUpdateChecker.compareSemVer("1.2.0", "1.2.1") < 0)
        assertTrue(GitHubUpdateChecker.compareSemVer("1.9.9", "2.0.0") < 0)
    }

    @Test
    fun compareSemVer_ignoresLeadingVPrefix() {
        assertEquals(0, GitHubUpdateChecker.compareSemVer("v1.3.0", "1.3.0"))
        assertEquals(0, GitHubUpdateChecker.compareSemVer("1.3.0", "v1.3.0"))
        assertEquals(0, GitHubUpdateChecker.compareSemVer("V1.3.0", "v1.3.0"))
    }

    @Test
    fun compareSemVer_comparesComponentsNumericallyNotLexicographically() {
        assertTrue(GitHubUpdateChecker.compareSemVer("1.10.0", "1.2.0") > 0)
        assertTrue(GitHubUpdateChecker.compareSemVer("1.2.0", "1.10.0") < 0)
        assertTrue(GitHubUpdateChecker.compareSemVer("1.2.10", "1.2.2") > 0)
    }

    @Test
    fun compareSemVer_stripsPreReleaseAndBuildSuffixes() {
        assertEquals(0, GitHubUpdateChecker.compareSemVer("1.3.0-debug", "1.3.0"))
        assertEquals(0, GitHubUpdateChecker.compareSemVer("1.3.0", "v1.3.0-rc1"))
        assertTrue(GitHubUpdateChecker.compareSemVer("1.2.0-debug", "v1.3.0") < 0)
        assertEquals(0, GitHubUpdateChecker.compareSemVer("1.3.0+42", "1.3.0"))
    }

    @Test
    fun compareSemVer_handlesDowngradesAndMissingPatch() {
        assertTrue(GitHubUpdateChecker.compareSemVer("1.3.0", "1.2.9") > 0)
        assertTrue(GitHubUpdateChecker.compareSemVer("1.3.1", "1.3.0") > 0)
        assertTrue(GitHubUpdateChecker.compareSemVer("2.0.0", "1.99.99") > 0)
        assertEquals(0, GitHubUpdateChecker.compareSemVer("1.3", "1.3.0"))
        assertTrue(GitHubUpdateChecker.compareSemVer("1.3", "1.3.1") < 0)
    }

    @Test
    fun dohProvider_fromId_mapsAllKnownProviders() {
        assertEquals(DohProvider.OFF, DohProvider.fromId("off"))
        assertEquals(DohProvider.CLOUDFLARE, DohProvider.fromId("cloudflare"))
        assertEquals(DohProvider.GOOGLE, DohProvider.fromId("google"))
        assertEquals(DohProvider.ADGUARD, DohProvider.fromId("adguard"))
    }

    @Test
    fun dohProvider_fromId_fallsBackToOffForUnknownOrNull() {
        assertEquals(DohProvider.OFF, DohProvider.fromId(null))
        assertEquals(DohProvider.OFF, DohProvider.fromId(""))
        assertEquals(DohProvider.OFF, DohProvider.fromId("   "))
        assertEquals(DohProvider.OFF, DohProvider.fromId("quad9"))
        assertEquals(DohProvider.OFF, DohProvider.fromId("CLOUDFLARE"))
    }

    @Test
    fun dohProvider_metadataIsConsistent() {
        assertNull(DohProvider.OFF.dohUrl)
        assertTrue(DohProvider.OFF.bootstrapIps.isEmpty())

        listOf(DohProvider.CLOUDFLARE, DohProvider.GOOGLE, DohProvider.ADGUARD).forEach { provider ->
            assertNotNull(provider.dohUrl)
            assertTrue(provider.dohUrl!!.startsWith("https://"))
            assertTrue(provider.bootstrapIps.isNotEmpty())
        }
    }

    @Test
    fun parseReleaseJson_extractsReleaseApkAssetAndMetadata() {
        val json = """
            {
              "tag_name": "v1.4.2",
              "html_url": "https://github.com/belevd/AniStation/releases/tag/v1.4.2",
              "body": "OTA update directly from GitHub",
              "assets": [
                {
                  "name": "AniStation-v1.4.2-debug.apk",
                  "size": 12000000,
                  "browser_download_url": "https://github.com/belevd/AniStation/releases/download/v1.4.2/AniStation-v1.4.2-debug.apk"
                },
                {
                  "name": "AniStation-v1.4.2.apk",
                  "size": 15846156,
                  "browser_download_url": "https://github.com/belevd/AniStation/releases/download/v1.4.2/AniStation-v1.4.2.apk"
                }
              ]
            }
        """.trimIndent()

        val info = GitHubUpdateChecker.parseReleaseJson(json, currentVersion = "1.4.1")
        assertEquals("v1.4.2", info.latestTag)
        assertEquals("1.4.2", info.latestVersion)
        assertTrue(info.hasUpdate)
        assertEquals("AniStation-v1.4.2.apk", info.apkFileName)
        assertEquals(15846156L, info.apkSizeBytes)
        assertEquals(
            "https://github.com/belevd/AniStation/releases/download/v1.4.2/AniStation-v1.4.2.apk",
            info.apkDownloadUrl,
        )
    }

    @Test
    fun sanitizeApkFileName_cleansUnsafePathsAndEnsuresExtension() {
        assertEquals("AniStation-v1.4.2.apk", GitHubUpdateChecker.sanitizeApkFileName("../AniStation-v1.4.2.apk"))
        assertEquals("AniStation-update.apk", GitHubUpdateChecker.sanitizeApkFileName(null))
        assertEquals("release_1.apk", GitHubUpdateChecker.sanitizeApkFileName("release 1"))
    }
}

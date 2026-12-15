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
}

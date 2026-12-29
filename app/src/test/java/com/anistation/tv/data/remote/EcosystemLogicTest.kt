package com.anistation.tv.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun shouldRunSilentCheck_respectsToggleStartupAnd1HourCooldown() {
        val now = 1_700_000_000_000L
        val fiveMinutesMs = 5L * 60L * 1000L
        val oneHourMs = 60L * 60L * 1000L

        assertEquals(oneHourMs, GitHubUpdateChecker.AUTO_CHECK_INTERVAL_MS)
        assertFalse(GitHubUpdateChecker.shouldRunSilentCheck(autoCheckEnabled = false, lastCheckAtMs = 0L, nowMs = now))
        assertFalse(
            GitHubUpdateChecker.shouldRunSilentCheck(
                autoCheckEnabled = false,
                lastCheckAtMs = 0L,
                nowMs = now,
                isAppStartup = true,
            ),
        )
        assertTrue(GitHubUpdateChecker.shouldRunSilentCheck(autoCheckEnabled = true, lastCheckAtMs = 0L, nowMs = now))
        // Fresh app startup runs immediately even if a previous session checked 5 minutes ago
        assertTrue(
            GitHubUpdateChecker.shouldRunSilentCheck(
                autoCheckEnabled = true,
                lastCheckAtMs = now - fiveMinutesMs,
                nowMs = now,
                isAppStartup = true,
            ),
        )
        // Within the same session, checks are throttled to once per hour
        assertFalse(GitHubUpdateChecker.shouldRunSilentCheck(autoCheckEnabled = true, lastCheckAtMs = now - fiveMinutesMs, nowMs = now))
        assertFalse(GitHubUpdateChecker.shouldRunSilentCheck(autoCheckEnabled = true, lastCheckAtMs = now - (oneHourMs - 1L), nowMs = now))
        assertTrue(GitHubUpdateChecker.shouldRunSilentCheck(autoCheckEnabled = true, lastCheckAtMs = now - oneHourMs, nowMs = now))
        assertTrue(GitHubUpdateChecker.shouldRunSilentCheck(autoCheckEnabled = true, lastCheckAtMs = now + 10_000L, nowMs = now))
    }

    @Test
    fun releaseNotesFormatter_stripsGitHubFullChangelogBoilerplate() {
        val boilerplateOnly = "**Full Changelog**: https://github.com/belevd/AniStation/compare/v1.11.2...v1.11.3"
        val doc = ReleaseNotesFormatter.parse(boilerplateOnly)
        assertFalse(doc.hasContent)
        assertFalse(ReleaseNotesFormatter.hasMeaningfulNotes(boilerplateOnly))
        assertTrue(doc.sections.isEmpty())
    }

    @Test
    fun releaseNotesFormatter_parsesKeepAChangelogMarkdownIntoCleanRussianSections() {
        val markdown = """
            ## [1.11.5] - 2026-12-30 (`versionCode = 29`)
            ### Added
            - **Автопроверка обновлений**: тихая проверка при запуске и раз в час с настройкой `auto_check_updates` и [документацией](https://example.com/docs).
              - Подпункт с *курсивом* и `PlayerView`

            ### Fixed
            - **Отображение списка изменений (`AccountSettingsScreen`)**: убраны сырые маркеры Markdown by @belevd in https://github.com/belevd/AniStation/pull/99

            **Full Changelog**: https://github.com/belevd/AniStation/compare/v1.11.4...v1.11.5
        """.trimIndent()

        val doc = ReleaseNotesFormatter.parse(markdown)
        assertTrue(doc.hasContent)
        assertEquals(2, doc.sections.size)
        assertEquals("Новое", doc.sections[0].title)
        assertEquals(2, doc.sections[0].items.size)
        assertFalse(doc.sections[0].items[0].isSubItem)
        assertTrue(doc.sections[0].items[1].isSubItem)
        assertEquals(
            "Автопроверка обновлений: тихая проверка при запуске и раз в час с настройкой auto_check_updates и документацией.",
            doc.sections[0].items[0].plainText,
        )
        assertTrue(
            doc.sections[0].items[0].spans.any {
                it.style == ReleaseNoteSpanStyle.BOLD && it.text == "Автопроверка обновлений"
            },
        )
        assertTrue(
            doc.sections[0].items[0].spans.any {
                it.style == ReleaseNoteSpanStyle.CODE && it.text == "auto_check_updates"
            },
        )

        assertEquals("Исправления", doc.sections[1].title)
        assertEquals(1, doc.sections[1].items.size)
        val fixedPlain = doc.sections[1].items[0].plainText
        assertEquals("Отображение списка изменений (AccountSettingsScreen): убраны сырые маркеры Markdown", fixedPlain)
        assertFalse(fixedPlain.contains("**"))
        assertFalse(fixedPlain.contains("`"))
        assertFalse(fixedPlain.contains("http"))
    }

    @Test
    fun releaseNotesFormatter_extractsMatchingVersionSectionFromChangelogMd() {
        val changelog = """
            # Changelog

            ## [Unreleased]

            ## [1.11.4] - 2026-12-30 (`versionCode = 28`)
            ### Fixed
            - **Автофокус на плашке автоперехода**: исправлен фокус пульта.

            ## [1.11.3] - 2026-12-29 (`versionCode = 27`)
            ### Changed
            - **Упрощено улучшение видео**: один лёгкий шейдер.
        """.trimIndent()

        val v1114 = ReleaseNotesFormatter.extractVersionSectionFromChangelog(changelog, "1.11.4")
        assertNotNull(v1114)
        assertTrue(v1114!!.contains("Автофокус на плашке автоперехода"))
        assertFalse(v1114.contains("Упрощено улучшение видео"))

        val v1113 = ReleaseNotesFormatter.extractVersionSectionFromChangelog(changelog, "v1.11.3")
        assertNotNull(v1113)
        assertTrue(v1113!!.contains("Упрощено улучшение видео"))

        assertNull(ReleaseNotesFormatter.extractVersionSectionFromChangelog(changelog, "9.9.9"))
    }

    @Test
    fun serializeAndDeserializeReleaseInfo_recomputesHasUpdateAgainstInstalledVersion() {
        val info = ReleaseUpdateInfo(
            latestTag = "v1.8.0",
            latestVersion = "1.8.0",
            hasUpdate = true,
            releaseUrl = "https://github.com/belevd/AniStation/releases/tag/v1.8.0",
            notes = "Quick wins release",
            apkDownloadUrl = "https://github.com/belevd/AniStation/releases/download/v1.8.0/AniStation-v1.8.0.apk",
            apkFileName = "AniStation-v1.8.0.apk",
            apkSizeBytes = 14_000_000L,
        )
        val raw = GitHubUpdateChecker.serializeReleaseInfo(info)

        val onOlderApp = GitHubUpdateChecker.deserializeReleaseInfo(raw, currentVersion = "1.7.0-debug")!!
        assertTrue(onOlderApp.hasUpdate)
        assertEquals("v1.8.0", onOlderApp.latestTag)
        assertEquals(info.apkDownloadUrl, onOlderApp.apkDownloadUrl)
        assertEquals(14_000_000L, onOlderApp.apkSizeBytes)

        val onAlreadyUpdatedApp = GitHubUpdateChecker.deserializeReleaseInfo(raw, currentVersion = "1.8.0")!!
        assertFalse(onAlreadyUpdatedApp.hasUpdate)

        assertNull(GitHubUpdateChecker.deserializeReleaseInfo("", currentVersion = "1.7.0"))
        assertNull(GitHubUpdateChecker.deserializeReleaseInfo("{not_json", currentVersion = "1.7.0"))
    }
}

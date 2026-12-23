package com.example

import com.example.update.AppUpdateManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppUpdateManagerTest {

    @Test
    fun normalizeRepoSlugHandlesPlainAndFullUrls() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        assertEquals("ShenFRusH/MOG", AppUpdateManager.DEFAULT_REPO_SLUG)
        assertEquals("ShenFRusH/MOG", AppUpdateManager.normalizeRepoSlug("https://github.com/ShenFRusH/MOG"))
        assertEquals("ShenFRusH/MOG", AppUpdateManager.loadRepoSlug(ctx))
        AppUpdateManager.saveRepoSlug(ctx, "ShenFRusH/Dangeon")
        assertEquals("ShenFRusH/MOG", AppUpdateManager.loadRepoSlug(ctx))
        assertEquals("owner/ironvow", AppUpdateManager.normalizeRepoSlug("owner/ironvow"))
        assertEquals("owner/ironvow", AppUpdateManager.normalizeRepoSlug("  https://github.com/owner/ironvow/  "))
        assertEquals("owner/ironvow", AppUpdateManager.normalizeRepoSlug("https://github.com/owner/ironvow.git"))
        assertEquals("my-user/my_repo.2", AppUpdateManager.normalizeRepoSlug("github.com/my-user/my_repo.2/releases"))
        assertNull(AppUpdateManager.normalizeRepoSlug(""))
        assertNull(AppUpdateManager.normalizeRepoSlug("onlyone"))
        assertNull(AppUpdateManager.normalizeRepoSlug("bad repo/name"))
    }

    @Test
    fun compareVersionsHandlesPrefixesAndMultiDigitSegments() {
        assertTrue(AppUpdateManager.compareVersions("v1.1", "1.0") > 0)
        assertTrue(AppUpdateManager.compareVersions("1.10.0", "1.2.9") > 0)
        assertEquals(0, AppUpdateManager.compareVersions("v1.0.0", "1.0"))
        assertTrue(AppUpdateManager.compareVersions("0.9.5", "1.0") < 0)
        assertTrue(AppUpdateManager.compareVersions("v2.0-beta1", "1.9.9") > 0)
    }

    @Test
    fun parseReleaseJsonFindsApkAssetOrReturnsNullApk() {
        val withApk = """
            {
              "tag_name": "v1.2.0",
              "name": "Обновление 1.2",
              "body": "Исправлены ошибки и добавлен лут.",
              "html_url": "https://github.com/user/repo/releases/tag/v1.2.0",
              "assets": [
                {
                  "name": "notes.txt",
                  "browser_download_url": "https://github.com/user/repo/releases/download/v1.2.0/notes.txt",
                  "size": 1024
                },
                {
                  "name": "ironvow-1.2.0.apk",
                  "browser_download_url": "https://github.com/user/repo/releases/download/v1.2.0/ironvow-1.2.0.apk",
                  "size": 18432000
                }
              ]
            }
        """.trimIndent()

        val parsed = AppUpdateManager.parseReleaseJson(withApk)
        assertNotNull(parsed)
        assertEquals("v1.2.0", parsed!!.tagName)
        assertEquals("1.2.0", parsed.normalizedVersion)
        assertEquals("ironvow-1.2.0.apk", parsed.apkName)
        assertEquals(18432000L, parsed.apkSizeBytes)
        assertTrue(parsed.apkDownloadUrl!!.startsWith("https://"))

        val withoutApk = """
            {
              "tag_name": "v1.3.0",
              "name": "Source only",
              "body": "",
              "html_url": "https://github.com/user/repo/releases/tag/v1.3.0",
              "assets": []
            }
        """.trimIndent()

        val parsedNoApk = AppUpdateManager.parseReleaseJson(withoutApk)
        assertNotNull(parsedNoApk)
        assertNull(parsedNoApk!!.apkDownloadUrl)
        assertEquals(false, parsedNoApk.isPrerelease)
    }

    @Test
    fun parseLatestReleaseFromListIncludesPrereleasesSkipsDraftsAndHandlesEmpty() {
        assertNull(AppUpdateManager.parseLatestReleaseFromListJson("[]"))
        assertNull(AppUpdateManager.parseLatestReleaseFromListJson("not json"))

        val draftOnly = """
            [
              {
                "tag_name": "v9.9.9",
                "name": "Черновик",
                "draft": true,
                "prerelease": false,
                "assets": []
              }
            ]
        """.trimIndent()
        assertNull(AppUpdateManager.parseLatestReleaseFromListJson(draftOnly))

        val mixed = """
            [
              {
                "tag_name": "v9.9.9",
                "name": "Draft",
                "draft": true,
                "prerelease": false,
                "assets": []
              },
              {
                "tag_name": "v1.0.12",
                "name": "Сборка 1.0.12",
                "draft": false,
                "prerelease": true,
                "body": "Автосборка #12",
                "html_url": "https://github.com/ShenFRusH/Dangeon/releases/tag/v1.0.12",
                "assets": [
                  {
                    "name": "IronVow-v1.0.12.apk",
                    "browser_download_url": "https://github.com/ShenFRusH/Dangeon/releases/download/v1.0.12/IronVow-v1.0.12.apk",
                    "size": 21000000
                  }
                ]
              },
              {
                "tag_name": "latest-debug",
                "name": "Последняя тестовая сборка (#5)",
                "draft": false,
                "prerelease": true,
                "assets": []
              },
              {
                "tag_name": "v1.0.4",
                "name": "Релиз 1.0.4",
                "draft": false,
                "prerelease": false,
                "assets": []
              }
            ]
        """.trimIndent()
        val picked = AppUpdateManager.parseLatestReleaseFromListJson(mixed)
        assertNotNull(picked)
        assertEquals("v1.0.12", picked!!.tagName)
        assertEquals("1.0.12", picked.effectiveVersion)
        assertTrue(picked.isPrerelease)
        assertEquals("IronVow-v1.0.12.apk", picked.apkName)

        // Legacy latest-debug release extracts build number from title
        val legacyOnly = """
            [
              {
                "tag_name": "latest-debug",
                "name": "Последняя тестовая сборка (#7)",
                "draft": false,
                "prerelease": true,
                "assets": [
                  {
                    "name": "IronVow-debug.apk",
                    "browser_download_url": "https://github.com/ShenFRusH/Dangeon/releases/download/latest-debug/IronVow-debug.apk",
                    "size": 19000000
                  }
                ]
              }
            ]
        """.trimIndent()
        val legacy = AppUpdateManager.parseLatestReleaseFromListJson(legacyOnly)
        assertNotNull(legacy)
        assertEquals("1.0.7", legacy!!.effectiveVersion)
        assertTrue(AppUpdateManager.compareVersions(legacy.effectiveVersion, "1.0") > 0)

        // Version comparison edge cases: build segments, stable vs prerelease, unversioned tags
        assertTrue(AppUpdateManager.compareVersions("v1.0.12", "1.0") > 0)
        assertEquals(0, AppUpdateManager.compareVersions("v1.0.12", "1.0.12"))
        assertTrue(AppUpdateManager.compareVersions("v2.0.0", "2.0.0-beta1") > 0)
        assertTrue(AppUpdateManager.compareVersions("v2.0.0-beta1", "2.0.0") < 0)
        assertTrue(AppUpdateManager.compareVersions("latest-debug", "1.0") < 0)

        // Stable wins over prerelease when versions are identical
        val tie = """
            [
              { "tag_name": "v1.0.12", "draft": false, "prerelease": true, "assets": [] },
              { "tag_name": "1.0.12", "draft": false, "prerelease": false, "assets": [] }
            ]
        """.trimIndent()
        val tieWinner = AppUpdateManager.parseLatestReleaseFromListJson(tie)
        assertNotNull(tieWinner)
        assertEquals(false, tieWinner!!.isPrerelease)
    }

    @Test
    fun rollbackCheckpointNeverOverridesNewerLine() {
        assertTrue(BuildConfig.VERSION_NAME.startsWith("1.2."))
        assertTrue(BuildConfig.VERSION_CODE >= 1_010_000)

        assertTrue(AppUpdateManager.compareVersions("v1.1.0", "1.0.99") > 0)
        assertTrue(AppUpdateManager.compareVersions("v1.1.1", "1.1.0") > 0)
        assertTrue(AppUpdateManager.compareVersions("v1.2.0", "1.1.50") > 0)
        assertTrue(AppUpdateManager.compareVersions("v1.0-rollback", "1.0.15") < 0)
        assertTrue(AppUpdateManager.compareVersions("v1.0-rollback", "1.1.0") < 0)
        assertTrue(AppUpdateManager.compareVersions("v1.1.0", "1.0-rollback") > 0)

        val withRollback = """
            [
              {
                "tag_name": "v1.1.0",
                "name": "Сборка 1.1.0 (механики и физика)",
                "draft": false,
                "prerelease": true,
                "assets": [
                  {
                    "name": "IronVow-v1.1.0.apk",
                    "browser_download_url": "https://github.com/ShenFRusH/Dangeon/releases/download/v1.1.0/IronVow-v1.1.0.apk",
                    "size": 24000000
                  }
                ]
              },
              {
                "tag_name": "v1.0-rollback",
                "name": "Точка отката v1.0-rollback",
                "draft": false,
                "prerelease": false,
                "assets": [
                  {
                    "name": "IronVow-v1.0-rollback.apk",
                    "browser_download_url": "https://github.com/ShenFRusH/Dangeon/releases/download/v1.0-rollback/IronVow-v1.0-rollback.apk",
                    "size": 24000000
                  }
                ]
              },
              {
                "tag_name": "v1.0.25",
                "name": "Сборка 1.0.25",
                "draft": false,
                "prerelease": true,
                "assets": []
              }
            ]
        """.trimIndent()
        val picked = AppUpdateManager.parseLatestReleaseFromListJson(withRollback)
        assertNotNull(picked)
        assertEquals("v1.1.0", picked!!.tagName)

        val rollbackAndOldOnly = """
            [
              { "tag_name": "v1.0-rollback", "draft": false, "prerelease": false, "assets": [] },
              { "tag_name": "v1.0.25", "draft": false, "prerelease": true, "assets": [] }
            ]
        """.trimIndent()
        val pickedOld = AppUpdateManager.parseLatestReleaseFromListJson(rollbackAndOldOnly)
        assertNotNull(pickedOld)
        assertEquals("v1.0.25", pickedOld!!.tagName)
    }

    @Test
    fun extractExpectedCertSha256ParsesColonHexAndRejectsInvalid() {
        val notes = "Автосборка #8 из ветки main, коммит 51e8ce2. " +
            "Подпись SHA-256: 8D:17:2B:AA:0C:3A:AE:78:B9:1C:67:B7:C3:D9:4E:6F:2D:AB:11:7B:6C:2B:6E:07:6F:27:64:EF:7E:6C:73:B1."
        val hex = AppUpdateManager.extractExpectedCertSha256(notes)
        assertEquals("8D172BAA0C3AAE78B91C67B7C3D94E6F2DAB117B6C2B6E076F2764EF7E6C73B1", hex)
        assertNull(AppUpdateManager.extractExpectedCertSha256("Без подписи"))
        assertNull(AppUpdateManager.extractExpectedCertSha256("SHA-256: 12:34"))
    }

    @Test
    fun parseAtomXmlAndHtmlAssetsAndAllowedHostsWorkReliably() {
        val atomXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom">
              <entry>
                <link rel="alternate" type="text/html" href="https://github.com/ShenFRusH/MOG/releases/tag/v1.2.6"/>
                <title>Сборка 1.2.6 (cemetery)</title>
                <content type="html">&lt;p&gt;Автосборка #14. Подпись SHA-256: 1D:BA:83:FD:6C:89:9B:B9:46:2F:D5:AF:E4:94:4E:4C:52:87:0E:C5:B7:66:9E:86:41:58:68:43:92:F7:EF:00.&lt;/p&gt;</content>
              </entry>
              <entry>
                <link rel="alternate" type="text/html" href="https://github.com/ShenFRusH/MOG/releases/tag/v1.2.8"/>
                <title>Сборка 1.2.8 (cemetery)</title>
                <content type="html">&lt;p&gt;Автосборка #16. Подпись SHA-256: D4:BB:8C:D0:D9:63:F5:1C:D6:F7:B8:A7:3F:13:15:C2:28:F4:A8:7D:54:91:29:4D:DB:15:05:55:89:FA:A5:35.&lt;/p&gt;</content>
              </entry>
            </feed>
        """.trimIndent()
        val parsedAtom = AppUpdateManager.parseLatestReleaseFromAtomXml(atomXml, "ShenFRusH/MOG")
        assertNotNull(parsedAtom)
        assertEquals("v1.2.8", parsedAtom!!.tagName)
        assertEquals("1.2.8", parsedAtom.effectiveVersion)
        assertEquals(
            "D4BB8CD0D963F51CD6F7B8A73F1315C228F4A87D5491294DDB15055589FAA535",
            AppUpdateManager.extractExpectedCertSha256(parsedAtom.notes)
        )

        val html = """
            <div class="Box">
              <a href="/ShenFRusH/MOG/releases/download/v1.2.8/IronVow-v1.2.8.apk" rel="nofollow">
                <span>IronVow-v1.2.8.apk</span>
              </a>
            </div>
        """.trimIndent()
        val asset = AppUpdateManager.parseApkAssetFromHtml(html)
        assertNotNull(asset)
        assertEquals("IronVow-v1.2.8.apk", asset!!.first)
        assertEquals("https://github.com/ShenFRusH/MOG/releases/download/v1.2.8/IronVow-v1.2.8.apk", asset.second)

        assertTrue(AppUpdateManager.isAllowedDownloadHost("github.com"))
        assertTrue(AppUpdateManager.isAllowedDownloadHost("release-assets.githubusercontent.com"))
        assertTrue(AppUpdateManager.isAllowedDownloadHost("objects.githubusercontent.com"))
        assertTrue(AppUpdateManager.isAllowedDownloadHost("github-production-release-asset-2e65be.s3.amazonaws.com"))
        assertTrue(AppUpdateManager.isAllowedDownloadHost("mycdn.blob.core.windows.net"))
        assertEquals(false, AppUpdateManager.isAllowedDownloadHost("evil.example.com"))
        assertEquals(false, AppUpdateManager.isAllowedDownloadHost(""))
    }
}

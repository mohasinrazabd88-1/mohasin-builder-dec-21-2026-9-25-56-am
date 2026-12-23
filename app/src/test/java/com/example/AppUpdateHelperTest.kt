package com.example

import com.example.core.AppUpdateHelper
import com.example.data.remote.GitHubRelease
import com.example.data.remote.GitHubReleaseAsset
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateHelperTest {

    @Test
    fun parseRepoSlugHandlesOwnerRepoAndUrls() {
        assertEquals("mohasinrazabd88-1" to "APK-builder", AppUpdateHelper.parseRepoSlug("mohasinrazabd88-1/APK-builder"))
        assertEquals(
            "mohasinrazabd88-1" to "APK-builder",
            AppUpdateHelper.parseRepoSlug("https://github.com/mohasinrazabd88-1/APK-builder.git")
        )
        assertEquals("user" to "repo", AppUpdateHelper.parseRepoSlug("github.com/user/repo/"))
        assertNull(AppUpdateHelper.parseRepoSlug("invalid"))
        assertNull(AppUpdateHelper.parseRepoSlug(""))
    }

    @Test
    fun isNewerVersionComparesSemanticTagsCorrectly() {
        assertTrue(AppUpdateHelper.isNewerVersion("v1.1", "1.0"))
        assertTrue(AppUpdateHelper.isNewerVersion("v1.0.1", "1.0"))
        assertTrue(AppUpdateHelper.isNewerVersion("release-2.0.0", "1.9.9"))
        assertFalse(AppUpdateHelper.isNewerVersion("v1.0", "1.0"))
        assertFalse(AppUpdateHelper.isNewerVersion("v1.0.0", "1.0"))
        assertFalse(AppUpdateHelper.isNewerVersion("v0.9.5", "1.0"))
        assertFalse(AppUpdateHelper.isNewerVersion("v1.0.9", "1.1.0"))
    }

    @Test
    fun selectBestApkAssetPrefersReleaseApk() {
        val debugApk = GitHubReleaseAsset(id = 1, name = "app-debug.apk", size = 100)
        val releaseApk = GitHubReleaseAsset(id = 2, name = "mohasin-builder-release.apk", size = 200)
        val mapping = GitHubReleaseAsset(id = 3, name = "mapping.txt", size = 50)

        assertEquals(releaseApk, AppUpdateHelper.selectBestApkAsset(listOf(mapping, debugApk, releaseApk)))
        assertEquals(debugApk, AppUpdateHelper.selectBestApkAsset(listOf(mapping, debugApk)))
        assertNull(AppUpdateHelper.selectBestApkAsset(listOf(mapping)))
    }

    @Test
    fun moshiParsesGitHubReleaseJson() {
        val json = """
            {
              "id": 42,
              "tag_name": "v1.2.0",
              "name": "Mohasin Builder 1.2.0",
              "body": "Bug fixes and faster uploads",
              "html_url": "https://github.com/u/r/releases/tag/v1.2.0",
              "draft": false,
              "prerelease": false,
              "assets": [
                {
                  "id": 99,
                  "name": "app-release.apk",
                  "size": 123456,
                  "url": "https://api.github.com/repos/u/r/releases/assets/99",
                  "browser_download_url": "https://github.com/u/r/releases/download/v1.2.0/app-release.apk"
                }
              ]
            }
        """.trimIndent()
        val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
        val release = moshi.adapter(GitHubRelease::class.java).fromJson(json)
        assertNotNull(release)
        assertEquals("v1.2.0", release!!.tagName)
        assertEquals(1, release.assets.size)
        assertEquals("app-release.apk", release.assets[0].name)
    }

    @Test
    fun isValidHttpUrlAcceptsHttpAndHttpsOnly() {
        assertTrue(AppUpdateHelper.isValidHttpUrl("https://mohasin.free.nf/app-update.php"))
        assertTrue(AppUpdateHelper.isValidHttpUrl("http://example.com/update.json"))
        assertFalse(AppUpdateHelper.isValidHttpUrl(""))
        assertFalse(AppUpdateHelper.isValidHttpUrl("javascript:alert(1)"))
        assertFalse(AppUpdateHelper.isValidHttpUrl("ftp://example.com/app.apk"))
        assertFalse(AppUpdateHelper.isValidHttpUrl("https://"))
    }

    @Test
    fun parseCustomUpdateJsonParsesValidAndEscapedPayloads() {
        val validJson = """
            {
              "versionCode": 2,
              "versionName": "1.0.2",
              "notes": "Line 1\nImproved \"Fast\" mode",
              "apkUrl": "https:\/\/mohasin.free.nf\/downloads\/mohasin-v1.0.2.apk"
            }
        """.trimIndent()
        val parsed = AppUpdateHelper.parseCustomUpdateJson(validJson)
        assertNotNull(parsed)
        assertEquals(2, parsed!!.versionCode)
        assertEquals("1.0.2", parsed.versionName)
        assertEquals("Line 1\nImproved \"Fast\" mode", parsed.notes)
        assertEquals("https://mohasin.free.nf/downloads/mohasin-v1.0.2.apk", parsed.apkUrl)

        val stringCodeJson = """{"versionCode":"5","versionName":"2.0","apkUrl":"https://mohasin.free.nf/app.apk"}"""
        val parsedStringCode = AppUpdateHelper.parseCustomUpdateJson(stringCodeJson)
        assertNotNull(parsedStringCode)
        assertEquals(5, parsedStringCode!!.versionCode)
        assertEquals("2.0", parsedStringCode.versionName)
        assertEquals("", parsedStringCode.notes)

        assertNull(AppUpdateHelper.parseCustomUpdateJson("<html>error</html>"))
        assertNull(AppUpdateHelper.parseCustomUpdateJson("""{"versionCode":0,"apkUrl":"https://mohasin.free.nf/app.apk"}"""))
        assertNull(AppUpdateHelper.parseCustomUpdateJson("""{"versionCode":2,"apkUrl":"javascript:bad()"}"""))
        assertNull(AppUpdateHelper.parseCustomUpdateJson("""{"versionName":"1.0.2"}"""))
    }

    @Test
    fun isNewerCustomUpdateComparesVersionCode() {
        val remoteV2 = AppUpdateHelper.parseCustomUpdateJson(
            """{"versionCode":2,"versionName":"1.0.2","apkUrl":"https://mohasin.free.nf/app.apk"}"""
        )!!
        assertTrue(AppUpdateHelper.isNewerCustomUpdate(remoteV2, 1))
        assertFalse(AppUpdateHelper.isNewerCustomUpdate(remoteV2, 2))
        assertFalse(AppUpdateHelper.isNewerCustomUpdate(remoteV2, 3))
    }
}

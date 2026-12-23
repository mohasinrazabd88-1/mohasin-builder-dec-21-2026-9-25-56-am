package com.example

import com.example.core.AppBrandingPatcher
import com.example.core.WebAppProjectGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrandingAndWebAppTest {

    @Test
    fun parseAndPatchKotlinDslVersion() {
        val kts = """
            android {
                defaultConfig {
                    applicationId = "com.example.demo"
                    versionCode = 3
                    versionName = "1.2.0"
                }
            }
        """.trimIndent()

        val detected = AppBrandingPatcher.parseVersionFromGradle(kts)
        assertNotNull(detected)
        assertEquals("1.2.0", detected!!.first)
        assertEquals(3, detected.second)

        val patched = AppBrandingPatcher.applyVersionPatch(kts, "2.0.1", 10)
        assertTrue(patched.contains("versionCode = 10"))
        assertTrue(patched.contains("""versionName = "2.0.1""""))
    }

    @Test
    fun parseAndPatchGroovyDslVersion() {
        val groovy = """
            android {
                defaultConfig {
                    applicationId 'com.example.legacy'
                    versionCode 5
                    versionName '1.4.2'
                }
            }
        """.trimIndent()

        val detected = AppBrandingPatcher.parseVersionFromGradle(groovy)
        assertEquals("1.4.2" to 5, detected)

        val patched = AppBrandingPatcher.applyVersionPatch(groovy, "1.5.0", 6)
        assertTrue(patched.contains("versionCode 6"))
        assertTrue(patched.contains("versionName '1.5.0'"))
    }

    @Test
    fun parseVersionReturnsNullWhenMissing() {
        assertNull(AppBrandingPatcher.parseVersionFromGradle("plugins { id('com.android.application') }"))
    }

    @Test
    fun escapeXmlEscapesSpecialChars() {
        val escaped = AppBrandingPatcher.escapeXml("Tom & Jerry's <App> \"Pro\"")
        assertEquals("Tom &amp; Jerry\\'s &lt;App&gt; &quot;Pro&quot;", escaped)
    }

    @Test
    fun webUrlNormalizationAndValidation() {
        assertEquals("https://example.com", WebAppProjectGenerator.normalizeUrl("example.com"))
        assertEquals("http://my-site.org/home", WebAppProjectGenerator.normalizeUrl("  http://my-site.org/home  "))
        assertTrue(WebAppProjectGenerator.isValidUrl("example.com"))
        assertTrue(WebAppProjectGenerator.isValidUrl("https://mohasin.dev/app?v=2"))
        assertFalse(WebAppProjectGenerator.isValidUrl(""))
        assertFalse(WebAppProjectGenerator.isValidUrl("not a url"))
    }

    @Test
    fun sanitizePackageNameHandlesValidAndFallback() {
        assertEquals(
            "com.acme.myapp",
            WebAppProjectGenerator.sanitizePackageName("COM.ACME.MYAPP", "Ignored")
        )
        assertEquals(
            "com.mohasin.myshopapp",
            WebAppProjectGenerator.sanitizePackageName("", "My Shop App!")
        )
        assertEquals(
            "com.mohasin.app123site",
            WebAppProjectGenerator.sanitizePackageName("invalid package", "123 Site")
        )
    }

    @Test
    fun parseAndPatchAppNameXml() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <resources>
                <string name="app_name">Old &amp; App\'s</string>
                <string name="other">Keep Me</string>
            </resources>
        """.trimIndent()

        assertEquals("Old & App's", AppBrandingPatcher.parseAppNameFromXml(xml))

        val patched = AppBrandingPatcher.applyAppNamePatch(xml, "Mohasin Pro <v2>")
        assertTrue(patched.contains("""<string name="app_name">Mohasin Pro &lt;v2&gt;</string>"""))
        assertTrue(patched.contains("""<string name="other">Keep Me</string>"""))
    }

    @Test
    fun parseAppNameReturnsNullWhenMissingOrBlank() {
        assertNull(AppBrandingPatcher.parseAppNameFromXml("<resources><string name=\"other\">Hi</string></resources>"))
        val unchanged = "<resources><string name=\"app_name\">Demo</string></resources>"
        assertEquals(unchanged, AppBrandingPatcher.applyAppNamePatch(unchanged, "   "))
    }
}

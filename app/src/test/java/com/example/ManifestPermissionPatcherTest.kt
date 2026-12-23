package com.example

import com.example.core.ManifestPermissionPatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManifestPermissionPatcherTest {

    private val sampleManifest = """
        <?xml version="1.0" encoding="utf-8"?>
        <manifest xmlns:android="http://schemas.android.com/apk/res/android">

            <uses-permission android:name="android.permission.INTERNET" />
            <uses-permission android:name='android.permission.ACCESS_NETWORK_STATE'></uses-permission>

            <application
                android:label="@string/app_name">
            </application>
        </manifest>
    """.trimIndent()

    @Test
    fun parsesExistingPermissionsAndDeduplicates() {
        val duplicate = sampleManifest.replace(
            "<application",
            "    <uses-permission android:name=\"android.permission.INTERNET\" />\n\n    <application"
        )
        val perms = ManifestPermissionPatcher.parsePermissions(duplicate)
        assertEquals(
            listOf(
                "android.permission.INTERNET",
                "android.permission.ACCESS_NETWORK_STATE"
            ),
            perms
        )
    }

    @Test
    fun addsPermissionBeforeApplicationWithoutDuplicates() {
        val withCam = ManifestPermissionPatcher.addPermission(sampleManifest, "camera")
        assertTrue(withCam.contains("""<uses-permission android:name="android.permission.CAMERA" />"""))
        assertTrue(withCam.indexOf("CAMERA") < withCam.indexOf("<application"))

        val secondAdd = ManifestPermissionPatcher.addPermission(withCam, "android.permission.CAMERA")
        assertEquals(withCam, secondAdd)
    }

    @Test
    fun removesMatchingPermissionOnly() {
        val removed = ManifestPermissionPatcher.removePermission(
            sampleManifest,
            "android.permission.ACCESS_NETWORK_STATE"
        )
        assertFalse(removed.contains("ACCESS_NETWORK_STATE"))
        assertTrue(removed.contains("android.permission.INTERNET"))
        assertTrue(removed.contains("<application"))
    }

    @Test
    fun applyChangesAddsAndRemovesTogether() {
        val desired = listOf(
            "android.permission.INTERNET",
            "android.permission.CAMERA",
            "android.permission.POST_NOTIFICATIONS"
        )
        val patched = ManifestPermissionPatcher.applyChanges(sampleManifest, desired)
        assertEquals(desired, ManifestPermissionPatcher.parsePermissions(patched))
    }

    @Test
    fun normalizesAndValidatesPermissionNames() {
        assertEquals(
            "android.permission.VIBRATE",
            ManifestPermissionPatcher.normalizePermissionName("vibrate")
        )
        assertEquals(
            "com.example.permission.SYNC",
            ManifestPermissionPatcher.normalizePermissionName(" com.example.permission.SYNC ")
        )
        assertTrue(ManifestPermissionPatcher.isValidPermissionName("android.permission.CAMERA"))
        assertFalse(ManifestPermissionPatcher.isValidPermissionName("invalid!name"))
        assertFalse(ManifestPermissionPatcher.isValidPermissionName("   "))
    }
}

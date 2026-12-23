package com.example.core

data class KnownPermission(
    val name: String,
    val labelBn: String,
    val descriptionBn: String,
    val category: String = "System"
)

/**
 * Pure Kotlin helper for inspecting and safely adding/removing <uses-permission>
 * entries inside a target Android project's AndroidManifest.xml.
 */
object ManifestPermissionPatcher {

    private val USES_PERMISSION_TAG_REGEX = Regex(
        """[ \t]*<uses-permission(?:-sdk-23)?\b[^>]*?(?:/>|>\s*</uses-permission(?:-sdk-23)?>)[ \t]*\r?\n?"""
    )

    private val ANDROID_NAME_ATTR_REGEX = Regex(
        """\bandroid:name\s*=\s*(["'])([^"']+)\1"""
    )

    private val APPLICATION_TAG_REGEX = Regex("""(?m)^([ \t]*)<application\b""")
    private val MANIFEST_OPEN_END_REGEX = Regex("""<manifest\b[^>]*>""")

    val PERMISSION_CATEGORIES: List<String> = listOf(
        "All",
        "Network",
        "Media & Sensors",
        "Location & BT",
        "Storage",
        "Phone & Social",
        "System"
    )

    val COMMON_PERMISSIONS: List<KnownPermission> = listOf(
        // Network
        KnownPermission(
            name = "android.permission.INTERNET",
            labelBn = "Internet",
            descriptionBn = "Access websites, APIs, and online data",
            category = "Network"
        ),
        KnownPermission(
            name = "android.permission.ACCESS_NETWORK_STATE",
            labelBn = "Network State",
            descriptionBn = "Check Wi-Fi or mobile data connectivity",
            category = "Network"
        ),
        KnownPermission(
            name = "android.permission.ACCESS_WIFI_STATE",
            labelBn = "Wi-Fi State",
            descriptionBn = "View information about Wi-Fi connections",
            category = "Network"
        ),
        KnownPermission(
            name = "android.permission.CHANGE_WIFI_STATE",
            labelBn = "Change Wi-Fi State",
            descriptionBn = "Enable, disable, or toggle Wi-Fi networks",
            category = "Network"
        ),
        KnownPermission(
            name = "android.permission.CHANGE_NETWORK_STATE",
            labelBn = "Change Network State",
            descriptionBn = "Change network connectivity routes",
            category = "Network"
        ),

        // Media & Sensors
        KnownPermission(
            name = "android.permission.CAMERA",
            labelBn = "Camera",
            descriptionBn = "Take photos, record video, or scan QR codes",
            category = "Media & Sensors"
        ),
        KnownPermission(
            name = "android.permission.RECORD_AUDIO",
            labelBn = "Microphone",
            descriptionBn = "Record audio or capture voice input",
            category = "Media & Sensors"
        ),
        KnownPermission(
            name = "android.permission.MODIFY_AUDIO_SETTINGS",
            labelBn = "Audio Settings",
            descriptionBn = "Control volume, speaker, and audio routing",
            category = "Media & Sensors"
        ),
        KnownPermission(
            name = "android.permission.NFC",
            labelBn = "NFC",
            descriptionBn = "Read and write NFC tags or payments",
            category = "Media & Sensors"
        ),
        KnownPermission(
            name = "android.permission.USE_BIOMETRIC",
            labelBn = "Biometric Auth",
            descriptionBn = "Authenticate using fingerprint or face unlock",
            category = "Media & Sensors"
        ),
        KnownPermission(
            name = "android.permission.BODY_SENSORS",
            labelBn = "Body Sensors",
            descriptionBn = "Read heart rate and health sensor data",
            category = "Media & Sensors"
        ),
        KnownPermission(
            name = "android.permission.ACTIVITY_RECOGNITION",
            labelBn = "Activity Recognition",
            descriptionBn = "Detect steps, walking, running, or driving",
            category = "Media & Sensors"
        ),

        // Location & Bluetooth
        KnownPermission(
            name = "android.permission.ACCESS_FINE_LOCATION",
            labelBn = "Precise Location (GPS)",
            descriptionBn = "Use accurate GPS location for maps",
            category = "Location & BT"
        ),
        KnownPermission(
            name = "android.permission.ACCESS_COARSE_LOCATION",
            labelBn = "Approximate Location",
            descriptionBn = "Estimate general network location",
            category = "Location & BT"
        ),
        KnownPermission(
            name = "android.permission.ACCESS_BACKGROUND_LOCATION",
            labelBn = "Background Location",
            descriptionBn = "Access location while app runs in background",
            category = "Location & BT"
        ),
        KnownPermission(
            name = "android.permission.BLUETOOTH",
            labelBn = "Bluetooth (Legacy)",
            descriptionBn = "Communicate with Bluetooth devices on Android 11-",
            category = "Location & BT"
        ),
        KnownPermission(
            name = "android.permission.BLUETOOTH_ADMIN",
            labelBn = "Bluetooth Admin",
            descriptionBn = "Discover and pair Bluetooth devices on Android 11-",
            category = "Location & BT"
        ),
        KnownPermission(
            name = "android.permission.BLUETOOTH_CONNECT",
            labelBn = "Bluetooth Connect",
            descriptionBn = "Connect to paired Bluetooth devices (Android 12+)",
            category = "Location & BT"
        ),
        KnownPermission(
            name = "android.permission.BLUETOOTH_SCAN",
            labelBn = "Bluetooth Scan",
            descriptionBn = "Scan for nearby Bluetooth devices (Android 12+)",
            category = "Location & BT"
        ),
        KnownPermission(
            name = "android.permission.BLUETOOTH_ADVERTISE",
            labelBn = "Bluetooth Advertise",
            descriptionBn = "Broadcast Bluetooth signal to nearby devices",
            category = "Location & BT"
        ),

        // Storage
        KnownPermission(
            name = "android.permission.READ_MEDIA_IMAGES",
            labelBn = "Read Photos",
            descriptionBn = "Access image files on Android 13+",
            category = "Storage"
        ),
        KnownPermission(
            name = "android.permission.READ_MEDIA_VIDEO",
            labelBn = "Read Videos",
            descriptionBn = "Access video files on Android 13+",
            category = "Storage"
        ),
        KnownPermission(
            name = "android.permission.READ_MEDIA_AUDIO",
            labelBn = "Read Audio",
            descriptionBn = "Access music and audio files on Android 13+",
            category = "Storage"
        ),
        KnownPermission(
            name = "android.permission.READ_EXTERNAL_STORAGE",
            labelBn = "Read Storage",
            descriptionBn = "Read files on shared storage (Android 12-)",
            category = "Storage"
        ),
        KnownPermission(
            name = "android.permission.WRITE_EXTERNAL_STORAGE",
            labelBn = "Write Storage",
            descriptionBn = "Save files to shared storage (Android 10-)",
            category = "Storage"
        ),
        KnownPermission(
            name = "android.permission.MANAGE_EXTERNAL_STORAGE",
            labelBn = "All Files Access",
            descriptionBn = "Manage all files on target app storage",
            category = "Storage"
        ),

        // Phone & Social
        KnownPermission(
            name = "android.permission.READ_CONTACTS",
            labelBn = "Read Contacts",
            descriptionBn = "Access the user's contacts list",
            category = "Phone & Social"
        ),
        KnownPermission(
            name = "android.permission.WRITE_CONTACTS",
            labelBn = "Write Contacts",
            descriptionBn = "Add or edit entries in contacts",
            category = "Phone & Social"
        ),
        KnownPermission(
            name = "android.permission.CALL_PHONE",
            labelBn = "Phone Calls",
            descriptionBn = "Place phone calls directly from the app",
            category = "Phone & Social"
        ),
        KnownPermission(
            name = "android.permission.READ_PHONE_STATE",
            labelBn = "Read Phone State",
            descriptionBn = "Check call status and cellular network info",
            category = "Phone & Social"
        ),
        KnownPermission(
            name = "android.permission.SEND_SMS",
            labelBn = "Send SMS",
            descriptionBn = "Send text messages from the device",
            category = "Phone & Social"
        ),
        KnownPermission(
            name = "android.permission.READ_SMS",
            labelBn = "Read SMS",
            descriptionBn = "Read received text messages",
            category = "Phone & Social"
        ),
        KnownPermission(
            name = "android.permission.READ_CALENDAR",
            labelBn = "Read Calendar",
            descriptionBn = "View events stored on device calendars",
            category = "Phone & Social"
        ),
        KnownPermission(
            name = "android.permission.WRITE_CALENDAR",
            labelBn = "Write Calendar",
            descriptionBn = "Create or modify calendar events",
            category = "Phone & Social"
        ),

        // System
        KnownPermission(
            name = "android.permission.POST_NOTIFICATIONS",
            labelBn = "Notifications",
            descriptionBn = "Show push alerts on Android 13+",
            category = "System"
        ),
        KnownPermission(
            name = "android.permission.VIBRATE",
            labelBn = "Vibrate",
            descriptionBn = "Trigger haptic feedback and alerts",
            category = "System"
        ),
        KnownPermission(
            name = "android.permission.WAKE_LOCK",
            labelBn = "Wake Lock",
            descriptionBn = "Keep CPU awake during background work",
            category = "System"
        ),
        KnownPermission(
            name = "android.permission.FOREGROUND_SERVICE",
            labelBn = "Foreground Service",
            descriptionBn = "Run ongoing tasks reliably in the background",
            category = "System"
        ),
        KnownPermission(
            name = "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
            labelBn = "FGS Data Sync",
            descriptionBn = "Run background uploads or sync services",
            category = "System"
        ),
        KnownPermission(
            name = "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK",
            labelBn = "FGS Media Playback",
            descriptionBn = "Keep audio or video playing in background",
            category = "System"
        ),
        KnownPermission(
            name = "android.permission.FOREGROUND_SERVICE_LOCATION",
            labelBn = "FGS Location",
            descriptionBn = "Track location during active navigation",
            category = "System"
        ),
        KnownPermission(
            name = "android.permission.FOREGROUND_SERVICE_CAMERA",
            labelBn = "FGS Camera",
            descriptionBn = "Continue camera access during foreground work",
            category = "System"
        ),
        KnownPermission(
            name = "android.permission.RECEIVE_BOOT_COMPLETED",
            labelBn = "Start at Boot",
            descriptionBn = "Restart reminders or services after reboot",
            category = "System"
        ),
        KnownPermission(
            name = "android.permission.SCHEDULE_EXACT_ALARM",
            labelBn = "Exact Alarms",
            descriptionBn = "Schedule time-critical alarms and reminders",
            category = "System"
        ),
        KnownPermission(
            name = "android.permission.REQUEST_INSTALL_PACKAGES",
            labelBn = "Install APKs",
            descriptionBn = "Prompt system installer for downloaded APKs",
            category = "System"
        ),
        KnownPermission(
            name = "android.permission.SYSTEM_ALERT_WINDOW",
            labelBn = "Draw Over Apps",
            descriptionBn = "Display floating overlays on top of other apps",
            category = "System"
        ),
        KnownPermission(
            name = "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
            labelBn = "Battery Exemption",
            descriptionBn = "Ask to bypass Doze battery restrictions",
            category = "System"
        ),
        KnownPermission(
            name = "android.permission.QUERY_ALL_PACKAGES",
            labelBn = "Query All Apps",
            descriptionBn = "List all installed apps on the device",
            category = "System"
        )
    )

    private val KNOWN_BY_NAME: Map<String, KnownPermission> =
        COMMON_PERMISSIONS.associateBy { it.name }

    fun describe(permissionName: String): KnownPermission? = KNOWN_BY_NAME[permissionName]

    fun shortLabel(permissionName: String): String {
        return KNOWN_BY_NAME[permissionName]?.labelBn
            ?: permissionName.substringAfterLast('.').replace('_', ' ')
    }

    /**
     * Normalizes user-entered permission strings.
     * Example: "camera" -> "android.permission.CAMERA"
     */
    fun normalizePermissionName(raw: String): String {
        val cleaned = raw.trim()
            .replace("\"", "")
            .replace("'", "")
            .replace(" ", "")
        if (cleaned.isBlank()) return ""
        return if (cleaned.contains('.')) {
            cleaned
        } else {
            "android.permission.${cleaned.uppercase()}"
        }
    }

    fun isValidPermissionName(name: String): Boolean {
        if (name.isBlank()) return false
        return Regex("""^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$""").matches(name)
    }

    /**
     * Reads all declared <uses-permission android:name="..."> values in order without duplicates.
     */
    fun parsePermissions(manifestXml: String): List<String> {
        val result = linkedSetOf<String>()
        USES_PERMISSION_TAG_REGEX.findAll(manifestXml).forEach { match ->
            val nameMatch = ANDROID_NAME_ATTR_REGEX.find(match.value)
            val perm = nameMatch?.groupValues?.getOrNull(2)?.trim().orEmpty()
            if (perm.isNotBlank()) {
                result.add(perm)
            }
        }
        return result.toList()
    }

    /**
     * Adds a <uses-permission> tag cleanly before <application> if not already present.
     */
    fun addPermission(manifestXml: String, permissionName: String): String {
        val normalized = normalizePermissionName(permissionName)
        if (!isValidPermissionName(normalized)) return manifestXml
        val existing = parsePermissions(manifestXml)
        if (normalized in existing) return manifestXml

        val newLine = "    <uses-permission android:name=\"$normalized\" />\n"
        val appMatch = APPLICATION_TAG_REGEX.find(manifestXml)
        if (appMatch != null) {
            val insertAt = appMatch.range.first
            val prefix = manifestXml.substring(0, insertAt)
            val suffix = manifestXml.substring(insertAt)
            val needsNewline = prefix.isNotEmpty() && !prefix.endsWith('\n')
            return buildString {
                append(prefix)
                if (needsNewline) append('\n')
                append(newLine)
                append(suffix)
            }
        }

        val manifestEnd = MANIFEST_OPEN_END_REGEX.find(manifestXml)
        if (manifestEnd != null) {
            val insertAt = manifestEnd.range.last + 1
            val prefix = manifestXml.substring(0, insertAt)
            val suffix = manifestXml.substring(insertAt)
            return "$prefix\n$newLine$suffix"
        }
        return manifestXml
    }

    /**
     * Removes all matching <uses-permission> tags for the given permission name.
     */
    fun removePermission(manifestXml: String, permissionName: String): String {
        val normalized = normalizePermissionName(permissionName)
        if (normalized.isBlank()) return manifestXml
        val updated = USES_PERMISSION_TAG_REGEX.replace(manifestXml) { match ->
            val found = ANDROID_NAME_ATTR_REGEX.find(match.value)?.groupValues?.getOrNull(2)?.trim()
            if (found == normalized) "" else match.value
        }
        return updated.replace(Regex("""(\r?\n){3,}"""), "\n\n")
    }

    /**
     * Synchronizes AndroidManifest.xml with the user's desired permission list.
     */
    fun applyChanges(manifestXml: String, desiredPermissions: List<String>): String {
        val current = parsePermissions(manifestXml)
        val desiredNormalized = desiredPermissions
            .map { normalizePermissionName(it) }
            .filter { isValidPermissionName(it) }
            .distinct()

        var result = manifestXml
        current.filter { it !in desiredNormalized }.forEach { toRemove ->
            result = removePermission(result, toRemove)
        }
        desiredNormalized.filter { it !in current }.forEach { toAdd ->
            result = addPermission(result, toAdd)
        }
        return result
    }
}

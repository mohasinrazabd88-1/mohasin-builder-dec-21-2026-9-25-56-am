package com.example.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.ZipInputStream

sealed class WebAppSource {
    data class WebLink(val url: String) : WebAppSource()
    data class HtmlBundle(
        val displayName: String,
        val bytes: ByteArray,
        val isZip: Boolean
    ) : WebAppSource()
}

data class WebAppConfig(
    val appName: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Int,
    val source: WebAppSource,
    val enableJavaScript: Boolean = true,
    val allowZoom: Boolean = false,
    val fullscreen: Boolean = false,
    val openExternalInBrowser: Boolean = true,
    val enablePullToRefresh: Boolean = true
)

/**
 * Generates a complete, ready-to-build Android Gradle Kotlin WebView project from either
 * a live website URL or a local HTML file / website ZIP bundle.
 */
object WebAppProjectGenerator {

    private const val MAX_WEB_ZIP_BYTES = 80L * 1024L * 1024L

    fun normalizeUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    fun isValidUrl(url: String): Boolean {
        val normalized = normalizeUrl(url)
        return normalized.matches(Regex("""^https?://[a-zA-Z0-9.-]+(\.[a-zA-Z]{2,}|:\d+)(/.*)?$"""))
    }

    fun sanitizePackageName(raw: String, fallbackName: String): String {
        val candidate = raw.trim().lowercase(Locale.US)
        if (candidate.matches(Regex("""^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*){1,5}$"""))) {
            return candidate
        }
        val slug = fallbackName.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "")
            .take(18)
            .ifBlank { "webapp" }
        val safeSlug = if (slug.first().isDigit()) "app$slug" else slug
        return "com.mohasin.$safeSlug"
    }

    suspend fun generate(context: Context, config: WebAppConfig): ZipValidationResult =
        withContext(Dispatchers.IO) {
            val cacheRoot = File(context.cacheDir, "extracted_projects")
            cacheRoot.mkdirs()
            val projectDir = File(cacheRoot, "web_${System.currentTimeMillis()}")
            projectDir.mkdirs()

            val safeAppName = config.appName.trim().ifBlank { "My Web App" }
            val safePackage = sanitizePackageName(config.packageName, safeAppName)
            val safeVersionName = config.versionName.trim().replace("\"", "").replace("'", "").ifBlank { "1.0.0" }
            val safeVersionCode = config.versionCode.coerceAtLeast(1)

            val isLocalHtml: Boolean
            val startUrl: String

            when (val src = config.source) {
                is WebAppSource.WebLink -> {
                    val normalized = normalizeUrl(src.url)
                    if (!isValidUrl(normalized)) {
                        throw IllegalArgumentException("Enter a valid website URL, e.g. https://example.com")
                    }
                    isLocalHtml = false
                    startUrl = normalized
                }
                is WebAppSource.HtmlBundle -> {
                    isLocalHtml = true
                    val wwwDir = File(projectDir, "app/src/main/assets/www")
                    wwwDir.mkdirs()
                    val entryFile = if (src.isZip) {
                        extractWebZip(src.bytes, wwwDir)
                    } else {
                        val target = File(wwwDir, "index.html")
                        target.writeBytes(src.bytes)
                        "index.html"
                    }
                    startUrl = "file:///android_asset/www/$entryFile"
                }
            }

            val usesCleartext = !isLocalHtml && startUrl.startsWith("http://", ignoreCase = true)
            val packagePath = safePackage.replace('.', '/')

            // 1. Gradle root files
            writeFile(
                projectDir,
                "settings.gradle.kts",
                """
                pluginManagement {
                    repositories {
                        google()
                        mavenCentral()
                        gradlePluginPortal()
                    }
                }
                dependencyResolutionManagement {
                    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
                    repositories {
                        google()
                        mavenCentral()
                    }
                }
                rootProject.name = "${escapeKotlin(safeAppName)}"
                include(":app")
                """.trimIndent() + "\n"
            )

            writeFile(
                projectDir,
                "build.gradle.kts",
                """
                plugins {
                    id("com.android.application") version "8.7.3" apply false
                    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
                }
                """.trimIndent() + "\n"
            )

            writeFile(
                projectDir,
                "gradle.properties",
                """
                org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8
                android.useAndroidX=true
                kotlin.code.style=official
                android.nonTransitiveRClass=true
                """.trimIndent() + "\n"
            )

            writeFile(
                projectDir,
                "gradle/wrapper/gradle-wrapper.properties",
                """
                distributionBase=GRADLE_USER_HOME
                distributionPath=wrapper/dists
                distributionUrl=https\://services.gradle.org/distributions/gradle-8.11.1-bin.zip
                networkTimeout=10000
                validateDistributionUrl=true
                zipStoreBase=GRADLE_USER_HOME
                zipStorePath=wrapper/dists
                """.trimIndent() + "\n"
            )

            // 2. App module build.gradle.kts (all required AndroidX & WebView libraries included)
            writeFile(
                projectDir,
                "app/build.gradle.kts",
                """
                plugins {
                    id("com.android.application")
                    id("org.jetbrains.kotlin.android")
                }

                android {
                    namespace = "$safePackage"
                    compileSdk = 35

                    defaultConfig {
                        applicationId = "$safePackage"
                        minSdk = 24
                        targetSdk = 35
                        versionCode = $safeVersionCode
                        versionName = "$safeVersionName"
                    }

                    buildTypes {
                        release {
                            isMinifyEnabled = false
                            proguardFiles(
                                getDefaultProguardFile("proguard-android-optimize.txt"),
                                "proguard-rules.pro"
                            )
                        }
                        debug {
                            isMinifyEnabled = false
                        }
                    }

                    compileOptions {
                        sourceCompatibility = JavaVersion.VERSION_17
                        targetCompatibility = JavaVersion.VERSION_17
                    }
                    kotlinOptions {
                        jvmTarget = "17"
                    }
                }

                dependencies {
                    implementation("androidx.core:core-ktx:1.15.0")
                    implementation("androidx.appcompat:appcompat:1.7.0")
                    implementation("androidx.activity:activity-ktx:1.9.3")
                    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
                    implementation("androidx.webkit:webkit:1.12.1")
                    implementation("com.google.android.material:material:1.12.0")
                }
                """.trimIndent() + "\n"
            )

            writeFile(
                projectDir,
                "app/proguard-rules.pro",
                """
                -keepclassmembers class * {
                    @android.webkit.JavascriptInterface <methods>;
                }
                """.trimIndent() + "\n"
            )

            // 3. AndroidManifest.xml
            writeFile(
                projectDir,
                "app/src/main/AndroidManifest.xml",
                """
                <?xml version="1.0" encoding="utf-8"?>
                <manifest xmlns:android="http://schemas.android.com/apk/res/android">

                    <uses-permission android:name="android.permission.INTERNET" />
                    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />

                    <application
                        android:allowBackup="true"
                        android:hardwareAccelerated="true"
                        android:icon="@mipmap/ic_launcher"
                        android:label="@string/app_name"
                        android:roundIcon="@mipmap/ic_launcher_round"
                        android:supportsRtl="true"
                        android:usesCleartextTraffic="$usesCleartext"
                        android:theme="@style/Theme.WebApp">
                        <activity
                            android:name=".MainActivity"
                            android:configChanges="orientation|screenSize|keyboardHidden"
                            android:exported="true"
                            android:windowSoftInputMode="adjustResize">
                            <intent-filter>
                                <action android:name="android.intent.action.MAIN" />
                                <category android:name="android.intent.category.LAUNCHER" />
                            </intent-filter>
                        </activity>
                    </application>

                </manifest>
                """.trimIndent() + "\n"
            )

            // 4. Resources (strings, themes, layout, default adaptive launcher icon)
            writeFile(
                projectDir,
                "app/src/main/res/values/strings.xml",
                """
                <resources>
                    <string name="app_name">${AppBrandingPatcher.escapeXml(safeAppName)}</string>
                </resources>
                """.trimIndent() + "\n"
            )

            writeFile(
                projectDir,
                "app/src/main/res/values/themes.xml",
                """
                <resources>
                    <style name="Theme.WebApp" parent="Theme.MaterialComponents.DayNight.NoActionBar">
                        <item name="android:statusBarColor">#FFFFFF</item>
                        <item name="android:windowLightStatusBar">true</item>
                    </style>
                </resources>
                """.trimIndent() + "\n"
            )

            writeFile(
                projectDir,
                "app/src/main/res/layout/activity_main.xml",
                """
                <?xml version="1.0" encoding="utf-8"?>
                <FrameLayout xmlns:android="http://schemas.android.com/apk/res/android"
                    android:id="@+id/rootContainer"
                    android:layout_width="match_parent"
                    android:layout_height="match_parent"
                    android:background="#FFFFFF">

                    <androidx.swiperefreshlayout.widget.SwipeRefreshLayout
                        android:id="@+id/swipeRefresh"
                        android:layout_width="match_parent"
                        android:layout_height="match_parent">

                        <WebView
                            android:id="@+id/webView"
                            android:layout_width="match_parent"
                            android:layout_height="match_parent" />

                    </androidx.swiperefreshlayout.widget.SwipeRefreshLayout>

                    <ProgressBar
                        android:id="@+id/progressBar"
                        style="?android:attr/progressBarStyleHorizontal"
                        android:layout_width="match_parent"
                        android:layout_height="3dp"
                        android:max="100"
                        android:progressDrawable="@android:drawable/progress_horizontal"
                        android:visibility="gone" />

                    <LinearLayout
                        android:id="@+id/errorLayout"
                        android:layout_width="match_parent"
                        android:layout_height="match_parent"
                        android:background="#FFFFFF"
                        android:gravity="center"
                        android:orientation="vertical"
                        android:padding="28dp"
                        android:visibility="gone">

                        <TextView
                            android:id="@+id/errorTitle"
                            android:layout_width="wrap_content"
                            android:layout_height="wrap_content"
                            android:text="Could not load page"
                            android:textColor="#1C1B1F"
                            android:textSize="20sp"
                            android:textStyle="bold" />

                        <TextView
                            android:id="@+id/errorMessage"
                            android:layout_width="wrap_content"
                            android:layout_height="wrap_content"
                            android:layout_marginTop="8dp"
                            android:gravity="center"
                            android:text="Please check your internet connection and try again."
                            android:textColor="#5E5B62"
                            android:textSize="14sp" />

                        <Button
                            android:id="@+id/retryButton"
                            android:layout_width="wrap_content"
                            android:layout_height="wrap_content"
                            android:layout_marginTop="20dp"
                            android:text="Retry" />
                    </LinearLayout>

                </FrameLayout>
                """.trimIndent() + "\n"
            )

            // Default clean orange web launcher icon (replaced if user uploads a custom logo)
            writeFile(
                projectDir,
                "app/src/main/res/drawable/ic_launcher_background.xml",
                """
                <?xml version="1.0" encoding="utf-8"?>
                <vector xmlns:android="http://schemas.android.com/apk/res/android"
                    android:width="108dp"
                    android:height="108dp"
                    android:viewportWidth="108"
                    android:viewportHeight="108">
                    <path
                        android:fillColor="#FF5A1F"
                        android:pathData="M0,0h108v108h-108z" />
                </vector>
                """.trimIndent() + "\n"
            )
            writeFile(
                projectDir,
                "app/src/main/res/drawable/ic_launcher_foreground.xml",
                """
                <?xml version="1.0" encoding="utf-8"?>
                <vector xmlns:android="http://schemas.android.com/apk/res/android"
                    android:width="108dp"
                    android:height="108dp"
                    android:viewportWidth="108"
                    android:viewportHeight="108">
                    <path
                        android:strokeColor="#FFFFFF"
                        android:strokeWidth="5"
                        android:fillColor="#00000000"
                        android:pathData="M54,30a24,24 0,1 0,0.01 0z" />
                    <path
                        android:strokeColor="#FFFFFF"
                        android:strokeWidth="4"
                        android:fillColor="#00000000"
                        android:pathData="M30,54h48M54,30c-9,9 -9,39 0,48M54,30c9,9 9,39 0,48" />
                </vector>
                """.trimIndent() + "\n"
            )
            val adaptiveXml = """
                <?xml version="1.0" encoding="utf-8"?>
                <adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
                    <background android:drawable="@drawable/ic_launcher_background" />
                    <foreground android:drawable="@drawable/ic_launcher_foreground" />
                </adaptive-icon>
            """.trimIndent() + "\n"
            writeFile(projectDir, "app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml", adaptiveXml)
            writeFile(projectDir, "app/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml", adaptiveXml)

            // 5. Full-featured WebView MainActivity.kt
            writeFile(
                projectDir,
                "app/src/main/java/$packagePath/MainActivity.kt",
                buildMainActivitySource(
                    packageName = safePackage,
                    startUrl = startUrl,
                    isLocalHtml = isLocalHtml,
                    enableJs = config.enableJavaScript,
                    allowZoom = config.allowZoom,
                    fullscreen = config.fullscreen,
                    openExternalInBrowser = config.openExternalInBrowser,
                    enablePullToRefresh = config.enablePullToRefresh
                )
            )

            val files = AppBrandingPatcher.rebuildFileList(projectDir)
            ZipValidationResult(
                extractedDir = projectDir,
                rootPrefixStripped = "",
                files = files,
                totalBytes = files.sumOf { it.sizeBytes },
                hasSettingsGradle = true,
                hasAppBuildGradle = true,
                hasGradleWrapper = false,
                detectedProjectName = safeAppName,
                isValid = true,
                errorMessage = null
            )
        }

    private fun buildMainActivitySource(
        packageName: String,
        startUrl: String,
        isLocalHtml: Boolean,
        enableJs: Boolean,
        allowZoom: Boolean,
        fullscreen: Boolean,
        openExternalInBrowser: Boolean,
        enablePullToRefresh: Boolean
    ): String {
        val escapedUrl = escapeKotlin(startUrl)
        return """
package $packageName

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var progressBar: ProgressBar
    private lateinit var errorLayout: LinearLayout
    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    private val startUrl = "$escapedUrl"
    private val isLocalHtml = $isLocalHtml
    private val openExternalInBrowser = $openExternalInBrowser
    private val pullToRefreshEnabled = $enablePullToRefresh

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, data)
        filePathCallback?.onReceiveValue(uris)
        filePathCallback = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val rootContainer = findViewById<FrameLayout>(R.id.rootContainer)
        if ($fullscreen) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowInsetsControllerCompat(window, rootContainer).apply {
                hide(WindowInsetsCompat.Type.systemBars())
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            ViewCompat.setOnApplyWindowInsetsListener(rootContainer) { view, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }

        webView = findViewById(R.id.webView)
        swipeRefresh = findViewById(R.id.swipeRefresh)
        progressBar = findViewById(R.id.progressBar)
        errorLayout = findViewById(R.id.errorLayout)

        findViewById<Button>(R.id.retryButton).setOnClickListener {
            errorLayout.visibility = View.GONE
            webView.reload()
        }

        swipeRefresh.isEnabled = pullToRefreshEnabled && !isLocalHtml
        swipeRefresh.setOnRefreshListener {
            webView.reload()
        }

        val startHost = runCatching { Uri.parse(startUrl).host.orEmpty() }.getOrDefault("")

        webView.settings.apply {
            javaScriptEnabled = $enableJs
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom($allowZoom)
            builtInZoomControls = $allowZoom
            displayZoomControls = false
            allowFileAccess = isLocalHtml
            allowContentAccess = true
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            cacheMode = WebSettings.LOAD_DEFAULT
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (newProgress in 1..99) {
                    progressBar.visibility = View.VISIBLE
                    progressBar.progress = newProgress
                } else {
                    progressBar.visibility = View.GONE
                }
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                this@MainActivity.filePathCallback?.onReceiveValue(null)
                this@MainActivity.filePathCallback = filePathCallback
                return try {
                    val intent = fileChooserParams?.createIntent() ?: return false
                    fileChooserLauncher.launch(intent)
                    true
                } catch (_: Exception) {
                    this@MainActivity.filePathCallback = null
                    false
                }
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                errorLayout.visibility = View.GONE
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                swipeRefresh.isRefreshing = false
                progressBar.visibility = View.GONE
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    swipeRefresh.isRefreshing = false
                    progressBar.visibility = View.GONE
                    errorLayout.visibility = View.VISIBLE
                }
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val uri = request?.url ?: return false
                val scheme = uri.scheme?.lowercase().orEmpty()
                if (scheme == "file") return false
                if (scheme != "http" && scheme != "https") {
                    openExternally(uri)
                    return true
                }
                if (openExternalInBrowser && !isLocalHtml) {
                    val host = uri.host.orEmpty()
                    if (startHost.isNotBlank() &&
                        host.isNotBlank() &&
                        !host.equals(startHost, ignoreCase = true) &&
                        !host.endsWith(".${'$'}startHost", ignoreCase = true)
                    ) {
                        openExternally(uri)
                        return true
                    }
                }
                return false
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState)
        } else {
            webView.loadUrl(startUrl)
        }
    }

    private fun openExternally(uri: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: ActivityNotFoundException) {
            // No handler installed on device
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onDestroy() {
        webView.destroy()
        super.onDestroy()
    }
}
""".trimIndent() + "\n"
    }

    private fun extractWebZip(zipBytes: ByteArray, destDir: File): String {
        val canonicalBase = destDir.canonicalPath + File.separator
        var total = 0L
        var sawAndroidManifest = false
        try {
            ZipInputStream(ByteArrayInputStream(zipBytes).buffered()).use { zis ->
                val buf = ByteArray(8192)
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val normalized = entry.name.replace('\\', '/').trimStart('/')
                    if (normalized.equals("AndroidManifest.xml", ignoreCase = true)) {
                        sawAndroidManifest = true
                    }
                    if (normalized.isBlank() || normalized.startsWith("__MACOSX/")) {
                        zis.closeEntry()
                        continue
                    }
                    val target = File(destDir, normalized)
                    if (!target.canonicalPath.startsWith(canonicalBase)) {
                        zis.closeEntry()
                        continue
                    }
                    if (entry.isDirectory) {
                        target.mkdirs()
                    } else {
                        target.parentFile?.mkdirs()
                        FileOutputStream(target).use { fos ->
                            while (true) {
                                val r = zis.read(buf)
                                if (r <= 0) break
                                total += r
                                if (total > MAX_WEB_ZIP_BYTES) {
                                    throw IllegalArgumentException("HTML ZIP is too large (max 80 MB).")
                                }
                                fos.write(buf, 0, r)
                            }
                        }
                    }
                    zis.closeEntry()
                }
            }
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: java.io.IOException) {
            throw IllegalArgumentException(
                if (sawAndroidManifest) {
                    "This file is an Android APK archive, not a website ZIP. Use the \"Build APK\" tab to rebuild & sign APKs offline."
                } else {
                    "Could not read the ZIP archive (file may be corrupted, incomplete, or not a valid HTML ZIP)."
                }
            )
        }

        // If the ZIP had a single wrapping root folder, lift its contents directly into www/
        val children = destDir.listFiles()?.filter { it.name != "__MACOSX" }.orEmpty()
        if (children.size == 1 && children[0].isDirectory) {
            val innerRoot = children[0]
            innerRoot.listFiles()?.forEach { child ->
                child.renameTo(File(destDir, child.name))
            }
            innerRoot.deleteRecursively()
        }

        val allFiles = destDir.walkTopDown().filter { it.isFile }.toList()
        val indexFile = allFiles.firstOrNull { it.name.equals("index.html", ignoreCase = true) }
            ?: allFiles.firstOrNull { it.extension.equals("html", ignoreCase = true) }
            ?: allFiles.firstOrNull { it.extension.equals("htm", ignoreCase = true) }
            ?: throw IllegalArgumentException(
                if (sawAndroidManifest) {
                    "This file is an Android APK, not a website ZIP. Use the \"Build APK\" tab to rebuild & sign APKs offline."
                } else {
                    "No index.html or .html file found inside the ZIP."
                }
            )

        return indexFile.canonicalPath.removePrefix(canonicalBase).replace('\\', '/')
    }

    private fun writeFile(root: File, relativePath: String, content: String) {
        val file = File(root, relativePath)
        file.parentFile?.mkdirs()
        file.writeText(content, Charsets.UTF_8)
    }

    private fun escapeKotlin(value: String): String =
        value.replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\$", "\\\$")
}

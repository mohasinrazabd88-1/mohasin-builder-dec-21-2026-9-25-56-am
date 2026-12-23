package com.example.core

/**
 * Generates a self-contained GitHub Actions workflow YAML that builds:
 * 1. app-debug.apk
 * 2. app-release.apk (signed using auto-generated GitHub Secrets keystore)
 * 3. app-release.aab (signed bundle)
 * Zero manual Gradle signing configuration required in the user's project.
 */
object WorkflowTemplates {

    const val WORKFLOW_PATH = ".github/workflows/mohasin-build.yml"
    const val WORKFLOW_FILE_NAME = "mohasin-build.yml"

    const val ARTIFACT_DEBUG_APK = "app-debug-apk"
    const val ARTIFACT_RELEASE_APK = "app-release-apk"
    const val ARTIFACT_RELEASE_AAB = "app-release-aab"

    fun generateBuildWorkflow(): String = """
name: Mohasin Builder CI

on:
  workflow_dispatch:
    inputs:
      build_target:
        description: 'Build target (debug_apk, release_apk, release_aab, all)'
        required: false
        default: 'all'
        type: choice
        options:
          - debug_apk
          - release_apk
          - release_aab
          - all

permissions:
  contents: read

jobs:
  build:
    name: Build APK & AAB
    runs-on: ubuntu-latest
    timeout-minutes: 45

    steps:
      - name: Checkout repository
        uses: actions/checkout@v7

      - name: Set up JDK 21
        uses: actions/setup-java@v6
        with:
          distribution: 'temurin'
          java-version: '21'

      - name: Set up Gradle
        uses: gradle/actions/setup-gradle@v6

      - name: Prepare Gradle runner
        run: |
          if [ -f "./gradlew" ]; then
            chmod +x ./gradlew
            echo "GRADLE_CMD=./gradlew" >> ${'$'}GITHUB_ENV
          else
            echo "gradlew not found, generating wrapper"
            gradle wrapper --gradle-version 8.11.1 || true
            if [ -f "./gradlew" ]; then
              chmod +x ./gradlew
              echo "GRADLE_CMD=./gradlew" >> ${'$'}GITHUB_ENV
            else
              echo "GRADLE_CMD=gradle" >> ${'$'}GITHUB_ENV
            fi
          fi

      - name: Show selected build target
        run: |
          TARGET="${'$'}{{ inputs.build_target || 'all' }}"
          echo "Selected build target: ${'$'}TARGET"

      - name: Decode signing keystore
        if: ${'$'}{{ (inputs.build_target || 'all') == 'release_apk' || (inputs.build_target || 'all') == 'release_aab' || (inputs.build_target || 'all') == 'all' }}
        env:
          KEYSTORE_BASE64: ${'$'}{{ secrets.KEYSTORE_BASE64 }}
        run: |
          printf '%s' "${'$'}KEYSTORE_BASE64" | tr -d '\r\n ' | base64 --decode > "${'$'}GITHUB_WORKSPACE/mohasin-release.jks"
          ls -lh "${'$'}GITHUB_WORKSPACE/mohasin-release.jks"

      - name: Build Debug APK
        if: ${'$'}{{ (inputs.build_target || 'all') == 'debug_apk' || (inputs.build_target || 'all') == 'all' }}
        run: |
          ${'$'}GRADLE_CMD :app:assembleDebug --no-daemon --stacktrace

      - name: Build Signed Release APK
        if: ${'$'}{{ (inputs.build_target || 'all') == 'release_apk' || (inputs.build_target || 'all') == 'all' }}
        env:
          KEYSTORE_PASSWORD: ${'$'}{{ secrets.KEYSTORE_PASSWORD }}
          KEY_ALIAS: ${'$'}{{ secrets.KEY_ALIAS }}
          KEY_PASSWORD: ${'$'}{{ secrets.KEY_PASSWORD }}
        run: |
          ${'$'}GRADLE_CMD :app:assembleRelease \
            -Pandroid.injected.signing.store.file="${'$'}GITHUB_WORKSPACE/mohasin-release.jks" \
            -Pandroid.injected.signing.store.password="${'$'}KEYSTORE_PASSWORD" \
            -Pandroid.injected.signing.key.alias="${'$'}KEY_ALIAS" \
            -Pandroid.injected.signing.key.password="${'$'}KEY_PASSWORD" \
            -Pandroid.injected.signing.v1.enabled=true \
            -Pandroid.injected.signing.v2.enabled=true \
            --no-daemon --stacktrace

      - name: Build Signed Release AAB (Play Store)
        if: ${'$'}{{ (inputs.build_target || 'all') == 'release_aab' || (inputs.build_target || 'all') == 'all' }}
        env:
          KEYSTORE_PASSWORD: ${'$'}{{ secrets.KEYSTORE_PASSWORD }}
          KEY_ALIAS: ${'$'}{{ secrets.KEY_ALIAS }}
          KEY_PASSWORD: ${'$'}{{ secrets.KEY_PASSWORD }}
        run: |
          ${'$'}GRADLE_CMD :app:bundleRelease \
            -Pandroid.injected.signing.store.file="${'$'}GITHUB_WORKSPACE/mohasin-release.jks" \
            -Pandroid.injected.signing.store.password="${'$'}KEYSTORE_PASSWORD" \
            -Pandroid.injected.signing.key.alias="${'$'}KEY_ALIAS" \
            -Pandroid.injected.signing.key.password="${'$'}KEY_PASSWORD" \
            -Pandroid.injected.signing.v1.enabled=true \
            -Pandroid.injected.signing.v2.enabled=true \
            --no-daemon --stacktrace

      - name: Collect build outputs
        run: |
          mkdir -p build_out/debug build_out/release build_out/aab
          if [ -d "app/build/outputs/apk/debug" ]; then
            DEBUG_APK=${'$'}(find app/build/outputs/apk/debug -name "*.apk" | head -n 1)
            if [ -n "${'$'}DEBUG_APK" ]; then
              cp -f "${'$'}DEBUG_APK" build_out/debug/app-debug.apk
            fi
          fi
          if [ -d "app/build/outputs/apk/release" ]; then
            RELEASE_APK=${'$'}(find app/build/outputs/apk/release -name "*.apk" | head -n 1)
            if [ -n "${'$'}RELEASE_APK" ]; then
              cp -f "${'$'}RELEASE_APK" build_out/release/app-release.apk
            fi
          fi
          if [ -d "app/build/outputs/bundle/release" ]; then
            RELEASE_AAB=${'$'}(find app/build/outputs/bundle/release -name "*.aab" | head -n 1)
            if [ -n "${'$'}RELEASE_AAB" ]; then
              cp -f "${'$'}RELEASE_AAB" build_out/aab/app-release.aab
            fi
          fi
          ls -lh build_out/debug build_out/release build_out/aab

      - name: Upload Debug APK
        if: ${'$'}{{ (inputs.build_target || 'all') == 'debug_apk' || (inputs.build_target || 'all') == 'all' }}
        uses: actions/upload-artifact@v7
        with:
          name: $ARTIFACT_DEBUG_APK
          path: build_out/debug/app-debug.apk
          if-no-files-found: ${'$'}{{ (inputs.build_target || 'all') == 'debug_apk' && 'error' || 'warn' }}
          retention-days: 30

      - name: Upload Release APK
        if: ${'$'}{{ (inputs.build_target || 'all') == 'release_apk' || (inputs.build_target || 'all') == 'all' }}
        uses: actions/upload-artifact@v7
        with:
          name: $ARTIFACT_RELEASE_APK
          path: build_out/release/app-release.apk
          if-no-files-found: ${'$'}{{ (inputs.build_target || 'all') == 'release_apk' && 'error' || 'warn' }}
          retention-days: 30

      - name: Upload Release AAB
        if: ${'$'}{{ (inputs.build_target || 'all') == 'release_aab' || (inputs.build_target || 'all') == 'all' }}
        uses: actions/upload-artifact@v7
        with:
          name: $ARTIFACT_RELEASE_AAB
          path: build_out/aab/app-release.aab
          if-no-files-found: ${'$'}{{ (inputs.build_target || 'all') == 'release_aab' && 'error' || 'warn' }}
          retention-days: 30

      - name: Cleanup keystore
        if: always()
        run: rm -f "${'$'}GITHUB_WORKSPACE/mohasin-release.jks"
""".trimIndent() + "\n"
}

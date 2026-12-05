package com.nexus.studio.factory

import java.util.Base64

/** Generates a real, buildable Android project (Gradle + GitHub Actions) for the APK Factory. */
object ProjectTemplate {

    // Fixed debug keystore (base64) so generated projects always produce
    // consistently-signed, install-upgradeable APKs across CI runs.
    private const val KEYSTORE_B64 = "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"

    data class GeneratedFile(val path: String, val content: String)

    fun files(
        appName: String,
        packageName: String,
        language: String, // kotlin | java
        ui: String,       // compose | xml
        minSdk: Int,
    ): List<GeneratedFile> {
        val useCompose = ui == "compose" && language == "kotlin"
        val pkgPath = packageName.replace('.', '/')
        val out = mutableListOf(
            GeneratedFile("settings.gradle.kts", settingsGradle()),
            GeneratedFile("build.gradle.kts", rootBuildGradle()),
            GeneratedFile("gradle.properties", gradleProperties()),
            GeneratedFile("app/build.gradle.kts", appBuildGradle(packageName, appName, minSdk, useCompose)),
            GeneratedFile("app/src/main/AndroidManifest.xml", manifest(packageName, appName, useCompose)),
            GeneratedFile(".github/workflows/build.yml", workflow()),
            GeneratedFile(".gitignore", ".gradle/\nbuild/\napp/build/\napp/debug.keystore\nlocal.properties\n*.iml\n.idea/\n"),
            GeneratedFile("README.md", readme(appName, packageName)),
        )
        if (useCompose) {
            out += GeneratedFile(
                "app/src/main/java/$pkgPath/MainActivity.kt",
                composeActivity(packageName, appName)
            )
        } else {
            out += GeneratedFile(
                "app/src/main/res/layout/activity_main.xml",
                xmlLayout(appName)
            )
            if (language == "java") {
                out += GeneratedFile(
                    "app/src/main/java/$pkgPath/MainActivity.java",
                    javaActivity(packageName, appName)
                )
            } else {
                out += GeneratedFile(
                    "app/src/main/java/$pkgPath/MainActivity.kt",
                    kotlinXmlActivity(packageName, appName)
                )
            }
        }
        return out
    }

    fun encode(content: String): String =
        Base64.getEncoder().encodeToString(content.toByteArray(Charsets.UTF_8))

    // ---------- templates ----------

    private fun readme(appName: String, pkg: String) = """# $appName

Android app — package `$pkg`.

## Developer

Developed by **Irawan** — [github.com/Irawan2106](https://github.com/Irawan2106)

## Build

Debug APK builds run automatically via GitHub Actions on every push to `main`
(artifact: `app-apk`). Or locally: `gradle assembleDebug`.

---
*Scaffolded by NEXUS AI Studio.*
"""

    private fun settingsGradle() = """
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
rootProject.name = "android-app"
include(":app")
""".trimIndent()

    private fun rootBuildGradle() = """
plugins {
    id("com.android.application") version "8.7.3" apply false
    kotlin("android") version "2.0.21" apply false
    kotlin("plugin.compose") version "2.0.21" apply false
    id("com.google.devtools.ksp") version "2.0.21-1.0.28" apply false
}
""".trimIndent()

    private fun gradleProperties() = """
org.gradle.jvmargs=-Xmx2g -Dfile.encoding=UTF-8
org.gradle.parallel=true
org.gradle.caching=true
android.useAndroidX=true
kotlin.code.style=official
android.nonTransitiveRClass=true
""".trimIndent()

    private fun appBuildGradle(pkg: String, appName: String, minSdk: Int, compose: Boolean) = """
plugins {
    id("com.android.application")
    kotlin("android")
${if (compose) "    kotlin(\"plugin.compose\")\n" else ""}    id("com.google.devtools.ksp")
}

android {
    namespace = "$pkg"
    compileSdk = 35

    defaultConfig {
        applicationId = "$pkg"
        minSdk = $minSdk
        targetSdk = 35
        versionCode = 1
        // Auto-bump per CI build via GitHub run number; "1.0" for local builds.
        versionName = System.getenv("GITHUB_RUN_NUMBER")?.let { "1.0.${'$'}it" } ?: "1.0"
    }
    signingConfigs {
        getByName("debug") {
            // CI restores a fixed keystore to app/debug.keystore; local builds
            // without it fall back to the default ~/.android/debug.keystore.
            val ks = file("debug.keystore")
            if (ks.exists()) {
                storeFile = ks
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
${if (compose) "    buildFeatures { compose = true }\n" else ""}
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // Common stack every generated app gets: agents routinely emit Room,
    // lifecycle and core-ktx code — keep the deps present so builds don't
    // fail on unresolved references.
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
${if (compose) """
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
""" else """
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
"""}
}
""".trimIndent()

    private fun xmlEsc(s: String) = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").take(40).ifBlank { "NexusApp" }

    private fun ktEsc(s: String) = s
        .replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$").take(40).ifBlank { "NexusApp" }

    private fun manifest(pkg: String, appName: String, compose: Boolean): String {
        val label = xmlEsc(appName)
        val theme = if (compose) "@android:style/Theme.Material.NoActionBar"
                    else "@style/Theme.AppCompat.DayNight.NoActionBar"
        return """<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <application
        android:label="$label"
        android:theme="$theme"
        android:icon="@android:drawable/sym_def_app_icon">
        <activity
            android:name=".MainActivity"
            android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>
"""
    }

    private fun composeActivity(pkg: String, appName: String) = """package $pkg

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "${ktEsc(appName)}",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Developed by Irawan",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 16.dp),
                        )
                    }
                }
            }
        }
    }
}
"""

    private fun xmlLayout(appName: String) = """<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:gravity="center"
    android:orientation="vertical">

    <TextView
        android:id="@+id/hello"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:text="${xmlEsc(appName)}"
        android:textSize="28sp"
        android:textStyle="bold" />

    <TextView
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:layout_marginTop="16dp"
        android:text="Developed by Irawan"
        android:textSize="12sp" />
</LinearLayout>
"""

    private fun kotlinXmlActivity(pkg: String, appName: String) = """package $pkg

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
    }
}
"""

    private fun javaActivity(pkg: String, appName: String) = """package $pkg;

import android.os.Bundle;
import androidx.appcompat.app.AppCompatActivity;

public class MainActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
    }
}
"""

    private fun workflow() = """name: build

on:
  push:
    branches: [main]
  workflow_dispatch:

concurrency:
  group: build-${'$'}{ github.ref }}
  cancel-in-progress: false

jobs:
  apk:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4

      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: "17"

      - name: Cache Gradle + distribution
        id: gradle-cache
        uses: actions/cache@v4
        with:
          path: |
            ~/.gradle/caches
            ~/.gradle/wrapper
            /opt/gradle-8.11.1
          key: gradle-${'$'}{ runner.os }}-8.11.1-${'$'}{ hashFiles('**/*.gradle.kts', '**/gradle.properties') }}
          restore-keys: gradle-${'$'}{ runner.os }}-8.11.1-

      - name: Install SDK packages
        run: |
          SDKM=$(find "${'$'}ANDROID_HOME/cmdline-tools" -name sdkmanager | head -1)
          yes | "${'$'}SDKM" "platforms;android-35" "build-tools;35.0.0"

      - name: Set up Gradle
        if: steps.gradle-cache.outputs.cache-hit != 'true'
        run: |
          curl -sL https://services.gradle.org/distributions/gradle-8.11.1-bin.zip -o /tmp/gradle.zip
          unzip -q /tmp/gradle.zip -d /opt

      - name: Gradle on PATH
        run: echo "/opt/gradle-8.11.1/bin" >> "${'$'}GITHUB_PATH"

      - name: Restore debug keystore
        run: |
          echo '${KEYSTORE_B64}' | base64 -d > app/debug.keystore

      - name: Build debug APK
        run: gradle assembleDebug --no-daemon

      - uses: actions/upload-artifact@v4
        with:
          name: app-apk
          path: app/build/outputs/apk/debug/app-debug.apk
"""
}

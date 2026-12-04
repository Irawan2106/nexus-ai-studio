package com.nexus.studio.factory

import java.util.Base64

/** Generates a real, buildable Android project (Gradle + GitHub Actions) for the APK Factory. */
object ProjectTemplate {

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
            GeneratedFile(".gitignore", ".gradle/\nbuild/\napp/build/\nlocal.properties\n*.iml\n.idea/\n"),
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
}
""".trimIndent()

    private fun gradleProperties() = """
org.gradle.jvmargs=-Xmx2g -Dfile.encoding=UTF-8
android.useAndroidX=true
kotlin.code.style=official
android.nonTransitiveRClass=true
""".trimIndent()

    private fun appBuildGradle(pkg: String, appName: String, minSdk: Int, compose: Boolean) = """
plugins {
    id("com.android.application")
    kotlin("android")
${if (compose) "    kotlin(\"plugin.compose\")\n" else ""}
}

android {
    namespace = "$pkg"
    compileSdk = 35

    defaultConfig {
        applicationId = "$pkg"
        minSdk = $minSdk
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Text(
                        text = "${ktEsc(appName)}",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                    )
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

      - name: Install SDK packages
        run: |
          SDKM=$(find "${'$'}ANDROID_HOME/cmdline-tools" -name sdkmanager | head -1)
          yes | "${'$'}SDKM" "platforms;android-35" "build-tools;35.0.0"

      - name: Set up Gradle
        run: |
          curl -sL https://services.gradle.org/distributions/gradle-8.11.1-bin.zip -o /tmp/gradle.zip
          unzip -q /tmp/gradle.zip -d /opt
          echo "/opt/gradle-8.11.1/bin" >> "${'$'}GITHUB_PATH"

      - name: Ensure stable debug keystore
        run: |
          mkdir -p "${'$'}HOME/.android"
          if [ ! -f "${'$'}HOME/.android/debug.keystore" ]; then
            keytool -genkeypair -keystore "${'$'}HOME/.android/debug.keystore" \
              -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10950 \
              -storepass android -keypass android -dname "CN=Android Debug,O=Android,C=US"
          fi

      - name: Build debug APK
        run: gradle assembleDebug --no-daemon

      - uses: actions/upload-artifact@v4
        with:
          name: app-apk
          path: app/build/outputs/apk/debug/app-debug.apk
"""
}

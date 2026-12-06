plugins {
    alias(libs.plugins.nexus.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// SDK levels, Java/Kotlin toolchain and compile options come from the
// `nexus.android.application` convention plugin (build-logic/).
android {
    namespace = "com.nexus.studio"

    defaultConfig {
        applicationId = "com.nexus.studio"
        versionCode = 4
        // Auto-bump per CI build via GitHub run number; "2.0" for local builds.
        versionName = System.getenv("GITHUB_RUN_NUMBER")?.let { "2.0.$it" } ?: "2.0"

        // Ship only arm64 — the Godot engine AAR bundles 4 ABIs (~300 MB
        // APK otherwise); every supported device is arm64-v8a.
        ndk { abiFilters += "arm64-v8a" }

        // Godot projects use hidden asset dirs (.godot/) — don't let aapt
        // strip them from the APK.
        aaptOptions {
            ignoreAssetsPattern =
                "!.svn:!.git:!.gitignore:!.ds_store:!*.scc:<dir>_*:!CVS:!thumbs.db:!picasa.ini:!*~"
        }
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

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    // Shared foundation modules
    implementation(project(":core:common"))
    implementation(project(":core:designsystem"))

    // Compose
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    // AndroidX
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    // Persistence
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.security.crypto)

    // Network
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.gson)
    implementation(libs.okhttp)

    // Godot 3D office (embedded engine). The project ships as data.pck in
    // assets, exported by exportGodotProject below (CI only — needs
    // GODOT_BIN). The engine AAR finds data.pck automatically.
    implementation(libs.godot.android.lib)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.core.splashscreen)
}

// Export the embedded Godot project to data.pck. Only runs when GODOT_BIN is
// set (GitHub Actions installs the headless editor + export templates).
val godotBin = System.getenv("GODOT_BIN") ?: ""
tasks.register<Exec>("exportGodotProject") {
    onlyIf { godotBin.isNotEmpty() }
    description = "Export godot/ project to Android AARs"
    doFirst { file("src/main/assets").mkdirs() }
    workingDir = rootProject.file("godot")
    executable = godotBin
    args("--headless", "--import",
        "--export-pack", "Android PCK",
        "../app/src/main/assets/data.pck")
}
tasks.named("preBuild") { dependsOn("exportGodotProject") }

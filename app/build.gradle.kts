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

    // Godot 3D office (embedded engine). The project AARs are exported by
    // the exportGodotProject task below (CI only — needs GODOT_BIN).
    implementation(libs.godot.android.lib)
    implementation(files(fileTree("../godot/exportedAARs") {
        include("**/*.jar", "**/*.aar")
    }))
    implementation(files(fileTree("../godot/exportedAARs/aar_deps") {
        include("**/*.jar", "**/*.aar")
    }))
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.core.splashscreen)
}

// Export the embedded Godot project to AARs. Only runs when GODOT_BIN is
// set (GitHub Actions installs the headless editor + export templates).
val godotBin = System.getenv("GODOT_BIN") ?: ""
tasks.register<Exec>("exportGodotProject") {
    onlyIf { godotBin.isNotEmpty() }
    description = "Export godot/ project to Android AARs"
    doFirst { rootProject.file("godot/exportedAARs").mkdirs() }
    workingDir = rootProject.file("godot")
    executable = godotBin
    args("--headless", "--import", "--install-android-build-template",
        "--export-release", "Android AAR",
        "exportedAARs/nexus_office.aar")
}
tasks.named("preBuild") { dependsOn("exportGodotProject") }

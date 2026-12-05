plugins {
    alias(libs.plugins.nexus.android.library)
}

android {
    namespace = "com.nexus.studio.core.common"
}

// Deliberately dependency-light: coroutines + lifecycle only, so every layer can
// depend on this module without pulling in Android UI or persistence.
dependencies {
    api(libs.kotlinx.coroutines.core)
    api(libs.androidx.lifecycle.viewmodel.ktx)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

plugins {
    alias(libs.plugins.nexus.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.nexus.studio.core.designsystem"
    buildFeatures {
        compose = true
    }
}

// `api` so any feature depending on :core:designsystem gets a consistent Compose
// stack (single BOM) without re-declaring versions.
dependencies {
    api(platform(libs.androidx.compose.bom))
    api(libs.androidx.compose.ui)
    api(libs.androidx.compose.ui.tooling.preview)
    api(libs.androidx.compose.material3)
    api(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)
}

// Plugin versions live in gradle/libs.versions.toml. Declared here with
// `apply false` so the plugin jars are on the build classpath; modules apply
// them (or the `nexus.*` convention plugins) themselves.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
}

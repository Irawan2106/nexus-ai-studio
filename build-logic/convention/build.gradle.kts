import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    `kotlin-dsl`
}

group = "com.nexus.studio.buildlogic"

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // Versions come from gradle/libs.versions.toml (see settings above).
    // compileOnly: the real plugin jars are put on the classpath by the root build.
    compileOnly(libs.android.tools.gradle)
    compileOnly(libs.kotlin.gradle.plugin)
}

gradlePlugin {
    plugins {
        register("nexusAndroidApplication") {
            id = "nexus.android.application"
            implementationClass = "com.nexus.studio.buildlogic.NexusAndroidApplicationPlugin"
        }
        register("nexusAndroidLibrary") {
            id = "nexus.android.library"
            implementationClass = "com.nexus.studio.buildlogic.NexusAndroidLibraryPlugin"
        }
    }
}

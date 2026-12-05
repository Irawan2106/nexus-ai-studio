package com.nexus.studio.buildlogic

import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension

/** Values shared by every Android module. Bump once, applies everywhere. */
internal object AndroidConfig {
    const val COMPILE_SDK = 35
    const val MIN_SDK = 26
    const val TARGET_SDK = 35
    val JAVA_VERSION: JavaVersion = JavaVersion.VERSION_17
    val KOTLIN_JVM_TARGET: JvmTarget = JvmTarget.JVM_17
}

/** Applies the Kotlin/Java language level used by all modules. */
internal fun Project.configureKotlinAndroid() {
    extensions.configure<KotlinAndroidProjectExtension> {
        compilerOptions {
            jvmTarget.set(AndroidConfig.KOTLIN_JVM_TARGET)
        }
    }
}

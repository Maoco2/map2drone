import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.android.library")
}

// The Android target is part of the architecture (m2d-core is android+jvm KMP).
// It is activated automatically when an Android SDK is available via
// ANDROID_HOME, the -Pandroid.sdk.dir property or local.properties sdk.dir.
// The commonMain code is 100% platform-free and is shared unchanged by both
// targets.
val sdkDirFromLocalProperties: String? = run {
    val props = Properties()
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { props.load(it) }
    props.getProperty("sdk.dir")?.takeIf { it.isNotBlank() }
}
val androidSdkPresent: Boolean =
    (System.getenv("ANDROID_HOME")?.isNotBlank() == true) ||
        (project.findProperty("android.sdk.dir") as String?).orEmpty().isNotBlank() ||
        !sdkDirFromLocalProperties.isNullOrBlank()

kotlin {
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    if (androidSdkPresent) {
        androidTarget {
            compilerOptions {
                jvmTarget.set(JvmTarget.JVM_17)
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
            implementation("org.jetbrains.kotlinx:kotlinx-datetime:0.6.1")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
        }
    }
}

android {
    namespace = "com.map2drone.m2d"
    compileSdk = 34
    defaultConfig {
        minSdk = 26
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
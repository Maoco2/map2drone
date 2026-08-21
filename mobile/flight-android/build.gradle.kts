import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val localProperties = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val djiApiKey: String = localProperties.getProperty("DJI_API_KEY") ?: ""

android {
    namespace = "com.map2drone.flight"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.map2drone.flight"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "0.12.0"
        manifestPlaceholders["DJI_API_KEY"] = djiApiKey
    }

    flavorDimensions += "platform"
    productFlavors {
        create("sim") {
            dimension = "platform"
        }
        create("djiV4") {
            dimension = "platform"
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = JvmTarget.JVM_17.target
    }

    // MSDK V4's bundled HTTP client (dji.thirdparty.afinal.FinalHttp) references
    // org.apache.http.* classes that Android 9+ removed from the boot classpath.
    // Declaring the legacy library is the official DJI sample integration step and
    // makes /system/framework/org.apache.http.legacy.jar visible at runtime.
    useLibrary("org.apache.http.legacy")

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // MSDK V4 (com.dji:dji-sdk:4.18) keeps part of its Java code inside these
        // native libraries and loads it at runtime via Helper.install. AGP strips
        // debug symbols on release builds; stripping these libs breaks DJI init
        // ("No implementation found for ... Helper.i()"). keepDebugSymbols is the
        // AGP 8.5 equivalent of the doNotStrip set DJI's integration docs require;
        // only libs actually shipped by the 4.18 artifact are listed (no
        // libduml_vision_bokeh.so, which is not part of this AAR).
        jniLibs {
            keepDebugSymbols += listOf(
                "*/*/libdjivideo.so",
                "*/*/libSDKRelativeJNI.so",
                "*/*/libFlyForbid.so",
                "*/*/libyuv2.so",
                "*/*/libGroudStation.so",
                "*/*/libFRCorkscrew.so",
                "*/*/libUpgradeVerify.so",
                "*/*/libFR.so",
                "*/*/libDJIFlySafeCore.so",
                "*/*/libdjifs_jni.so",
                "*/*/libsfjni.so",
            )
        }
    }
}

dependencies {
    implementation(project(":m2d-core"))
    implementation(project(":dji-bridge"))
    "djiV4Implementation"(project(":dji-v4"))
    // Exposes com.cySdkyc.clx.Helper (MSDK V4 classloader bootstrap) on the
    // djiV4 compile classpath for DjiApplication. Resolves to the same 4.18
    // artifact already on the runtime classpath via :dji-v4, so it is not
    // packaged twice.
    "djiV4Implementation"("com.dji:dji-sdk:4.18") {
        exclude(module = "library-anti-distortion")
        exclude(module = "fly-safe-database")
    }
    // The DJI SDK AAR ships layouts that reference AndroidX attr ids; without
    // these dependencies AAPT fails resource linking.
    "djiV4Implementation"("androidx.constraintlayout:constraintlayout:2.1.4")
    "djiV4Implementation"("androidx.appcompat:appcompat:1.7.0")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.2")
    implementation("androidx.core:core-ktx:1.13.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    testImplementation(platform("androidx.compose:compose-bom:2024.06.00"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
}
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "map2drone-mobile"

include(":m2d-core")
include(":dji-bridge")
include(":dji-v4")
include(":flight-android")
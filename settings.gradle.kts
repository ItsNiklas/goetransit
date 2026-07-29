pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "transit"

include(":core")
include(":engine")
include(":ui")
include(":androidApp")
include(":webApp")

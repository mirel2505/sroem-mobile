rootProject.name = "OpenSRO-Mobile"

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

include(
    ":core:protocol",
    ":core:world",
    ":core:nav",
    ":core:bot",
    ":app"
)

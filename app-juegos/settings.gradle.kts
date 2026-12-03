pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositories { google(); mavenCentral(); maven("https://jitpack.io"); maven("https://maven.mozilla.org/maven2/") }
}
rootProject.name = "JuegosSinPublicidad"
include(":app")

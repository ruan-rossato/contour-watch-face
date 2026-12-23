pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositories { google(); mavenCentral() }
}
rootProject.name = "contour-face"

include(":terrain-core")

// The two APK modules need an Android SDK; the contour engine and its tests do not.
if (System.getenv("ANDROID_HOME") != null || file("local.properties").exists()) {
    include(":map-provider", ":watchface")
}

pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositories {
        google(); mavenCentral()
        // Only for the USB library.
        maven { url = uri("https://jitpack.io"); content { includeGroup("com.github.mik3y") } }
    }
}
rootProject.name = "NXCarHome"

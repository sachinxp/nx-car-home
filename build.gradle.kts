// Open this folder in Android Studio, or run ./gradlew assembleDebug
plugins { alias(libs.plugins.android.application) }

android {
    namespace = "app.carhome.launcher"
    compileSdk = 36
    defaultConfig {
        applicationId = "nx.carhome" // Its own, so it can be installed next to the original Car Home.
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
    }
    sourceSets.getByName("main") {
        manifest.srcFile("AndroidManifest.xml")
        java.setSrcDirs(listOf("src"))
        res.setSrcDirs(listOf("res"))
    }
    sourceSets.getByName("test").java.setSrcDirs(listOf("test/unit"))
    // Anyone, F-Droid included, can rebuild the released app exactly, so nothing extra goes into it.
    dependenciesInfo { includeInApk = false }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_11; targetCompatibility = JavaVersion.VERSION_11 }
    // Icons are looked up by name, so nothing may be renamed or removed.
    buildTypes { release { isMinifyEnabled = false; vcsInfo.include = false } }
    lint { abortOnError = false }
}

dependencies {
    implementation("com.github.mik3y:usb-serial-for-android:3.8.1") // The ESP32 adapter. The same version as NX TPMS.
    testImplementation(libs.junit)
}

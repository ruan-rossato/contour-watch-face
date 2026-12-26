plugins { id("com.android.application") }

android {
    namespace = "dev.contour.face"
    compileSdk = 35
    defaultConfig {
        applicationId = "dev.contour.face"
        minSdk = 34 // Watch Face Format 2
        targetSdk = 34
        versionCode = 1
        versionName = "1.1"
    }
    buildTypes {
        // Watch Face Format packages may not contain code; minifying drops the empty dex file.
        debug { isMinifyEnabled = true }
        release { isMinifyEnabled = true; isShrinkResources = false }
    }
}

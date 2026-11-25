plugins { id("com.android.application") }
android {
    namespace = "dev.shinano.testnotifier"
    compileSdk { version = release(36) }
    defaultConfig {
        applicationId = "dev.shinano.testnotifier"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

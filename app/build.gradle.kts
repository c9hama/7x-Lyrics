plugins {
    id("com.android.application")
}

android {
    namespace = "com.aalyrics"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.aalyrics.view"
        minSdk = 26
        targetSdk = 36
        versionCode = 11
        versionName = "0.0.11"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Personal sideload build: sign release with the debug key.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.media:media:1.7.0")
    implementation("androidx.car.app:app:1.7.0")
    // Unreleased Android Auto SDK (legacy projection apps), as used by Fermata Auto.
    // Not redistributable: fetched locally by tools/fetch-aauto.sh, kept out of git.
    implementation(files("libs/aauto.aar"))
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    // Shizuku: installs with the shell's rights so Android records the Play Store as installer
    // on phones that ignore the normal installer's request (Samsung, Xiaomi, Pixel on Android 17).
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")

    testImplementation("junit:junit:4.13.2")
}

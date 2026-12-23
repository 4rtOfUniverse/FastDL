plugins {
    id("com.android.application") version "8.7.3"
    id("org.jetbrains.kotlin.android") version "2.0.21"
}
android {
    namespace = "app.dl"; compileSdk = 35
    defaultConfig {
        applicationId = "app.dl.fast"; minSdk = 29; targetSdk = 35
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toInt() ?: 1
        versionName = "$versionCode"
        buildConfigField("String", "REPO", "\"${System.getenv("GITHUB_REPOSITORY") ?: ""}\"")
        ndk { abiFilters += "arm64-v8a" }
    }
    signingConfigs { create("rel") {
        storeFile = file("release.jks"); keyAlias = "app"
        storePassword = System.getenv("KS_PASS"); keyPassword = System.getenv("KS_PASS")
    } }
    buildTypes { release { signingConfig = signingConfigs.getByName("rel") } }
    buildFeatures { buildConfig = true }
    packaging { jniLibs { useLegacyPackaging = true } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
    for (m in listOf("exoplayer", "exoplayer-hls", "exoplayer-dash", "ui")) implementation("androidx.media3:media3-$m:1.8.0")
}

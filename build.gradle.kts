plugins {
    id("com.android.application") version "8.7.3"
    id("org.jetbrains.kotlin.android") version "2.0.21"
}
android {
    namespace = "app.dl"; compileSdk = 35
    defaultConfig {
        applicationId = "app.dl.fast"; minSdk = 24; targetSdk = 35
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toInt() ?: 1
        versionName = "$versionCode"
        buildConfigField("String", "REPO", "\"${System.getenv("GITHUB_REPOSITORY") ?: ""}\"")
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64") }
    }
    signingConfigs { create("rel") {
        storeFile = file("release.jks"); keyAlias = "app"
        storePassword = System.getenv("KS_PASS"); keyPassword = System.getenv("KS_PASS")
    } }
    buildTypes { release { signingConfig = signingConfigs.getByName("rel") } }
    buildFeatures { buildConfig = true }
    packaging { resources.excludes += "META-INF/{AL2.0,LGPL2.1,DEPENDENCIES,LICENSE*,NOTICE*}"; jniLibs { useLegacyPackaging = true } }
    compileOptions { isCoreLibraryDesugaringEnabled = true; sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("org.eclipse.paho:org.eclipse.paho.client.mqttv3:1.2.5")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
    implementation("com.github.teamnewpipe:NewPipeExtractor:v0.27.1")
    implementation("androidx.core:core:1.15.0")
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
    for (m in listOf("exoplayer", "exoplayer-hls", "exoplayer-dash", "ui")) implementation("androidx.media3:media3-$m:1.8.0")
}

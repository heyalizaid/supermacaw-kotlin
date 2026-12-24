plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.supermacaw.example"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.supermacaw.example"
        minSdk = 23
        targetSdk = 35
        versionCode = 2
        versionName = "0.1.1"
        val key = providers.gradleProperty("sampleAppKey").orNull.orEmpty()
        val host = providers.gradleProperty("sampleLinkHost").orNull ?: "go.example.com"
        require(key.isEmpty() || key.matches(Regex("smpk_[a-f0-9]{48}")))
        require(host.matches(Regex("[a-z0-9.-]+")))
        buildConfigField("String", "APP_KEY", "\"$key\"")
        buildConfigField("String", "LINK_HOST", "\"$host\"")
        manifestPlaceholders["linkHost"] = host
        manifestPlaceholders["appKey"] = key.ifEmpty { "unconfigured" }
    }
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { jvmToolchain(17) }

dependencies {
    if (providers.gradleProperty("usePublishedSuperMacaw").orNull == "true") {
        implementation("io.github.heyalizaid:supermacaw-android:0.1.1")
    } else {
        implementation(project(":sdk"))
    }
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
}

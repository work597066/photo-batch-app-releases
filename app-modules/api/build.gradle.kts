plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

group = "com.yuanchu.modules"
version = "1.0.0"

// Each app compiles these sources with its own AGP, so intermediates
// must not be shared (抓圖 8.7.3, 圖知 8.13.0).
layout.buildDirectory.set(rootProject.layout.buildDirectory.dir("app-modules-api"))

android {
    namespace = "com.yuanchu.modules"
    compileSdk = 35

    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    // Exposed so a Java app (圖知) can compile against this Kotlin library
    // without adding the Kotlin plugin itself.
    api("org.jetbrains.kotlin:kotlin-stdlib:2.0.21")
}

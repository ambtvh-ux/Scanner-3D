import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    kotlin("android")
}

android {
    namespace = "com.scanner3d.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.scanner3d.app"
        minSdk = 26          // ARCore Depth exige Android 7+; 26 simplifica APIs
        targetSdk = 35
        versionCode = 3
        versionName = "0.3"
    }
    buildFeatures { buildConfig = true }
    buildTypes {
        release { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":core"))
    implementation("com.google.ar:core:1.47.0")      // palpite de versão
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.core:core-ktx:1.15.0")
}

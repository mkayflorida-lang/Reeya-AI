plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ai.reeya.companion"
    compileSdk = 35

    defaultConfig {
        applicationId = "ai.reeya.companion"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "0.2.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // Fully on-device text generation; no Reeya API server or cloud inference.
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.19.0")
}

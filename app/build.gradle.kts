plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.receiptocr"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.receiptocr"
        minSdk = 21          // Android 5.0: runs on old, low-end phones
        targetSdk = 35
        versionCode = 1
        versionName = "0.1"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Signed with the debug key so the release APK installs without extra setup.
            // Replace with your own keystore before publishing (see BUILD.md).
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    // Produce one APK per CPU architecture in addition to a universal one.
    // The OCR native libraries are big, so per-ABI APKs are much smaller to install.
    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
            isUniversalApk = true
        }
    }

    // The .onnx models are already compressed weights; don't waste time recompressing them
    androidResources {
        noCompress += "onnx"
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
    // RapidOCR (PaddleOCR models + ONNX Runtime), Apache 2.0
    // https://github.com/RapidAI/RapidOcrAndroidOnnx/releases
    implementation(files("libs/OcrLibrary-1.3.0-release.aar"))

    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// The RapidOCR library always loads its models under these PP-OCRv3 asset names. App assets win
// over library assets of the same name, so this ships PP-OCRv6 tiny (from app/models/) instead.
// Models: https://huggingface.co/PaddlePaddle/PP-OCRv6_tiny_det_onnx and ..._rec_onnx. The det model
// is re-saved with ONNX IR version 8 (it is 10 upstream), the newest the bundled ONNX Runtime 1.14 reads.
// The keys file is the rec model's character_dict (inference.yml), one character per line.
val copyOcrModels by tasks.registering(Sync::class) {
    from("models")
    into(layout.buildDirectory.dir("generated/ocrModels"))
    rename("PP-OCRv6_tiny_det.onnx", "ch_PP-OCRv3_det_infer.onnx")
    rename("PP-OCRv6_tiny_rec.onnx", "ch_PP-OCRv3_rec_infer.onnx")
    rename("PP-OCRv6_tiny_keys.txt", "ppocr_keys_v1.txt")
}
tasks.named("preBuild") { dependsOn(copyOcrModels) }

android {
    namespace = "com.example.receiptocr"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.receiptocr"
        minSdk = 21          // Android 5.0: runs on old, low-end phones
        targetSdk = 35
        versionCode = 1
        versionName = "0.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // PP-OCRv6 tiny models, renamed to the file names the OCR library loads (see copyOcrModels)
    sourceSets["main"].assets.srcDir(copyOcrModels.map { it.destinationDir })

    // The instrumented tests read the receipt photos and expected_results.yaml from receipts_tests/
    sourceSets["androidTest"].assets.srcDir("../receipts_tests")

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
        // Default pattern, plus the files in receipts_tests/ the tests don't use
        ignoreAssetsPattern = "!.svn:!.git:!.ds_store:!*.scc:.*:<dir>_*:!CVS:!thumbs.db:!picasa.ini:!*~:!*.mp4:!*.py"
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
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    // Reads receipts_tests/expected_results.yaml (the "android" build avoids java.beans)
    androidTestImplementation("org.yaml:snakeyaml:1.33:android")
}

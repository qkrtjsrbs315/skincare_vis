import com.android.build.api.dsl.Packaging

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.example.prototypemodel"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
    defaultConfig {
        applicationId = "com.example.prototypemodel"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }
    androidResources {
        noCompress += "tflite"
        noCompress += "ptl"
        noCompress += "task"
    }

    flavorDimensions += "agingModel"
    productFlavors {
        create("v1") {
            dimension = "agingModel"
            applicationIdSuffix = ".v1"
            versionNameSuffix = "-v1"
            // 2-입력 다중 나이 모델: forward(x, target_age). 같은 얼굴을 여러 나이로 변환.
            buildConfigField("String", "AGING_MODEL_ASSET", "\"sam_aging_multi.ptl\"")
            buildConfigField("Boolean", "AGING_ACCEPTS_TARGET_AGE", "true")
            resValue("string", "app_name", "skincare_multi")
        }
        create("v2") {
            dimension = "agingModel"
            applicationIdSuffix = ".v2"
            versionNameSuffix = "-v2"
            buildConfigField("String", "AGING_MODEL_ASSET", "\"sam_aging_cpu_fp32.ptl\"")
            buildConfigField("Boolean", "AGING_ACCEPTS_TARGET_AGE", "false")
            resValue("string", "app_name", "skincare_10years")
        }
        create("v3") {
            dimension = "agingModel"
            applicationIdSuffix = ".v3"
            versionNameSuffix = "-v3"
            buildConfigField("String", "AGING_MODEL_ASSET", "\"sam_age_plus_0p5_fp32.ptl\"")
            buildConfigField("Boolean", "AGING_ACCEPTS_TARGET_AGE", "false")
            resValue("string", "app_name", "skincare_0_5years")
        }
        create("v4") {
            dimension = "agingModel"
            applicationIdSuffix = ".v4"
            versionNameSuffix = "-v4"
            buildConfigField("String", "AGING_MODEL_ASSET", "\"sam_age_plus_five_fp32.ptl\"")
            buildConfigField("Boolean", "AGING_ACCEPTS_TARGET_AGE", "false")
            resValue("string", "app_name", "skincare_5years")
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.appcompat)
    implementation(libs.litert)
    implementation(libs.litert.gpu)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    implementation(libs.androidx.constraintlayout)

    implementation("androidx.camera:camera-core:1.6.0")
    implementation("androidx.camera:camera-camera2:1.6.0")
    implementation("androidx.camera:camera-lifecycle:1.6.0")

    implementation("androidx.camera:camera-view:1.6.0")

    implementation("androidx.exifinterface:exifinterface:1.3.7")

    // PyTorch Mobile (lite) — aging.ptl 추론
    implementation(libs.pytorch.android.lite)
    implementation(libs.pytorch.android.torchvision.lite)

    // MediaPipe Tasks Vision — FaceLandmarker(FFHQ 정렬) + ImageSegmenter(셀피 멀티클래스 세그멘테이션)
    implementation(libs.mediapipe.tasks.vision)

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")
}

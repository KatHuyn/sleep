plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.example.sleepsense"
    compileSdk {
        version = release(36)
    }

    defaultConfig {
        applicationId = "com.example.sleepsense"
        minSdk = 24
        targetSdk = 36
        versionCode = 2
        versionName = "1.1"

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
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    aaptOptions {
        noCompress("tflite")
    }
}

dependencies {
    implementation(libs.appcompat)
    implementation(libs.material)
    implementation(libs.activity)
    implementation(libs.constraintlayout)
    implementation("com.github.PhilJay:MPAndroidChart:v3.1.0")

    // TensorFlow Lite for audio classification
    implementation("org.tensorflow:tensorflow-lite-task-audio:0.4.3")
    
    // TensorFlow Lite for vision tasks (light detection)
    implementation("org.tensorflow:tensorflow-lite-task-vision:0.4.3")

    // iText7 for PDF generation
    implementation("com.itextpdf:itext-core:8.0.1")
    
    // AndroidX and support libraries
    implementation("androidx.core:core:1.12.0")

    testImplementation(libs.junit)
    androidTestImplementation(libs.ext.junit)
    androidTestImplementation(libs.espresso.core)
}
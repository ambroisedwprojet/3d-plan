plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.ambroise.plan3d"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.ambroise.plan3d"
        minSdk = 29
        targetSdk = 34
        versionCode = 18
        versionName = "0.14.0"
        ndk {
            // Galaxy Tab S10+ : processeur 64 bits ARM uniquement (APK bien plus léger)
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        create("release") {
            storeFile = file("plan3d.jks")
            storePassword = "plan3dpass"
            keyAlias = "plan3d"
            keyPassword = "plan3dpass"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    packaging {
        jniLibs { pickFirsts += listOf("**/libtensorflowlite_jni.so") }
    }
    androidResources {
        noCompress += "tflite"
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation("com.google.ar:core:1.44.0")
    // Reconnaissance d'objets et d'étiquettes hors ligne (modèles inclus dans l'appli)
    implementation("com.google.mlkit:image-labeling:17.0.8")
    implementation("com.google.mlkit:object-detection:17.0.1")
    // Modèle de style d'intérieur entraîné (TensorFlow Lite / LiteRT, exécuté hors ligne)
    implementation("com.google.ai.edge.litert:litert:1.4.2")
}

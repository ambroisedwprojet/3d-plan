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
        versionCode = 20
        versionName = "0.16.0"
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
            // la clé plan3d.jks n'existe que sur GitHub (secret KEYSTORE_B64) : en local, APK non signé
            if (file("plan3d.jks").exists()) signingConfig = signingConfigs.getByName("release")
        }
        debug {
            // même clé que les versions publiées si elle est là (CI), sinon clé de débogage locale
            if (file("plan3d.jks").exists()) signingConfig = signingConfigs.getByName("release")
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
    testOptions {
        unitTests {
            // les classes Android absentes de la JVM renvoient des valeurs par défaut ; les quelques-unes utiles
            // (Bitmap, Canvas, Matrix…) ont une petite version de test dans app/src/test/java
            isReturnDefaultValues = true
            all {
                it.maxHeapSize = "3g"
                it.systemProperty("java.awt.headless", "true")
                it.testLogging { events("passed", "failed"); showStandardStreams = false; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
            }
        }
    }
}

dependencies {
    implementation("com.google.ar:core:1.44.0")
    // Reconnaissance d'objets et d'étiquettes hors ligne (modèles inclus dans l'appli)
    implementation("com.google.mlkit:image-labeling:17.0.8")
    implementation("com.google.mlkit:object-detection:17.0.1")
    // Modèle de style d'intérieur entraîné (TensorFlow Lite / LiteRT, exécuté hors ligne)
    implementation("com.google.ai.edge.litert:litert:1.4.2")

    // Scénarios de vérification sur la JVM (./gradlew testDebugUnitTest)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

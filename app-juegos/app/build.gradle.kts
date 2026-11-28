plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ar.maty.juegossinpublicidad"
    compileSdk = 34

    defaultConfig {
        applicationId = "ar.maty.juegossinpublicidad"
        minSdk = 24
        targetSdk = 34
        versionCode = 2
        versionName = "1.1"
    }

    // Clave fija: así cada APK nuevo se instala encima del anterior.
    signingConfigs {
        create("propia") {
            storeFile = file("juegos.jks")
            storePassword = "juegos123"
            keyAlias = "juegos"
            keyPassword = "juegos123"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("propia")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

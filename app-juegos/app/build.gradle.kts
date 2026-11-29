plugins {
    id("com.android.application")
}

android {
    namespace = "ar.maty.juegossinpublicidad"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        ndk { abiFilters += setOf("arm64-v8a") }
        applicationId = "ar.maty.juegossinpublicidad"
        minSdk = 26
        targetSdk = 34
        versionCode = ((project.findProperty("vc") as String?)?.toInt() ?: 6)
        versionName = "3." + ((project.findProperty("vc") as String?) ?: "0")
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

    lint { checkReleaseBuilds = false; abortOnError = false }

    packaging {
        jniLibs { useLegacyPackaging = true }   // comprime las librerías: APK mucho más liviano
        resources {
            excludes += setOf("META-INF/versions/9/OSGI-INF/MANIFEST.MF", "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/*.kotlin_module")
        }
    }
}

dependencies {
    implementation("org.mozilla.geckoview:geckoview-arm64-v8a:161.0.20261118180411")
    implementation("com.github.MuntashirAkon:libadb-android:3.1.1")
    implementation("org.conscrypt:conscrypt-android:2.5.3")
    implementation("org.bouncycastle:bcpkix-jdk15to18:1.81")
    implementation("androidx.core:core:1.19.1")
    implementation("androidx.media:media:1.7.0")
}

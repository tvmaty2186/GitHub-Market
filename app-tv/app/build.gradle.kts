plugins {
    id("com.android.application")
}

// App de TELE independiente (carpeta app-tv): no comparte nada con la del celular (app-juegos).
val tv = true

android {
    buildFeatures { buildConfig = true }
    namespace = "ar.maty.juegossinpublicidad"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        // Versión para tele (-Ptv=true): 32 bits, que es lo que usan casi todos los televisores.
        ndk { abiFilters += setOf(if (tv) "armeabi-v7a" else "arm64-v8a") }
        buildConfigField("boolean", "TV", tv.toString())
        // La de la tele es otra app: nunca se instala encima de la del celular ni al revés.
        applicationId = if (tv) "ar.maty.juegossinpublicidad.tv" else "ar.maty.juegossinpublicidad"
        manifestPlaceholders["etiqueta"] = if (tv) "Juegos sin publicidad TV" else "Juegos sin publicidad"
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
    implementation("org.mozilla.geckoview:geckoview-" + (if (tv) "armeabi-v7a" else "arm64-v8a") + ":161.0.20261118180411")
    implementation("com.github.MuntashirAkon:libadb-android:3.1.1")
    implementation("org.conscrypt:conscrypt-android:2.5.3")
    implementation("org.bouncycastle:bcpkix-jdk15to18:1.81")
    implementation("androidx.core:core:1.19.1")
    implementation("androidx.media:media:1.7.0")
    implementation("com.google.zxing:core:3.5.3")   // código QR del reporte de errores
}

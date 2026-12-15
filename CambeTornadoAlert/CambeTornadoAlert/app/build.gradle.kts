plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "br.com.cambe.tornadoalert"
    compileSdk = 34

    defaultConfig {
        applicationId = "br.com.cambe.tornadoalert"
        minSdk = 24          // Android 7.0 Nougat
        targetSdk = 34       // Android 14 (roda normalmente em 15/16)
        versionCode = 1
        versionName = "1.0.0"

        // Localização monitorada: Cambé, PR
        buildConfigField("double", "LATITUDE", "-23.2756")
        buildConfigField("double", "LONGITUDE", "-51.2783")
        // URL HTTPS padrão do JSON de configuração remota (pode ficar vazia e ser
        // preenchida depois dentro do app). Ex.: "https://seu-dominio/remote_config.json"
        buildConfigField("String", "DEFAULT_REMOTE_CONFIG_URL", "\"\"")
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = false
            // Assina com a chave debug para que `assembleRelease` gere um APK instalável via ADB.
            // Para publicar de verdade, troque por uma signingConfig própria.
            signingConfig = signingConfigs.getByName("debug")
        }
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
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-ktx:1.9.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}

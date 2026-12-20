plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val numeroDaVersao = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "br.com.dmebike.tv"
    compileSdk = 34

    defaultConfig {
        applicationId = "br.com.dmebike.tv"
        minSdk = 24
        targetSdk = 34
        versionCode = numeroDaVersao
        versionName = "1.0.$numeroDaVersao"
    }

    signingConfigs {
        // Chave de assinatura padrão de desenvolvimento do Android (senha pública "android").
        // Sempre a mesma, para a TV aceitar as atualizações por cima da versão instalada.
        create("dm") {
            storeFile = file("dm-tv-debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("dm")
        }
        debug {
            signingConfig = signingConfigs.getByName("dm")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { buildConfig = true }
}

dependencies {
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}

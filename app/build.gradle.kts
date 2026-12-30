plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.custom.ulite"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    signingConfigs {
        create("ciFixed") {
            val envKs = System.getenv("KEYSTORE_PATH")
            if (!envKs.isNullOrBlank() && file(envKs).exists() && file(envKs).length() > 0) {
                storeFile = file(envKs)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        getByName("debug") {
            val envKs = System.getenv("KEYSTORE_PATH")
            if (!envKs.isNullOrBlank() && file(envKs).exists() && file(envKs).length() > 0) {
                signingConfig = signingConfigs.getByName("ciFixed")
            }
        }
        release {
            isMinifyEnabled = false
            val envKs = System.getenv("KEYSTORE_PATH")
            if (!envKs.isNullOrBlank() && file(envKs).exists() && file(envKs).length() > 0) {
                signingConfig = signingConfigs.getByName("ciFixed")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
        disable += setOf("ProtectedPermissions","MissingTranslation","ExtraTranslation")
    }
}

base {
    archivesName.set("Ulite-v1.0")
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.11.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
}

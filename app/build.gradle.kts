plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "br.com.audioselector.tv"
    compileSdk = 35
    // NDK 27 + CMake 3.22.1 compilam o HAL C (libaudio_hal_np14.so) para x86 e x86_64.
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "br.com.audioselector.tv"
        // Focado especificamente no Nexus Player 14 Android TV (LineageOS 21.0 x86_64 - Android 14 API 34)
        minSdk = 34
        targetSdk = 34
        versionCode = 5
        versionName = "4.0.1-np14-amd-x86_64"

        ndk {
            abiFilters += listOf("x86_64", "x86")
        }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        externalNativeBuild {
            cmake {
                // O HAL precisa de mais do que o builder padrão: mantemos O2 e
                // os warnings como erros de build para evitar regressões de ABI.
                cFlags += listOf("-O2")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    packaging {
        // O HAL é copiado do nativeLibraryDir para /data/vendor/audio (bind-mount
        // sobre /vendor), portanto as .so precisam estar extraídas no disco.
        jniLibs {
            useLegacyPackaging = true
        }
    }

    buildTypes {
        release {
            // Assinado com debugConfig para instalacao direta no Nexus Player 14 pessoal sem precisar de keystore externa
            signingConfig = signingConfigs.getByName("debug")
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

    kotlinOptions {
        jvmTarget = "17"
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.tv.foundation)
    implementation(libs.androidx.tv.material)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

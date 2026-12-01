plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// CI passes these in. Local builds fall back to the debug key.
val signingKeystore: String? = System.getenv("SIGNING_KEYSTORE_PATH")
val signingPassword: String? = System.getenv("SIGNING_PASSWORD")
val ciVersionCode: Int = (System.getenv("VERSION_CODE") ?: "1").toInt()

android {
    namespace = "in.anshul.finances"
    compileSdk = 35

    defaultConfig {
        applicationId = "in.anshul.finances"
        minSdk = 26
        targetSdk = 35
        versionCode = ciVersionCode
        versionName = "2.0.$ciVersionCode"
    }

    signingConfigs {
        if (signingKeystore != null && signingPassword != null) {
            create("stable") {
                storeFile = file(signingKeystore)
                storePassword = signingPassword
                keyAlias = "finances"
                keyPassword = signingPassword
                storeType = "pkcs12"
            }
        }
    }

    buildTypes {
        release {
            // R8 is off so Room and OkHttp need no keep rules. The build is still non-debuggable, which keeps Compose fast.
            isMinifyEnabled = false
            signingConfig = if (signingKeystore != null && signingPassword != null) {
                signingConfigs.getByName("stable")
            } else {
                signingConfigs.getByName("debug")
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

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

ksp {
    arg("room.generateKotlin", "true")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.work)
    implementation(libs.okhttp)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.fragment)

    testImplementation(libs.junit)
}

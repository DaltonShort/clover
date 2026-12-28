plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.clover.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.clover.app"
        minSdk = 26
        targetSdk = 35
        versionCode = (project.findProperty("versionCode") as String?)?.toIntOrNull() ?: 5
        versionName = (project.findProperty("versionName") as String?)?.takeIf { it.isNotBlank() } ?: "1.3.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    val keystorePath = (project.findProperty("cloverKeystorePath") as String?)?.takeIf { it.isNotBlank() }
        ?: System.getenv("CLOVER_KEYSTORE_PATH")
    val keystorePassword = (project.findProperty("cloverKeystorePassword") as String?)?.takeIf { it.isNotBlank() }
        ?: System.getenv("CLOVER_KEYSTORE_PASSWORD")
    val keyAliasName = (project.findProperty("cloverKeyAlias") as String?)?.takeIf { it.isNotBlank() }
        ?: System.getenv("CLOVER_KEY_ALIAS")
    val keyPasswordValue = (project.findProperty("cloverKeyPassword") as String?)?.takeIf { it.isNotBlank() }
        ?: System.getenv("CLOVER_KEY_PASSWORD")
    val requireReleaseSigning = (project.findProperty("requireReleaseSigning") as String?)?.equals("true", ignoreCase = true) == true
    val hasReleaseKeystore = !keystorePath.isNullOrBlank() &&
        !keystorePassword.isNullOrBlank() &&
        !keyAliasName.isNullOrBlank() &&
        !keyPasswordValue.isNullOrBlank() &&
        file(keystorePath).exists()

    if (requireReleaseSigning && !hasReleaseKeystore) {
        val missing = buildList {
            if (keystorePath.isNullOrBlank()) add("CLOVER_KEYSTORE_PATH")
            else if (!file(keystorePath).exists()) add("keystore file at $keystorePath")
            if (keystorePassword.isNullOrBlank()) add("CLOVER_KEYSTORE_PASSWORD")
            if (keyAliasName.isNullOrBlank()) add("CLOVER_KEY_ALIAS")
            if (keyPasswordValue.isNullOrBlank()) add("CLOVER_KEY_PASSWORD")
        }
        error("Release signing was required but missing: ${missing.joinToString(", ")}")
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = file(keystorePath!!)
                storePassword = keystorePassword
                keyAlias = keyAliasName
                keyPassword = keyPasswordValue
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (hasReleaseKeystore) {
                signingConfigs.getByName("release")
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

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // Room (Offline-first local persistence)
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    // WorkManager (Automatic background sync)
    implementation("androidx.work:work-runtime-ktx:2.10.0")

    // Networking & Serialization (Supabase REST + Storage)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Image loading for Memories
    implementation("io.coil-kt:coil-compose:2.7.0")

    // Unit Testing (TDD)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

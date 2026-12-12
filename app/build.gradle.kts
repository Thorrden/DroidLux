plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val abis = listOf("arm64-v8a", "x86_64")
val splitApks = providers.gradleProperty("splitApks").isPresent

android {
    namespace = "dev.droidlux"
    compileSdk = 37

    defaultConfig {
        applicationId = "dev.droidlux"
        minSdk = 29
        targetSdk = 35
        versionCode = 3
        versionName = "0.3.0"
        if (!splitApks) ndk { abiFilters += abis }
    }

    // GitHub releases add one APK per ABI next to the universal one (-PsplitApks). F-Droid builds the universal APK.
    splits {
        abi {
            isEnable = splitApks
            reset()
            include(*abis.toTypedArray())
            isUniversalApk = true
        }
    }

    // Release signing comes from the environment, so each fork signs with its own key (see RELEASING.md).
    // Without these variables the release APK is unsigned, which is what F-Droid expects to build.
    val keystore = System.getenv("DROIDLUX_KEYSTORE")?.takeIf { it.isNotBlank() && file(it).exists() }
    signingConfigs {
        if (keystore != null) create("release") {
            storeFile = file(keystore)
            storePassword = System.getenv("DROIDLUX_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("DROIDLUX_KEY_ALIAS")
            keyPassword = System.getenv("DROIDLUX_KEY_PASSWORD")?.takeIf { it.isNotEmpty() } ?: storePassword
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (keystore != null) signingConfig = signingConfigs.getByName("release")
        }
    }
    // proot must be a real file on disk so it can be exec'd from nativeLibraryDir.
    packaging { jniLibs { useLegacyPackaging = true } }
    buildFeatures { compose = true }
    // Reproducible builds for F-Droid: no dependency metadata blob signed by Google.
    dependenciesInfo { includeInApk = false; includeInBundle = false }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.activity.compose)
    implementation(libs.backdrop)
    implementation(libs.termux.terminal.view)
    implementation(libs.commons.compress)
    implementation(libs.xz)
    testImplementation(libs.junit)
    testImplementation(libs.json) // Android's org.json is a stub in JVM tests
}

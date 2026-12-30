plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "app.folio.exact"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    ndkVersion = "28.2.13676358"

    // The processors the installed engine is for: the bridge alone is of no use.
    val abis = listOf("arm64-v8a", "x86_64").filter { file("payload/jniLibs/$it").isDirectory }

    defaultConfig {
        minSdk = 31
        ndk { abiFilters += abis.ifEmpty { listOf("arm64-v8a") } }
        externalNativeBuild { cmake { arguments += "-DANDROID_STL=c++_static" } }
        consumerProguardFiles("consumer-rules.pro")
    }

    buildFeatures { aidl = true }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    // The LibreOffice engine, installed by fetch-payload.ps1. The build succeeds without it.
    sourceSets.getByName("main") {
        jniLibs.directories.add("payload/jniLibs")
        assets.directories.add("payload/assets")
    }
}

dependencies {
    implementation(libs.coroutines.android)
    // IntRect, IntOffset and IntSize, nothing of Compose itself.
    api(platform(libs.compose.bom))
    api("androidx.compose.ui:ui-unit")
}

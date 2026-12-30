plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "app.folio.exact"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        minSdk = 31
        consumerProguardFiles("consumer-rules.pro")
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
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "app.folio"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "app.folio"
        minSdk = 31
        targetSdk = 37
        versionCode = 302
        versionName = "0.3.2"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Until stage 12 brings the release key, so that a fast build installs on the phone.
            signingConfig = signingConfigs.getByName("debug")
        }
        debug { applicationIdSuffix = ".debug" }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures { compose = true }

    // The LibreOffice engine of :exact finds its libraries only as files on disk; this also keeps the APK small.
    packaging {
        jniLibs { useLegacyPackaging = true }
        // 4 MB of post-quantum tables of Bouncy Castle, which PdfBox brings along and no PDF uses.
        resources { excludes += "org/bouncycastle/pqc/**" }
    }
}

dependencies {
    implementation(project(":exact"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    debugImplementation(libs.compose.tooling)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.datastore)
    implementation(libs.webkit)
    implementation(libs.core.ktx)
    implementation(libs.pdf.compose)
    implementation(libs.pdf.document.service)
    implementation(libs.pdfbox.android)
    implementation(libs.haze.blur)
    implementation(libs.profileinstaller)
}

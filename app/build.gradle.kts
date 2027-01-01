import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "io.github.starfly7.clearnotes"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.starfly7.clearnotes"
        minSdk = 26
        targetSdk = 36
        versionCode = 23
        versionName = "1.0.22"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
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

    buildFeatures {
        compose = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)

    // PDF text extraction (PdfText) — the version the app has
    // shipped with since the PDF viewer; declared here so the
    // source builds as-is.
    implementation(libs.pdfbox.android)
    // Scanned-PDF text recognition (PdfOcr), used only by the
    // PDF viewer's "Edit as note" when a PDF has no text layer.
    // The Play services route: the recognition model lives in
    // Google Play services, so no model is bundled in the app
    // and reading a page costs nothing.
    implementation(libs.playServicesMlkitTextRecognition)
    // Legacy Word (.doc) text extraction (DocText), via Apache
    // POI's HWPF. Android has no built-in .doc reader. POI 5.4.1
    // replaced the long-outdated 3.17 in the 1.0.12 security
    // update; unlike 3.17 it has real transitive dependencies
    // (commons-collections4, commons-math3, commons-io,
    // commons-codec, SparseBitSet, log4j-api), which the manual
    // build's dependency list carries alongside the two POI jars.
    implementation(libs.apache.poi)
    implementation(libs.apache.poi.scratchpad)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

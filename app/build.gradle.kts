plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.lyrnox.edgessh"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.lyrnox.edgessh"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "1.1.0"
    }

    buildTypes {
        release {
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
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }
    buildFeatures {
        compose = true
    }
    // TerminalView draws edge-to-edge; the app handles insets itself.
}

dependencies {
    testImplementation(libs.junit)
    testImplementation(libs.json)
    // Loopback interoperability tests only; no SSH server is shipped in the app.
    testImplementation(libs.sshd.sftp)
    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.core)
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.tooling.preview)
    debugImplementation(libs.androidx.ui.tooling.core)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.security.crypto)

    // SSH/SFTP (Apache-2.0)
    implementation(libs.sshj)
    // sshj declares this as runtime-only; the Application uses its provider class directly.
    implementation(libs.bcprov)

    // Terminal emulation + view, Termux libraries via JitPack (Apache-2.0)
    implementation(libs.termux.terminal.view)
    // Avoids Duplicate class com.google.common.util.concurrent.ListenableFuture
    implementation(libs.guava.listenablefuture)
}

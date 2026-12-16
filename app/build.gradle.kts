plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val ocderVersionCode: Int = (findProperty("ocderVersionCode") as String?)?.toIntOrNull() ?: 1
val ocderVersion: String = (findProperty("ocderVersion") as String?) ?: "0.0.0-dev"
// Daemon JAR'ının SHA-256'sı derlemede APK'ya gömülür; panel indirdiği JAR'ı bununla doğrular.
val daemonSha256: String = (findProperty("ocderDaemonSha256") as String?) ?: ""
val releaseRepo: String = (findProperty("ocderRepo") as String?) ?: "not-quite-human/ocder"

android {
    namespace = "dev.ocder.app"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "dev.ocder.app"
        minSdk = 26
        targetSdk = 36
        versionCode = ocderVersionCode
        versionName = ocderVersion
        buildConfigField("String", "DAEMON_SHA256", "\"$daemonSha256\"")
        buildConfigField("String", "DAEMON_URL", "\"https://github.com/$releaseRepo/releases/download/v$ocderVersion/ocder-daemon.jar\"")
    }

    // İmza anahtarı repoda DEĞİL: CI'da GitHub Secrets'tan açılır. Yoksa standart debug imzası.
    val ksPath = System.getenv("OCDER_KEYSTORE_PATH")
    signingConfigs {
        if (ksPath != null && file(ksPath).exists()) {
            create("ocder") {
                storeFile = file(ksPath)
                storePassword = System.getenv("OCDER_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("OCDER_KEY_ALIAS") ?: "ocder"
                keyPassword = System.getenv("OCDER_KEY_PASSWORD") ?: System.getenv("OCDER_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            signingConfigs.findByName("ocder")?.let { signingConfig = it }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    sourceSets {
        getByName("main") { assets.srcDir(rootProject.file("termux")) }
    }
    packaging { resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/versions/9/OSGI-INF/MANIFEST.MF") }
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    implementation(project(":shared"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.core.ktx)
    implementation(libs.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.okhttp.sse)

    testImplementation(kotlin("test"))
    testImplementation(libs.coroutines.test)
}

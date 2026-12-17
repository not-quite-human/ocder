plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val ocderVersionCode: Int = (findProperty("ocderVersionCode") as String?)?.toIntOrNull() ?: 1
val ocderVersion: String = (findProperty("ocderVersion") as String?) ?: "0.0.0-dev"

// Daemon JAR'ı APK'nın assets'ine gömülür: kurulum için hiçbir şey indirilmez, panel JAR'ı Termux'a
// kendisi verir ve betik SHA-256'sını doğrular. Her derleme taze `:daemon:fatJar` çıktısını kullanır.
abstract class BundleDaemon : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.NONE) abstract val jar: ConfigurableFileCollection
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction fun copy() {
        val dir = outputDir.get().asFile
        dir.deleteRecursively(); dir.mkdirs()
        jar.singleFile.copyTo(File(dir, "ocder-daemon.jar"), overwrite = true)
    }
}

val daemonBundle = configurations.dependencyScope("daemonBundle")
val daemonJar = configurations.resolvable("daemonJar") {
    extendsFrom(daemonBundle.get())
    attributes { attribute(Usage.USAGE_ATTRIBUTE, objects.named("ocder-daemon-jar")) }
}
dependencies { add("daemonBundle", project(":daemon")) }
val bundleDaemon = tasks.register<BundleDaemon>("bundleDaemon") { jar.from(daemonJar) }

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
    }

    // Debug APK'lar repodaki sabit debug anahtarıyla (app/debug.keystore, standart "android" parolaları) imzalanır:
    // her derleme aynı imzayı taşır, yeni APK telefondaki sürümün üzerine kurulur. Bu anahtar gizli DEĞİLDİR.
    // İsteğe bağlı: OCDER_KEYSTORE_PATH verilirse (CI'da GitHub Secrets'tan) onunla imzalanır.
    // CI, eksik secret'ları boş metin olarak verir; boş değerler "yok" sayılır.
    fun env(name: String) = System.getenv(name)?.takeIf { it.isNotBlank() }
    val ksPath = env("OCDER_KEYSTORE_PATH")
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (ksPath != null && file(ksPath).exists()) {
            val storePass = env("OCDER_KEYSTORE_PASSWORD")
                ?: throw GradleException("OCDER_KEYSTORE_PASSWORD (DEBUG_KEYSTORE_PASSWORD secret'ı) boş: anahtar açılamaz.")
            create("ocder") {
                storeFile = file(ksPath)
                storePassword = storePass
                keyAlias = env("OCDER_KEY_ALIAS") ?: "ocder"
                keyPassword = env("OCDER_KEY_PASSWORD") ?: storePass
            }
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.findByName("ocder") ?: signingConfigs.getByName("debug")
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

androidComponents {
    onVariants { v -> v.sources.assets?.addGeneratedSourceDirectory(bundleDaemon, BundleDaemon::outputDir) }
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

    testImplementation(libs.junit4)
    testImplementation(libs.coroutines.test)
}

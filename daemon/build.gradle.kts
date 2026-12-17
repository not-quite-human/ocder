import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    application
}

val ocderVersion: String = (findProperty("ocderVersion") as String?) ?: "0.0.0-dev"
version = ocderVersion

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

application { mainClass.set("dev.ocder.daemon.MainKt") }

dependencies {
    implementation(project(":shared"))
    implementation(libs.coroutines.core)
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.sse)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.server.status.pages)
    implementation(libs.ktor.serialization.json)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.cio)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.h2)

    testImplementation(kotlin("test"))
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.launcher)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.client.mock)
}

tasks.test {
    useJUnitPlatform()
    // Gerçek `opencode` ikilisiyle entegrasyon testi için: -Pocder.opencodeBin=/yol/opencode
    (findProperty("ocder.opencodeBin") as String?)?.let { systemProperty("ocder.opencodeBin", it) }
}

val writeVersion by tasks.registering {
    val out = layout.buildDirectory.file("generated/version/ocder-version.txt")
    outputs.file(out)
    inputs.property("v", ocderVersion)
    doLast { out.get().asFile.apply { parentFile.mkdirs(); writeText(ocderVersion) } }
}
sourceSets.main { resources.srcDir(layout.buildDirectory.dir("generated/version")) }
tasks.processResources { dependsOn(writeVersion) }

// Tek parça çalıştırılabilir JAR: build/libs/ocder-daemon.jar
val fatJar by tasks.registering(Jar::class) {
    group = "build"
    archiveFileName.set("ocder-daemon.jar")
    manifest { attributes("Main-Class" to "dev.ocder.daemon.MainKt", "Implementation-Version" to ocderVersion) }
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from(sourceSets.main.get().output)
    dependsOn(configurations.runtimeClasspath)
    from({ configurations.runtimeClasspath.get().filter { it.name.endsWith(".jar") }.map { zipTree(it) } }) {
        exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/*.EC", "META-INF/INDEX.LIST", "module-info.class")
    }
}

// Panel APK'sı bu JAR'ı assets'ine gömer (app/build.gradle.kts → bundleDaemon).
configurations.consumable("daemonJarElements") {
    attributes { attribute(Usage.USAGE_ATTRIBUTE, objects.named("ocder-daemon-jar")) }
    outgoing.artifact(fatJar)
}

import java.net.URI
import java.nio.file.Files
import java.security.cert.CertificateFactory

plugins {
    id("com.android.application") version "8.9.2"
    id("org.jetbrains.kotlin.android") version "2.1.20"
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.20"
    id("com.google.devtools.ksp") version "2.1.20-1.0.32"
    id("com.google.gms.google-services") version "4.4.2" apply false
}

if (file("google-services.json").isFile) {
    apply(plugin = "com.google.gms.google-services")
}

val apiUrl = providers.gradleProperty("roomlegoApiUrl").orNull
val visionUrl = providers.gradleProperty("roomlegoVisionUrl").orNull
val edgeCert = providers.gradleProperty("roomlegoEdgeCert").orNull
val debugEndpoints = listOf(apiUrl, visionUrl, edgeCert)
require(debugEndpoints.all { it == null } || debugEndpoints.all { !it.isNullOrBlank() }) {
    "Specifica insieme roomlegoApiUrl, roomlegoVisionUrl e roomlegoEdgeCert."
}

fun httpsOrigin(value: String): String {
    val url = runCatching { URI(value.trim()) }.getOrNull()
    require(url != null && url.scheme == "https" && url.host != null &&
        url.userInfo == null && url.query == null && url.fragment == null &&
        url.path in listOf("", "/") && (url.port == -1 || url.port in 1..65535)) {
        "Gli indirizzi Cloud devono essere origini HTTPS complete."
    }
    return url.toASCIIString().removeSuffix("/")
}

abstract class DebugNetworkResources : DefaultTask() {
    @get:InputFile
    @get:Optional
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val certificate: RegularFileProperty

    @get:OutputDirectory
    abstract val resources: DirectoryProperty

    @TaskAction
    fun generate() {
        val root = resources.get().asFile
        val xml = root.resolve("xml/roomlego_network_security.xml")
        val raw = root.resolve("raw/roomlego_edge.crt")
        xml.parentFile.mkdirs()
        val loopback = if (certificate.isPresent) {
            val pem = certificate.get().asFile.readText().trim()
            require(Regex("-----BEGIN CERTIFICATE-----\\s+[A-Za-z0-9+/=\\s]+-----END CERTIFICATE-----").matches(pem)) {
                "roomlegoEdgeCert deve contenere un solo certificato pubblico PEM."
            }
            val cert = CertificateFactory.getInstance("X.509").generateCertificate(pem.byteInputStream())
            raw.parentFile.mkdirs()
            raw.writeBytes(cert.encoded)
            """
                <domain-config>
                    <domain includeSubdomains="false">127.0.0.1</domain>
                    <trust-anchors>
                        <certificates src="@raw/roomlego_edge" />
                    </trust-anchors>
                </domain-config>
            """
        } else {
            Files.deleteIfExists(raw.toPath())
            ""
        }
        xml.writeText("""
            <network-security-config>
                <base-config cleartextTrafficPermitted="true">
                    <trust-anchors>
                        <certificates src="system" />
                    </trust-anchors>
                </base-config>
                $loopback
            </network-security-config>
        """.trimIndent())
    }
}

android {
    namespace = "it.roomlego"
    compileSdk = 35

    defaultConfig {
        applicationId = "it.roomlego"
        minSdk = 26
        targetSdk = 35
        versionCode = 5
        versionName = "0.5"
        buildConfigField("String", "FIREBASE_EDGE", "\"\"")
        buildConfigField("String", "FIREBASE_API", "\"\"")
        buildConfigField("String", "FIREBASE_VISION", "\"\"")
    }

    buildTypes {
        debug {
            if (edgeCert != null) {
                buildConfigField("String", "FIREBASE_EDGE", "\"https://127.0.0.1:18443\"")
                buildConfigField("String", "FIREBASE_API", "\"${httpsOrigin(apiUrl!!)}\"")
                buildConfigField("String", "FIREBASE_VISION", "\"${httpsOrigin(visionUrl!!)}\"")
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

androidComponents {
    onVariants(selector().withBuildType("debug")) { variant ->
        val generate = tasks.register<DebugNetworkResources>("generateDebugNetworkResources") {
            if (edgeCert != null) certificate.set(rootProject.file(edgeCert))
        }
        variant.sources.res?.addGeneratedSourceDirectory(generate, DebugNetworkResources::resources)
    }
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("androidx.fragment:fragment:1.8.6")
    implementation("androidx.exifinterface:exifinterface:1.4.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.room:room-runtime:2.7.1")
    implementation("androidx.room:room-ktx:2.7.1")
    ksp("androidx.room:room-compiler:2.7.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("org.opencv:opencv:4.10.0")
    implementation("com.google.firebase:firebase-auth:23.2.0")
    implementation("com.google.firebase:firebase-firestore:25.1.3")
    // Firestore brings Guava at runtime. CameraX also needs ListenableFuture at compile time.
    implementation("com.google.guava:guava:32.1.3-android")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.10.1")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    implementation(platform("androidx.compose:compose-bom:2025.04.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    testImplementation("junit:junit:4.13.2")
}

import java.io.File
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Release signing is optional. The keystore.properties file is looked up in this order:
//   1. Gradle property  -PkeystorePropertiesFile=<path>
//   2. Environment variable SCMFD_KEYSTORE_PROPERTIES=<path>
//   3. ../signing/keystore.properties (next to the project root, not committed)
//   4. keystore.properties in the android/ folder (not committed)
// If an explicit path (1 or 2) is given, only that file is used.
// If no file is found, the release build is signed with the debug key so that
// assembleRelease still works for contributors. See keystore.properties.example.
fun resolvePath(path: String, base: File): File {
    val f = File(path)
    return if (f.isAbsolute) f else File(base, path)
}

val explicitKeystoreProps: String? =
    (findProperty("keystorePropertiesFile") as String?)?.trim()?.takeIf { it.isNotEmpty() }
        ?: System.getenv("SCMFD_KEYSTORE_PROPERTIES")?.trim()?.takeIf { it.isNotEmpty() }

val keystorePropsFile: File? = if (explicitKeystoreProps != null) {
    resolvePath(explicitKeystoreProps, rootProject.projectDir).takeIf { it.isFile }
} else {
    listOf(
        rootProject.file("../signing/keystore.properties"),
        rootProject.file("keystore.properties"),
    ).firstOrNull { it.isFile }
}

val keystoreProps = Properties().apply {
    keystorePropsFile?.inputStream()?.use { load(it) }
}

// storeFile may be absolute, or relative to the folder that contains keystore.properties
// (falling back to the android/ folder and the app/ folder).
val releaseStoreFile: File? = keystoreProps.getProperty("storeFile")?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
    val f = File(raw)
    if (f.isAbsolute) f
    else listOfNotNull(
        keystorePropsFile?.parentFile?.let { File(it, raw) },
        File(rootProject.projectDir, raw),
        File(projectDir, raw),
    ).firstOrNull { it.isFile } ?: keystorePropsFile?.parentFile?.let { File(it, raw) } ?: f
}

val hasReleaseSigning = keystorePropsFile != null &&
    releaseStoreFile != null && releaseStoreFile.isFile &&
    listOf("storePassword", "keyAlias", "keyPassword").all { !keystoreProps.getProperty(it).isNullOrEmpty() }

if (keystorePropsFile != null && !hasReleaseSigning) {
    logger.warn("SC MFD: ${keystorePropsFile} was found but is incomplete or its storeFile does not exist; the release build will use the debug key.")
}

android {
    namespace = "com.scmfd.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.scmfd.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 10
        versionName = "1.2.7"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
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

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // Networking & Serialization
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Security & Biometric
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("androidx.biometric:biometric:1.1.0")

    // CameraX + ZXing QR scanning (no Play Services required)
    val cameraxVersion = "1.4.0"
    implementation("androidx.camera:camera-core:$cameraxVersion")
    implementation("androidx.camera:camera-camera2:$cameraxVersion")
    implementation("androidx.camera:camera-lifecycle:$cameraxVersion")
    implementation("androidx.camera:camera-view:$cameraxVersion")
    implementation("com.google.zxing:core:3.5.3")

    testImplementation("junit:junit:4.13.2")
}

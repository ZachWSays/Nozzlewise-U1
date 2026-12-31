import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

/** One code for two apps: the owner's own ("own") and the public one for the Snapmaker U1 ("u1"). Set in gradle.properties, or -Pedition=u1 for one build. */
val u1 = findProperty("edition") == "u1"

val signing = Properties().apply {
    rootProject.file(if (u1) "signing-u1.properties" else "signing.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

if (u1) layout.buildDirectory = file("build-u1") // each edition keeps its own, so that neither leaves pieces in the other

android {
    namespace = "app.printdeck"
    compileSdk = 36
    defaultConfig {
        applicationId = if (u1) "app.nozzlewise.u1" else "app.printdeck"
        minSdk = 26
        targetSdk = 36
        versionCode = if (u1) 25 else 70
        versionName = if (u1) "0.9.24" else "2.1.33"
        manifestPlaceholders["label"] = if (u1) "Nozzlewise for U1" else "Nozzlewise"
        buildConfigField("boolean", "U1", "$u1")
        buildConfigField("boolean", "TEST_SERVER", "${hasProperty("abis")}") // lets emulator builds join a simulated tailnet
    }
    sourceSets.getByName("main") { java.srcDir(if (u1) "src/u1/java" else "src/own/java"); res.srcDir(if (u1) "src/u1/res" else "src/own/res"); assets.srcDir(if (u1) "src/u1/assets" else "src/own/assets") }
    if (!u1) sourceSets.getByName("test") { java.srcDir("src/ownTest/java") }
    signingConfigs {
        if (signing.isNotEmpty()) create("own") {
            storeFile = rootProject.file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("storePassword")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro"); if (u1) proguardFile("proguard-u1.pro")
            ndk { abiFilters += (findProperty("abis") as String? ?: "arm64-v8a").split(",") } // -Pabis=x86_64 for an emulator
            signingConfig = signingConfigs.findByName("own") ?: signingConfigs.getByName("debug")
        }
        debug { ndk { abiFilters += listOf("arm64-v8a", "x86_64") } }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin { jvmToolchain(21); compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
    buildFeatures { compose = true; buildConfig = true }
    packaging { jniLibs { useLegacyPackaging = true } }
    testOptions { unitTests { isIncludeAndroidResources = true; isReturnDefaultValues = true } }
}

dependencies {
    implementation(files("libs/tailnet.aar"))
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.webkit:webkit:1.14.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.github.mwiede:jsch:2.28.10")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.32.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("com.microsoft.onnxruntime:onnxruntime:1.32.0")
}

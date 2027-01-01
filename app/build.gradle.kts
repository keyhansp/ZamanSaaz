import java.net.HttpURLConnection
import java.net.URI

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "ir.zamansaz.pro"
    compileSdk = 35

    defaultConfig {
        applicationId = "ir.zamansaz.pro"
        minSdk = 26
        targetSdk = 35
        versionCode = 36
        versionName = "32.0.0-ZURVANSLIPNETCOMPLETE"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }
    }

    signingConfigs {
        getByName("debug") {
            storeFile = file("zurvan_debug.jks")
            storePassword = "zurvan2026"
            keyAlias = "zurvandebug"
            keyPassword = "zurvan2026"
        }
    }

    buildTypes {
        release {
            // Signed with Zurvan's fixed keystore for seamless in-place updates;
            // non-debuggable Release build unlocks full Compose LazyColumn AOT/JIT speed.
            signingConfig = signingConfigs.getByName("debug")
            isDebuggable = false
            isMinifyEnabled = false
            isShrinkResources = false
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
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

// Auto-download official sing-box 1.13.14 libbox.aar if missing (works even if GitHub Actions uses an older workflow file)
val libboxAarFile = file("libs/libbox.aar")
if (!libboxAarFile.exists() || libboxAarFile.length() < 1_000_000L) {
    libboxAarFile.parentFile.mkdirs()
    val aarUrl = "https://jitpack.io/com/github/singbox-android/libbox/1.13.14/libbox-1.13.14.aar"
    println("Downloading sing-box 1.13.14 libbox.aar from $aarUrl ...")
    val conn = (URI(aarUrl).toURL().openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = true
        connectTimeout = 30_000
        readTimeout = 120_000
        setRequestProperty("User-Agent", "Zurvan-Gradle-Build/1.0")
    }
    try {
        if (conn.responseCode !in 200..299) {
            throw GradleException("Failed to download libbox.aar: HTTP ${conn.responseCode}")
        }
        conn.inputStream.use { input ->
            libboxAarFile.outputStream().use { output -> input.copyTo(output) }
        }
        println("Downloaded libbox.aar (${libboxAarFile.length()} bytes)")
    } finally {
        conn.disconnect()
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // Room Local SQLite Database (Offline-First)
    val roomVersion = "2.6.1"
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")

    // Jetpack Glance Home Screen Widgets (Material You)
    implementation("androidx.glance:glance-appwidget:1.1.1")
    implementation("androidx.glance:glance-material3:1.1.1")

    // Biometric Authentication (Fingerprint / Face Unlock)
    implementation("androidx.biometric:biometric:1.1.0")

    // WorkManager for Background Rollover & Reminders
    implementation("androidx.work:work-runtime-ktx:2.9.1")

    // AndroidX Media3 ExoPlayer + MediaSession + UI + HLS/DASH + Universal FFmpeg All-Codec Decoder
    val media3Version = "1.5.0"
    implementation("androidx.media3:media3-exoplayer:$media3Version")
    implementation("androidx.media3:media3-exoplayer-hls:$media3Version")
    implementation("androidx.media3:media3-exoplayer-dash:$media3Version")
    implementation("androidx.media3:media3-session:$media3Version")
    implementation("androidx.media3:media3-ui:$media3Version")
    implementation("androidx.media3:media3-common:$media3Version")
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.5.0+1")

    // Official sing-box 1.13.14 Native Core (downloaded automatically in GitHub Actions)
    implementation(files("libs/libbox.aar"))

    // Lightweight pure-Java QR Code generator & decoder (offline, zero native bloat)
    implementation("com.google.zxing:core:3.5.3")

    // Interactive Offline-Capable Map Engine for Zurvan Navigation (Neshan + OSM Hybrid)
    implementation("org.osmdroid:osmdroid-android:6.1.20")
}

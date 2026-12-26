plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// OneDrive locks and uploads files while they are being written, which breaks builds.
// When the project lives there, keep the build output in the user's home folder instead.
val nativeStaging: File? = if (rootDir.path.contains("OneDrive")) {
    val outside = File(System.getProperty("user.home"), "AndroidDev/build/AudioExtractor")
    layout.buildDirectory.set(outside.resolve("app"))
    outside.resolve("cxx")
} else {
    null
}

// Tests run against tools/mock-server.mjs: ./gradlew assembleRelease -PmockServer=http://10.0.2.2:8765
val mockServer = providers.gradleProperty("mockServer").orNull

android {
    namespace = "com.audioextractor.app"
    compileSdk = 37
    ndkVersion = "30.0.16248370"

    defaultConfig {
        applicationId = "com.audioextractor.app"
        minSdk = 29
        targetSdk = 36
        versionCode = 2
        versionName = "1.1"

        fun url(name: String, real: String, mockPath: String) =
            buildConfigField("String", name, "\"${mockServer?.plus(mockPath) ?: real}\"")
        url("OPENAI_URL", "https://api.openai.com", "/openai")
        url("GOOGLE_SPEECH_URL", "https://REGION-speech.googleapis.com", "/google-REGION")
        url("GOOGLE_TOKEN_URL", "https://oauth2.googleapis.com/token", "/google-token")
        manifestPlaceholders["allowHttp"] = mockServer != null
        if (mockServer != null) applicationIdSuffix = ".mock"

        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.31.6"
            nativeStaging?.let { buildStagingDirectory = it }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Good enough to install on your own phone. Google Play needs your own key.
            signingConfig = signingConfigs.getByName("debug")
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

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")

    testImplementation("junit:junit:4.13.2")
}

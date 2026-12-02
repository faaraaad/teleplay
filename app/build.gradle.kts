plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.teleplay.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.teleplay.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"

        // Telegram api_id/api_hash live in the Cloudflare worker, not in the app.
        // shortcut: the shared token only stops casual scraping, rotate TG_TOKEN on the worker if it leaks
        buildConfigField("String", "TG_CONFIG_URL", "\"https://teleplay-pwa-v2.farhadf10.workers.dev/api/tg-config\"")
        buildConfigField("String", "TG_CONFIG_TOKEN", "\"9d3b1ab6fddfcea8a56def29944b9c2483ec9a47c50a9bc9\"")

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    buildTypes {
        release {
            // Signed with the debug key so it installs over the debug build; real release signing is not set up.
            signingConfig = signingConfigs.getByName("debug")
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

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")

    // Compose BOM
    val composeBom = platform("androidx.compose:compose-bom:2025.05.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    implementation("androidx.core:core-ktx:1.16.0")

    // Media3 (ExoPlayer + MediaSessionService)
    val media3Version = "1.6.1"
    implementation("androidx.media3:media3-exoplayer:$media3Version")
    implementation("androidx.media3:media3-session:$media3Version")
    implementation("androidx.media3:media3-datasource:$media3Version")
    implementation("androidx.media3:media3-common:$media3Version")

    // Room
    val roomVersion = "2.7.1"
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")

    // TDLib prebuilt Android AAR (org.drinkless.tdlib.*)
    implementation("io.github.tdlib-android:core:0.1.3")

    // Image loading & Palette for dynamic album-art colors
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("androidx.palette:palette-ktx:1.0.0")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-guava:1.10.2")
}

// Keep the latest debug APK at the project root as TelePlay.apk after every build/install.
val copyApk = tasks.register("copyApk") {
    doLast {
        val apk = layout.buildDirectory.file("outputs/apk/debug/app-debug.apk").get().asFile
        if (apk.exists()) {
            apk.copyTo(File(rootProject.projectDir, "TelePlay.apk"), overwrite = true)
        }
    }
}
afterEvaluate {
    listOf("assembleDebug", "installDebug").forEach { name ->
        tasks.findByName(name)?.finalizedBy(copyApk)
    }
}

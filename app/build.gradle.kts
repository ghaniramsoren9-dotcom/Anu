plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("com.google.android.libraries.mapsplatform.secrets-gradle-plugin")
}

android {
    namespace = "com.anu"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.anu"
        minSdk = 26
        targetSdk = 34
        versionCode = 15
        versionName = "1.7.5"
        val ciBuildNum = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 520
        buildConfigField("int", "CI_BUILD_NUMBER", "$ciBuildNum")
        buildConfigField("String", "GITHUB_REPO", "\"ghaniramsoren9-dotcom/Anu\"")
    }

    signingConfigs {
        create("debugConfig") {
            storeFile = file("${rootDir}/debug.keystore")
            storePassword = System.getenv("ANU_KEYSTORE_PASSWORD") ?: ""
            keyAlias = "anu"
            keyPassword = System.getenv("ANU_KEYSTORE_PASSWORD") ?: ""
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debugConfig")
        }
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/NOTICE.md",
                "META-INF/LICENSE.md",
                "META-INF/NOTICE.txt",
                "META-INF/LICENSE.txt",
                "META-INF/DEPENDENCIES",
                "META-INF/NOTICE",
                "META-INF/LICENSE"
            )
        }
    }
}

secrets {
    propertiesFileName = ".env"
    defaultPropertiesFileName = ".env.example"
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.4")
    implementation("androidx.activity:activity-compose:1.9.1")
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.camera:camera-core:1.4.2")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-video:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    implementation("com.sun.mail:android-mail:1.6.7")
    implementation("com.sun.mail:android-activation:1.6.7")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
}

// Build-only compatibility repair for the gesture changes currently in main.
// This is intentionally idempotent and touches only the two reported compile issues.
val fixAnuGestureSources = tasks.register("fixAnuGestureSources") {
    doLast {
        val recognizer = file("src/main/java/com/anu/AnuAdvancedGestureRecognizer.kt")
        if (recognizer.exists()) {
            val text = recognizer.readText()
            recognizer.writeText(text.replace("import androidx.compose.ui.input.pointer.awaitPointerEvent\n", ""))
        }

        val drawer = file("src/main/java/com/anu/AnuDrawerFeatures.kt")
        if (drawer.exists()) {
            val text = drawer.readText()
            val oldEnum = "private enum class AnuBoardTool { PEN, HIGHLIGHTER, ERASER, LINE, ARROW, CIRCLE, RECTANGLE, POINTER, TEXT }"
            val newEnum = "private enum class AnuBoardTool { PEN, HIGHLIGHTER, ERASER, LINE, ARROW, CIRCLE, RECTANGLE, POINTER, TEXT, GESTURE }"
            if (oldEnum in text) drawer.writeText(text.replace(oldEnum, newEnum))
        }
    }
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    dependsOn(fixAnuGestureSources)
}
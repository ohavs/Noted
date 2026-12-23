plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// CI writes app/google-services.json from the Firebase project (see .github/workflows/android.yml).
// Without it the app builds and runs local-only; sign-in says it isn't available.
if (file("google-services.json").exists()) apply(plugin = "com.google.gms.google-services")

// CI passes -PversionCode=<run number>; versionName = "<major>.<minor>.<code>" so the release tag sorts with it.
val vCode = (findProperty("versionCode") as String?)?.toIntOrNull() ?: 1
val vName = "0.2.$vCode"

android {
    namespace = "com.ohav.noted"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.ohav.noted"
        minSdk = 26
        targetSdk = 36
        versionCode = vCode
        versionName = vName
        buildConfigField("String", "UPDATE_REPO", "\"ohavs/Noted\"")
        // Maps SDK key (Places search goes through the server): a GitHub secret in CI, local.properties or -P locally; empty = radar + platform geocoder
        val mapsKey = System.getenv("MAPS_API_KEY")?.trim().orEmpty().ifEmpty { (project.findProperty("MAPS_API_KEY") as String?).orEmpty() }
        manifestPlaceholders["MAPS_API_KEY"] = mapsKey
        buildConfigField("String", "MAPS_API_KEY", "\"$mapsKey\"")
    }

    // github: the APK on GitHub Releases, updates itself ("בדוק עדכונים"). play: the Google Play
    // build — Play forbids self-updating apps, so no updater and no REQUEST_INSTALL_PACKAGES.
    flavorDimensions += "store"
    productFlavors {
        create("github") {
            dimension = "store"
            isDefault = true
            buildConfigField("boolean", "SELF_UPDATE", "true")
        }
        create("play") {
            dimension = "store"
            buildConfigField("boolean", "SELF_UPDATE", "false")
        }
    }

    signingConfigs {
        create("release") {
            val ks = System.getenv("NOTED_KEYSTORE_FILE")
            if (ks != null) {
                storeFile = file(ks)
                storePassword = System.getenv("NOTED_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("NOTED_KEY_ALIAS") ?: "noted"
                keyPassword = System.getenv("NOTED_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (System.getenv("NOTED_KEYSTORE_FILE") != null) signingConfigs.getByName("release")
            else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // Robolectric (the widget probe) inflates the app's own layouts
    testOptions { unitTests.isIncludeAndroidResources = true }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // reading text in pictures: 64-bit ARM only (every phone of recent years); elsewhere the app runs without it
        // (-PocrAbi=x86_64: the emulator in ocr-probe.yml)
        (listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64") - (findProperty("ocrAbi") as String? ?: "arm64-v8a")).forEach { abi ->
            listOf("tesseract", "leptonica", "jpeg", "pngx").forEach { jniLibs.excludes += "lib/$abi/lib$it.so" }
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.datastore.preferences)
    implementation(libs.coroutines.android)
    implementation(libs.mlkit.docscanner)
    implementation(libs.mlkit.codescanner)
    implementation(libs.play.location)
    implementation(libs.maps.compose)
    implementation(libs.coroutines.play)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.storage)
    implementation(libs.firebase.messaging)
    implementation(libs.firebase.functions)
    implementation(libs.credentials)
    implementation(libs.credentials.play)
    implementation(libs.googleid)
    implementation(libs.glance.appwidget)
    implementation(libs.tesseract)
    implementation(libs.play.wearable)
    testImplementation(libs.junit)
    // the real org.json for JVM tests (android.jar only has stubs)
    testImplementation("org.json:json:20240303")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation(platform(libs.compose.bom))
    testImplementation("androidx.compose.ui:ui-test-junit4")
}

// the Robolectric tests only run from widget-probe.yml / touch-probe.yml: left in, their runner downloads
// android-all before the test can skip itself, and a network hiccup fails the release build
tasks.withType<Test>().configureEach {
    if (System.getenv("WIDGET_PROBE") != "1") exclude("**/WidgetProbeTest*")
    if (System.getenv("TOUCH_PROBE") != "1") exclude("**/DoubleTapWordTest*", "**/PictureComesInTest*")
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.ktlint)
}

android {
    namespace = "dev.bitstorm.sashimi"
    compileSdk {
        version =
            release(37) {
                minorApiLevel = 1
            }
    }

    // The languages Android offers for this app in its settings, from the values folders
    // (res/resources.properties names the one in values/).
    androidResources {
        generateLocaleConfig = true
    }

    lint {
        // A text without all its languages stops the build.
        error += setOf("MissingTranslation", "ImpliedQuantity", "MissingQuantity")
        // Version bumps are owned by Dependabot (.github/dependabot.yml), so lint's
        // "newer version available" notices only duplicate its PRs.
        disable += setOf("GradleDependency", "AndroidGradlePluginVersion")
    }

    defaultConfig {
        applicationId = "dev.bitstorm.sashimi"
        minSdk = 26
        targetSdk = 36
        versionCode = 87
        versionName = "0.38.0-beta18"
    }

    // Upload signing, read from env vars (CI) or gradle properties (local). When
    // absent — e.g. a contributor build or an un-secreted CI run — the release
    // build falls back to unsigned so `assembleRelease` still succeeds.
    // NOTE: blank counts as absent — CI passes `${{ steps.keystore.outputs.path }}`
    // which is an EMPTY STRING (not unset) when the secret isn't configured;
    // `file("")` throws "Cannot convert '' to File" (broke the v0.5.0 tag run).
    fun signingValue(name: String): String? = (System.getenv(name) ?: (findProperty(name) as String?))?.takeIf { it.isNotBlank() }
    val uploadStoreFile = signingValue("SASHIMI_UPLOAD_STORE_FILE")
    val uploadStorePassword = signingValue("SASHIMI_UPLOAD_STORE_PASSWORD")
    val uploadKeyAlias = signingValue("SASHIMI_UPLOAD_KEY_ALIAS") ?: "sashimi"
    val uploadKeyPassword = signingValue("SASHIMI_UPLOAD_KEY_PASSWORD") ?: uploadStorePassword
    val hasUploadSigning =
        uploadStoreFile != null && uploadStorePassword != null && file(uploadStoreFile).exists()

    signingConfigs {
        if (hasUploadSigning) {
            create("upload") {
                storeFile = file(uploadStoreFile!!)
                storePassword = uploadStorePassword
                keyAlias = uploadKeyAlias
                keyPassword = uploadKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // Falls back to unsigned so PR builds stay green without secrets.
            // CI verifies the artifact is genuinely signed before publishing a
            // tag, because this fallback is silent and an unsigned APK on a
            // GitHub Release is uninstallable.
            signingConfig = if (hasUploadSigning) signingConfigs.getByName("upload") else null
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Robolectric needs the merged resources and manifest.
    // The answers of a Plex server that :core tests with.
    sourceSets
        .getByName("test")
        .resources.directories
        .add("../core/src/test/resources")
    // And the made-up TV.
    sourceSets
        .getByName("test")
        .kotlin.directories
        .add("../core/src/sharedTest/kotlin")

    testOptions {
        unitTests.isIncludeAndroidResources = true
        // Every Robolectric test shares one JVM, and the default 512 MB ran out late in a full run.
        unitTests.all { it.maxHeapSize = "2g" }
    }

    buildFeatures {
        compose = true
        // VERSION_NAME, without its beta, goes to the server as the client version (#163).
        buildConfig = true
    }
}

dependencies {
    implementation(project(":core"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.material3.window.size)
    implementation(libs.androidx.navigation.compose)
    // Custom Tabs: Plex sign-in for Seerr requests opens app.plex.tv in one.
    implementation(libs.androidx.browser)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    // Wrapped: the show or movie of the year's poster colours its card.
    implementation(libs.androidx.palette)

    // Room DB is constructed in ServiceLocator; entities/DAO live in :core.
    implementation(libs.room.runtime)

    // WorkManager: downloads run in :core, but the app needs the runtime on its
    // direct classpath so the foreground-service manifest entry merges in.
    implementation(libs.androidx.work.runtime)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.ui)
    implementation(libs.media3.session)

    // Chromecast: finding a TV and telling it what to play. Phones and tablets only.
    implementation(libs.cast.framework)
    implementation(libs.androidx.mediarouter)

    testImplementation(libs.junit)
    // Robolectric: StreamHandoffTest drives a real ExoPlayer on the JVM.
    testImplementation(libs.robolectric)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.kotlinx.coroutines.test)
    // Compose UI tests on Robolectric: the TV focus tests press D-pad keys. The
    // manifest artifact declares the empty activity they run in, debug builds only.
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(platform(libs.androidx.compose.bom))
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

// Some tests read the source manifests and the workflows; declare them so an edit
// re-runs the tests instead of reusing an up-to-date or cached result.
tasks.withType<Test>().configureEach {
    inputs.files("src/main/AndroidManifest.xml", "src/debug/AndroidManifest.xml")
    inputs.dir(rootProject.file(".github/workflows")).withPathSensitivity(PathSensitivity.RELATIVE)
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
}

// The Maps key never enters version control. local.properties is gitignored; CI
// supplies MAPS_API_KEY_ANDROID as an environment variable instead. An empty key
// still builds — the map just renders as a grey grid, which is the documented
// behaviour rather than a bug.
val localProps: Properties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
}

fun secret(name: String): String? =
    localProps.getProperty(name) ?: System.getenv(name)

val mapsApiKey: String = secret("MAPS_API_KEY_ANDROID") ?: ""

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

android {
    namespace = "io.github.itsniklas.transit"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "io.github.itsniklas.transit"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 1
        versionName = "0.1.0"
        manifestPlaceholders["MAPS_API_KEY"] = mapsApiKey
    }

    /**
     * Release signing, from gitignored local.properties (or the same names in the
     * environment, for CI). Absent credentials leave the config off entirely rather
     * than half-configured, so `assembleRelease` still succeeds — it just produces an
     * unsigned APK that no device will install, which is the honest outcome.
     *
     * The certificate SHA-1 is what the Maps key is restricted against, so it must be
     * added alongside the debug one or the release build shows an empty grid.
     */
    val releaseStore = secret("RELEASE_STORE_FILE")?.let(rootProject::file)?.takeIf { it.exists() }
    if (releaseStore != null) {
        signingConfigs.create("release") {
            storeFile = releaseStore
            storePassword = secret("RELEASE_STORE_PASSWORD")
            keyAlias = secret("RELEASE_KEY_ALIAS")
            keyPassword = secret("RELEASE_KEY_PASSWORD")
        }
    }

    buildTypes {
        getByName("release") {
            // R8 in full mode: shrink, optimise and strip. This is where the release
            // build earns its keep over the debug one — no debug metadata, no unused
            // Compose or Play-services code, and the whole app dexed as one closed
            // world so calls can be inlined across module boundaries.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.findByName("release")
        }
        // Debug deliberately keeps the same applicationId. Giving it a suffix would let
        // both builds sit on one device, but the Maps key is restricted per package name,
        // so it would need a second restriction entry to keep its basemap. Not worth it.
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        /*
         * Android Lint ships its own Kotlin compiler frontend, and the one bundled with
         * AGP 8.13 reads metadata up to Kotlin 2.2 — every 2.4.10 module we build looks
         * corrupt to it, so `lintVitalRelease` fails the release build on a tooling
         * mismatch rather than on anything in the code.
         *
         * Turn this back on when AGP's lint understands 2.4 metadata; the check itself is
         * worth having. R8 emits the same complaint as a warning and simply skips its
         * metadata-aware passes, which costs a little size and nothing in behaviour.
         */
        checkReleaseBuilds = false
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    implementation(project(":ui"))
    implementation(libs.compose.runtime)
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.play.services.maps)
    implementation(libs.play.services.location)
}

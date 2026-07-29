// Every plugin is declared once here with `apply false` so the Kotlin Gradle plugin
// is loaded a single time for the whole build. Declaring versioned Kotlin plugins
// independently in each subproject makes KGP load multiple times, which is
// unsupported and fails while applying the wasm Node.js root plugin.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.compose.compiler) apply false
}

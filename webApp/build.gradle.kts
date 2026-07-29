import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

// Web is the secondary target (see plan phase P7). The output names are pinned
// here rather than left to default (`transit-webApp`) so index.html can reference a
// stable filename and the GitHub Pages workflow has a fixed artifact to consume
// from build/dist/wasmJs/productionExecutable.
kotlin {
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        outputModuleName.set("transit")
        browser {
            commonWebpackConfig {
                outputFileName = "transit.js"
            }
        }
        binaries.executable()
    }

    sourceSets {
        wasmJsMain.dependencies {
            implementation(project(":ui"))
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.ui)
        }
    }
}

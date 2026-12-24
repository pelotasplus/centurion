import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

// Local, git-ignored game data goes into the web distribution so the deployed
// site starts without asking. Never committed; a checkout without it still builds.
val gameDataFiles = listOf(
    "CENT.DAT", "CENT.DIR",
    "MINIT.DAT", "MINIT.DIR",
    "MMAP.DAT", "MMAP.DIR",
    "BATL.DAT", "BATL.DIR",
    "MGLAD.DAT", "MGLAD.DIR",
    "MNAVAL.DAT", "MNAVAL.DIR",
    "MRACE.DAT", "MRACE.DIR",
    "NAVL.DAT", "NAVL.DIR",
    "MNEGO.DAT", "MNEGO.DIR",
    "OVL0.OVL",
)
val gameDataDir = rootProject.layout.projectDirectory.dir("game-data")
val gameDataResourcesDir = layout.buildDirectory.dir("generated/gameDataResources")

val syncGameDataResources by tasks.registering(Sync::class) {
    from(gameDataDir) {
        include(gameDataFiles)
    }
    into(gameDataResourcesDir.map { it.dir("game-data") })
    onlyIf { gameDataFiles.any { gameDataDir.file(it).asFile.exists() } }
}

kotlin {
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        outputModuleName.set("centurion")
        browser {
            commonWebpackConfig {
                outputFileName = "centurion.js"
            }
        }
        binaries.executable()
    }

    sourceSets {
        wasmJsMain {
            resources.srcDir(gameDataResourcesDir)
            dependencies {
                implementation(projects.sharedUI)
                implementation(compose.runtime)
                implementation(compose.ui)
            }
        }
    }
}

tasks.named("wasmJsProcessResources") {
    dependsOn(syncGameDataResources)
}

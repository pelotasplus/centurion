import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    jvmToolchain(17)

    jvm()

    android {
        namespace = "pl.pelotasplus.centurion.ui"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
    }

    listOf(
        iosArm64(),
        iosSimulatorArm64(),
    ).forEach { it.binaries.framework { baseName = "SharedUI"; isStatic = true } }

    @OptIn(ExperimentalWasmDsl::class)
    wasmJs { browser() }

    // Skiko-backed targets share the GameCanvas uploader; Android has its own actual.
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            group("skia") {
                withJvm()
                group("ios") { withIos() }
                withWasmJs()
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(projects.sharedLogic)

            // Deprecated accessors, but they map Material3's independent versioning
            // correctly; naming the artifacts directly fails to resolve on CMP 1.11.1.
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
        jvmTest.dependencies {
            // Skiko native runtime needed by ImageComposeScene layout tests.
            implementation(compose.desktop.currentOs)
        }
    }
}

// Full-data tests read CENTURION_DATA_DIR (and optional CENTURION_RE_DIR): declare as task inputs so a cached no-data run is not reused.
val centurionDataDir = providers.environmentVariable("CENTURION_DATA_DIR").orElse("")
val centurionReDir = providers.environmentVariable("CENTURION_RE_DIR").orElse("")

tasks.withType<Test>().configureEach {
    systemProperty("apple.awt.UIElement", "true") // no Dock icon: a Quit there ends the run, and Gradle calls it a success
    inputs.property("centurionDataDir", centurionDataDir)
    centurionDataDir.get().takeIf { it.isNotBlank() }?.let {
        inputs.files(it).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("centurionData")
    }
    inputs.property("centurionReDir", centurionReDir)
    testLogging {
        events("passed", "skipped", "failed")
        showStandardStreams = true
    }
}

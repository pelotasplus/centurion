import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
}

// Pure, deterministic game logic. Must NOT depend on Compose.
kotlin {
    // Must match :desktopApp, or the desktop run fails with UnsupportedClassVersionError.
    jvmToolchain(17)

    jvm()

    android {
        namespace = "pl.pelotasplus.centurion.logic"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
    }

    // No iosX64: CMP 1.11 does not publish for it, kept in step with :sharedUI.
    listOf(
        iosArm64(),
        iosSimulatorArm64(),
    ).forEach { it.binaries.framework { baseName = "SharedLogic"; isStatic = true } }

    @OptIn(ExperimentalWasmDsl::class)
    wasmJs { browser() }

    sourceSets {
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}

// Full-data tests read CENTURION_DATA_DIR, CENTURION_RE_DIR, golden/ and docs/quirks.md: all must be task inputs or a cached no-data run is reused.
// inputs.files (not dir) so a missing path is tolerated: those tests then fail/skip instead of Gradle aborting.
val centurionDataDir = providers.environmentVariable("CENTURION_DATA_DIR").orElse("")
val goldenDir = rootProject.file("golden")
// Optional private RE repo (captures/) for DS parity tests.
val centurionReDir = providers.environmentVariable("CENTURION_RE_DIR").orElse("")

tasks.withType<Test>().configureEach {
    systemProperty("apple.awt.UIElement", "true") // no Dock icon: a Quit there ends the run, and Gradle calls it a success
    inputs.property("centurionDataDir", centurionDataDir)
    centurionDataDir.get().takeIf { it.isNotBlank() }?.let {
        inputs.files(it).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("centurionData")
    }
    inputs.property("centurionReDir", centurionReDir)
    centurionReDir.get().takeIf { it.isNotBlank() }?.let {
        inputs.files(listOf("slice3", "slice4", "slice5", "slice6", "slice7", "slice8", "slice14", "slice15", "slice16", "slice17", "slice18", "slice19", "slice20", "slice21", "slice22", "slice23", "slice24", "slice25", "slice26", "slice27", "slice28", "slice29", "slice30", "slice31", "slice32", "slice35", "slice37", "slice42", "slice43", "slice44", "slice45", "slice48", "slice49", "slice50", "slice51", "slice52", "slice53", "slice54", "slice55", "slice58", "slice59", "slice60", "slice61", "slice62", "slice63", "slice64", "slice65", "slice66", "slice67", "slice69", "slice70", "slice71", "slice72", "slice73", "slice74", "slice78", "slice83").map { s -> "$it/captures/$s" }).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("centurionCaptures")
    }
    inputs.dir(goldenDir).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("golden")
    inputs.file(rootProject.file("docs/quirks.md")).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("quirks")
    // The register names tests of :sharedUI too; ArenaGoldenProvenanceTest looks them up.
    inputs.files(fileTree(rootProject.file("sharedUI/src")) { include("*Test/**/*.kt") })
        .withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("sharedUITestSources")
    systemProperty("centurion.golden.dir", goldenDir.absolutePath)
    testLogging {
        events("passed", "skipped", "failed")
        showStandardStreams = true
    }
}

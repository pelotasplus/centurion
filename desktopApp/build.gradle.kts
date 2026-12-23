import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    // No version: AGP 9's built-in Kotlin already puts KGP on the classpath.
    id("org.jetbrains.kotlin.jvm")
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(projects.sharedUI)
    implementation(projects.audioPrep)
    implementation(compose.desktop.currentOs)
    implementation(libs.kotlinx.coroutinesSwing)
    testImplementation(libs.kotlin.test)
}

compose.desktop {
    application {
        mainClass = "pl.pelotasplus.centurion.desktop.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "Centurion"
            packageVersion = "1.0.0"
        }
    }
}

// Resolve the default ./game-data against the repo root when launched via Gradle.
tasks.withType<JavaExec>().configureEach { workingDir = rootProject.projectDir }

// Full-data tests read this: it must be a task input or a cached no-data run is reused.
val centurionDataDir = providers.environmentVariable("CENTURION_DATA_DIR").orElse("")

tasks.withType<Test>().configureEach {
    inputs.property("centurionDataDir", centurionDataDir)
    // OptionsTest looks at who uses :audioPrep.
    for (module in listOf("sharedLogic", "sharedUI")) {
        inputs.files(rootProject.fileTree(module) { include("build.gradle.kts", "src/**/*.kt") })
            .withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("${module}Sources")
    }
    centurionDataDir.get().takeIf { it.isNotBlank() }?.let {
        inputs.files(it).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("centurionData")
    }
    testLogging {
        events("passed", "skipped", "failed")
        showStandardStreams = true
    }
}

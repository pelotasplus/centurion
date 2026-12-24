plugins {
    // No version: AGP 9's built-in Kotlin already puts KGP on the classpath.
    id("org.jetbrains.kotlin.jvm")
    application
}

// Turns the player's own song data into WAV files: a tool, and the button in :desktopApp.
// Only :desktopApp may depend on it: :sharedLogic and :sharedUI must NOT, and playback never synthesises.
kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(projects.sharedLogic)
    testImplementation(libs.kotlin.test)
}

application {
    mainClass = "pl.pelotasplus.centurion.audioprep.MainKt"
}

// Resolve the default ./game-data against the repo root when launched via Gradle.
tasks.withType<JavaExec>().configureEach { workingDir = rootProject.projectDir }

// Full-data tests read these: they must be task inputs or a cached no-data run is reused.
// inputs.files (not dir) so a missing path is tolerated: those tests then fail/skip instead of Gradle aborting.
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

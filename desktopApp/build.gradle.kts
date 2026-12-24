import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask
import org.jetbrains.compose.desktop.tasks.AbstractComposeDesktopTask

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

val appVersion = libs.versions.centurion.get()

// All that About shows; `common` goes into the app for every system.
val licences = tasks.register<Sync>("licences") {
    from(rootProject.files("LICENSE", "THIRD_PARTY_NOTICES.md"), rootProject.fileTree("licenses"))
    into(layout.buildDirectory.dir("licences/common"))
}

// The jars of others in the app.
val libraries = configurations.runtimeClasspath.map { classpath ->
    classpath.incoming.artifactView { componentFilter { it is ModuleComponentIdentifier } }.files
}

// BundleTest checks the same, but only on the computer that runs the tests.
val checkLibraries = tasks.register("checkLibraries") {
    val jars = libraries
    val list = rootProject.file("licenses/libraries.txt")
    inputs.files(jars).withPropertyName("jars")
    inputs.file(list).withPropertyName("list")
    doLast {
        val listed = list.readLines().map { it.substringBefore(": ") }.toSet()
        val missing = jars.get().map { it.name }.filter { it !in listed }
        if (missing.isNotEmpty()) throw GradleException("Not in licenses/libraries.txt: $missing")
    }
}
tasks.withType<AbstractJPackageTask>().configureEach {
    dependsOn(checkLibraries)
    // The plugin does not count them: changed texts would not get into the app.
    inputs.files(licences).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("licences")
}

compose.desktop {
    application {
        mainClass = "pl.pelotasplus.centurion.desktop.MainKt"
        jvmArgs("-Dcenturion.version=$appVersion")

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "Centurion"
            packageVersion = appVersion
            description = "Centurion: Defender of Rome, a fan remake"
            // As suggestRuntimeModules lists them.
            modules("java.instrument", "jdk.unsupported")
            appResourcesRootDir = layout.dir(licences.map { it.destinationDir.parentFile })
            val icons = layout.projectDirectory.dir("icons")
            macOS {
                bundleID = "pl.pelotasplus.centurion"
                appCategory = "public.app-category.strategy-games"
                minimumSystemVersion = "11.0"
                iconFile = icons.file("centurion.icns")
            }
            windows { iconFile = icons.file("centurion.ico") }
            linux { iconFile = icons.file("centurion.png") }
        }
    }
}

// Without this the Java that runs Gradle starts the game and goes into the app.
// Set when a task needs it: looking for a Java, or fetching one, must not slow down the others.
fun useJava17() {
    compose.desktop.application.javaHome = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(17) }
        .get().metadata.installationPath.asFile.path
}
tasks.withType<JavaExec>().configureEach { useJava17() }
tasks.withType<AbstractComposeDesktopTask>().configureEach { useJava17() }

// Resolve the default ./game-data against the repo root when launched via Gradle.
tasks.withType<JavaExec>().configureEach { workingDir = rootProject.projectDir }

// Full-data tests read this: it must be a task input or a cached no-data run is reused.
val centurionDataDir = providers.environmentVariable("CENTURION_DATA_DIR").orElse("")

tasks.withType<Test>().configureEach {
    systemProperty("apple.awt.UIElement", "true") // no Dock icon: a Quit there ends the run, and Gradle calls it a success
    inputs.property("centurionDataDir", centurionDataDir)
    // OptionsTest looks at who uses :audioPrep.
    for (module in listOf("sharedLogic", "sharedUI")) {
        inputs.files(rootProject.fileTree(module) { include("build.gradle.kts", "src/**/*.kt") })
            .withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("${module}Sources")
    }
    centurionDataDir.get().takeIf { it.isNotBlank() }?.let {
        inputs.files(it).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("centurionData")
    }
    // BundleTest looks at what goes into the app.
    inputs.files(libraries).withNormalizer(ClasspathNormalizer::class).withPropertyName("libraries")
    inputs.property("libraryNames", libraries.map { jars -> jars.map { it.name } })
    inputs.files(licences).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("licences")
    jvmArgumentProviders.add(BundleProperties(libraries.get(), layout.buildDirectory.dir("licences/common"), appVersion))
    testLogging {
        events("passed", "skipped", "failed")
        showStandardStreams = true
    }
}

class BundleProperties(
    @get:Internal val libraries: FileCollection,
    @get:Internal val licences: Provider<Directory>,
    @get:Input val version: String,
) : CommandLineArgumentProvider {
    override fun asArguments() = listOf(
        "-Dcenturion.libraries=" + libraries.joinToString(",") { it.name },
        "-Dcenturion.licences=" + licences.get().asFile.path,
        "-Dcenturion.version=$version",
    )
}

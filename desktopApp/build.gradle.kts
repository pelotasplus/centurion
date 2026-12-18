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

tasks.withType<Test>().configureEach {
    testLogging {
        events("passed", "skipped", "failed")
        showStandardStreams = true
    }
}

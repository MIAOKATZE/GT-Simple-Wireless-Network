
plugins {
    id("com.gtnewhorizons.gtnhconvention")
}

// JUnit entry points use *Test; avoid extracting large mod JARs to inspect fixture superclasses.
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    useJUnitPlatform()
    maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceAtLeast(1)
    isScanForTestClasses = false
    include("**/*Test.class")
}

// Stamp the ordinary artifact so independent tests can pin the exact build.
val sourceCommit = providers.exec { commandLine("git", "rev-parse", "HEAD") }.standardOutput.asText.map { it.trim() }
val sourceDirty = providers.exec { commandLine("git", "status", "--porcelain", "--untracked-files=normal") }.standardOutput.asText.map { it.isNotBlank().toString() }
tasks.withType<Jar>().configureEach {
    manifest.attributes("Miaokatze-Source-Commit" to sourceCommit.get(), "Miaokatze-Source-Dirty" to sourceDirty.get())
}

// Package and verify the project-specific code and independent-asset licenses.
apply(from = "gradle/licensing.gradle.kts")
apply(from = "gradle/gtnh-compatibility.gradle")

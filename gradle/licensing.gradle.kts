import java.util.zip.ZipFile

import org.gradle.api.tasks.bundling.AbstractArchiveTask
import org.gradle.api.tasks.bundling.Jar

val legalFiles = listOf(
    "LICENSE", "LICENSE-CC-BY-NC-ND.txt",
    "AGPL-ADDITIONAL-TERMS.md", "AGPL-ADDITIONAL-TERMS.zh-CN.md", "NOTICE.md", "NOTICE.zh-CN.md",
    "legal/asset-notice.md", "legal/asset-notice.zh-CN.md", "legal/asset-scope.json"
)
val resourceNotices = listOf(
    "assets/gtswn/textures/COPYRIGHT.txt",
    "assets/baubles/textures/COPYRIGHT.txt"
)

tasks.withType<Jar>().configureEach {
    from(rootProject.projectDir) { include(legalFiles) }
}

// RFG's jar task builds the dev JAR. reobfJar produces the ordinary JAR.
val verifyLicenseBundle = tasks.register("verifyLicenseBundle") {
    group = "verification"
    description = "Verify licenses and resource notices in ordinary, dev and sources JARs."
    val root = rootProject.layout.projectDirectory
    val expected = legalFiles.associateWith { root.file(it).asFile } +
        resourceNotices.associateWith { root.file("src/main/resources/$it").asFile }
    val packaged = listOf("jar", "reobfJar", "sourcesJar").associateWith { name ->
        tasks.named<AbstractArchiveTask>(name).flatMap { it.archiveFile }
    }
    inputs.files(expected.values).withPropertyName("projectLicenses")
    packaged.forEach { (name, file) -> inputs.file(file).withPropertyName(name) }
    doLast {
        packaged.forEach { (taskName, file) ->
            ZipFile(file.get().asFile).use { archive ->
                val counts = archive.entries().asSequence().groupingBy { it.name }.eachCount()
                expected.forEach { (name, source) ->
                    check(source.isFile && source.length() > 0) { "Missing or empty license input: $name" }
                    check(counts[name] == 1) { "$taskName missing or duplicate file: $name" }
                    val actual = archive.getInputStream(archive.getEntry(name)).use { it.readBytes() }
                    check(actual.contentEquals(source.readBytes())) { "$taskName stale file: $name" }
                }
            }
        }
    }
}

tasks.named("check") { dependsOn(verifyLicenseBundle) }

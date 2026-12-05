import org.gradle.api.file.DuplicatesStrategy
import org.gradle.api.tasks.bundling.Zip

plugins { `java-library` }

description = "Packages logger runtime artifacts required by AndroidIDE project builds."

data class RuntimeArtifact(
    val projectPath: String,
    val producerTaskName: String,
    val buildOutput: String,
    val packagedName: String,
)

val runtimeArtifacts = listOf(
    RuntimeArtifact(
        ":tooling:plugin",
        "jar",
        "libs/androidide-plugin.jar",
        "androidide-plugin.jar",
    ),
    RuntimeArtifact(
        ":logging:logsender",
        "assembleRelease",
        "outputs/aar/logsender-release.aar",
        "logsender.aar",
    ),
    RuntimeArtifact(
        ":tooling:plugin-config",
        "jar",
        "libs/plugin-config.jar",
        "plugin-config.jar",
    ),
)

val packageLoggerRuntime by tasks.registering(Zip::class) {
  group = "distribution"
  description = "Bundles the logger AAR and Gradle init-plugin classpath artifacts."

  archiveFileName.set("logger-runtime.zip")
  destinationDirectory.set(layout.buildDirectory.dir("distributions"))
  duplicatesStrategy = DuplicatesStrategy.FAIL

  runtimeArtifacts.forEach { artifact ->
    val artifactProject = project(artifact.projectPath)
    dependsOn(artifactProject.tasks.named(artifact.producerTaskName))
    from(artifactProject.layout.buildDirectory.file(artifact.buildOutput)) {
      rename { artifact.packagedName }
    }
  }
}

tasks.named("assemble") { dependsOn(packageLoggerRuntime) }

import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.testing.logging.TestExceptionFormat

plugins {
  alias(libs.plugins.kotlin.jvm)
}

java {
  toolchain {
    languageVersion.set(JavaLanguageVersion.of(17))
  }
}

dependencies {
  implementation(project(":flow-event:flow-event-core"))
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.org.openjdk.jmh.core)
  annotationProcessor(libs.org.openjdk.jmh.generator.annprocess)

  testImplementation(libs.tests.junit)
}

tasks.test {
  useJUnit()
  testLogging {
    events("failed")
    exceptionFormat = TestExceptionFormat.FULL
    showCauses = true
    showExceptions = true
    showStackTraces = true
  }
}

val jmhReport = layout.buildDirectory.file("reports/jmh/flow-event-jmh.json")

tasks.register<JavaExec>("jmh") {
  group = "verification"
  description = "Runs the Flow Event Core JMH benchmarks and writes a machine-readable JSON report."
  dependsOn(tasks.named("classes"))
  classpath = sourceSets.main.get().runtimeClasspath
  mainClass.set("org.openjdk.jmh.Main")
  outputs.file(jmhReport)
  doFirst {
    jmhReport.get().asFile.parentFile.mkdirs()
  }
  args(
    "com.zerostudio.idea.flow.event.benchmark.*Benchmark",
    "-prof",
    "gc",
    "-rf",
    "json",
    "-rff",
    jmhReport.get().asFile.absolutePath,
  )
  providers.gradleProperty("jmhThreads").orNull?.let { threads ->
    require(threads.toIntOrNull()?.let { it > 0 } == true) {
      "jmhThreads must be a positive integer"
    }
    args("-t", threads)
  }
}

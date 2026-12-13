import org.gradle.api.tasks.JavaExec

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
}

tasks.register<JavaExec>("jmh") {
  group = "verification"
  description = "Runs the Flow Event Core JMH benchmarks."
  dependsOn(tasks.named("classes"))
  classpath = sourceSets.main.get().runtimeClasspath
  mainClass.set("org.openjdk.jmh.Main")
  args(
    "com.zerostudio.idea.flow.event.benchmark.*Benchmark",
    "-prof",
    "gc",
  )
  providers.gradleProperty("jmhThreads").orNull?.let { threads ->
    require(threads.toIntOrNull()?.let { it > 0 } == true) {
      "jmhThreads must be a positive integer"
    }
    args("-t", threads)
  }
}

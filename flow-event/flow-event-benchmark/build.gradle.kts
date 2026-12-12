import org.gradle.api.tasks.JavaExec

plugins {
  id("java-library")
}

java {
  toolchain {
    languageVersion.set(JavaLanguageVersion.of(17))
  }
}

dependencies {
  implementation(project(":flow-event:flow-event-core"))
  implementation(libs.org.openjdk.jmh.core)
  annotationProcessor(libs.org.openjdk.jmh.generator.annprocess)
}

tasks.register<JavaExec>("jmh") {
  group = "verification"
  description = "Runs the Flow Event Core JMH microbenchmarks."
  dependsOn(tasks.named("classes"))
  classpath = sourceSets.main.get().runtimeClasspath
  mainClass.set("org.openjdk.jmh.Main")
  args(
    "com.zerostudio.idea.flow.event.benchmark.SubscriptionRegistryBenchmark",
    "-prof",
    "gc",
  )
}

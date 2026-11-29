import com.android.SdkConstants
import com.zerostudio.idea.build.config.AGP_VERSION_MINIMUM
import com.zerostudio.idea.build.config.BuildConfig
import com.zerostudio.idea.build.config.CI
import com.zerostudio.idea.build.config.FDroidConfig
import com.zerostudio.idea.build.config.ProjectConfig
import com.zerostudio.idea.build.config.VersionUtils
import com.zerostudio.idea.build.config.downloadVersion
import com.zerostudio.idea.build.config.publishingVersion
import com.zerostudio.idea.build.config.replaceContents
import com.zerostudio.idea.build.config.simpleVersionName

// import org.jetbrains.kotlin.incremental.createDirectory

plugins {
  //noinspection JavaPluginLanguageLevel
  id("java-library")
  id("com.vanniktech.maven.publish.base")
}

description = "Information about the AndroidIDE build"

// 因为升级了kotlin，所以将 createDirectory() 替换为Java API mkdirs()
val buildInfoGenDir: Provider<Directory> =
    project.layout.buildDirectory.dir("generated/buildInfo").also { it.get().asFile.mkdirs() }

sourceSets { getByName("main").java.srcDir(buildInfoGenDir) }

// 将弃用的 tasks.create 替换为推荐的 tasks.register
tasks.register("generateBuildInfo") {
  val buildInfoPath = "com/zerostudio/idea/buildinfo/BuildInfo.java"
  val buildInfo = buildInfoGenDir.get().file(buildInfoPath)
  val buildInfoIn = project.file("src/main/java/${buildInfoPath}.in")

  doLast {
    buildInfoIn.replaceContents(
        dest = buildInfo.asFile,
        comment = "//",
        candidates =
            arrayOf(
                "PACKAGE_NAME" to BuildConfig.packageName,
                "MVN_GROUP_ID" to BuildConfig.packageName,
                "VERSION_NAME" to rootProject.version.toString(),
                "VERSION_NAME_SIMPLE" to rootProject.simpleVersionName,
                "VERSION_NAME_PUBLISHING" to rootProject.publishingVersion,
                "VERSION_NAME_DOWNLOAD" to rootProject.downloadVersion,
                "FDROID_BUILD" to FDroidConfig.isFDroidBuild.toString(),
                "FDROID_BUILD_VERSION_NAME" to (FDroidConfig.fDroidVersionName ?: "null"),
                "FDROID_BUILD_VERSION_CODE" to (FDroidConfig.fDroidVersionCode ?: -1).toString(),
                "CI_BUILD" to CI.isCiBuild.toString(),
                "CI_GIT_BRANCH" to if (CI.isGitRepo) CI.branchName else "NOT-A-GIT-REPO",
                "CI_COMMIT_HASH" to if (CI.isGitRepo) CI.commitHash else "NOT-A-GIT-REPO",
                "REPO_HOST" to ProjectConfig.REPO_HOST,
                "REPO_OWNER" to ProjectConfig.REPO_OWNER,
                "REPO_NAME" to ProjectConfig.REPO_NAME,
                "PROJECT_SITE" to ProjectConfig.PROJECT_SITE,
                "AGP_VERSION_MININUM" to AGP_VERSION_MINIMUM,
                "AGP_VERSION_LATEST" to libs.versions.agp.tooling.get(),
                "AGP_VERSION_GRADLE_LATEST" to SdkConstants.GRADLE_LATEST_VERSION,
                "SNAPSHOTS_REPOSITORY" to VersionUtils.SONATYPE_SNAPSHOTS_REPO,
                "PUBLIC_REPOSITORY" to VersionUtils.SONATYPE_PUBLIC_REPO,
            ),
    )
  }
}

tasks.withType<JavaCompile> { dependsOn("generateBuildInfo") }

tasks.withType<Jar> { dependsOn("generateBuildInfo") }

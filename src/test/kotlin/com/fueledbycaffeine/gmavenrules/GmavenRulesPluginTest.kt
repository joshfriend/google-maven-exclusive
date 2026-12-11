package com.fueledbycaffeine.gmavenrules

import com.fueledbycaffeine.gmavenrules.fixtures.PluginMarkerFixture
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarOutputStream
import java.util.zip.ZipEntry
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Cache
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class GmavenRulesPluginTest {
  @TempDir lateinit var temporaryDirectory: Path

  @Test
  fun indexedGroupIsExcludedFromCentralButCentralOnlyCoordinateResolves() {
    val projectDir = temporaryDirectory.resolve("project")
    val gradleUserHome = temporaryDirectory.resolve("gradle-home")
    val mavenRepository = temporaryDirectory.resolve("maven")
    Files.createDirectories(projectDir)
    writeGradleProperties(projectDir)
    cacheMasterIndex(gradleUserHome)
    publish(mavenRepository, "sample.google", "google-only", "1.0")
    publish(mavenRepository, "com.google.maps.android", "android-maps-utils", "1.0")
    publish(mavenRepository, "com.google.devtools.ksp", "symbol-processing-api", "1.5.30-1.0.0")

    Files.writeString(
      projectDir.resolve("settings.gradle"),
      """
      plugins {
          id 'com.fueledbycaffeine.google-maven-exclusive'
      }
      dependencyResolutionManagement {
          repositories {
              google()
              maven { url = '${mavenRepository.toUri()}' }
              maven { url = 'https://maven.google.com/' }
          }
      }
      rootProject.name = 'routing-test'
      """,
    )
    Files.writeString(
      projectDir.resolve("build.gradle"),
      """
      configurations.register('googleOnly')
      configurations.register('centralOnly')
      dependencies {
          add('googleOnly', 'sample.google:google-only:1.0')
          add('centralOnly', 'com.google.maps.android:android-maps-utils:1.0')
          add('centralOnly', 'com.google.devtools.ksp:symbol-processing-api:1.5.30-1.0.0')
      }
      tasks.register('resolveCentralOnly') {
          inputs.files(configurations.named('centralOnly'))
          doLast { println 'central-only dependency resolved' }
      }
      tasks.register('resolveGoogleOnly') {
          inputs.files(configurations.named('googleOnly'))
          doLast { println 'Google-only dependency resolved' }
      }
      """,
    )

    val centralOnly =
      runner(projectDir, gradleUserHome).withArguments("resolveCentralOnly", "--offline").build()
    assertEquals(TaskOutcome.SUCCESS, centralOnly.task(":resolveCentralOnly")?.outcome)

    val googleOnly =
      runner(projectDir, gradleUserHome)
        .withArguments("resolveGoogleOnly", "--offline")
        .buildAndFail()
    assertTrue(googleOnly.output.contains("sample.google:google-only:1.0"))
  }

  @Test
  fun projectRepositoriesExcludeIndexedGroupsBeforeAndAfterGoogle() {
    val projectDir = temporaryDirectory.resolve("project")
    val gradleUserHome = temporaryDirectory.resolve("gradle-home")
    val beforeGoogle = temporaryDirectory.resolve("maven-before-google")
    val afterGoogle = temporaryDirectory.resolve("maven-after-google")
    Files.createDirectories(projectDir)
    writeGradleProperties(projectDir)
    cacheMasterIndex(gradleUserHome)
    publish(beforeGoogle, "sample.google", "google-only", "1.0")
    publish(afterGoogle, "sample.google", "google-only", "1.0")
    publish(afterGoogle, "com.google.maps.android", "android-maps-utils", "1.0")

    Files.writeString(
      projectDir.resolve("settings.gradle"),
      """
      plugins {
          id 'com.fueledbycaffeine.google-maven-exclusive'
      }
      rootProject.name = 'project-repository-test'
      """,
    )
    Files.writeString(
      projectDir.resolve("build.gradle"),
      """
      repositories {
          maven { url = '${beforeGoogle.toUri()}' }
          google()
          maven { url = 'https://maven.google.com/' }
          maven { url = '${afterGoogle.toUri()}' }
      }
      configurations.register('googleOnly')
      configurations.register('centralOnly')
      dependencies {
          add('googleOnly', 'sample.google:google-only:1.0')
          add('centralOnly', 'com.google.maps.android:android-maps-utils:1.0')
      }
      tasks.register('resolveGoogleOnly') {
          inputs.files(configurations.named('googleOnly'))
          doLast { println 'Google-only dependency resolved' }
      }
      tasks.register('resolveMaps') {
          inputs.files(configurations.named('centralOnly'))
          doLast { println 'Central-only Maps dependency resolved' }
      }
      """,
    )

    runner(projectDir, gradleUserHome).withArguments("resolveMaps", "--offline").build()
    val cachedResult =
      runner(projectDir, gradleUserHome).withArguments("resolveMaps", "--offline", "--info").build()
    assertTrue(cachedResult.output.contains("Reusing configuration cache."))

    val result =
      runner(projectDir, gradleUserHome)
        .withArguments("resolveGoogleOnly", "--offline")
        .buildAndFail()
    assertTrue(result.output.contains("sample.google:google-only:1.0"))
  }

  @Test
  fun offlineBuildFailsClearlyWhenNoSnapshotExists() {
    val projectDir = temporaryDirectory.resolve("project")
    val gradleUserHome = temporaryDirectory.resolve("gradle-home")
    Files.createDirectories(projectDir)
    writeGradleProperties(projectDir)
    Files.writeString(
      projectDir.resolve("settings.gradle"),
      """
      plugins { id 'com.fueledbycaffeine.google-maven-exclusive' }
      dependencyResolutionManagement { repositories { google() } }
      rootProject.name = 'missing-snapshot-test'
      """,
    )

    val result =
      runner(projectDir, gradleUserHome).withArguments("help", "--offline").buildAndFail()
    assertTrue(result.output.contains("routing rules are not cached"))
  }

  @Test
  fun indexedPluginMarkerIsExclusiveInPluginManagement() {
    val projectDir = temporaryDirectory.resolve("project")
    val gradleUserHome = temporaryDirectory.resolve("gradle-home")
    val mavenRepository = temporaryDirectory.resolve("maven")
    Files.createDirectories(projectDir)
    writeGradleProperties(projectDir)
    cacheMasterIndex(gradleUserHome)
    publishPluginMarker(mavenRepository)

    Files.writeString(
      projectDir.resolve("settings.gradle"),
      """
      pluginManagement {
          repositories {
              google()
              maven { url = '${mavenRepository.toUri()}' }
          }
      }
      plugins { id 'com.fueledbycaffeine.google-maven-exclusive' }
      rootProject.name = 'plugin-marker-test'
      """,
    )
    Files.writeString(
      projectDir.resolve("build.gradle"),
      """plugins { id 'sample.google' version '1.0' }""",
    )

    val result =
      runner(projectDir, gradleUserHome).withArguments("help", "--offline").buildAndFail()
    assertTrue(result.output.contains("sample.google:sample.google.gradle.plugin:1.0"))
  }

  private fun runner(projectDir: Path, gradleUserHome: Path): GradleRunner =
    GradleRunner.create()
      .withProjectDir(projectDir.toFile())
      .withPluginClasspath()
      .withTestKitDir(gradleUserHome.toFile())

  private fun cacheMasterIndex(gradleUserHome: Path) {
    val certificate = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
    val serverTls = HandshakeCertificates.Builder().heldCertificate(certificate).build()
    val clientTls =
      HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
    val cacheDirectory = gradleUserHome.resolve("caches/gmaven-rules/http")
    MockWebServer().use { server ->
      Cache(cacheDirectory.toFile(), 1024 * 1024).use { cache ->
        server.useHttps(serverTls.sslSocketFactory())
        server.start(0)
        server.enqueue(
          MockResponse.Builder()
            .addHeader("Cache-Control", "public, max-age=0")
            .addHeader("Vary", "Accept-Encoding, Origin")
            .body(
              """
              <metadata>
                <sample.google/>
                <androidx.activity/>
                <com.google.devtools.ksp/>
              </metadata>
              """,
            )
            .build(),
        )
        val client =
          OkHttpClient.Builder()
            .sslSocketFactory(clientTls.sslSocketFactory(), clientTls.trustManager)
            .cache(cache)
            .build()
        val request =
          okhttp3.Request.Builder()
            .url(server.url("/master-index.xml"))
            .cacheUrlOverride(
              HttpUrl.Builder()
                .scheme("https")
                .host("dl.google.com")
                .addPathSegments("dl/android/maven2/master-index.xml")
                .build(),
            )
            .header("Accept-Encoding", "identity")
            .build()
        client.newCall(request).execute().use { response ->
          assertEquals(200, response.code)
          response.body.bytes()
        }
      }
    }
  }

  private fun writeGradleProperties(projectDir: Path) {
    Files.writeString(
      projectDir.resolve("gradle.properties"),
      """
      org.gradle.caching=true
      org.gradle.parallel=true
      org.gradle.configuration-cache=true
      org.gradle.configuration-cache.parallel=true
      org.gradle.isolated-projects=true
      """
        .trimIndent(),
    )
  }

  private fun publish(repository: Path, group: String, module: String, version: String) {
    val moduleDirectory =
      repository.resolve(group.replace('.', '/')).resolve(module).resolve(version)
    Files.createDirectories(moduleDirectory)
    Files.writeString(
      moduleDirectory.resolve("$module-$version.pom"),
      """
      <project xmlns="http://maven.apache.org/POM/4.0.0">
        <modelVersion>4.0.0</modelVersion>
        <groupId>$group</groupId>
        <artifactId>$module</artifactId>
        <version>$version</version>
      </project>
      """,
    )
    JarOutputStream(Files.newOutputStream(moduleDirectory.resolve("$module-$version.jar"))).use {
      jar ->
      jar.putNextEntry(ZipEntry("empty"))
      jar.closeEntry()
    }
  }

  private fun publishPluginMarker(repository: Path) {
    val group = "sample.google"
    val version = "1.0"
    val marker = "sample.google.gradle.plugin"
    val implementation = "sample-google-plugin"
    val markerDirectory =
      repository.resolve(group.replace('.', '/')).resolve(marker).resolve(version)
    Files.createDirectories(markerDirectory)
    Files.writeString(
      markerDirectory.resolve("$marker-$version.pom"),
      """
      <project xmlns="http://maven.apache.org/POM/4.0.0">
        <modelVersion>4.0.0</modelVersion>
        <groupId>$group</groupId>
        <artifactId>$marker</artifactId>
        <version>$version</version>
        <dependencies>
          <dependency>
            <groupId>$group</groupId>
            <artifactId>$implementation</artifactId>
            <version>$version</version>
          </dependency>
        </dependencies>
      </project>
      """,
    )

    publish(repository, group, implementation, version)
    val pluginJar =
      repository
        .resolve(group.replace('.', '/'))
        .resolve(implementation)
        .resolve(version)
        .resolve("$implementation-$version.jar")
    val classEntry = "${PluginMarkerFixture::class.java.name.replace('.', '/')}.class"
    val classBytes =
      checkNotNull(PluginMarkerFixture::class.java.getResourceAsStream("/$classEntry")) {
        "Could not read the marker plugin test class."
      }
    classBytes.use { input ->
      JarOutputStream(Files.newOutputStream(pluginJar)).use { jar ->
        jar.putNextEntry(ZipEntry(classEntry))
        input.copyTo(jar)
        jar.closeEntry()
        jar.putNextEntry(ZipEntry("META-INF/gradle-plugins/sample.google.properties"))
        jar.write(
          "implementation-class=${PluginMarkerFixture::class.java.name}"
            .toByteArray(StandardCharsets.UTF_8),
        )
        jar.closeEntry()
      }
    }
  }
}

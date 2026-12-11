package com.fueledbycaffeine.gmavenrules

import java.nio.file.Path
import java.util.concurrent.TimeUnit
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class GoogleMavenIndexTest {
  @TempDir lateinit var cacheDirectory: Path

  @Test
  fun revalidatesAgedResponseWithEtagAndUsesUpdatedFreshness() {
    MockWebServer().use { server ->
      server.start(0)
      val url = server.url("/master-index.xml").toString()
      server.enqueue(
        MockResponse.Builder()
          .addHeader("Cache-Control", "public, max-age=600")
          .addHeader("Age", "600")
          .addHeader("ETag", "\"index-v1\"")
          .addHeader("Vary", "Accept-Encoding, Origin")
          .body(INDEX)
          .build(),
      )
      assertEquals(GROUPS, load(url, offline = false))
      assertNotNull(server.takeRequest(1, TimeUnit.SECONDS))

      server.enqueue(
        MockResponse.Builder()
          .code(304)
          .addHeader("Cache-Control", "public, max-age=600")
          .addHeader("Age", "0")
          .build(),
      )
      assertEquals(GROUPS, load(url, offline = false))
      val conditionalRequest = server.takeRequest(1, TimeUnit.SECONDS)
      assertNotNull(conditionalRequest)
      assertEquals("\"index-v1\"", conditionalRequest!!.headers["If-None-Match"])

      assertEquals(GROUPS, load(url, offline = false))
      assertEquals(GROUPS, load(url, offline = true))
      assertEquals(2, server.requestCount)
    }
  }

  @Test
  fun failedRefreshUsesCachedIndexAndLastModifiedValidator() {
    MockWebServer().use { server ->
      server.start(0)
      val url = server.url("/master-index.xml").toString()
      val modified = "Wed, 02 Dec 2026 17:08:41 GMT"
      server.enqueue(
        MockResponse.Builder()
          .addHeader("Cache-Control", "max-age=0")
          .addHeader("Last-Modified", modified)
          .body(INDEX)
          .build(),
      )
      assertEquals(GROUPS, load(url, offline = false))
      assertNotNull(server.takeRequest(1, TimeUnit.SECONDS))

      server.enqueue(MockResponse.Builder().code(500).build())
      assertEquals(GROUPS, load(url, offline = false))
      val conditionalRequest = server.takeRequest(1, TimeUnit.SECONDS)
      assertNotNull(conditionalRequest)
      assertEquals(modified, conditionalRequest!!.headers["If-Modified-Since"])

      assertEquals(GROUPS, load(url, offline = true))
      assertEquals(2, server.requestCount)
    }
  }

  private fun load(url: String, offline: Boolean): Set<String> =
    GoogleMavenIndex.loadGroups(cacheDirectory, offline, url)

  private companion object {
    val INDEX =
      """
      <metadata>
        <sample.google/>
        <org.jetbrains.kotlin/>
        <com.google.devtools.ksp/>
        <org.multipaz/>
        <androidx.activity/>
      </metadata>
      """
    val GROUPS = setOf("androidx.activity", "sample.google")
  }
}

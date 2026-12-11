package com.fueledbycaffeine.gmavenrules

import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE
import java.util.concurrent.TimeUnit.SECONDS
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.gradle.api.logging.Logging

internal object GoogleMavenIndex {
  const val MASTER_INDEX = "https://dl.google.com/dl/android/maven2/master-index.xml"
  private const val CACHE_BYTES = 1024L * 1024
  private val logger = Logging.getLogger(GoogleMavenIndex::class.java)
  private val EXCLUDED_GROUPS =
    setOf("org.jetbrains.kotlin", "com.google.devtools.ksp", "org.multipaz")

  private val http =
    OkHttpClient.Builder()
      .callTimeout(30, SECONDS)
      .connectTimeout(10, SECONDS)
      .readTimeout(20, SECONDS)
      .build()

  @Throws(IOException::class)
  fun loadGroups(directory: Path, offline: Boolean, url: String = MASTER_INDEX): Set<String> {
    val cacheRoot = Files.createDirectories(directory).toRealPath()
    return withCacheLock(cacheRoot) {
      Cache(cacheRoot.resolve("http").toFile(), CACHE_BYTES).use { cache ->
        fetchGroups(http.newBuilder().cache(cache).build(), url, offline)
      }
    }
  }

  private fun <T> withCacheLock(cacheRoot: Path, action: () -> T): T {
    val lockFile = cacheRoot.resolve("http.lock")
    // The interned key is shared across classloaders, so callers in the same JVM wait here
    // instead of throwing on overlapping file locks. The file lock coordinates separate daemons.
    return synchronized("gmaven-rules: $lockFile".intern()) {
      FileChannel.open(lockFile, CREATE, WRITE).use { channel ->
        channel.lock().use { action() }
      }
    }
  }

  private fun fetchGroups(client: OkHttpClient, url: String, offline: Boolean): Set<String> {
    val request =
      Request.Builder()
        .url(url)
        // Keep existing cache entries that vary on Accept-Encoding usable.
        .header("Accept-Encoding", "identity")
        .header("User-Agent", "com.fueledbycaffeine.google-maven-exclusive")
        .build()
    val cacheOnly = request.newBuilder().cacheControl(CacheControl.FORCE_CACHE).build()
    if (offline) return readGroups(client, cacheOnly).toSet()

    return try {
      readGroups(client, request)
    } catch (exception: IOException) {
      val groups =
        try {
          readGroups(client, cacheOnly)
        } catch (cacheFailure: IOException) {
          exception.addSuppressed(cacheFailure)
          throw exception
        }
      logger.warn(
        "Could not refresh the Google Maven master index; using the cached index.",
        exception,
      )
      groups
    }
  }

  private fun readGroups(client: OkHttpClient, request: Request): Set<String> =
    client.newCall(request).execute().use { response ->
      if (response.code != 200) {
        throw IOException("Request to ${request.url} returned HTTP ${response.code}.")
      }
      response.body.byteStream().use(MasterIndexXml::readGroups) - EXCLUDED_GROUPS
    }
}

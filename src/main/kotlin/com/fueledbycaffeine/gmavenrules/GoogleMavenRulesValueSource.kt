package com.fueledbycaffeine.gmavenrules

import java.io.IOException
import org.gradle.api.Describable
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters

abstract class GoogleMavenRulesValueSource :
  ValueSource<Set<String>, GoogleMavenRulesValueSource.Parameters>, Describable {
  override fun getDisplayName(): String = "the Google Maven master index groups"

  interface Parameters : ValueSourceParameters {
    val cacheDirectory: DirectoryProperty

    val offline: Property<Boolean>
  }

  override fun obtain(): Set<String> {
    val offline = parameters.offline.get()
    return try {
      GoogleMavenIndex.loadGroups(parameters.cacheDirectory.get().asFile.toPath(), offline)
    } catch (exception: IOException) {
      val message =
        if (offline) {
          "Google Maven routing rules are not cached and cannot be downloaded in offline mode."
        } else {
          "Could not load the Google Maven master index and no usable cached index is available."
        }
      throw GradleException(message, exception)
    }
  }
}

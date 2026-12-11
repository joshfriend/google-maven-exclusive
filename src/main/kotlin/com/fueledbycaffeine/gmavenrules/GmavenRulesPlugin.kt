package com.fueledbycaffeine.gmavenrules

import java.io.File
import org.gradle.api.Plugin
import org.gradle.api.artifacts.dsl.RepositoryHandler
import org.gradle.api.artifacts.repositories.ArtifactRepository
import org.gradle.api.artifacts.repositories.MavenArtifactRepository
import org.gradle.api.initialization.Settings
import org.gradle.api.provider.Provider
import org.gradle.api.provider.ProviderFactory

class GmavenRulesPlugin : Plugin<Settings> {
  override fun apply(settings: Settings) =
    with(settings) {
      val cacheDirectory = File(gradle.gradleUserHomeDir, "caches/gmaven-rules")
      val offline = gradle.startParameter.isOffline
      val groups = groupsProvider(providers, cacheDirectory, offline)

      gradle.settingsEvaluated {
        installExclusiveContent(pluginManagement.repositories, groups)
        installExclusiveContent(dependencyResolutionManagement.repositories, groups)
      }

      gradle.lifecycle.beforeProject { project ->
        val projectGroups = groupsProvider(project.providers, cacheDirectory, offline)
        watchProjectRepositories(project.repositories, projectGroups)
        watchProjectRepositories(project.buildscript.repositories, projectGroups)
      }
    }

  private fun groupsProvider(
    providers: ProviderFactory,
    cacheDirectory: File,
    offline: Boolean,
  ): Provider<Set<String>> =
    providers.of(GoogleMavenRulesValueSource::class.java) { spec ->
      spec.parameters.cacheDirectory.set(cacheDirectory)
      spec.parameters.offline.set(offline)
    }

  private fun installExclusiveContent(
    repositories: RepositoryHandler,
    groupsProvider: Provider<Set<String>>,
  ) {
    val googleRepositories = repositories.filter(::isGoogleMaven)
    if (googleRepositories.isEmpty()) return

    val groups = groupsProvider.get()
    repositories.exclusiveContent { exclusive ->
      exclusive.forRepositories(*googleRepositories.toTypedArray())
      exclusive.filter { content -> groups.forEach(content::includeGroup) }
    }
  }

  private fun watchProjectRepositories(
    repositories: RepositoryHandler,
    groupsProvider: Provider<Set<String>>,
  ) {
    // Project repositories can be added just before resolution. A Gradle exclusiveContent
    // declaration fixes its target set, so apply equivalent filters as repositories arrive.
    val pending = mutableListOf<ArtifactRepository>()
    var groups: Set<String>? = null
    repositories.configureEach { repository ->
      if (isGoogleMaven(repository)) {
        val activeGroups = groups ?: groupsProvider.get().also { groups = it }
        repository.content { content -> activeGroups.forEach(content::includeGroup) }
        pending.forEach { excludeFrom(it, activeGroups) }
        pending.clear()
      } else {
        val activeGroups = groups
        if (activeGroups == null) pending.add(repository) else excludeFrom(repository, activeGroups)
      }
    }
  }

  private fun excludeFrom(repository: ArtifactRepository, groups: Set<String>) {
    repository.content { content -> groups.forEach(content::excludeGroup) }
  }

  private fun isGoogleMaven(repository: ArtifactRepository): Boolean {
    val maven = repository as? MavenArtifactRepository ?: return false
    return maven.url.toString().removeSuffix("/") in GOOGLE_MAVEN_URLS
  }

  private companion object {
    val GOOGLE_MAVEN_URLS =
      setOf("https://dl.google.com/dl/android/maven2", "https://maven.google.com")
  }
}

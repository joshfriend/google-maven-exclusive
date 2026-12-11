# Google Maven Exclusive Routing

This Gradle settings plugin routes Google Maven artifacts by filtering
repositories. It requires Gradle 8.8 or newer.

```kotlin
plugins {
    id("com.fueledbycaffeine.google-maven-exclusive") version "0.1.0"
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}
```

## How routing works

The plugin reads exact group names from Google's
[master index](https://developer.android.com/build/remote-repositories#gmaven-access).
It excludes
`org.jetbrains.kotlin`, `com.google.devtools.ksp`, and `org.multipaz`, which now
publish to Maven Central. Older versions available only from Google Maven are
not supported.

After settings evaluation, the plugin uses Gradle's
[`exclusiveContent`](https://docs.gradle.org/current/javadoc/org/gradle/api/artifacts/dsl/RepositoryHandler.html#exclusiveContent(org.gradle.api.Action))
to reserve the remaining groups for Google Maven in `pluginManagement` and
`dependencyResolutionManagement`. Projects can add repositories later, so
the plugin uses per-repository
[`content`](https://docs.gradle.org/current/javadoc/org/gradle/api/artifacts/repositories/ArtifactRepository.html#content(org.gradle.api.Action))
filters there instead: include the routed groups on Google Maven and exclude
them from other repositories. Lists without Google Maven are left unchanged.

Unlike putting `google()` first, exclusive routing skips other repositories
for routed groups even if `mavenCentral()` is listed first. It also skips
Google Maven for groups outside the rules. This avoids unnecessary lookups
and prevents another repository from supplying a routed artifact. If that
artifact is missing from Google Maven, Gradle fails rather than falling back.

## What gets filtered

Apply the plugin in `settings.gradle(.kts)`. It cannot affect resolution that
precedes its application, including its own resolution, other settings
`plugins {}` requests, and the settings script's `buildscript` classpath.
Apply it separately to included builds and `buildSrc`.

| Repository handler | Used to resolve | Filtered by this plugin? |
| --- | --- | --- |
| `pluginManagement.repositories` | Settings `plugins {}` | No; resolved before this plugin runs |
| Settings `buildscript.repositories` | Settings `buildscript` classpath | No; resolved before this plugin runs |
| `pluginManagement.repositories` | Plugins in project `plugins {}` blocks | Yes |
| `dependencyResolutionManagement.repositories` | Project dependencies | Yes |
| Project `repositories` | Project dependencies | Yes |
| Project `buildscript.repositories` | Project buildscript classpaths | Yes* |

*When `pluginManagement` uses exclusive content, Gradle
[rejects project `buildscript.repositories`](https://docs.gradle.org/current/userguide/filtering_repository_content.html#sec:declaring-content-repositories)
in scripts that also request plugins. Declare those repositories in
`pluginManagement.repositories` instead.

package com.fueledbycaffeine.gmavenrules.fixtures

import org.gradle.api.Plugin
import org.gradle.api.Project

class PluginMarkerFixture : Plugin<Project> {
  override fun apply(project: Project) {
    project.tasks.register("testMarkerPluginApplied")
  }
}

plugins {
  id("voice.library")
  id("voice.compose")
  alias(libs.plugins.metro)
}

dependencies {
  implementation(projects.core.common)
  implementation(projects.core.strings)
  implementation(projects.core.ui)
  implementation(projects.navigation)
  implementation(projects.core.data.api)
  implementation(projects.core.playback)
  implementation(projects.core.transcript)
  implementation(projects.core.logging.api)
  implementation(libs.androidxCore)
  implementation(libs.lifecycle.compose)
}

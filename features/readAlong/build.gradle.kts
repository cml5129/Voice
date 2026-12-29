plugins {
  id("voice.feature")
}

dependencies {
  implementation(projects.core.data.api)
  implementation(projects.core.playback.api)
  implementation(projects.core.transcript)
  implementation(projects.core.logging.api)
  implementation(libs.lifecycle.compose)
  implementation(libs.datastore)
}

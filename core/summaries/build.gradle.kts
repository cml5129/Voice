plugins {
  id("voice.library")
}

dependencies {
  implementation(projects.core.data.api)
  implementation(projects.core.datastore)
  implementation(projects.core.logging.api)
  implementation(projects.core.server)
  implementation(projects.core.sleeptimer.api)
  implementation(projects.core.transcript)

  implementation(libs.anthropic)
  implementation(libs.datastore)
  implementation(libs.okhttp)

  testImplementation(libs.okhttp.mockwebserver)
}

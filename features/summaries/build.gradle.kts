plugins {
  id("voice.feature")
}

dependencies {
  implementation(projects.core.data.api)
  implementation(projects.core.datastore)
  implementation(projects.core.summaries)
  implementation(projects.core.transcript)
}

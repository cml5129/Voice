plugins {
  id("voice.library")
}

dependencies {
  implementation(projects.core.datastore)

  implementation(libs.datastore)
}

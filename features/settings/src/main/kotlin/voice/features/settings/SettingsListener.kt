package voice.features.settings

import java.time.LocalTime
import kotlin.time.Duration
import voice.core.ui.ThemeColorScheme
import voice.core.ui.ThemeMode

interface SettingsListener {
  fun close()

  fun setThemeMode(themeMode: ThemeMode)

  fun setThemeColorScheme(themeColorScheme: ThemeColorScheme)

  fun togglePureBlack()

  fun toggleCoverColors()

  fun setUseGrid(useGrid: Boolean)

  fun seekAmountChanged(amount: Duration)

  fun seekAmountStepped(step: Duration)

  fun autoRewindAmountChanged(amount: Duration)

  fun autoRewindAmountStepped(step: Duration)

  fun toggleLockScreenSlider()

  fun toggleVolumeSkip()

  fun getSupport()

  fun suggestIdea()

  fun openBugReport()

  fun openFaq()

  fun openSupportVoice()

  fun setAutoSleepTimer(checked: Boolean)

  fun setAutoSleepTimerStart(time: LocalTime)

  fun setAutoSleepTimerEnd(time: LocalTime)

  fun setListeningCheck(checked: Boolean)

  fun setMorningCheck(checked: Boolean)

  fun setRestartSleepTimerWhenAwake(checked: Boolean)

  fun toggleAnalytics()

  fun openFolderPicker()

  fun openAudiobookshelf()

  fun setHistoryUploadEnabled(enabled: Boolean)

  fun setHistoryUpload(
    serverUrl: String,
    key: String,
  )

  fun checkTranscripts()

  fun onAppVersionClick()

  fun openDeveloperMenu()

  companion object {
    fun noop() =
      object : SettingsListener {
        override fun close() {}

        override fun setThemeMode(themeMode: ThemeMode) {}

        override fun setThemeColorScheme(themeColorScheme: ThemeColorScheme) {}

        override fun togglePureBlack() {}

        override fun toggleCoverColors() {}

        override fun setUseGrid(useGrid: Boolean) {}

        override fun seekAmountChanged(amount: Duration) {}

        override fun seekAmountStepped(step: Duration) {}

        override fun autoRewindAmountChanged(amount: Duration) {}

        override fun autoRewindAmountStepped(step: Duration) {}

        override fun toggleLockScreenSlider() {}

        override fun toggleVolumeSkip() {}

        override fun getSupport() {}

        override fun suggestIdea() {}

        override fun openBugReport() {}

        override fun openFaq() {}

        override fun openSupportVoice() {}

        override fun setAutoSleepTimer(checked: Boolean) {}

        override fun setAutoSleepTimerStart(time: LocalTime) {}

        override fun setAutoSleepTimerEnd(time: LocalTime) {}

        override fun setListeningCheck(checked: Boolean) {}

        override fun setMorningCheck(checked: Boolean) {}

        override fun setRestartSleepTimerWhenAwake(checked: Boolean) {}

        override fun toggleAnalytics() {}

        override fun openFolderPicker() {}

        override fun openAudiobookshelf() {}

        override fun setHistoryUploadEnabled(enabled: Boolean) {}

        override fun setHistoryUpload(
          serverUrl: String,
          key: String,
        ) {}

        override fun checkTranscripts() {}

        override fun onAppVersionClick() {}

        override fun openDeveloperMenu() {}
      }
  }
}

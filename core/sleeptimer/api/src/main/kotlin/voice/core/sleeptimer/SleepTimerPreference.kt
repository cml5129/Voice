package voice.core.sleeptimer

import java.time.LocalTime
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlinx.serialization.Serializable
import voice.core.common.serialization.LocalTimeSerializer

@Serializable
data class SleepTimerPreference(
  val duration: Duration,
  val autoSleepTimerEnabled: Boolean,
  @Serializable(with = LocalTimeSerializer::class) val autoSleepStartTime: LocalTime,
  @Serializable(with = LocalTimeSerializer::class) val autoSleepEndTime: LocalTime,
  /**
   * The minutes the listener chose last in the timer sheet, which the automatic sleep timer starts
   * with.
   */
  val autoSleepDuration: Duration? = null,
  val listeningCheckEnabled: Boolean = false,
  /**
   * After a missed listening check, asks in the morning whether the book went back to the right
   * place.
   */
  val morningCheckEnabled: Boolean = false,
  /**
   * Restarts a running countdown when the listener shows they are awake: changing the volume,
   * skipping, or resuming after a pause.
   */
  val restartWhenAwake: Boolean = true,
  /**
   * Which default [duration] the stored one was last brought up to. Version 1 moved the default
   * from 20 to 30 minutes, version 2 from 30 to 21, see `SleepTimerDefaultDurationMigration`.
   */
  val defaultDurationVersion: Int = 0,
) {

  companion object {
    val DEFAULT_DURATION: Duration = 21.minutes
    const val CURRENT_DEFAULT_DURATION_VERSION: Int = 2

    val Default: SleepTimerPreference =
      SleepTimerPreference(
        autoSleepTimerEnabled = false,
        autoSleepStartTime = LocalTime.of(22, 0),
        autoSleepEndTime = LocalTime.of(6, 0),
        duration = DEFAULT_DURATION,
        defaultDurationVersion = CURRENT_DEFAULT_DURATION_VERSION,
      )
  }
}

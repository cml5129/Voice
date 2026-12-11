package voice.features.playbackScreen

import java.time.Instant
import kotlin.time.Duration

data class SleepTimerViewState(
  val customSleepTime: Duration,
  /** Null while the automatic sleep timer is off, as then there's no sleep mode to switch. */
  val sleepMode: SleepModeViewState? = null,
)

/** @param until when it goes back to following the sleep hours, null while it follows them */
data class SleepModeViewState(
  val on: Boolean,
  val until: Instant?,
)

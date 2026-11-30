package voice.core.sleeptimer

import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import kotlin.math.max
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import voice.core.common.DispatcherProvider
import voice.core.common.MainScope
import voice.core.data.ListeningEvent
import voice.core.logging.api.Logger
import voice.core.playback.PlayerController
import voice.core.playback.playstate.PlayStateManager
import voice.core.playback.playstate.PlayStateManager.PlayState.Playing

@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class SleepTimerImpl
internal constructor(
  private val playStateManager: PlayStateManager,
  private val shakeDetector: ShakeDetector,
  private val sleepTimerPreferenceStore: SleepTimerPreferenceStore,
  private val playerController: PlayerController,
  private val fadeOutStore: FadeOutStore,
  dispatcherProvider: DispatcherProvider,
  private val tracker: SleepTimerTracker,
  private val rewindRecorder: SleepTimerRewindRecorder,
  private val volumeChanges: VolumeChanges,
) : SleepTimer {

  private val scope = MainScope(dispatcherProvider)
  override val state: StateFlow<SleepTimerState>
    field = MutableStateFlow<SleepTimerState>(SleepTimerState.Disabled)

  private var job: Job? = null

  /** Set by [onListenerAwake], picked up by the running countdown with its next tick. */
  private var awake = false

  override fun enable(mode: SleepTimerMode) {
    tracker.enabled(mode)
    disable() // cancel any active job first
    playerController.record(
      ListeningEvent.Type.SleepTimerStarted,
      if (mode == SleepTimerMode.TimedWithDefault) ListeningEvent.Source.SleepTimer
      else ListeningEvent.Source.App,
    )

    job = scope.launch {
      when (mode) {
        is SleepTimerMode.TimedWithDuration -> startCountdown(mode.duration)
        SleepTimerMode.TimedWithDefault -> {
          // the default duration is only used when the sleep timer turns on by itself
          val preference = sleepTimerPreferenceStore.data.first()
          startCountdown(preference.autoSleepDuration ?: preference.duration)
        }
        SleepTimerMode.EndOfChapter -> {
          state.value = SleepTimerState.Enabled.WithEndOfChapter
          disableWhenPausedForGood()
        }
      }
    }
  }

  override fun disable() {
    tracker.disabled()
    job?.cancel()
    job = null
    awake = false
    state.value = SleepTimerState.Disabled
    playerController.setVolume(1F)
  }

  override fun onListenerAwake() {
    if (state.value is SleepTimerState.Enabled.WithDuration) {
      awake = true
    }
  }

  private tailrec suspend fun startCountdown(duration: Duration) {
    Logger.d("startCountdown(duration=$duration)")
    state.value = SleepTimerState.Enabled.WithDuration(duration)
    playerController.setVolume(1F)
    awake = false
    rewindRecorder.onCountdownStarted()

    val fadeOutDuration = fadeOutStore.data.first()
    val end = coroutineScope {
      // Only listen from the fade-out on, so turning over in bed while falling asleep doesn't
      // restart the timer
      val shake = async(start = CoroutineStart.LAZY) { shakeDetector.detect() }
      val end =
        countDown(duration, fadeOutDuration, shake)
          ?: run {
            playerController.setVolume(1F)
            state.value = SleepTimerState.Disabled
            playerController.record(
              ListeningEvent.Type.SleepTimerEnded,
              ListeningEvent.Source.SleepTimer,
            )
            playerController.pauseWithRewind(fadeOutDuration)
            rewindRecorder.onCountdownFinished(timerDuration = duration)
            awaitRestart(shake)?.let { CountdownEnd.Restart(it) }
          }
      shake.cancel()
      end
    }

    val restart =
      when (end) {
        null -> false
        CountdownEnd.PausedForGood -> {
          // Left paused for so long that the listener is done. Still running, the timer would cut
          // off whatever they play next, maybe the next morning.
          Logger.i("Paused for $STALE_PAUSE_TIMEOUT, turning the sleep timer off")
          disable()
          false
        }
        CountdownEnd.Awake -> {
          Logger.i("Listener is awake, restarting the sleep timer")
          true
        }
        is CountdownEnd.Restart -> {
          onRestart(end.trigger)
          true
        }
      }
    if (restart) startCountdown(duration)
  }

  private fun onRestart(trigger: RestartTrigger) {
    Logger.i("Restarting the sleep timer, trigger=$trigger")
    tracker.restarted(trigger)
    when (trigger) {
      RestartTrigger.ShakeWhileFading -> {
        playerController.record(
          ListeningEvent.Type.SleepTimerExtended,
          ListeningEvent.Source.SleepTimer,
        )
      }
      RestartTrigger.ShakeAfterPause,
      RestartTrigger.VolumeAfterPause -> {
        playerController.record(
          ListeningEvent.Type.SleepTimerExtended,
          ListeningEvent.Source.SleepTimer,
        )
        playerController.play(source = null)
      }
      RestartTrigger.Play -> {
        playerController.record(
          ListeningEvent.Type.SleepTimerStarted,
          ListeningEvent.Source.SleepTimer,
        )
      }
    }
  }

  /** @return null when the countdown ran out */
  private suspend fun countDown(
    duration: Duration,
    fadeOutDuration: Duration,
    shake: Deferred<Unit>,
  ): CountdownEnd? {
    var left = duration
    var interval = 500.milliseconds
    while (left > Duration.ZERO) {
      if (playStateManager.playState !is Playing) {
        if (!suspendUntilPlaying()) return CountdownEnd.PausedForGood
        // pressing play again is as clear a sign of being awake as it gets
        awake = true
      }
      if (awake) {
        awake = false
        if (sleepTimerPreferenceStore.data.first().restartWhenAwake && left < duration) {
          return CountdownEnd.Awake
        }
      }
      if (left < fadeOutDuration) {
        shake.start()
        interval = 200.milliseconds
        updateVolume(left, fadeOutDuration)
      }
      delay(interval)
      if (shake.isCompleted) return CountdownEnd.Restart(RestartTrigger.ShakeWhileFading)
      left = max((left - interval).inWholeMilliseconds, 0).milliseconds
      state.value = SleepTimerState.Enabled.WithDuration(left)
    }
    return null
  }

  /**
   * The fade out makes it quiet, so turning the volume up right after it stopped, like with a sleep
   * mask's button, keeps listening as well as a shake does. So does pressing play.
   */
  private suspend fun awaitRestart(shake: Deferred<Unit>): RestartTrigger? {
    return withTimeoutOrNull(SHAKE_TO_RESET_TIME) {
      merge(
          flow {
            shake.await()
            emit(RestartTrigger.ShakeAfterPause)
          },
          volumeChanges.changes.map { RestartTrigger.VolumeAfterPause },
          // pauseWithRewind takes effect asynchronously, so the player can still be playing at this
          // point
          playStateManager.playStateFlow
            .dropWhile { it is Playing }
            .filter { it is Playing }
            .map { RestartTrigger.Play },
        )
        .first()
    }
  }

  private fun updateVolume(
    left: Duration,
    fadeOutDuration: Duration,
  ) {
    val percentage = (left / fadeOutDuration).toFloat().coerceIn(0f, 1f)
    val volume = 1 - FastOutSlowInInterpolator().getInterpolation(1 - percentage)
    playerController.setVolume(volume)
  }

  /**
   * An end of chapter timer has no countdown that runs out, so without this it would stay on when
   * the listener stops before the chapter ends, and stop the next listening session after a
   * chapter.
   */
  private suspend fun disableWhenPausedForGood() {
    while (true) {
      playStateManager.playStateFlow.first { it !is Playing }
      if (!suspendUntilPlaying()) {
        Logger.i("Paused for $STALE_PAUSE_TIMEOUT, turning the end of chapter sleep timer off")
        disable()
        return
      }
    }
  }

  /** @return false if playback didn't continue within [STALE_PAUSE_TIMEOUT] */
  private suspend fun suspendUntilPlaying(): Boolean {
    if (playStateManager.playState is Playing) return true
    return withTimeoutOrNull(STALE_PAUSE_TIMEOUT) {
      playStateManager.playStateFlow.first { it is Playing }
    } != null
  }

  private sealed interface CountdownEnd {
    data object PausedForGood : CountdownEnd

    data object Awake : CountdownEnd

    data class Restart(val trigger: RestartTrigger) : CountdownEnd
  }

  internal companion object {
    val SHAKE_TO_RESET_TIME = 30.seconds

    /** Long enough that the doorbell or a phone call doesn't turn the timer off. */
    val STALE_PAUSE_TIMEOUT = 30.minutes
  }
}

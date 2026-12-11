package voice.core.playback

import androidx.datastore.core.DataStore
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import java.util.concurrent.CopyOnWriteArraySet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import voice.core.datastore.VoiceDataStoreFactory

/**
 * A second playback speed, used only while the read-along screen is on screen (also in its floating
 * mini window).
 *
 * Reading along is easier a little faster than listening, so the listener can keep, say, 1.1× for
 * listening and 1.3× for reading. While [active], the player plays at [speed] and speed changes go
 * there, so the book's own speed stays the listening one. Once the read-along screen is left or the
 * phone's screen turns off, the book's speed is back.
 *
 * Whether it is active is not saved: if the app is killed, playback starts again at the book's own
 * speed.
 */
@SingleIn(AppScope::class)
class ReadAlongSpeed(
  private val store: DataStore<Float?>,
  private val scope: CoroutineScope,
) {

  @Inject
  constructor(
    factory: VoiceDataStoreFactory,
  ) : this(
    factory.create(
      serializer = Float.serializer().nullable,
      defaultValue = null,
      fileName = "readAlongPlaybackSpeed",
    ),
    CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
  )

  // a counter, as the screen going and the screen coming can overlap during a transition
  private val visibleScreens = MutableStateFlow(0)
  private val _active = MutableStateFlow(false)

  /** Whether a read-along screen is visible now. */
  val active: StateFlow<Boolean> = _active.asStateFlow()

  /**
   * The read-along speed, or null if the listener never picked one (or it is not read yet), which
   * then plays at the book's own speed.
   */
  val speed: StateFlow<Float?> = store.data.stateIn(scope, SharingStarted.Eagerly, null)

  /** The speed to play at instead of the book's own one now, if any. */
  val speedOverride: Float?
    get() = speed.value.takeIf { active.value }

  private val overrideListeners = CopyOnWriteArraySet<(Float?) -> Unit>()

  init {
    scope.launch {
      combine(active, speed) { active, speed -> speed.takeIf { active } }
        .distinctUntilChanged()
        .collect { speedOverride -> overrideListeners.forEach { it(speedOverride) } }
    }
  }

  /**
   * Tells [listener], on the main thread, each time [speedOverride] changes: the speed to play at
   * now, or null for the book's own one.
   */
  fun addOverrideListener(listener: (Float?) -> Unit) {
    overrideListeners += listener
  }

  fun removeOverrideListener(listener: (Float?) -> Unit) {
    overrideListeners -= listener
  }

  fun onScreenVisible() {
    visibleScreens.update { it + 1 }
    _active.value = visibleScreens.value > 0
  }

  fun onScreenHidden() {
    visibleScreens.update { (it - 1).coerceAtLeast(0) }
    _active.value = visibleScreens.value > 0
  }

  fun set(speed: Float) {
    scope.launch {
      store.updateData { speed }
    }
  }
}

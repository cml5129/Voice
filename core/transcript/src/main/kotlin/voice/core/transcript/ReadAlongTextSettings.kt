package voice.core.transcript

import androidx.datastore.core.DataStore
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.serialization.Serializable
import voice.core.datastore.VoiceDataStoreFactory

@Serializable
public data class ReadAlongTextSettings(
  /** Null shows one sentence per block. */
  val wordsPerBlock: Int? = null,
  val highlightWords: Boolean = false,
  /** Multiplies the size of the read-along text. */
  val textScale: Float = 1F,
  /** Turns the read-along screen sideways, even with auto-rotate off. */
  val landscape: Boolean = false,
)

@SingleIn(AppScope::class)
public class ReadAlongTextStore(store: DataStore<ReadAlongTextSettings>) :
  DataStore<ReadAlongTextSettings> by store {

  @Inject
  public constructor(
    factory: VoiceDataStoreFactory,
  ) : this(
    factory.create(
      serializer = ReadAlongTextSettings.serializer(),
      fileName = "readAlongText",
      defaultValue = ReadAlongTextSettings(),
    ),
  )
}

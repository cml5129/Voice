package voice.features.readAlong

import androidx.compose.runtime.Immutable
import voice.core.data.ChapterId
import voice.core.transcript.ReadAlongBlock
import voice.core.transcript.ReadAlongTextSettings

@Immutable
internal data class ReadAlongViewState(
  val bookName: String,
  val cover: String?,
  /** The chapter playing now, null for a book without chapter names. */
  val chapterName: String?,
  /** The audio file playing now, whose transcript is shown. */
  val chapterId: ChapterId,
  /** Null while the transcript is read, empty when the file has none. */
  val cues: List<ReadAlongBlock>?,
  /** The line being read, -1 before the first one. */
  val currentIndex: Int,
  /** The word being said in the current line, -1 when words are not lit. */
  val currentWordIndex: Int,
  val textSettings: ReadAlongTextSettings,
  /** Whether this audio file's transcript has the transcriber's word times. */
  val hasWordTimes: Boolean,
  /** The speed while reading along, kept apart from the book's own listening speed. */
  val speed: Float,
  val playing: Boolean,
)

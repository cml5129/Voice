package voice.core.transcript

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class TranscriptCue(
  @SerialName("timestamp_start") val timestampStartMs: Long,
  @SerialName("timestamp_end") val timestampEndMs: Long,
  val text: String,
  /**
   * When each word of [text] is spoken, if the transcriber recorded it. Transcripts made before the
   * server recorded word times have none.
   */
  val words: List<TranscriptWord>? = null,
)

/** One spoken word and when it is said. Short keys, as a book has hundreds of thousands. */
@Serializable
data class TranscriptWord(
  @SerialName("s") val startMs: Long,
  @SerialName("e") val endMs: Long,
  @SerialName("w") val text: String,
)

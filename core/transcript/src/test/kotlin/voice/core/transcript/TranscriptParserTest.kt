package voice.core.transcript

import kotlin.test.Test
import kotlin.test.assertEquals

class TranscriptParserTest {

  @Test
  fun `parses cues from whisper-style json`() {
    val cues =
      TranscriptParser.parse(
        """
        [
          { "timestamp_start": 0, "timestamp_end": 3240, "text": "\"This is Audible.\"" },
          { "timestamp_start": 3240, "timestamp_end": 12600, "text": "Sound Booth Theater presents" }
        ]
        """
          .trimIndent(),
      )

    assertEquals(
      expected =
        listOf(
          TranscriptCue(timestampStartMs = 0, timestampEndMs = 3240, text = "\"This is Audible.\""),
          TranscriptCue(
            timestampStartMs = 3240,
            timestampEndMs = 12600,
            text = "Sound Booth Theater presents",
          ),
        ),
      actual = cues,
    )
  }

  @Test
  fun `parses empty transcript`() {
    assertEquals(expected = emptyList(), actual = TranscriptParser.parse("[]"))
  }

  @Test
  fun `parses the same cues from a stream`() {
    val json =
      """[{"timestamp_start":0,"timestamp_end":10,"text":"a","extra":1},{"timestamp_start":10,"timestamp_end":20,"text":"b"}]"""

    assertEquals(
      expected = TranscriptParser.parse(json),
      actual = TranscriptParser.parse(json.byteInputStream()),
    )
  }

  @Test
  fun `reads the word times the server writes`() {
    val json =
      """[{"timestamp_start":0,"timestamp_end":900,"text":"Hello there.","words":[{"s":0,"e":400,"w":" Hello"},{"s":450,"e":900,"w":" there."}]}]"""

    assertEquals(
      expected =
        listOf(
          TranscriptCue(
            0,
            900,
            "Hello there.",
            listOf(TranscriptWord(0, 400, " Hello"), TranscriptWord(450, 900, " there.")),
          ),
        ),
      actual = TranscriptParser.parse(json),
    )
  }
}

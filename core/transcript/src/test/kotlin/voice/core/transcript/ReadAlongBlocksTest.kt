package voice.core.transcript

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReadAlongBlocksTest {

  private fun cue(
    startMs: Long,
    endMs: Long,
    text: String,
  ) = TranscriptCue(startMs, endMs, text)

  @Test
  fun `a sentence split over segments becomes one block`() {
    val blocks =
      listOf(
          cue(0, 2_000, "It was already midday when they drew near the southern end of the path,"),
          cue(2_000, 4_000, "and saw before them a grey-green bank."),
        )
        .readAlongBlocks()
    assertEquals(
      listOf(
        cue(
          0,
          4_000,
          "It was already midday when they drew near the southern end of the path, and saw before them a grey-green bank.",
        ),
      ),
      blocks,
    )
  }

  @Test
  fun `a segment holding two sentence halves is cut where the sentence ends`() {
    val first =
      "Concealment was no longer possible, and they could only hope that no enemy or spy was observing"
    val second =
      "them. Nothing was to be seen moving on the hill. If Gandalf was anywhere about, there was no sign of"
    val blocks =
      listOf(
          cue(0, 1_000, first),
          cue(1_000, 2_000, second),
          cue(2_000, 3_000, "him."),
        )
        .readAlongBlocks()
    assertEquals(
      listOf(
        "$first them.",
        "Nothing was to be seen moving on the hill.",
        "If Gandalf was anywhere about, there was no sign of him.",
      ),
      blocks.map { it.text },
    )
    // times follow the text: each cut sits as far into the segment as it does into the text
    val firstCut = 1_000 + 1_000L * second.indexOf("Nothing") / second.length
    val secondCut = 1_000 + 1_000L * second.indexOf("If") / second.length
    assertEquals(listOf(0L, firstCut, secondCut), blocks.map { it.timestampStartMs })
    assertEquals(listOf(firstCut, secondCut, 3_000L), blocks.map { it.timestampEndMs })
  }

  @Test
  fun `stray quote marks repeated on every segment are dropped`() {
    val blocks =
      listOf(
          cue(0, 1_000, "'\"It was already midday,"),
          cue(1_000, 2_000, "'\"and saw before them the hill."),
          cue(2_000, 3_000, "'''They decided to make for the top at once."),
        )
        .readAlongBlocks()
    assertEquals(
      listOf(
        "It was already midday, and saw before them the hill.",
        "They decided to make for the top at once.",
      ),
      blocks.map { it.text },
    )
  }

  @Test
  fun `a real opening quote is kept`() {
    val blocks = listOf(cue(0, 1_000, "\"Where is Gandalf?\" said Frodo.")).readAlongBlocks()
    assertEquals(listOf("\"Where is Gandalf?\" said Frodo."), blocks.map { it.text })
  }

  @Test
  fun `dialogue carries on after a question mark when the next segment starts lower case`() {
    val blocks =
      listOf(
          cue(0, 1_000, "\"Where is Gandalf?\""),
          cue(1_000, 2_000, "said Frodo. \"I do not know.\""),
        )
        .readAlongBlocks()
    assertEquals(
      listOf("\"Where is Gandalf?\" said Frodo.", "\"I do not know.\""),
      blocks.map { it.text },
    )
  }

  @Test
  fun `abbreviations and initials do not end a sentence`() {
    val blocks =
      listOf(cue(0, 1_000, "Mr. Baggins read J. R. R. Tolkien. Then he slept.")).readAlongBlocks()
    assertEquals(
      listOf("Mr. Baggins read J. R. R. Tolkien.", "Then he slept."),
      blocks.map { it.text },
    )
  }

  @Test
  fun `an ellipsis before lower case carries on`() {
    val blocks = listOf(cue(0, 1_000, "Well... perhaps not. No!")).readAlongBlocks()
    assertEquals(listOf("Well... perhaps not.", "No!"), blocks.map { it.text })
  }

  @Test
  fun `text without punctuation is still cut into blocks`() {
    val words = "and then they walked on through the night "
    val cues = (0 until 40).map { cue(it * 1_000L, (it + 1) * 1_000L, words) }
    val blocks = cues.readAlongBlocks()
    assertTrue(blocks.size > 1)
    assertTrue(blocks.all { it.text.length < MAX_BLOCK_CHARS + words.length })
    assertEquals(cues.joinToString(" ") { it.text.trim() }, blocks.joinToString(" ") { it.text })
  }

  @Test
  fun `blank segments are skipped`() {
    val blocks =
      listOf(cue(0, 1_000, "One."), cue(1_000, 2_000, "  "), cue(2_000, 3_000, "Two."))
        .readAlongBlocks()
    assertEquals(listOf(cue(0, 1_000, "One."), cue(2_000, 3_000, "Two.")), blocks)
  }
}

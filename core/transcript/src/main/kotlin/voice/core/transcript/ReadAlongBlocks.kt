package voice.core.transcript

/**
 * The transcript as the read-along screen shows it: one block per sentence instead of one per
 * whisper segment.
 *
 * Whisper cuts its segments wherever the voice pauses, so a sentence can run over two segments and
 * a segment can hold the end of one sentence and the start of the next. Segments are cut where a
 * sentence ends and glued together until one does. A cut inside a segment gets a time in proportion
 * to how far into the segment's text it falls, which is close enough to follow the voice and to
 * seek to.
 *
 * In quoted passages whisper also repeats stray quote marks (like `'"`) at the start of every
 * segment. Those runs of two or more marks are dropped; a single opening quote is kept.
 *
 * A block that never reaches a sentence end is still closed after [MAX_BLOCK_CHARS], so a
 * transcript without punctuation does not become one endless block.
 */
fun List<TranscriptCue>.readAlongBlocks(): List<TranscriptCue> {
  val blocks = mutableListOf<TranscriptCue>()
  var text = StringBuilder()
  var startMs = 0L
  var endMs = 0L

  fun close() {
    val blockText = text.toString().trim()
    if (blockText.isNotEmpty()) blocks += TranscriptCue(startMs, endMs, blockText)
    text = StringBuilder()
  }

  fun add(
    piece: String,
    pieceStartMs: Long,
    pieceEndMs: Long,
  ) {
    val trimmed = piece.trim()
    if (trimmed.isEmpty()) return
    if (text.isEmpty()) {
      startMs = pieceStartMs
    } else {
      text.append(' ')
    }
    text.append(trimmed)
    endMs = pieceEndMs
  }

  val texts = map { it.text.trim().withoutStrayQuotes() }
  forEachIndexed { index, cue ->
    val cueText = texts[index]
    if (cueText.isEmpty()) return@forEachIndexed
    val following = texts.subList(index + 1, texts.size).firstOrNull { it.isNotEmpty() }
    val cuts = sentenceEnds(cueText, following)
    val duration = (cue.timestampEndMs - cue.timestampStartMs).coerceAtLeast(0)
    fun timeAt(offset: Int): Long = cue.timestampStartMs + duration * offset / cueText.length
    var from = 0
    for (cut in cuts) {
      add(cueText.substring(from, cut), timeAt(from), timeAt(cut))
      close()
      from = cut
    }
    if (from < cueText.length) {
      add(cueText.substring(from), timeAt(from), cue.timestampEndMs)
      if (text.length >= MAX_BLOCK_CHARS) close()
    }
  }
  close()
  return blocks
}

internal const val MAX_BLOCK_CHARS = 400

private const val QUOTES = "\"'“”‘’«»`"
private const val CLOSERS = "\"'”’»)]"
private const val TERMINATORS = ".!?…"

/** Abbreviations whose dot does not end a sentence: "Mr. Baggins". */
private val ABBREVIATIONS =
  "mr mrs ms dr st mt jr sr vs etc prof capt col gen lt sgt".split(' ').toSet()

/**
 * Drops a leading run of two or more quote marks, which whisper repeats on every segment of a
 * quoted passage.
 */
internal fun String.withoutStrayQuotes(): String {
  val run = takeWhile { it in QUOTES || it.isWhitespace() }.count { it in QUOTES }
  if (run < 2) return this
  return dropWhile { it in QUOTES || it.isWhitespace() }
}

/**
 * The offsets in [text] where each next sentence starts, after any closing quotes and spaces. A
 * sentence ends at `.`, `!`, `?` or `…` when the next word starts a sentence (a capital, a quote or
 * a number), so `"Help!" said Sam` and `well... no` carry on, and not after an abbreviation or an
 * initial like the "R." in "J. R. R. Tolkien". [following] is what comes after [text], from the
 * next segment; at the very end of the transcript it is null, which ends the sentence.
 */
internal fun sentenceEnds(
  text: String,
  following: String?,
): List<Int> {
  val ends = mutableListOf<Int>()
  var i = 0
  while (i < text.length) {
    if (text[i] !in TERMINATORS) {
      i++
      continue
    }
    var end = i + 1
    while (end < text.length && (text[end] in TERMINATORS || text[end] in CLOSERS)) end++
    val rest = text.substring(end)
    if ((rest.isEmpty() || rest[0].isWhitespace()) && !isAbbreviation(text, i)) {
      val next = rest.trimStart().ifEmpty { following?.trimStart() }?.firstOrNull()
      // cut at the start of the next sentence, so the space between them belongs to neither
      if (next == null || next.startsSentence())
        ends += end + rest.takeWhile { it.isWhitespace() }.length
    }
    i = end
  }
  return ends
}

private fun Char.startsSentence() = isUpperCase() || isDigit() || this in QUOTES || this == '('

private fun isAbbreviation(
  text: String,
  dotIndex: Int,
): Boolean {
  if (text[dotIndex] != '.') return false
  val word = text.substring(0, dotIndex).takeLastWhile { it.isLetter() }
  if (word.isEmpty()) return false
  val before = text.getOrNull(dotIndex - word.length - 1)
  if (before != null && !before.isWhitespace() && before !in QUOTES && before != '(') return false
  return (word.length == 1 && word[0].isUpperCase() && word != "I") ||
    word.lowercase() in ABBREVIATIONS
}

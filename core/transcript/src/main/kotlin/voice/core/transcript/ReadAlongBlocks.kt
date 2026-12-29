package voice.core.transcript

/**
 * One block of text on the read-along screen: a sentence, or a number of words, depending on the
 * listener's choice of text length.
 */
data class ReadAlongBlock(
  val timestampStartMs: Long,
  val timestampEndMs: Long,
  /** The block's words, joined by single spaces. */
  val text: String,
  val words: List<ReadAlongWord>,
  /**
   * Whether the word times are the transcriber's own. Without them they are guessed from how far
   * into a segment a word is, which is fine for cutting blocks but too rough to light up each word.
   */
  val wordTimes: Boolean,
)

/** A word of [ReadAlongBlock.text], from [start] to [end] (exclusive), said at [startMs]. */
data class ReadAlongWord(
  val start: Int,
  val end: Int,
  val startMs: Long,
)

/**
 * The transcript as the read-along screen shows it.
 *
 * Whisper cuts its segments wherever the voice pauses, so a sentence can run over two segments and
 * a segment can hold the end of one sentence and the start of the next. The segments are taken
 * apart into words and put together again into blocks:
 * - with [wordsPerBlock] null, one block per sentence. A block that never reaches a sentence end is
 *   still closed at the end of a segment once it has [MAX_BLOCK_CHARS], so a transcript without
 *   punctuation does not become one endless block.
 * - otherwise blocks of [wordsPerBlock] words. A sentence end closes a block early once it has at
 *   least half that many, so blocks rarely start with the last few words of a sentence.
 *
 * Words get the transcriber's times where the transcript has them. Otherwise a word gets a time in
 * proportion to how far into its segment's text it starts, which is close enough to follow the
 * voice and to seek to.
 *
 * In quoted passages whisper also repeats stray quote marks (like `'"`) at the start of every
 * segment. Those runs of two or more marks are dropped; a single opening quote is kept.
 */
fun List<TranscriptCue>.readAlongBlocks(wordsPerBlock: Int? = null): List<ReadAlongBlock> {
  val words = spokenWords()
  val blocks = mutableListOf<ReadAlongBlock>()
  var from = 0
  fun close(until: Int) {
    if (until > from) blocks += block(words.subList(from, until))
    from = until
  }
  words.forEachIndexed { index, word ->
    val count = index + 1 - from
    val sentenceEnd = word.endsSentence(words.getOrNull(index + 1))
    val full =
      if (wordsPerBlock == null) {
        sentenceEnd ||
          (word.endsCue &&
            words.subList(from, index + 1).sumOf { it.text.length + 1 } > MAX_BLOCK_CHARS)
      } else {
        count >= wordsPerBlock || (sentenceEnd && count * 2 >= wordsPerBlock)
      }
    if (full) close(index + 1)
  }
  close(words.size)
  return blocks
}

internal const val MAX_BLOCK_CHARS = 400

private const val QUOTES = "\"'“”‘’«»`"
private const val CLOSERS = "\"'”’»)]"
private const val TERMINATORS = ".!?…"

/** Abbreviations whose dot does not end a sentence: "Mr. Baggins". */
private val ABBREVIATIONS =
  "mr mrs ms dr st mt jr sr vs etc prof capt col gen lt sgt".split(' ').toSet()

private class SpokenWord(
  val text: String,
  val startMs: Long,
  val endMs: Long,
  val timed: Boolean,
  /** The last word of its segment. */
  val endsCue: Boolean,
)

private fun block(words: List<SpokenWord>): ReadAlongBlock {
  val text = StringBuilder()
  val spans = words.map { word ->
    if (text.isNotEmpty()) text.append(' ')
    val start = text.length
    text.append(word.text)
    ReadAlongWord(start, text.length, word.startMs)
  }
  return ReadAlongBlock(
    timestampStartMs = words.first().startMs,
    timestampEndMs = words.last().endMs,
    text = text.toString(),
    words = spans,
    wordTimes = words.all { it.timed },
  )
}

private fun List<TranscriptCue>.spokenWords(): List<SpokenWord> {
  val result = mutableListOf<SpokenWord>()
  forEach { cue ->
    val words = cue.words?.takeIf { it.isNotEmpty() }
    val cueWords = if (words != null) timedWords(cue, words) else guessedWords(cue)
    cueWords.forEachIndexed { index, (text, startMs, endMs) ->
      result +=
        SpokenWord(
          text,
          startMs,
          endMs,
          timed = words != null,
          endsCue = index == cueWords.lastIndex,
        )
    }
  }
  return result
}

/** The transcriber's words, without the stray quote marks at their start. */
private fun timedWords(
  cue: TranscriptCue,
  words: List<TranscriptWord>,
): List<Triple<String, Long, Long>> {
  var dropQuotes = cue.text.trim() != cue.text.trim().withoutStrayQuotes()
  return words.mapNotNull { word ->
    var text = word.text.trim()
    if (dropQuotes) {
      text = text.dropWhile { it in QUOTES }
      if (text.isNotEmpty()) dropQuotes = false
    }
    text.takeIf { it.isNotEmpty() }?.let { Triple(it, word.startMs, word.endMs) }
  }
}

/** The segment's words, each timed by how far into the text it starts. */
private fun guessedWords(cue: TranscriptCue): List<Triple<String, Long, Long>> {
  val text = cue.text.trim().withoutStrayQuotes()
  if (text.isEmpty()) return emptyList()
  val duration = (cue.timestampEndMs - cue.timestampStartMs).coerceAtLeast(0)
  fun timeAt(offset: Int): Long = cue.timestampStartMs + duration * offset / text.length
  val matches = Regex("\\S+").findAll(text).toList()
  return matches.mapIndexed { index, match ->
    val next = matches.getOrNull(index + 1)
    Triple(
      match.value,
      timeAt(match.range.first),
      if (next == null) cue.timestampEndMs else timeAt(next.range.first),
    )
  }
}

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
 * A sentence ends at `.`, `!`, `?` or `…` (and any closing quotes after it) when the next word
 * starts a sentence (a capital, a quote or a number), so `"Help!" said Sam` and `well... no` carry
 * on, and not after an abbreviation or an initial like the "R." in "J. R. R. Tolkien". At the very
 * end of the transcript, with no [next] word, the sentence ends.
 */
private fun SpokenWord.endsSentence(next: SpokenWord?): Boolean {
  val bare = text.trimEnd { it in CLOSERS }
  if (bare.isEmpty() || bare.last() !in TERMINATORS) return false
  if (isAbbreviation(bare, bare.lastIndex)) return false
  val nextStart = next?.text?.firstOrNull() ?: return true
  return nextStart.startsSentence()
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

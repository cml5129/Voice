package voice.core.transcript

/**
 * The cue being read at [positionMs]: the last one that started by then, so a pause between two
 * lines keeps the one just read. -1 before the first line. Cues are ordered by their start, as they
 * were transcribed.
 */
fun List<TranscriptCue>.cueIndexAt(positionMs: Long): Int =
  lastStartedBy(positionMs) { it.timestampStartMs }

/** The block being read at [positionMs], like [cueIndexAt]. */
fun List<ReadAlongBlock>.blockIndexAt(positionMs: Long): Int =
  lastStartedBy(positionMs) { it.timestampStartMs }

/**
 * The word being said at [positionMs], or -1 when the block has no word times or none was said yet.
 * In a pause the word just said stays.
 */
fun ReadAlongBlock.wordIndexAt(positionMs: Long): Int =
  if (!wordTimes) -1 else words.lastStartedBy(positionMs) { it.startMs }

private inline fun <T> List<T>.lastStartedBy(
  positionMs: Long,
  start: (T) -> Long,
): Int {
  var low = 0
  var high = size - 1
  var found = -1
  while (low <= high) {
    val mid = (low + high) ushr 1
    if (start(this[mid]) <= positionMs) {
      found = mid
      low = mid + 1
    } else {
      high = mid - 1
    }
  }
  return found
}

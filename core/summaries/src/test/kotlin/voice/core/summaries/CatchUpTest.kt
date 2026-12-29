package voice.core.summaries

import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import voice.core.data.ListeningEvent.Type

class CatchUpTest {

  private val book = book(chapters = listOf(chapter(fileA, 600 * MINUTE)))

  // minute 0 is midnight of day 0; the night runs from 10 PM to 6 AM
  private val isNight: (Instant) -> Boolean = {
    val hour = it.atZone(ZoneOffset.UTC).hour
    hour >= 22 || hour < 6
  }

  private val day = 24 * 60L

  private val events =
    listOf(
      // yesterday evening, 9 PM to 10:30 PM: 90 minutes from 100 to 190
      event(1, Type.Play, atMinute = 21 * 60, chapterId = fileA, time = 100 * MINUTE),
      event(2, Type.Pause, atMinute = 22 * 60 + 30, chapterId = fileA, time = 190 * MINUTE),
      // 3 AM, 8 minutes: likely drowsy
      event(3, Type.Play, atMinute = day + 3 * 60, chapterId = fileA, time = 190 * MINUTE),
      event(4, Type.Pause, atMinute = day + 3 * 60 + 8, chapterId = fileA, time = 198 * MINUTE),
      // 4 AM, 20 minutes: awake through a check
      event(5, Type.Play, atMinute = day + 4 * 60, chapterId = fileA, time = 198 * MINUTE),
      event(6, Type.Pause, atMinute = day + 4 * 60 + 20, chapterId = fileA, time = 218 * MINUTE),
    )

  @Test
  fun `a short night session is drowsy, a long one isn't`() {
    val parts =
      book.catchUpParts(
        events = events,
        nowMillis = (day + 7 * 60) * MINUTE,
        zone = ZoneOffset.UTC,
        isNight = isNight,
        position = 218 * MINUTE,
      )

    assertEquals(listOf("session:3"), parts.drowsy.map { it.key })
    assertEquals(190 * MINUTE, parts.drowsy.single().startMs)
  }

  @Test
  fun `the earlier part covers yesterday's listening`() {
    val parts =
      book.catchUpParts(
        events = events,
        nowMillis = (day + 7 * 60) * MINUTE,
        zone = ZoneOffset.UTC,
        isNight = isNight,
        position = 218 * MINUTE,
      )

    assertEquals(100 * MINUTE, parts.earlier?.startMs)
    assertEquals(190 * MINUTE, parts.earlier?.endMs)
    assertEquals(java.time.LocalDate.ofEpochDay(0), parts.earlierDay)
  }

  @Test
  fun `the recent part is the half hour before the spot`() {
    val parts =
      book.catchUpParts(
        events = events,
        nowMillis = (day + 7 * 60) * MINUTE,
        zone = ZoneOffset.UTC,
        isNight = isNight,
        position = 218 * MINUTE,
      )

    assertEquals(188 * MINUTE, parts.recent?.startMs)
    assertEquals(218 * MINUTE, parts.recent?.endMs)
  }

  @Test
  fun `drowsy sessions older than a day aren't offered`() {
    val parts =
      book.catchUpParts(
        events = events,
        nowMillis = (2 * day + 7 * 60) * MINUTE,
        zone = ZoneOffset.UTC,
        isNight = isNight,
        position = 218 * MINUTE,
      )

    assertEquals(emptyList(), parts.drowsy)
  }

  @Test
  fun `a session still playing isn't drowsy`() {
    val playing = events.take(3)
    val parts =
      book.catchUpParts(
        events = playing,
        nowMillis = (day + 3 * 60 + 5) * MINUTE,
        zone = ZoneOffset.UTC,
        isNight = isNight,
        position = 195 * MINUTE,
      )

    assertEquals(emptyList(), parts.drowsy)
  }

  @Test
  fun `no recent part at the start of the book`() {
    val parts =
      book.catchUpParts(
        events = emptyList(),
        nowMillis = 0,
        zone = ZoneOffset.UTC,
        isNight = isNight,
        position = 0,
      )

    assertNull(parts.recent)
    assertNull(parts.earlier)
  }

  @Test
  fun `a place in the whole book maps to its file`() {
    val twoFiles = book(chapters = listOf(chapter(fileA, 10 * MINUTE), chapter(fileB, 10 * MINUTE)))

    assertEquals(fileB to 5 * MINUTE, twoFiles.placeAt(15 * MINUTE))
    assertEquals(fileA to 5 * MINUTE, twoFiles.placeAt(5 * MINUTE))
  }
}

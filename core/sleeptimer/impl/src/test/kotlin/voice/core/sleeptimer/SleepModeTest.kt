package voice.core.sleeptimer

import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SleepModeTest {

  private val zone = ZoneOffset.UTC
  private val preference = SleepTimerPreference.Default.copy(autoSleepTimerEnabled = true)

  private fun at(
    hour: Int,
    minute: Int = 0,
  ) = LocalDateTime.of(2026, 12, 5, hour, minute).toInstant(zone)

  @Test
  fun followsSleepHoursByDefault() {
    assertEquals(true, preference.isSleepTime(at(5), zone))
    assertEquals(false, preference.isSleepTime(at(7), zone))
  }

  @Test
  fun switchedOffDuringSleepHoursLastsAnHour() {
    val switched = preference.withSleepMode(on = false, now = at(5), zone = zone)
    assertEquals(false, switched.isSleepTime(at(5, 59), zone))
    assertEquals(true, switched.isSleepTime(at(23), zone))
  }

  @Test
  fun switchedOnDuringTheDayLastsAnHour() {
    val switched = preference.withSleepMode(on = true, now = at(14), zone = zone)
    assertEquals(true, switched.isSleepTime(at(14, 59), zone))
    assertEquals(false, switched.isSleepTime(at(15), zone))
  }

  @Test
  fun switchingBackToTheSleepHoursClearsTheOverride() {
    val switched =
      preference
        .withSleepMode(on = false, now = at(5), zone = zone)
        .withSleepMode(on = true, now = at(5, 10), zone = zone)
    assertNull(switched.sleepModeOverride)
  }
}

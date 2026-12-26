package voice.core.summaries

import androidx.datastore.core.DataStore
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.max
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import voice.core.data.Book
import voice.core.data.BookId
import voice.core.data.ChapterId
import voice.core.data.ListeningEvent
import voice.core.data.repo.BookRepository
import voice.core.data.repo.ListeningHistoryRepo
import voice.core.datastore.VoiceDataStoreFactory
import voice.core.sleeptimer.SleepTimerPreference
import voice.core.sleeptimer.SleepTimerPreferenceStore

/**
 * Chris chose ten minutes on 2026-12-26, as the listening check turns the volume down then. A night
 * session that ends before it is likely heard half asleep.
 */
public val DROWSY_TIME: Duration = 10.minutes

private val CATCH_UP_TIME = 24.hours

public data class CatchUpParts(
  /** All listening on the last day before today, without the drowsy sessions. */
  val earlier: SummaryPart?,
  val earlierDay: LocalDate?,
  /** Oldest first. */
  val drowsy: List<SummaryPart>,
  /** The half hour before where the listener is now. */
  val recent: SummaryPart?,
)

public fun SummaryPart.isDrowsy(isNight: (Instant) -> Boolean): Boolean {
  val started = startedAt ?: return false
  val ended = endedAt ?: return false
  return kind == SummaryKind.Session &&
    ended.toEpochMilli() - started.toEpochMilli() < DROWSY_TIME.inWholeMilliseconds &&
    isNight(started)
}

public fun Book.catchUpParts(
  events: List<ListeningEvent>,
  nowMillis: Long,
  zone: ZoneId,
  isNight: (Instant) -> Boolean,
  position: Long = this.position,
): CatchUpParts {
  val (drowsy, awake) = sessionParts(events, nowMillis).partition { it.isDrowsy(isNight) }
  fun SummaryPart.day(): LocalDate? = startedAt?.atZone(zone)?.toLocalDate()
  val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
  val earlierDay = awake.firstNotNullOfOrNull { part -> part.day()?.takeIf { it < today } }
  val earlier =
    awake
      .filter { it.day() == earlierDay }
      .takeIf { it.isNotEmpty() }
      ?.let { day -> combinedPart(day.minOf { it.startMs }, day.maxOf { it.endMs }) }
  val since = nowMillis - CATCH_UP_TIME.inWholeMilliseconds
  val recentStart = (position - HALF_HOUR_MS).coerceAtLeast(0)
  return CatchUpParts(
    earlier = earlier,
    earlierDay = earlierDay.takeIf { earlier != null },
    drowsy = drowsy.filter { (it.startedAt?.toEpochMilli() ?: 0) >= since }.asReversed(),
    recent =
      if (position - recentStart < MIN_SESSION_MS) {
        null
      } else {
        SummaryPart(
          kind = SummaryKind.HalfHour,
          key = "recent:$recentStart-$position",
          startMs = recentStart,
          endMs = position,
        )
      },
  )
}

/** The audio file and the time in it of a position in the whole book. */
public fun Book.placeAt(positionMs: Long): Pair<ChapterId, Long> {
  var remaining = positionMs.coerceAtLeast(0)
  chapters.forEach { chapter ->
    if (remaining < chapter.duration) return chapter.id to remaining
    remaining -= chapter.duration
  }
  return chapters.last().let { it.id to it.duration }
}

/**
 * Short listens in the night likely went by half asleep. They still move the book on, but in the
 * morning the player offers to catch up on them, with their summaries, and to go back to before
 * them. It never goes back by itself.
 */
@SingleIn(AppScope::class)
@Inject
public class CatchUp(
  private val bookRepository: BookRepository,
  private val historyRepo: ListeningHistoryRepo,
  private val sleepTimerPreferenceStore: SleepTimerPreferenceStore,
  private val decidedStore: CatchUpDecidedStore,
  private val clock: Clock,
) {

  /** [position] stays put, so the half hour before it isn't summarized again while it plays. */
  public fun parts(
    bookId: BookId,
    position: Long,
  ): Flow<CatchUpParts> =
    combine(
      bookRepository.flow(bookId).filterNotNull(),
      historyRepo.events(bookId),
      sleepTimerPreferenceStore.data,
    ) { book, events, preference ->
      book.catchUpParts(events, clock.millis(), clock.zone, preference.isNight(), position)
    }

  /**
   * The drowsy sessions to ask about, oldest first: none during the sleep hours, and none the
   * listener already decided on or went back from.
   */
  public fun offer(bookId: BookId): Flow<List<SummaryPart>> =
    combine(
        bookRepository.flow(bookId).filterNotNull(),
        historyRepo.events(bookId),
        sleepTimerPreferenceStore.data,
        decidedStore.data,
      ) { book, events, preference, decided ->
        if (preference.isInSleepHours(clock.instant(), clock.zone)) return@combine emptyList()
        book.catchUpParts(events, clock.millis(), clock.zone, preference.isNight()).drowsy.filter {
          (it.startedAt?.toEpochMilli() ?: 0) > (decided ?: 0) &&
            book.position >= it.endMs - MIN_SESSION_MS
        }
      }
      .distinctUntilChanged()

  /** The listener went back from [part] or chose to keep going, so it isn't offered again. */
  public suspend fun onDecided(part: SummaryPart) {
    val startedAt = part.startedAt?.toEpochMilli() ?: return
    decidedStore.updateData { max(it ?: 0, startedAt) }
  }

  private fun SleepTimerPreference.isNight(): (Instant) -> Boolean = {
    isInSleepHours(it, clock.zone)
  }
}

/** When the newest drowsy session the listener decided on started. */
@SingleIn(AppScope::class)
public class CatchUpDecidedStore(store: DataStore<Long?>) : DataStore<Long?> by store {

  @Inject
  public constructor(
    factory: VoiceDataStoreFactory,
  ) : this(
    factory.create(
      serializer = Long.serializer().nullable,
      fileName = "catchUpDecided",
      defaultValue = null,
    ),
  )
}

package voice.features.summaries

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import voice.core.common.DispatcherProvider
import voice.core.common.MainScope
import voice.core.data.BookId
import voice.core.data.repo.BookRepository
import voice.core.logging.api.Logger
import voice.core.playback.PlayerController
import voice.core.summaries.CatchUp
import voice.core.summaries.SavedSummary
import voice.core.summaries.Summarizer
import voice.core.summaries.SummaryPart
import voice.core.summaries.SummarySettingsStore
import voice.core.summaries.SummaryStore
import voice.core.summaries.formatPosition
import voice.core.summaries.placeAt
import voice.core.transcript.TranscriptRepository
import voice.navigation.Navigator

@Immutable
internal data class CatchUpViewState(
  val bookName: String,
  val cover: String?,
  val hasTranscript: Boolean,
  val configured: Boolean,
  /** The date of the earlier listening, null when it was yesterday. */
  val earlierDate: String?,
  val earlier: CatchUpPartViewState?,
  val drowsy: List<CatchUpPartViewState>,
  val recent: CatchUpPartViewState?,
)

@Immutable
internal data class CatchUpPartViewState(
  val part: SummaryPart,
  /** When a drowsy session started, like 3:02 AM. */
  val startedAt: String?,
  val minutes: Int,
  val range: String,
  val summary: String?,
  val working: Boolean,
  val error: String?,
  val wentBack: Boolean,
)

@AssistedInject
class CatchUpViewModel(
  private val bookRepository: BookRepository,
  private val catchUp: CatchUp,
  private val settingsStore: SummarySettingsStore,
  private val summaryStore: SummaryStore,
  private val summarizer: Summarizer,
  private val transcripts: TranscriptRepository,
  private val player: PlayerController,
  private val navigator: Navigator,
  private val clock: Clock,
  dispatcherProvider: DispatcherProvider,
  @Assisted private val bookId: BookId,
) {

  private val scope = MainScope(dispatcherProvider)

  private var position by mutableStateOf<Long?>(null)
  private var working by mutableStateOf(emptySet<String>())
  private var errors by mutableStateOf(emptyMap<String, String>())
  private var wentBack by mutableStateOf(emptySet<String>())

  init {
    scope.launch {
      position = bookRepository.get(bookId)?.position
    }
  }

  @Composable
  internal fun viewState(): CatchUpViewState? {
    val book =
      remember { bookRepository.flow(bookId) }.collectAsState(initial = null).value ?: return null
    val settings =
      remember { settingsStore.data }.collectAsState(initial = null).value ?: return null
    val position = position ?: return null
    val parts =
      remember(position) { catchUp.parts(bookId, position) }.collectAsState(initial = null).value
        ?: return null
    val saved = remember {
      summaryStore.summaries(bookId)
    }
      .collectAsState(initial = emptyMap())
      .value
    val hasTranscript =
      remember(book.chapters) { book.chapters.any { transcripts.hasTranscript(it.id) } }
    val all = listOfNotNull(parts.earlier) + parts.drowsy + listOfNotNull(parts.recent)
    val missing = all.filter { saved[it.key] == null }.map { it.key }
    if (hasTranscript && settings.configured) {
      LaunchedEffect(missing) {
        all.filter { it.key in missing && it.key !in errors }.forEach(::summarize)
      }
    }
    return CatchUpViewState(
      bookName = book.name,
      cover = book.coverUrl,
      hasTranscript = hasTranscript,
      configured = settings.configured,
      earlierDate = parts.earlierDay?.let(::formatDay),
      earlier = parts.earlier?.let { it.viewState(saved[it.key]) },
      drowsy = parts.drowsy.map { it.viewState(saved[it.key]) },
      recent = parts.recent?.let { it.viewState(saved[it.key]) },
    )
  }

  private fun SummaryPart.viewState(saved: SavedSummary?): CatchUpPartViewState {
    val started = startedAt
    val ended = endedAt
    return CatchUpPartViewState(
      part = this,
      startedAt =
        started?.let {
          DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(it.atZone(clock.zone))
        },
      minutes =
        if (started != null && ended != null) {
          ((ended.toEpochMilli() - started.toEpochMilli()) / 60_000).toInt().coerceAtLeast(1)
        } else {
          0
        },
      range = "${formatPosition(startMs)} – ${formatPosition(endMs)}",
      summary = saved?.text,
      working = key in working,
      error = errors[key],
      wentBack = key in wentBack,
    )
  }

  private fun formatDay(day: LocalDate): String? {
    if (day == LocalDate.now(clock).minusDays(1)) return null
    return DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).format(day)
  }

  private fun summarize(part: SummaryPart) {
    if (part.key in working) return
    working = working + part.key
    errors = errors - part.key
    scope.launch {
      try {
        val book = bookRepository.get(bookId) ?: return@launch
        if (summarizer.canSummarize(book, part)) {
          val _ = summarizer.summarize(book, part)
        }
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Logger.w(e, "Could not summarize a catch-up part")
        errors = errors + (part.key to (e.message ?: e.javaClass.simpleName))
      } finally {
        working = working - part.key
      }
    }
  }

  internal fun onRetry(part: SummaryPart) {
    summarize(part)
  }

  internal fun onGoBack(part: SummaryPart) {
    scope.launch {
      val book = bookRepository.get(bookId) ?: return@launch
      val (chapterId, time) = book.placeAt(part.startMs)
      player.setPosition(time = time, id = chapterId)
      catchUp.onDecided(part)
      wentBack = wentBack + part.key
      position = part.startMs
    }
  }

  internal fun onKeepGoing(drowsy: List<SummaryPart>) {
    scope.launch {
      drowsy.lastOrNull()?.let { catchUp.onDecided(it) }
      navigator.goBack()
    }
  }

  internal fun onCloseClick() {
    navigator.goBack()
  }

  @AssistedFactory
  interface Factory {
    fun create(bookId: BookId): CatchUpViewModel
  }
}

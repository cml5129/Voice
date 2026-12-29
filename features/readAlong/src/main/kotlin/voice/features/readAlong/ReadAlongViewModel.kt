package voice.features.readAlong

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import voice.core.data.BookId
import voice.core.data.ChapterId
import voice.core.data.ListeningEvent
import voice.core.data.markForPosition
import voice.core.data.repo.BookRepository
import voice.core.playback.PlayerController
import voice.core.playback.ReadAlongSpeed
import voice.core.playback.overlay
import voice.core.playback.playstate.PlayStateManager
import voice.core.transcript.ReadAlongBlock
import voice.core.transcript.ReadAlongTextSettings
import voice.core.transcript.ReadAlongTextStore
import voice.core.transcript.TranscriptRepository
import voice.core.transcript.blockIndexAt
import voice.core.transcript.readAlongBlocks
import voice.core.transcript.wordIndexAt
import voice.navigation.Navigator

@AssistedInject
class ReadAlongViewModel(
  private val bookRepository: BookRepository,
  private val player: PlayerController,
  private val playStateManager: PlayStateManager,
  private val transcripts: TranscriptRepository,
  private val navigator: Navigator,
  private val readAlongSpeed: ReadAlongSpeed,
  private val textStore: ReadAlongTextStore,
  @Assisted private val bookId: BookId,
) {

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

  @Composable
  internal fun viewState(): ReadAlongViewState? {
    val persistedBook =
      remember(bookId) { bookRepository.flow(bookId).filterNotNull() }
        .collectAsState(initial = null)
        .value ?: return null
    // the player's own position, a few times a second, so the highlight keeps up with the voice
    val live =
      remember(bookId) { player.livePlaybackStateFlow(bookId) }.collectAsState(initial = null).value
    val managerPlayState = remember { playStateManager.playStateFlow }.collectAsState().value
    val book = if (live != null) persistedBook.overlay(live) else persistedBook
    val chapterId = book.currentChapter.id
    val textSettings = remember {
      textStore.data
    }
      .collectAsState(initial = ReadAlongTextSettings())
      .value
    val cues =
      produceState<List<ReadAlongBlock>?>(
          initialValue = null,
          chapterId,
          textSettings.wordsPerBlock,
        ) {
          val transcript = transcripts.cues(chapterId).orEmpty()
          value =
            withContext(Dispatchers.Default) {
              transcript.readAlongBlocks(textSettings.wordsPerBlock)
            }
        }
        .value
    val position = book.content.positionInChapter
    val currentIndex = cues?.blockIndexAt(position) ?: -1
    // until the listener picks a read-along speed, it reads at the book's own one
    val speed =
      remember { readAlongSpeed.speed }.collectAsState().value
        ?: persistedBook.content.playbackSpeed
    val hasChapterNames = book.chapters.sumOf { it.chapterMarks.size } > 1
    return ReadAlongViewState(
      bookName = book.name,
      cover = book.coverUrl,
      chapterName =
        book.currentChapter.markForPosition(position).name?.takeIf {
          hasChapterNames && it.isNotBlank()
        },
      chapterId = chapterId,
      cues = cues,
      currentIndex = currentIndex,
      currentWordIndex =
        if (textSettings.highlightWords) {
          cues?.getOrNull(currentIndex)?.wordIndexAt(position) ?: -1
        } else {
          -1
        },
      textSettings = textSettings,
      hasWordTimes = remember(cues) { cues?.any { it.wordTimes } == true },
      speed = speed,
      playing = live?.isPlaying ?: (managerPlayState is PlayStateManager.PlayState.Playing),
    )
  }

  internal fun onCueClick(
    chapterId: ChapterId,
    cue: ReadAlongBlock,
  ) {
    player.setPosition(cue.timestampStartMs, chapterId, ListeningEvent.Type.Seek)
  }

  internal fun playPause() {
    player.playPause()
  }

  internal fun rewind() {
    player.rewind()
  }

  internal fun fastForward() {
    player.fastForward()
  }

  internal fun onTextSettingsChange(settings: ReadAlongTextSettings) {
    scope.launch { textStore.updateData { settings } }
  }

  internal fun onSpeedChange(speed: Float) {
    readAlongSpeed.set(speed)
  }

  /** The screen is visible, also in the floating mini window: play at the read-along speed. */
  internal fun onVisible() {
    readAlongSpeed.onScreenVisible()
  }

  /** The screen was left, or the phone's screen turned off: back to the book's own speed. */
  internal fun onHidden() {
    readAlongSpeed.onScreenHidden()
  }

  internal fun onCloseClick() {
    navigator.goBack()
  }

  @AssistedFactory
  interface Factory {
    fun create(bookId: BookId): ReadAlongViewModel
  }
}

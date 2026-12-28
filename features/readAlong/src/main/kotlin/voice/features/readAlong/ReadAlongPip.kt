package voice.features.readAlong

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.content.ContextCompat
import androidx.core.util.Consumer
import voice.core.logging.api.Logger
import voice.core.strings.R
import voice.core.transcript.ReadAlongBlock
import voice.core.ui.R as UiR

/*
 * The read-along lines in a small floating window over other apps, like a video in picture-in-picture.
 *
 * Android's own picture-in-picture is used rather than a "display over other apps" overlay: it needs no special
 * permission, and the system moves, resizes and closes the window. The main activity itself goes into the window,
 * and while it is there the read-along screen draws [ReadAlongPip] in place of its full layout. Tapping the window
 * shows the system's controls, with rewind, play / pause and fast forward from [PictureInPicture.params]. Expanding
 * it returns to the full read-along screen; closing it leaves playback running.
 */

/** Whether the activity is in a picture-in-picture window now. */
@Composable
internal fun rememberInPictureInPicture(): Boolean {
  val activity = LocalActivity.current as? ComponentActivity ?: return false
  var inPictureInPicture by remember(activity) { mutableStateOf(activity.isInPictureInPictureMode) }
  DisposableEffect(activity) {
    val listener =
      Consumer<PictureInPictureModeChangedInfo> { info ->
        inPictureInPicture = info.isInPictureInPictureMode
      }
    activity.addOnPictureInPictureModeChangedListener(listener)
    onDispose { activity.removeOnPictureInPictureModeChangedListener(listener) }
  }
  return inPictureInPicture
}

/**
 * Sets the window up while the read-along screen is shown: its controls, and that leaving the app
 * while the book plays puts the lines in the floating window. Returns how to enter it now, or null
 * where the device has no picture-in-picture.
 */
@Composable
internal fun rememberPictureInPicture(
  playing: Boolean,
  onPlayPause: () -> Unit,
  onRewind: () -> Unit,
  onFastForward: () -> Unit,
): (() -> Unit)? {
  val activity = LocalActivity.current as? ComponentActivity ?: return null
  val supported =
    remember(activity) {
      activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }
  if (!supported) return null

  val currentPlaying by rememberUpdatedState(playing)
  val currentOnPlayPause by rememberUpdatedState(onPlayPause)
  val currentOnRewind by rememberUpdatedState(onRewind)
  val currentOnFastForward by rememberUpdatedState(onFastForward)

  // the buttons in the window come back as broadcasts to this receiver, which only this app can
  // send
  DisposableEffect(activity) {
    val receiver =
      object : BroadcastReceiver() {
        override fun onReceive(
          context: Context,
          intent: Intent,
        ) {
          when (intent.getIntExtra(EXTRA_CONTROL, -1)) {
            CONTROL_REWIND -> currentOnRewind()
            CONTROL_PLAY_PAUSE -> currentOnPlayPause()
            CONTROL_FAST_FORWARD -> currentOnFastForward()
          }
        }
      }
    ContextCompat.registerReceiver(
      activity,
      receiver,
      IntentFilter(controlAction(activity)),
      ContextCompat.RECEIVER_NOT_EXPORTED,
    )
    onDispose { activity.unregisterReceiver(receiver) }
  }

  DisposableEffect(activity, playing) {
    activity.trySetParams(PictureInPicture.params(activity, playing = playing, autoEnter = playing))
    onDispose {
      // leaving the read-along screen: other screens never float
      activity.trySetParams(PictureInPicture.params(activity, playing = playing, autoEnter = false))
    }
  }

  // before Android 12 the system can't enter the window by itself when the listener leaves the app
  if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
    DisposableEffect(activity) {
      val listener = Runnable {
        if (currentPlaying) activity.tryEnter(currentPlaying)
      }
      activity.addOnUserLeaveHintListener(listener)
      onDispose { activity.removeOnUserLeaveHintListener(listener) }
    }
  }

  return remember(activity) { { activity.tryEnter(currentPlaying) } }
}

private fun ComponentActivity.trySetParams(params: PictureInPictureParams) {
  try {
    setPictureInPictureParams(params)
  } catch (exception: IllegalStateException) {
    // picture-in-picture turned off for the app in the system settings
    Logger.w(exception, "Can't set picture-in-picture params")
  }
}

private fun ComponentActivity.tryEnter(playing: Boolean) {
  try {
    enterPictureInPictureMode(PictureInPicture.params(this, playing = playing, autoEnter = playing))
  } catch (exception: IllegalStateException) {
    Logger.w(exception, "Can't enter picture-in-picture")
  }
}

private object PictureInPicture {

  // a little wider than tall, room for a few lines of text
  private val aspectRatio = Rational(4, 3)

  fun params(
    context: Context,
    playing: Boolean,
    autoEnter: Boolean,
  ): PictureInPictureParams {
    return PictureInPictureParams.Builder()
      .setAspectRatio(aspectRatio)
      .setActions(
        listOf(
          action(
            context,
            CONTROL_REWIND,
            UiR.drawable.ic_fast_rewind,
            R.string.playback_action_rewind,
          ),
          if (playing) {
            action(
              context,
              CONTROL_PLAY_PAUSE,
              UiR.drawable.ic_pause,
              R.string.playback_action_pause,
            )
          } else {
            action(
              context,
              CONTROL_PLAY_PAUSE,
              UiR.drawable.ic_play_arrow,
              R.string.playback_action_play,
            )
          },
          action(
            context,
            CONTROL_FAST_FORWARD,
            UiR.drawable.ic_fast_forward,
            R.string.playback_action_fast_forward,
          ),
        ),
      )
      .apply {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
          setAutoEnterEnabled(autoEnter)
          // text, not video: a cross-fade on resize looks better than stretching the lines
          setSeamlessResizeEnabled(false)
        }
      }
      .build()
  }

  private fun action(
    context: Context,
    control: Int,
    @DrawableRes icon: Int,
    @StringRes title: Int,
  ): RemoteAction {
    val intent =
      Intent(controlAction(context))
        .setPackage(context.packageName)
        .putExtra(EXTRA_CONTROL, control)
    val pendingIntent =
      PendingIntent.getBroadcast(
        context,
        control,
        intent,
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
      )
    val label = context.getString(title)
    return RemoteAction(Icon.createWithResource(context, icon), label, label, pendingIntent)
  }
}

private fun controlAction(context: Context) =
  "${context.packageName}.readAlong.PICTURE_IN_PICTURE_CONTROL"

private const val EXTRA_CONTROL = "control"
private const val CONTROL_REWIND = 1
private const val CONTROL_PLAY_PAUSE = 2
private const val CONTROL_FAST_FORWARD = 3

/**
 * The lines around the one being read, in the floating window. It can't be touched, so it always
 * follows.
 */
@Composable
internal fun ReadAlongPip(viewState: ReadAlongViewState) {
  Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
    val cues = viewState.cues
    when {
      cues == null -> Unit
      cues.isEmpty() ->
        Text(
          text = stringResource(R.string.read_along_no_transcript),
          style = MaterialTheme.typography.bodySmall,
          modifier = Modifier.padding(8.dp),
        )
      else ->
        PipLines(
          cues = cues,
          currentIndex = viewState.currentIndex,
          currentWordIndex = viewState.currentWordIndex,
        )
    }
  }
}

@Composable
private fun PipLines(
  cues: List<ReadAlongBlock>,
  currentIndex: Int,
  currentWordIndex: Int,
) {
  val listState =
    rememberLazyListState(initialFirstVisibleItemIndex = (currentIndex - 1).coerceAtLeast(0))
  LaunchedEffect(currentIndex) {
    // one line already read stays above, for context
    listState.animateScrollToItem((currentIndex - 1).coerceAtLeast(0))
  }
  BoxWithConstraints(Modifier.fillMaxSize()) {
    // the window can be pinched bigger, and then the text grows with it
    val style =
      when {
        maxWidth < 260.dp -> MaterialTheme.typography.bodyMedium
        maxWidth < 400.dp -> MaterialTheme.typography.titleMedium
        else -> MaterialTheme.typography.titleLarge
      }
    val colors = MaterialTheme.colorScheme
    LazyColumn(
      state = listState,
      userScrollEnabled = false,
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(6.dp),
      verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      itemsIndexed(cues, key = { index, _ -> index }) { index, cue ->
        val current = index == currentIndex
        Text(
          text = cue.textWithWord(if (current) currentWordIndex else -1, colors),
          style = style,
          color =
            when {
              current -> colors.onPrimaryContainer
              index < currentIndex -> colors.onSurface.copy(alpha = 0.55F)
              else -> colors.onSurface
            },
          modifier =
            Modifier.fillMaxWidth()
              .clip(RoundedCornerShape(8.dp))
              .background(if (current) colors.primaryContainer else Color.Transparent)
              .padding(horizontal = 6.dp, vertical = 4.dp),
        )
      }
    }
  }
}

/**
 * Material Symbols "picture_in_picture_alt": the button that puts the lines in the floating window.
 */
internal val PictureInPictureIcon: ImageVector =
  ImageVector.Builder(
      name = "PictureInPictureAlt",
      defaultWidth = 24.dp,
      defaultHeight = 24.dp,
      viewportWidth = 24f,
      viewportHeight = 24f,
    )
    .addPath(
      pathData =
        addPathNodes(
          "M19,11h-8v6h8v-6zM23,19L23,4.98C23,3.88 22.1,3 21,3L3,3c-1.1,0 -2,0.88 -2,1.98L1,19c0,1.1 0.9,2 2,2h18" +
            "c1.1,0 2,-0.9 2,-2zM21,19.02L3,19.02L3,4.97h18v14.05z",
        ),
      fill = SolidColor(Color.Black),
    )
    .build()

package voice.features.playbackScreen.view

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import voice.core.strings.R as StringsR
import voice.core.ui.R as UiR
import voice.features.playbackScreen.BookPlayViewState

@Composable
internal fun CatchUpCard(
  catchUp: BookPlayViewState.CatchUpViewState,
  onClick: () -> Unit,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    onClick = onClick,
    modifier = modifier,
    shape = MaterialTheme.shapes.extraLarge,
    color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.85F),
  ) {
    Row(
      modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(
        painter = painterResource(UiR.drawable.ic_bedtime),
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
      )
      Spacer(Modifier.width(12.dp))
      Column(Modifier.weight(1F)) {
        Text(
          text = stringResource(StringsR.string.catch_up_title),
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.primary,
        )
        Text(
          text = stringResource(StringsR.string.catch_up_offer, catchUp.startedAt),
          style = MaterialTheme.typography.bodyMedium,
        )
      }
      TextButton(onClick = onDismiss) {
        Text(stringResource(StringsR.string.catch_up_keep_going))
      }
    }
  }
}

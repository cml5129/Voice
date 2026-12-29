@file:OptIn(ExperimentalMaterial3Api::class)

package voice.features.summaries

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.retain.retain
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavEntry
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.ContributesTo
import dev.zacsweers.metro.IntoSet
import dev.zacsweers.metro.Provides
import voice.core.common.rootGraphAs
import voice.core.data.BookId
import voice.core.strings.R
import voice.core.summaries.SummaryPart
import voice.core.ui.CoverTheme
import voice.core.ui.R as UiR
import voice.navigation.Destination
import voice.navigation.NavEntryProvider

@ContributesTo(AppScope::class)
interface CatchUpGraph {
  val catchUpViewModelFactory: CatchUpViewModel.Factory
}

@BindingContainer
@ContributesTo(AppScope::class)
object CatchUpProvider {

  @Provides
  @IntoSet
  fun catchUpNavEntryProvider(): NavEntryProvider<*> =
    NavEntryProvider<Destination.CatchUp> { key ->
      NavEntry(key) {
        CatchUpScreen(bookId = key.bookId)
      }
    }
}

@Composable
fun CatchUpScreen(bookId: BookId) {
  val viewModel =
    retain(bookId.value) { rootGraphAs<CatchUpGraph>().catchUpViewModelFactory.create(bookId) }
  val viewState = viewModel.viewState() ?: return
  CoverTheme(cover = viewState.cover) {
    CatchUpScreen(
      viewState = viewState,
      onClose = viewModel::onCloseClick,
      onRetry = viewModel::onRetry,
      onGoBack = viewModel::onGoBack,
      onKeepGoing = { viewModel.onKeepGoing(viewState.drowsy.map { it.part }) },
    )
  }
}

@Composable
private fun CatchUpScreen(
  viewState: CatchUpViewState,
  onClose: () -> Unit,
  onRetry: (SummaryPart) -> Unit,
  onGoBack: (SummaryPart) -> Unit,
  onKeepGoing: () -> Unit,
) {
  Scaffold(
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text(stringResource(R.string.catch_up_title))
            Text(
              text = viewState.bookName,
              style = MaterialTheme.typography.bodyMedium,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        },
        navigationIcon = {
          IconButton(onClick = onClose) {
            Icon(
              painterResource(UiR.drawable.ic_arrow_back),
              contentDescription = stringResource(R.string.common_action_back),
            )
          }
        },
      )
    },
  ) { contentPadding ->
    when {
      !viewState.hasTranscript ->
        Message(stringResource(R.string.summaries_no_transcript), contentPadding)
      !viewState.configured -> Message(stringResource(R.string.summaries_setup), contentPadding)
      viewState.earlier == null && viewState.drowsy.isEmpty() && viewState.recent == null ->
        Message(stringResource(R.string.catch_up_none), contentPadding)
      else ->
        LazyColumn(
          contentPadding =
            PaddingValues(
              start = 16.dp,
              end = 16.dp,
              top = contentPadding.calculateTopPadding() + 12.dp,
              bottom = contentPadding.calculateBottomPadding() + 24.dp,
            ),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          val earlier = viewState.earlier
          if (earlier != null) {
            item(key = earlier.part.key) {
              PartCard(
                title = viewState.earlierDate ?: stringResource(R.string.catch_up_yesterday),
                part = earlier,
                onRetry = { onRetry(earlier.part) },
              )
            }
          }
          items(viewState.drowsy, key = { it.part.key }) { part ->
            PartCard(
              title =
                "${part.startedAt} · " +
                  pluralStringResource(R.plurals.duration_minutes, part.minutes, part.minutes),
              label = stringResource(R.string.catch_up_drowsy),
              part = part,
              onRetry = { onRetry(part.part) },
              onGoBack = { onGoBack(part.part) },
            )
          }
          val recent = viewState.recent
          if (recent != null) {
            item(key = "recent") {
              PartCard(
                title = stringResource(R.string.catch_up_recent),
                part = recent,
                onRetry = { onRetry(recent.part) },
              )
            }
          }
          if (viewState.drowsy.isNotEmpty() && viewState.drowsy.none { it.wentBack }) {
            item(key = "keepGoing") {
              FilledTonalButton(onClick = onKeepGoing, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.catch_up_keep_going))
              }
            }
          }
        }
    }
  }
}

@Composable
private fun PartCard(
  title: String,
  part: CatchUpPartViewState,
  onRetry: () -> Unit,
  label: String? = null,
  onGoBack: (() -> Unit)? = null,
) {
  Card(
    modifier = Modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Text(title, style = MaterialTheme.typography.titleMedium)
      if (label != null) {
        Text(
          text = label,
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.primary,
        )
      }
      Text(
        text = part.range,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      if (part.summary != null) {
        Text(part.summary, style = MaterialTheme.typography.bodyMedium)
      }
      if (part.working) {
        Text(
          stringResource(R.string.summaries_working),
          style = MaterialTheme.typography.labelMedium,
        )
        LinearProgressIndicator(Modifier.fillMaxWidth())
      }
      if (part.error != null) {
        Text(
          text = stringResource(R.string.summaries_failed, part.error),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.error,
        )
        TextButton(onClick = onRetry, modifier = Modifier.align(Alignment.End)) {
          Text(stringResource(R.string.summaries_action_summarize))
        }
      }
      if (onGoBack != null) {
        if (part.wentBack) {
          Text(
            text = stringResource(R.string.catch_up_went_back),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.End),
          )
        } else {
          TextButton(onClick = onGoBack, modifier = Modifier.align(Alignment.End)) {
            Text(stringResource(R.string.catch_up_go_back))
          }
        }
      }
    }
  }
}

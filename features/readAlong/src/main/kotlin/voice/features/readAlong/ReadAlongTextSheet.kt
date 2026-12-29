@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package voice.features.readAlong

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue.Expanded
import androidx.compose.material3.SheetValue.Hidden
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import voice.core.strings.R
import voice.core.transcript.ReadAlongBlock
import voice.core.transcript.ReadAlongTextSettings

private val WORD_PRESETS = listOf(10, 20, 30)
private const val MAX_WORDS = 200
private const val MIN_SCALE = 0.8F
private const val MAX_SCALE = 2F

@Composable
internal fun ReadAlongTextSheet(
  settings: ReadAlongTextSettings,
  hasWordTimes: Boolean,
  onSettingsChange: (ReadAlongTextSettings) -> Unit,
  onDismiss: () -> Unit,
) {
  val words = settings.wordsPerBlock
  var custom by remember { mutableStateOf(words != null && words !in WORD_PRESETS) }
  var customText by remember { mutableStateOf(words?.toString().orEmpty()) }
  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState =
      rememberBottomSheetState(initialValue = Hidden, enabledValues = setOf(Hidden, Expanded)),
  ) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 24.dp)
          .padding(bottom = 32.dp),
    ) {
      Text(
        modifier = Modifier.fillMaxWidth(),
        text = stringResource(R.string.read_along_text_title),
        style = MaterialTheme.typography.headlineSmall,
        textAlign = TextAlign.Center,
      )
      Spacer(Modifier.height(16.dp))
      Text(
        text = stringResource(R.string.read_along_text_length),
        style = MaterialTheme.typography.titleMedium,
      )
      Spacer(Modifier.height(8.dp))
      val choices = listOf<Int?>(null) + WORD_PRESETS + listOf(-1)
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
      ) {
        choices.forEachIndexed { index, choice ->
          val checked =
            when (choice) {
              -1 -> custom
              else -> !custom && words == choice
            }
          ToggleButton(
            checked = checked,
            onCheckedChange = {
              if (choice == -1) {
                custom = true
                customText
                  .toIntOrNull()
                  ?.takeIf { it in 1..MAX_WORDS }
                  ?.let {
                    onSettingsChange(settings.copy(wordsPerBlock = it))
                  }
              } else {
                custom = false
                customText = choice?.toString().orEmpty()
                onSettingsChange(settings.copy(wordsPerBlock = choice))
              }
            },
            modifier =
              Modifier.weight(if (choice == null || choice == -1) 1.6F else 1F).semantics {
                role = Role.RadioButton
              },
            shapes =
              when (index) {
                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                choices.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
              },
          ) {
            Text(
              text =
                when (choice) {
                  null -> stringResource(R.string.read_along_text_sentence)
                  -1 -> stringResource(R.string.read_along_text_custom)
                  else -> choice.toString()
                },
              maxLines = 1,
            )
          }
        }
      }
      if (custom) {
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
          modifier = Modifier.fillMaxWidth(),
          value = customText,
          onValueChange = { text ->
            customText = text.filter { it.isDigit() }.take(3)
            customText
              .toIntOrNull()
              ?.takeIf { it in 1..MAX_WORDS }
              ?.let {
                onSettingsChange(settings.copy(wordsPerBlock = it))
              }
          },
          label = { Text(stringResource(R.string.read_along_text_words_field)) },
          singleLine = true,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
      }
      if (words != null) {
        Spacer(Modifier.height(4.dp))
        Text(
          text = stringResource(R.string.read_along_text_words_explanation),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      Spacer(Modifier.height(24.dp))
      Text(
        text = stringResource(R.string.read_along_text_size),
        style = MaterialTheme.typography.titleMedium,
      )
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text("A", style = MaterialTheme.typography.bodySmall)
        val sliderState =
          rememberSliderState(value = settings.textScale, trackRange = MIN_SCALE..MAX_SCALE)
        SideEffect { sliderState.value = settings.textScale.coerceIn(MIN_SCALE, MAX_SCALE) }
        Slider(
          modifier = Modifier.weight(1F).padding(horizontal = 12.dp),
          state = sliderState,
          onValueChange = {
            val snapped = ((it * 10).roundToInt() / 10F).coerceIn(MIN_SCALE, MAX_SCALE)
            sliderState.value = snapped
            onSettingsChange(settings.copy(textScale = snapped))
          },
        )
        Text("A", style = MaterialTheme.typography.headlineSmall)
        Text(
          modifier = Modifier.width(56.dp),
          text = "${(settings.textScale * 100).roundToInt()}%",
          style = MaterialTheme.typography.bodyMedium,
          textAlign = TextAlign.End,
        )
      }
      Spacer(Modifier.height(16.dp))
      SwitchRow(
        title = stringResource(R.string.read_along_text_highlight_words),
        summary =
          stringResource(
            if (hasWordTimes) R.string.read_along_text_highlight_words_available
            else R.string.read_along_text_highlight_words_missing,
          ),
        checked = settings.highlightWords,
        onCheckedChange = { onSettingsChange(settings.copy(highlightWords = it)) },
      )
      Spacer(Modifier.height(16.dp))
      SwitchRow(
        title = stringResource(R.string.read_along_text_landscape),
        summary = stringResource(R.string.read_along_text_landscape_explanation),
        checked = settings.landscape,
        onCheckedChange = { onSettingsChange(settings.copy(landscape = it)) },
      )
    }
  }
}

@Composable
private fun SwitchRow(
  title: String,
  summary: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1F).padding(end = 16.dp)) {
      Text(text = title, style = MaterialTheme.typography.titleMedium)
      Text(
        text = summary,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    Switch(checked = checked, onCheckedChange = onCheckedChange)
  }
}

/** The block's text, with the word at [wordIndex] lit up when there is one. */
internal fun ReadAlongBlock.textWithWord(
  wordIndex: Int,
  colors: ColorScheme,
): AnnotatedString {
  val word = words.getOrNull(wordIndex) ?: return AnnotatedString(text)
  return buildAnnotatedString {
    append(text)
    addStyle(SpanStyle(color = colors.onPrimary, background = colors.primary), word.start, word.end)
  }
}

/** Material Symbols "text_fields": the button that opens the text options. */
internal val TextOptionsIcon: ImageVector =
  ImageVector.Builder(
      name = "TextFields",
      defaultWidth = 24.dp,
      defaultHeight = 24.dp,
      viewportWidth = 24f,
      viewportHeight = 24f,
    )
    .addPath(
      pathData = addPathNodes("M2.5,4v3h5v12h3V7h5V4H2.5zM21.5,9h-9v3h3v7h3v-7h3V9z"),
      fill = SolidColor(Color.Black),
    )
    .build()

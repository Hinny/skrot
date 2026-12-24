package dev.hinny.skrot.ui.common

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import dev.hinny.skrot.R
import dev.hinny.skrot.data.model.AppLanguage
import dev.hinny.skrot.data.model.Exercise
import dev.hinny.skrot.data.model.MeasurementType
import dev.hinny.skrot.data.model.WeightUnit
import dev.hinny.skrot.domain.Units
import java.util.Locale

/**
 * Which language exercise names are displayed in; set once at the app root from
 * [dev.hinny.skrot.data.prefs.Settings.exerciseNameLanguage] so it can be chosen
 * independently of the app's own UI language.
 */
val LocalExerciseNameLanguage = compositionLocalOf { AppLanguage.SYSTEM }

/** Display name honoring [LocalExerciseNameLanguage], falling back to the UI locale on SYSTEM. */
@Composable
fun Exercise.displayName(): String = when (LocalExerciseNameLanguage.current) {
    AppLanguage.ENGLISH -> nameEn
    AppLanguage.SWEDISH -> nameSv
    AppLanguage.SYSTEM -> if (Locale.getDefault().language == "sv") nameSv else nameEn
}

/** Whether the exercise-name language setting resolves to Swedish right now. */
private fun AppLanguage.isSwedish(): Boolean = when (this) {
    AppLanguage.ENGLISH -> false
    AppLanguage.SWEDISH -> true
    AppLanguage.SYSTEM -> Locale.getDefault().language == "sv"
}

/** Instructions in the exercise-name language; they are exercise content, like the name. */
@Composable
fun Exercise.displayInstructions(): String = instructionsFor(LocalExerciseNameLanguage.current)

/** The cue list in the exercise-name language. */
@Composable
fun Exercise.displayCues(): List<String> = cuesFor(LocalExerciseNameLanguage.current)

/** Non-composable counterpart of [displayInstructions], for code that has the setting in hand. */
fun Exercise.instructionsFor(language: AppLanguage): String =
    if (language.isSwedish()) instructionsSv else instructionsEn

/** Non-composable counterpart of [displayCues]. */
fun Exercise.cuesFor(language: AppLanguage): List<String> =
    if (language.isSwedish()) cuesSv else cuesEn

/**
 * Label for a load input field: the unit you type in, which depends on the
 * exercise as much as on the setting. Machine levels are unit-less and say so;
 * bodyweight loads are an addition to your own weight, hence the leading "+".
 *
 * Distinct from [dev.hinny.skrot.domain.Units.formatLoad], which renders a
 * value that has already been entered.
 */
@Composable
fun loadFieldLabel(measurement: MeasurementType, unit: WeightUnit): String =
    when (measurement) {
        MeasurementType.MACHINE_LEVEL -> stringResource(R.string.level)
        MeasurementType.BODYWEIGHT -> "+${Units.unitLabel(unit)}"
        MeasurementType.WEIGHT_KG -> Units.unitLabel(unit)
    }

/**
 * A session length in words: "45min", "1h 20min". Every summary of how long a
 * workout took reads the same way. The logging screen's live clock is a
 * different thing — it ticks — and keeps its own H:MM:SS shape.
 */
fun formatDuration(ms: Long): String {
    val totalMin = ms / 60_000
    val h = totalMin / 60
    val m = totalMin % 60
    return if (h > 0) "${h}h ${m}min" else "${m}min"
}

/** "Today" / "yesterday" / "N days ago" / "never". */
@Composable
fun lastPerformedText(lastMs: Long?): String {
    if (lastMs == null) return stringResource(R.string.never_performed)
    val days = ((System.currentTimeMillis() - lastMs) / 86_400_000L).toInt()
    return when {
        days <= 0 -> stringResource(R.string.today)
        days == 1 -> stringResource(R.string.yesterday)
        else -> stringResource(R.string.days_ago, days)
    }
}

/**
 * The search box used by every list and picker in the app: a magnifier on the
 * left, and — once there is something to clear — an X on the right, so getting
 * back to the full list is one tap rather than a held backspace.
 */
@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        // Placeholder rather than a label: the hint belongs inside the empty
        // box, not floating above a field you haven't used yet.
        placeholder = { Text(placeholder) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = {
            if (value.isNotEmpty()) {
                IconButton(onClick = { onValueChange("") }) {
                    Icon(Icons.Filled.Close, stringResource(R.string.clear_search))
                }
            }
        },
        singleLine = true,
        modifier = modifier,
    )
}

/** Numeric text field with +/- steppers; big touch targets for tired gym hands. */
@Composable
fun StepperNumberField(
    value: String,
    onValueChange: (String) -> Unit,
    step: Double,
    label: String,
    modifier: Modifier = Modifier,
    integerOnly: Boolean = false,
    fieldWidth: Int = 92,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = {
            val current = value.replace(',', '.').toDoubleOrNull() ?: 0.0
            onValueChange(formatNumber(current - step, integerOnly))
        }) {
            Icon(Icons.Filled.Remove, contentDescription = stringResource(R.string.decrease))
        }
        OutlinedTextField(
            value = value,
            onValueChange = { text ->
                val filtered = text.filter { it.isDigit() || it == '.' || it == ',' || it == '-' }
                onValueChange(filtered)
            },
            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
            keyboardOptions = KeyboardOptions(
                keyboardType = if (integerOnly) KeyboardType.Number else KeyboardType.Decimal
            ),
            singleLine = true,
            modifier = Modifier.width(fieldWidth.dp),
        )
        IconButton(onClick = {
            val current = value.replace(',', '.').toDoubleOrNull() ?: 0.0
            onValueChange(formatNumber(current + step, integerOnly))
        }) {
            Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.increase))
        }
    }
}

fun formatNumber(value: Double, integerOnly: Boolean): String =
    if (integerOnly) value.toLong().toString()
    else Units.formatValue(value)

/** Height of the input box in [CompactNumberField] and [CompactValueButton]. */
private val CompactFieldHeight = 40.dp

/**
 * Tight numeric field for the logging screen: a bordered box with a small label
 * above it. Material3's OutlinedTextField carries far too much padding to fit a
 * load, reps, target, rest and a readable Done button on one phone-width row.
 *
 * With [selectAllOnFocus] the whole number is selected when the field is
 * tapped, so whatever is typed replaces it rather than landing after it — a
 * "60" that becomes "608" is the classic mid-set typo.
 */
@Composable
fun CompactNumberField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    decimal: Boolean = false,
    enabled: Boolean = true,
    selectAllOnFocus: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    // The field owns a TextFieldValue so it can hold a selection; the caller
    // keeps working in plain strings. A text change from the caller's side
    // (filtered input, an accepted suggestion) is shown with the cursor at the
    // end without disturbing our copy until the next edit.
    var state by remember { mutableStateOf(TextFieldValue(value)) }
    val shown = if (state.text == value) state else TextFieldValue(value, TextRange(value.length))
    // The tap that gives focus also places the cursor, through onValueChange,
    // *after* focus was granted — which would undo a selection made on focus.
    // So the first value change after focus that leaves the text alone is
    // taken to be that cursor placement and is turned back into select-all.
    var selectAllPending by remember { mutableStateOf(false) }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
            maxLines = 1,
        )
        BasicTextField(
            value = shown,
            onValueChange = { new ->
                val adjusted =
                    if (selectAllPending && new.text == shown.text) {
                        new.copy(selection = TextRange(0, new.text.length))
                    } else {
                        new
                    }
                selectAllPending = false
                state = adjusted
                if (adjusted.text != value) onValueChange(adjusted.text)
            },
            enabled = enabled,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(
                color = colors.onSurface,
                textAlign = TextAlign.Center,
            ),
            cursorBrush = SolidColor(colors.primary),
            keyboardOptions = KeyboardOptions(
                keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(CompactFieldHeight)
                .border(1.dp, colors.outline, RoundedCornerShape(8.dp))
                .padding(horizontal = 2.dp)
                .onFocusChanged { focus ->
                    if (focus.isFocused && selectAllOnFocus) {
                        state = shown.copy(selection = TextRange(0, shown.text.length))
                        selectAllPending = true
                    } else if (!focus.isFocused) {
                        selectAllPending = false
                    }
                },
            decorationBox = { inner ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { inner() }
            },
        )
    }
}

/**
 * Read-only counterpart of [CompactNumberField]: same footprint, opens a dialog
 * on tap. Used for the target reps and the rest duration.
 */
@Composable
fun CompactValueButton(
    value: String,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
            maxLines = 1,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(CompactFieldHeight)
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                value,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.5f),
                maxLines = 1,
            )
        }
    }
}

/**
 * Empty space left under the last item of a list that has a floating "New …"
 * button, so the list can scroll that item clear of the button: without it the
 * last row sat underneath and could not be tapped. The button is 56 dp tall
 * with a 16 dp margin; the rest is room to spare.
 */
val FabClearance = 96.dp

/**
 * Bottom bar shown when "confirm library edits" is on and there are unsaved
 * changes: Apply writes them, Cancel reverts to the last-confirmed state.
 * Shared by the exercise, program, day and gym editors.
 */
@Composable
fun PendingChangesBar(onApply: () -> Unit, onCancel: () -> Unit) {
    // The window is edge-to-edge (targetSdk 35), so this has to step over the
    // keyboard itself or it ends up underneath it while a field is focused.
    Surface(tonalElevation = 3.dp, shadowElevation = 3.dp, modifier = Modifier.imePadding()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(onClick = onCancel) {
                Text(stringResource(R.string.cancel))
            }
            Spacer(Modifier.width(8.dp))
            Button(onClick = onApply) {
                Text(stringResource(R.string.apply))
            }
        }
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String = stringResource(R.string.ok),
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = { onConfirm(); onDismiss() }) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

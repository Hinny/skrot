package dev.hinny.skrot.ui.exercises

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Redo
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import dev.hinny.skrot.AppContainer
import dev.hinny.skrot.R
import dev.hinny.skrot.data.model.Equipment
import dev.hinny.skrot.data.model.Exercise
import dev.hinny.skrot.data.model.ExerciseGroup
import dev.hinny.skrot.data.model.MeasurementType
import dev.hinny.skrot.data.model.MuscleGroup
import dev.hinny.skrot.data.model.SetType
import dev.hinny.skrot.data.model.SetWithContext
import dev.hinny.skrot.data.model.WeightUnit
import dev.hinny.skrot.data.prefs.Settings
import dev.hinny.skrot.domain.OneRepMax
import dev.hinny.skrot.domain.Units
import dev.hinny.skrot.ui.Routes
import dev.hinny.skrot.ui.charts.LineChart
import dev.hinny.skrot.ui.common.ConfirmDialog
import dev.hinny.skrot.ui.common.EditHistory
import dev.hinny.skrot.ui.common.PendingChangesBar
import dev.hinny.skrot.ui.common.UnsavedChangesGuard
import dev.hinny.skrot.ui.common.displayCues
import dev.hinny.skrot.ui.common.displayInstructions
import dev.hinny.skrot.ui.common.displayName
import dev.hinny.skrot.ui.common.equipmentLabel
import dev.hinny.skrot.ui.common.muscleLabel
import dev.hinny.skrot.ui.containerViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A measurement-type change that would reinterpret what has already been
 * logged: 60 kg on the bench is not level 60 on a machine. Held here until
 * the user says what to do with the old sets.
 */
data class MeasurementConflict(
    val from: MeasurementType,
    val to: MeasurementType,
    val setCount: Int,
    val sessionCount: Int,
)

/** What to do with logged sets whose loads no longer fit the exercise. */
enum class ConflictResolution {
    /** Leave the numbers; they are read as the new type from now on. */
    KEEP_VALUES,

    /** Clear the loads, keep the reps. */
    ZERO_LOADS,

    /** Park the history on a copy of the exercise that keeps the old type. */
    MOVE_HISTORY,
}

@OptIn(ExperimentalCoroutinesApi::class)
class ExerciseDetailViewModel(
    private val container: AppContainer,
    private val exerciseId: Long,
) : ViewModel() {
    private val db = container.db

    /** Set while a measurement-type change is waiting on a decision about the logs. */
    val measurementConflict = MutableStateFlow<MeasurementConflict?>(null)

    /** What to do once the write held up by [measurementConflict] has happened. */
    private var afterConflict: (() -> Unit)? = null

    /** Last-persisted value, as loaded from the database. */
    val exercise = MutableStateFlow<Exercise?>(null)

    /** Working copy shown in the UI; may hold unsaved edits when confirm mode is on. */
    val draft = MutableStateFlow<Exercise?>(null)
    val sets = MutableStateFlow<List<SetWithContext>>(emptyList())
    val groups = MutableStateFlow<List<ExerciseGroup>>(emptyList())
    val gyms = MutableStateFlow<Map<Long, String>>(emptyMap())

    /**
     * Edits go to [draft] and reach the database only on Apply, so a
     * half-renamed exercise is never persisted. The screen derives its own
     * pending flag from draft vs [exercise], which is the same comparison.
     */
    val edits = EditHistory<Exercise>()
    val confirmEdits = edits.confirmEdits
    val revision = edits.revision
    val canUndo = edits.canUndo
    val canRedo = edits.canRedo

    init {
        viewModelScope.launch {
            db.exerciseDao().observeById(exerciseId).collect { e ->
                exercise.value = e
                if (draft.value?.id != e?.id) {
                    draft.value = e
                    edits.clearHistory()
                }
            }
        }
        viewModelScope.launch {
            container.settings.settings.collect { edits.confirmEdits.value = it.confirmLibraryEdits }
        }
        viewModelScope.launch {
            db.sessionDao().observeSetsForExercise(exerciseId).collect { sets.value = it }
        }
        viewModelScope.launch {
            db.exerciseDao().observeGroups().collect { groups.value = it }
        }
        viewModelScope.launch {
            db.gymDao().observeAll().collect { all -> gyms.value = all.associate { it.id to it.name } }
        }
    }

    /**
     * Applies [transform] to the draft, recording an undo step. In auto-apply
     * mode (confirm mode off) this also persists immediately, matching the
     * classic behavior; in confirm mode the change stays pending until
     * [applyChanges].
     */
    fun update(transform: (Exercise) -> Exercise) {
        val current = draft.value ?: return
        val updated = transform(current)
        if (updated == current) return
        edits.push(current)
        draft.value = updated
        if (!confirmEdits.value) persist(updated)
    }

    fun undo() {
        val current = draft.value ?: return
        val previous = edits.undo(current) ?: return
        draft.value = previous
        if (!confirmEdits.value) persist(previous)
    }

    fun redo() {
        val current = draft.value ?: return
        val next = edits.redo(current) ?: return
        draft.value = next
        if (!confirmEdits.value) persist(next)
    }

    /**
     * @param onWritten runs once the draft is on disk. A type change that has
     *   to ask about the logs first defers it until that is settled; backing
     *   out of the change drops it, leaving you on the screen.
     */
    fun applyChanges(onWritten: () -> Unit = {}) {
        val current = draft.value
        if (current == null || current == exercise.value) {
            onWritten()
            return
        }
        persist(current, onWritten)
    }

    fun cancelChanges() {
        draft.value = exercise.value
        edits.clearHistory()
    }

    private fun persist(e: Exercise, onWritten: () -> Unit = {}) {
        val saved = exercise.value
        val logged = sets.value
        if (saved != null && saved.measurementType != e.measurementType && logged.isNotEmpty()) {
            measurementConflict.value = MeasurementConflict(
                from = saved.measurementType,
                to = e.measurementType,
                setCount = logged.size,
                sessionCount = logged.distinctBy { it.sessionId }.size,
            )
            afterConflict = onWritten
            return
        }
        viewModelScope.launch {
            db.exerciseDao().update(e)
            onWritten()
        }
    }

    /**
     * Settles a pending [measurementConflict] and then writes the draft. For
     * [ConflictResolution.MOVE_HISTORY] the copy is named "<name> [copySuffix]"
     * and takes over every past session instance, so charts and records for
     * the old numbers live on there under the type they were logged as.
     */
    fun resolveMeasurementConflict(resolution: ConflictResolution, copySuffix: String) {
        measurementConflict.value ?: return
        val target = draft.value ?: return
        val saved = exercise.value ?: return
        measurementConflict.value = null
        viewModelScope.launch {
            when (resolution) {
                ConflictResolution.KEEP_VALUES -> Unit
                ConflictResolution.ZERO_LOADS -> db.sessionDao().zeroLoadsForExercise(saved.id)
                ConflictResolution.MOVE_HISTORY -> {
                    val copyId = db.exerciseDao().insert(
                        saved.copy(
                            id = 0,
                            nameEn = "${saved.nameEn} $copySuffix",
                            nameSv = "${saved.nameSv} $copySuffix",
                            isCustom = true,
                            nextTimeNote = "",
                        )
                    )
                    db.sessionDao().moveExerciseHistory(from = saved.id, to = copyId)
                }
            }
            db.exerciseDao().update(target)
            afterConflict?.invoke()
            afterConflict = null
        }
    }

    /** Backs out of the type change only; any other pending edits stay pending. */
    fun cancelMeasurementChange() {
        val conflict = measurementConflict.value ?: return
        measurementConflict.value = null
        afterConflict = null
        draft.value = draft.value?.copy(measurementType = conflict.from)
    }

    fun delete(onDone: () -> Unit) {
        viewModelScope.launch {
            exercise.value?.let { db.exerciseDao().delete(it) }
            onDone()
        }
    }

    /** Clones this exercise (prefab or custom) into a new custom exercise. */
    fun clone(nameSuffix: String, onDone: (Long) -> Unit) {
        viewModelScope.launch {
            val source = exercise.value ?: return@launch
            val id = db.exerciseDao().insert(
                source.copy(
                    id = 0,
                    nameEn = "${source.nameEn} $nameSuffix",
                    nameSv = "${source.nameSv} $nameSuffix",
                    isCustom = true,
                    nextTimeNote = "",
                )
            )
            onDone(id)
        }
    }
}

@Composable
fun ExerciseDetailScreen(
    container: AppContainer,
    settings: Settings,
    nav: NavHostController,
    exerciseId: Long,
) {
    val vm = containerViewModel(container, key = "exercise_$exerciseId") { c, _ ->
        ExerciseDetailViewModel(c, exerciseId)
    }
    val saved by vm.exercise.collectAsState()
    val draft by vm.draft.collectAsState()
    val confirmEdits by vm.confirmEdits.collectAsState()
    val canUndo by vm.canUndo.collectAsState()
    val revision by vm.revision.collectAsState()
    val canRedo by vm.canRedo.collectAsState()
    val sets by vm.sets.collectAsState()
    val groups by vm.groups.collectAsState()
    val gyms by vm.gyms.collectAsState()
    val measurementConflict by vm.measurementConflict.collectAsState()
    val e = draft ?: return
    var groupMenu by remember { mutableStateOf(false) }
    var gymFilter by remember { mutableStateOf<Long?>(null) }
    var historyLimit by remember(exerciseId) { mutableIntStateOf(HISTORY_PAGE_SIZE) }
    var confirmDelete by remember { mutableStateOf(false) }

    val isMachine = e.measurementType == MeasurementType.MACHINE_LEVEL
    val nonWarmup = sets.filter { it.set.setType != SetType.WARMUP }
    val chartSets =
        if (isMachine && gymFilter != null) nonWarmup.filter { it.sessionGymId == gymFilter }
        else nonWarmup
    val zone = ZoneId.systemDefault()
    val dateFormat = remember { DateTimeFormatter.ofPattern("yyyy-MM-dd") }
    val unitLabel = Units.unitLabel(settings.unit)
    val hasPendingChanges = confirmEdits && draft != saved

    // Leaving keeps the draft rather than losing it: Done applies it, and Back
    // asks. Once only, so a second tap cannot pop the screen below. A
    // measurement-type question holds the write up: answering it finishes the
    // leave, backing out of it keeps you here, free to try again.
    var leaving by remember { mutableStateOf(false) }
    LaunchedEffect(measurementConflict) {
        if (measurementConflict != null) leaving = false
    }
    val saveAndLeave = {
        if (!leaving) {
            leaving = true
            vm.applyChanges { nav.popBackStack() }
        }
    }
    UnsavedChangesGuard(
        hasPendingChanges = hasPendingChanges,
        onSave = saveAndLeave,
        onDiscard = {
            vm.cancelChanges()
            nav.popBackStack()
        },
    )

    Column(Modifier.fillMaxSize()) {
    LazyColumn(
        modifier = Modifier
            .weight(1f)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Actions on their own row, name below at full width: the same shape
        // the program, day and gym editors use.
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 12.dp),
            ) {
                if (e.isCustom) {
                    IconButton(onClick = { vm.undo() }, enabled = canUndo) {
                        Icon(Icons.Filled.Undo, stringResource(R.string.undo))
                    }
                    IconButton(onClick = { vm.redo() }, enabled = canRedo) {
                        Icon(Icons.Filled.Redo, stringResource(R.string.redo))
                    }
                }
                val copySuffix = stringResource(R.string.clone_suffix)
                IconButton(onClick = {
                    vm.clone(copySuffix) { id -> nav.navigate(Routes.exercise(id)) }
                }) {
                    Icon(Icons.Filled.ContentCopy, stringResource(R.string.clone_exercise))
                }
                if (e.isCustom) {
                    // This one takes the logged sets with it, so unlike a body
                    // measurement or a session there is nothing to undo it with.
                    IconButton(onClick = { confirmDelete = true }) {
                        Icon(Icons.Filled.Delete, stringResource(R.string.delete))
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = saveAndLeave) {
                    Text(stringResource(R.string.done))
                }
            }
        }
        item {
            val initialName = e.displayName()
            var name by remember(e.id, revision) { mutableStateOf(initialName) }
            OutlinedTextField(
                value = if (e.isCustom) name else e.displayName(),
                onValueChange = {
                    name = it
                    vm.update { ex -> ex.copy(nameEn = it, nameSv = it) }
                },
                // Built-ins are read-only, but keep the same field so a name
                // reads identically wherever it appears.
                readOnly = !e.isCustom,
                label = { Text(stringResource(R.string.name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // Built-in exercises are locked: clone one to get an editable copy.
        if (!e.isCustom) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        stringResource(R.string.builtin_locked_hint),
                        modifier = Modifier.padding(10.dp),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        // Measurement type — editable for custom exercises only
        item {
            Text(stringResource(R.string.measurement_type), style = MaterialTheme.typography.titleSmall)
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                FilterChip(
                    selected = e.measurementType == MeasurementType.WEIGHT_KG,
                    enabled = e.isCustom,
                    onClick = { vm.update { it.copy(measurementType = MeasurementType.WEIGHT_KG) } },
                    label = { Text(stringResource(R.string.measurement_weight)) },
                )
                FilterChip(
                    selected = e.measurementType == MeasurementType.MACHINE_LEVEL,
                    enabled = e.isCustom,
                    onClick = { vm.update { it.copy(measurementType = MeasurementType.MACHINE_LEVEL) } },
                    label = { Text(stringResource(R.string.measurement_level)) },
                )
                FilterChip(
                    selected = e.measurementType == MeasurementType.BODYWEIGHT,
                    enabled = e.isCustom,
                    onClick = { vm.update { it.copy(measurementType = MeasurementType.BODYWEIGHT) } },
                    label = { Text(stringResource(R.string.measurement_bodyweight)) },
                )
            }
        }

        // Muscle groups: one primary + any number of secondary
        item {
            Text(stringResource(R.string.primary_muscle), style = MaterialTheme.typography.titleSmall)
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                MuscleGroup.entries.forEach { m ->
                    FilterChip(
                        selected = e.muscleGroup == m,
                        enabled = e.isCustom,
                        onClick = {
                            vm.update { ex ->
                                ex.copy(muscleGroup = m, secondaryMuscles = ex.secondaryMuscles - m)
                            }
                        },
                        label = { Text(muscleLabel(m)) },
                    )
                }
            }
        }
        item {
            Text(stringResource(R.string.secondary_muscles), style = MaterialTheme.typography.titleSmall)
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                MuscleGroup.entries.filter { it != e.muscleGroup }.forEach { m ->
                    FilterChip(
                        selected = m in e.secondaryMuscles,
                        enabled = e.isCustom,
                        onClick = {
                            vm.update { ex ->
                                ex.copy(
                                    secondaryMuscles =
                                        if (m in ex.secondaryMuscles) ex.secondaryMuscles - m
                                        else ex.secondaryMuscles + m
                                )
                            }
                        },
                        label = { Text(muscleLabel(m)) },
                    )
                }
            }
        }

        // Equipment: any number of pieces can be required at once
        item {
            Text(stringResource(R.string.equipment), style = MaterialTheme.typography.titleSmall)
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                Equipment.entries.forEach { eq ->
                    FilterChip(
                        selected = eq in e.equipment,
                        enabled = e.isCustom,
                        onClick = {
                            vm.update { ex ->
                                ex.copy(
                                    equipment =
                                        if (eq in ex.equipment) ex.equipment - eq
                                        else ex.equipment + eq
                                )
                            }
                        },
                        label = { Text(equipmentLabel(eq)) },
                    )
                }
            }
        }

        if (e.measurementType == MeasurementType.BODYWEIGHT) {
            item {
                var factorText by remember(e.id, revision) { mutableStateOf(e.bodyweightFactor.toString()) }
                OutlinedTextField(
                    value = factorText,
                    onValueChange = {
                        factorText = it.filter(Char::isDigit)
                        factorText.toIntOrNull()?.let { f ->
                            vm.update { ex -> ex.copy(bodyweightFactor = f.coerceIn(0, 200)) }
                        }
                    },
                    label = { Text(stringResource(R.string.bodyweight_factor)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    enabled = e.isCustom,
                )
            }
        }

        item {
            var incText by remember(e.id) {
                mutableStateOf(e.progressionIncrement?.let(Units::formatValue) ?: "")
            }
            OutlinedTextField(
                value = incText,
                onValueChange = { text ->
                    incText = text.filter { it.isDigit() || it == '.' || it == ',' }
                    vm.update {
                        it.copy(progressionIncrement = incText.replace(',', '.').toDoubleOrNull())
                    }
                },
                label = { Text(stringResource(R.string.progression_increment_override)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                enabled = e.isCustom,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // Interchangeable-exercise group
        item {
            Text(stringResource(R.string.exercise_group), style = MaterialTheme.typography.titleSmall)
            OutlinedButton(onClick = { groupMenu = true }, enabled = e.isCustom) {
                Text(
                    groups.find { it.id == e.groupId }
                        ?.let { if (Locale.getDefault().language == "sv") it.nameSv else it.nameEn }
                        ?: stringResource(R.string.no_group)
                )
            }
            DropdownMenu(expanded = groupMenu, onDismissRequest = { groupMenu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.no_group)) },
                    onClick = { vm.update { it.copy(groupId = null) }; groupMenu = false },
                )
                groups.forEach { g ->
                    DropdownMenuItem(
                        text = {
                            Text(if (Locale.getDefault().language == "sv") g.nameSv else g.nameEn)
                        },
                        onClick = { vm.update { it.copy(groupId = g.id) }; groupMenu = false },
                    )
                }
            }
        }

        item {
            var noteText by remember(e.id, revision) { mutableStateOf(e.nextTimeNote) }
            OutlinedTextField(
                value = noteText,
                onValueChange = { noteText = it; vm.update { ex -> ex.copy(nextTimeNote = it) } },
                label = { Text(stringResource(R.string.next_time_note)) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            var notesText by remember(e.id, revision) { mutableStateOf(e.notes) }
            OutlinedTextField(
                value = notesText,
                onValueChange = { notesText = it; vm.update { ex -> ex.copy(notes = it) } },
                label = { Text(stringResource(R.string.notes)) },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // How to do it, and the three-line version of the same. Built-ins
        // ship theirs; a custom exercise gets whatever you write here, which
        // is also what the coach reads out if that is switched on.
        item {
            Text(stringResource(R.string.instructions), style = MaterialTheme.typography.titleSmall)
            if (e.isCustom) {
                var instructionsText by remember(e.id, revision) { mutableStateOf(e.instructionsEn) }
                OutlinedTextField(
                    value = instructionsText,
                    onValueChange = {
                        instructionsText = it
                        vm.update { ex -> ex.copy(instructionsEn = it, instructionsSv = it) }
                    },
                    label = { Text(stringResource(R.string.instructions_hint)) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                var cuesText by remember(e.id, revision) {
                    mutableStateOf(e.cuesEn.joinToString("\n"))
                }
                OutlinedTextField(
                    value = cuesText,
                    onValueChange = { text ->
                        cuesText = text
                        val cues = text.lines()
                            .map(String::trim)
                            .filter(String::isNotBlank)
                            .take(Exercise.MAX_CUES)
                        vm.update { ex -> ex.copy(cuesEn = cues, cuesSv = cues) }
                    },
                    label = { Text(stringResource(R.string.cues_hint, Exercise.MAX_CUES)) },
                    minLines = Exercise.MAX_CUES,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                val instructions = e.displayInstructions()
                val cues = e.displayCues()
                if (instructions.isBlank() && cues.isEmpty()) {
                    Text(
                        stringResource(R.string.no_instructions),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    if (instructions.isNotBlank()) {
                        Text(instructions, style = MaterialTheme.typography.bodyMedium)
                    }
                    cues.forEach { cue ->
                        Text("• $cue", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        // Best set + charts
        item {
            val best = chartSets.maxByOrNull {
                when (e.measurementType) {
                    MeasurementType.BODYWEIGHT -> it.set.load * 1000 + it.set.reps
                    else -> it.set.load
                }
            }
            if (best != null) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(stringResource(R.string.best_set), style = MaterialTheme.typography.titleSmall)
                        Text(
                            formatSet(best, e.measurementType, settings.unit),
                            style = MaterialTheme.typography.titleLarge,
                        )
                    }
                }
            }
        }

        item {
            // Per-gym history filter is gated on equipment: anything gym-bound
            // (i.e. not equipment-free) can differ between gyms.
            val gymScoped = e.equipment.any { it != Equipment.NONE } || isMachine
            if (gymScoped && gyms.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    FilterChip(
                        selected = gymFilter == null,
                        onClick = { gymFilter = null },
                        label = { Text(stringResource(R.string.all_gyms)) },
                    )
                    gyms.forEach { (id, name) ->
                        FilterChip(
                            selected = gymFilter == id,
                            onClick = { gymFilter = id },
                            label = { Text(name) },
                        )
                    }
                }
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(stringResource(R.string.load_over_time), style = MaterialTheme.typography.titleSmall)
                    LineChart(
                        points = chartSets.groupBy { it.sessionId }.map { (_, s) ->
                            s.first().sessionDate to s.maxOf {
                                if (e.measurementType == MeasurementType.BODYWEIGHT &&
                                    s.none { x -> x.set.load > 0 }
                                ) it.set.reps.toDouble() else it.set.load
                            }
                        },
                        valueFormatter = { Units.formatValue(it) },
                    )
                }
            }
        }

        if (e.measurementType == MeasurementType.WEIGHT_KG) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(stringResource(R.string.estimated_1rm), style = MaterialTheme.typography.titleSmall)
                        LineChart(
                            points = chartSets.groupBy { it.sessionId }.mapNotNull { (_, s) ->
                                val best = s.mapNotNull {
                                    OneRepMax.epley(it.set.load, it.set.reps)
                                }.maxOrNull() ?: return@mapNotNull null
                                s.first().sessionDate to best
                            },
                            valueFormatter = {
                                Units.formatValue(
                                    Units.toDisplay(it, settings.unit, MeasurementType.WEIGHT_KG)
                                )
                            },
                        )
                    }
                }
            }
        }

        // Full history (all logged sets, warmups included). Years of logging is
        // hundreds of cards under the charts, so it arrives a page at a time.
        val bySession = sets.groupBy { it.sessionId }.entries.sortedByDescending { it.value.first().sessionDate }
        item {
            Text(
                if (bySession.isEmpty()) stringResource(R.string.history)
                else stringResource(R.string.history_with_count, bySession.size),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        val visibleSessions = bySession.take(historyLimit)
        items(visibleSessions.size) { i ->
            val (_, sessionSets) = visibleSessions[i].toPair()
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Row {
                        Text(
                            Instant.ofEpochMilli(sessionSets.first().sessionDate)
                                .atZone(zone).toLocalDate().format(dateFormat),
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f),
                        )
                        sessionSets.first().sessionGymId?.let { gymId ->
                            Text(
                                gyms[gymId] ?: "",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                    sessionSets.sortedBy { it.set.position }.forEach { s ->
                        Row {
                            Text(
                                when (s.set.setType) {
                                    SetType.WARMUP -> stringResource(R.string.set_marker_warmup)
                                    SetType.DROP_SET -> stringResource(R.string.set_marker_drop)
                                    SetType.FAILURE -> stringResource(R.string.set_marker_failure)
                                    SetType.STANDARD -> ""
                                },
                                modifier = Modifier.width(24.dp),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text(
                                formatSet(s, e.measurementType, settings.unit),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
        }
        if (bySession.size > visibleSessions.size) {
            item {
                TextButton(
                    onClick = { historyLimit += HISTORY_PAGE_SIZE },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        stringResource(
                            R.string.show_more_count,
                            bySession.size - visibleSessions.size,
                        )
                    )
                }
            }
        }
        item { Spacer(Modifier.height(40.dp)) }
    }

    if (hasPendingChanges) {
        PendingChangesBar(onApply = { vm.applyChanges() }, onCancel = { vm.cancelChanges() })
    }
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = stringResource(R.string.delete_exercise),
            text = stringResource(R.string.delete_exercise_confirm, e.displayName()),
            confirmLabel = stringResource(R.string.delete),
            onConfirm = { vm.delete { nav.popBackStack() } },
            onDismiss = { confirmDelete = false },
        )
    }
    measurementConflict?.let { conflict ->
        MeasurementConflictDialog(
            exercise = e,
            conflict = conflict,
            onResolve = { resolution, suffix -> vm.resolveMeasurementConflict(resolution, suffix) },
            onCancel = { vm.cancelMeasurementChange() },
        )
    }
}

@Composable
private fun measurementLabel(type: MeasurementType): String = stringResource(
    when (type) {
        MeasurementType.WEIGHT_KG -> R.string.measurement_weight
        MeasurementType.MACHINE_LEVEL -> R.string.measurement_level
        MeasurementType.BODYWEIGHT -> R.string.measurement_bodyweight
    }
)

/**
 * Asked when a custom exercise's measurement type changes and sets have been
 * logged under the old one. Each way out is a button with what it does under
 * it; Cancel puts the type back and leaves the logs alone.
 */
@Composable
private fun MeasurementConflictDialog(
    exercise: Exercise,
    conflict: MeasurementConflict,
    onResolve: (ConflictResolution, copySuffix: String) -> Unit,
    onCancel: () -> Unit,
) {
    val copySuffix = stringResource(R.string.measurement_copy_suffix, measurementLabel(conflict.from))

    @Composable
    fun Choice(title: String, body: String, resolution: ConflictResolution) {
        TextButton(
            onClick = { onResolve(resolution, copySuffix) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.fillMaxWidth()) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(
                    body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.measurement_conflict_title)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                Text(
                    stringResource(
                        R.string.measurement_conflict_body,
                        conflict.setCount,
                        conflict.sessionCount,
                        measurementLabel(conflict.from),
                        measurementLabel(conflict.to),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Choice(
                    stringResource(R.string.measurement_conflict_keep),
                    stringResource(R.string.measurement_conflict_keep_body),
                    ConflictResolution.KEEP_VALUES,
                )
                Choice(
                    stringResource(R.string.measurement_conflict_zero),
                    stringResource(R.string.measurement_conflict_zero_body),
                    ConflictResolution.ZERO_LOADS,
                )
                Choice(
                    stringResource(R.string.measurement_conflict_move),
                    stringResource(
                        R.string.measurement_conflict_move_body,
                        "${exercise.displayName()} $copySuffix",
                    ),
                    ConflictResolution.MOVE_HISTORY,
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/** Sessions of history revealed at a time under the charts. */
private const val HISTORY_PAGE_SIZE = 10

private fun formatSet(
    s: SetWithContext,
    measurement: MeasurementType,
    unit: WeightUnit,
): String = when (measurement) {
    MeasurementType.MACHINE_LEVEL -> "L${s.set.load.toInt()} × ${s.set.reps}"
    MeasurementType.BODYWEIGHT ->
        if (s.set.load != 0.0) {
            val display = Units.toDisplay(s.set.load, unit, measurement)
            val sign = if (s.set.load > 0) "+" else ""
            "$sign${Units.formatValue(display)} × ${s.set.reps}"
        } else "${s.set.reps} reps"

    MeasurementType.WEIGHT_KG ->
        "${Units.formatLoad(s.set.load, unit, measurement)} × ${s.set.reps}"
}

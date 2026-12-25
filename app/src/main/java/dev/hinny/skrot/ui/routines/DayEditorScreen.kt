package dev.hinny.skrot.ui.routines

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Redo
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import dev.hinny.skrot.data.model.DayWithContent
import dev.hinny.skrot.data.model.Exercise
import dev.hinny.skrot.data.model.MeasurementType
import dev.hinny.skrot.data.model.PlannedExercise
import dev.hinny.skrot.data.model.PlannedExerciseWithDetails
import dev.hinny.skrot.data.model.PlannedSet
import dev.hinny.skrot.data.model.SetType
import dev.hinny.skrot.data.prefs.Settings
import dev.hinny.skrot.domain.Units
import dev.hinny.skrot.ui.common.ExercisePickerDialog
import dev.hinny.skrot.ui.common.ReorderHandle
import dev.hinny.skrot.ui.common.ReorderLockButton
import dev.hinny.skrot.ui.common.ReorderState
import dev.hinny.skrot.ui.common.rememberReorderLock
import dev.hinny.skrot.ui.common.rememberReorderState
import dev.hinny.skrot.ui.common.reorderableRow
import dev.hinny.skrot.ui.common.NewExercise
import dev.hinny.skrot.ui.common.EditHistory
import dev.hinny.skrot.ui.common.PendingChangesBar
import dev.hinny.skrot.ui.common.UnsavedChangesGuard
import dev.hinny.skrot.ui.common.loadFieldLabel
import dev.hinny.skrot.ui.common.displayName
import dev.hinny.skrot.ui.common.vector
import dev.hinny.skrot.ui.containerViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

/**
 * Target reps for a freshly planned set: the bottom of the old 8-12 default, the
 * reps you have to reach before the load goes up.
 */
private const val DEFAULT_TARGET_REPS = 8

/** Sets a freshly added exercise starts with. */
private const val NEW_EXERCISE_SETS = 3

class DayEditorViewModel(
    private val container: AppContainer,
    private val dayId: Long,
) : ViewModel() {
    private val db = container.db
    val day = MutableStateFlow<DayWithContent?>(null)
    val allExercises = MutableStateFlow<List<Exercise>>(emptyList())

    /**
     * Edits go to a draft and reach the database only on Apply. Nothing is
     * written while you rearrange a day, which is what makes Cancel free and
     * -- more to the point -- keeps a removed exercise from cascading its
     * per-gym overrides away before you have decided to keep the removal.
     */
    val edits = EditHistory<DayWithContent>()
    val confirmEdits = edits.confirmEdits
    val hasPendingChanges = edits.hasPendingChanges
    val canUndo = edits.canUndo
    val canRedo = edits.canRedo
    val revision = edits.revision

    /** Ids for rows that exist only in the draft so far; always negative. */
    private var nextTempId = -1L

    init {
        viewModelScope.launch {
            db.routineDao().observeDayWithContent(dayId).collect { fresh ->
                // The database is the baseline. Its emissions are adopted into
                // the draft only until the first edit; after that the draft is
                // what the screen shows, and the writes Apply makes would
                // otherwise bounce back and clobber later edits.
                edits.rebaseline(fresh)
                if (!edits.hasPendingChanges.value && !edits.canUndo.value) {
                    day.value = fresh
                }
                edits.refresh(day.value)
            }
        }
        viewModelScope.launch {
            container.observeExercises().collect { allExercises.value = it }
        }
        viewModelScope.launch {
            container.settings.settings.collect {
                edits.confirmEdits.value = it.confirmLibraryEdits
                if (!it.confirmLibraryEdits) applyChanges()
                edits.refresh(day.value)
            }
        }
    }

    /** Applies [transform] to the draft, recording one undo step. */
    private fun edit(transform: (DayWithContent) -> DayWithContent) {
        val current = day.value ?: return
        val updated = transform(current)
        if (updated == current) return
        edits.push(current)
        day.value = updated
        edits.refresh(updated)
        if (!confirmEdits.value) applyChanges()
    }

    private fun editExercise(
        peId: Long,
        transform: (PlannedExerciseWithDetails) -> PlannedExerciseWithDetails,
    ) = edit { content ->
        content.copy(
            exercises = content.exercises.map {
                if (it.planned.id == peId) transform(it) else it
            }
        )
    }

    /** Throws the draft away. Nothing was written, so there is nothing to undo. */
    fun cancelChanges() {
        day.value = edits.baseline
        edits.clearHistory()
        edits.refresh(edits.baseline)
    }

    fun undo() {
        val current = day.value ?: return
        val previous = edits.undo(current) ?: return
        day.value = previous
        edits.refresh(previous)
        if (!confirmEdits.value) applyChanges()
    }

    fun redo() {
        val current = day.value ?: return
        val next = edits.redo(current) ?: return
        day.value = next
        edits.refresh(next)
        if (!confirmEdits.value) applyChanges()
    }

    /**
     * Writes the draft as a diff against the baseline: planned exercises and
     * sets the draft dropped are deleted, the ones it invented (negative ids)
     * are inserted, the rest updated. Deletion happens here and only here, so
     * a removal you cancel never cascades.
     *
     * @param onWritten runs once the draft is on disk; leaving the screen any
     *   earlier would cancel the write along with this ViewModel
     */
    fun applyChanges(onWritten: () -> Unit = {}) {
        // One write at a time, each diffing the draft as it is by then against
        // what the last one wrote: auto-apply mode writes on every change, and
        // two overlapping writes would each insert the same new rows.
        viewModelScope.launch {
            edits.writeLock.withLock { write() }
            onWritten()
        }
    }

    private suspend fun write() {
        val content = day.value ?: return
        val baseline = edits.baseline
        if (content == baseline) return
        // Only rows the draft invented need their real ids read back; a plain
        // field edit must not re-read the day (auto-apply mode writes on every
        // keystroke, and reloading under the cursor loses input).
        val hasNewRows = content.exercises.any { pe ->
            pe.planned.id <= 0 || pe.sets.any { it.id <= 0 }
        } || (baseline?.exercises?.size ?: 0) != content.exercises.size
        val dao = db.routineDao()
        dao.updateDay(content.day)

        val old = baseline?.exercises ?: emptyList()
        for (gone in old) {
            if (content.exercises.none { it.planned.id == gone.planned.id }) {
                dao.plannedExerciseById(gone.planned.id)
                    ?.let { dao.deletePlannedExercise(it) }
            }
        }
        for (pe in content.exercises) {
            val realId = if (pe.planned.id > 0) {
                dao.updatePlannedExercise(pe.planned)
                pe.planned.id
            } else {
                dao.insertPlannedExercise(pe.planned.copy(id = 0, dayId = dayId))
            }
            val oldSets = old.find { it.planned.id == pe.planned.id }?.sets ?: emptyList()
            for (goneSet in oldSets) {
                if (pe.sets.none { it.id == goneSet.id }) dao.deletePlannedSet(goneSet)
            }
            pe.sortedSets.forEachIndexed { position, set ->
                val row = set.copy(plannedExerciseId = realId, position = position)
                if (row.id > 0) dao.updatePlannedSet(row) else dao.insertPlannedSet(row.copy(id = 0))
            }
        }
        if (hasNewRows) {
            val fresh = dao.dayWithContent(dayId)
            day.value = fresh
            edits.rebaseline(fresh)
            edits.clearHistory()
        } else {
            edits.rebaseline(content)
        }
    }

    fun updateDayFields(name: String? = null, description: String? = null) = edit { content ->
        content.copy(
            day = content.day.copy(
                name = name ?: content.day.name,
                description = description ?: content.day.description,
            )
        )
    }

    fun updateIcon(icon: dev.hinny.skrot.data.model.ProgramIcon) = edit { content ->
        content.copy(day = content.day.copy(icon = icon))
    }

    /** Adds an exercise as a new block, or into an existing block (superset). */
    fun addExercise(exercise: Exercise, intoBlockPos: Int? = null) {
        viewModelScope.launch {
            val restSec = container.settingsNow().defaultRestSec
            edit { content ->
                val blockPos: Int
                val inBlockPos: Int
                if (intoBlockPos != null) {
                    blockPos = intoBlockPos
                    inBlockPos = (content.exercises
                        .filter { it.planned.blockPos == intoBlockPos }
                        .maxOfOrNull { it.planned.inBlockPos } ?: -1) + 1
                } else {
                    blockPos = (content.exercises.maxOfOrNull { it.planned.blockPos } ?: -1) + 1
                    inBlockPos = 0
                }
                val peId = nextTempId--
                content.copy(
                    exercises = content.exercises + PlannedExerciseWithDetails(
                        planned = PlannedExercise(
                            id = peId,
                            dayId = dayId,
                            exerciseId = exercise.id,
                            blockPos = blockPos,
                            inBlockPos = inBlockPos,
                        ),
                        exercise = exercise,
                        sets = (0 until NEW_EXERCISE_SETS).map { i ->
                            PlannedSet(
                                id = nextTempId--,
                                plannedExerciseId = peId,
                                position = i,
                                targetRepsMin = DEFAULT_TARGET_REPS,
                                restSec = restSec,
                            )
                        },
                    )
                )
            }
        }
    }

    fun removeExercise(pe: PlannedExerciseWithDetails) = edit { content ->
        content.copy(exercises = content.exercises.filterNot { it.planned.id == pe.planned.id })
    }

    fun moveBlock(from: Int, to: Int) = edit { content ->
        val blocks = content.blocks
        if (from !in blocks.indices || to !in blocks.indices || from == to) return@edit content
        val reordered = blocks.toMutableList()
        reordered.add(to, reordered.removeAt(from))
        val moved = reordered.flatMapIndexed { newPos: Int, block: List<PlannedExerciseWithDetails> ->
            block.map { it.copy(planned = it.planned.copy(blockPos = newPos)) }
        }
        content.copy(exercises = moved)
    }

    /** Merges this block into the previous one (creates/extends a superset). */
    fun linkWithPrevious(blockPos: Int) = edit { content ->
        val blocks = content.blocks
        val index = blocks.indexOfFirst { it.first().planned.blockPos == blockPos }
        if (index <= 0) return@edit content
        val previous = blocks[index - 1]
        val targetBlock = previous.first().planned.blockPos
        val startInBlock = (previous.maxOfOrNull { it.planned.inBlockPos } ?: -1) + 1
        val movedIds = blocks[index].map { it.planned.id }
        content.copy(
            exercises = content.exercises.map { pe ->
                val i = movedIds.indexOf(pe.planned.id)
                if (i < 0) pe
                else pe.copy(
                    planned = pe.planned.copy(
                        blockPos = targetBlock,
                        inBlockPos = startInBlock + i,
                    )
                )
            }
        )
    }

    /** Splits an exercise out of its superset into its own block. */
    fun unlink(pe: PlannedExerciseWithDetails) = edit { content ->
        val maxBlock = content.exercises.maxOfOrNull { it.planned.blockPos } ?: 0
        content.copy(
            exercises = content.exercises.map {
                if (it.planned.id == pe.planned.id) {
                    it.copy(planned = it.planned.copy(blockPos = maxBlock + 1, inBlockPos = 0))
                } else {
                    it
                }
            }
        )
    }

    fun addSet(pe: PlannedExerciseWithDetails) {
        viewModelScope.launch {
            val restSec = container.settingsNow().defaultRestSec
            editExercise(pe.planned.id) { current ->
                val last = current.sortedSets.lastOrNull()
                val new = last?.copy(id = nextTempId--, position = last.position + 1)
                    ?: PlannedSet(
                        id = nextTempId--,
                        plannedExerciseId = current.planned.id,
                        position = 0,
                        targetRepsMin = DEFAULT_TARGET_REPS,
                        restSec = restSec,
                    )
                current.copy(sets = current.sets + new)
            }
        }
    }

    fun updateSet(set: PlannedSet) = editExercise(set.plannedExerciseId) { pe ->
        pe.copy(sets = pe.sets.map { if (it.id == set.id) set else it })
    }

    /**
     * Reorders a set within its exercise. Takes the exercise by id and re-reads
     * it from the current draft rather than trusting a captured snapshot, the
     * same way [moveBlock] does — the drag state outlives several emissions of
     * the list it is reordering.
     */
    fun moveSet(plannedExerciseId: Long, from: Int, to: Int) =
        editExercise(plannedExerciseId) { pe ->
            val sets = pe.sortedSets
            if (from !in sets.indices || to !in sets.indices || from == to) return@editExercise pe
            val reordered = sets.toMutableList()
            reordered.add(to, reordered.removeAt(from))
            pe.copy(sets = reordered.mapIndexed { newPos, s -> s.copy(position = newPos) })
        }

    fun removeSet(set: PlannedSet) = editExercise(set.plannedExerciseId) { pe ->
        pe.copy(sets = pe.sets.filterNot { it.id == set.id })
    }

    fun createCustomExercise(new: NewExercise, onCreated: (Exercise) -> Unit) {
        viewModelScope.launch {
            val id = container.db.exerciseDao().insert(
                Exercise(
                    nameEn = new.name,
                    nameSv = new.name,
                    muscleGroup = new.muscle,
                    equipment = new.equipment,
                    measurementType = new.measurement,
                    isCustom = true,
                )
            )
            container.db.exerciseDao().byId(id)?.let(onCreated)
        }
    }
}

@Composable
fun DayEditorScreen(
    container: AppContainer,
    settings: Settings,
    nav: NavHostController,
    dayId: Long,
) {
    val vm = containerViewModel(container, key = "day_$dayId") { c, _ ->
        DayEditorViewModel(c, dayId)
    }
    val content by vm.day.collectAsState()
    val exercises by vm.allExercises.collectAsState()
    val hasPendingChanges by vm.hasPendingChanges.collectAsState()
    val canUndo by vm.canUndo.collectAsState()
    val canRedo by vm.canRedo.collectAsState()
    val revision by vm.revision.collectAsState()
    val d = content ?: return
    var pickerTarget by remember { mutableStateOf<Int?>(-1) } // -1 closed, null new block, else block
    var showIconPicker by remember { mutableStateOf(false) }
    // Keyed on the revision too, so a field adopts the rolled-back value
    // instead of going on showing what was typed before an undo.
    var name by remember(d.day.id, revision) { mutableStateOf(d.day.name) }
    var description by remember(d.day.id, revision) { mutableStateOf(d.day.description) }
    val blockReorder = rememberReorderState { from, to -> vm.moveBlock(from, to) }
    val orderLocked = rememberReorderLock(settings.listsLockedByDefault)

    // Leaving keeps the draft rather than losing it: Done applies it, and Back
    // asks. Once only, so a second tap cannot pop the screen below.
    var leaving by remember { mutableStateOf(false) }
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
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { vm.undo() }, enabled = canUndo) {
                    Icon(Icons.Filled.Undo, stringResource(R.string.undo))
                }
                IconButton(onClick = { vm.redo() }, enabled = canRedo) {
                    Icon(Icons.Filled.Redo, stringResource(R.string.redo))
                }
                ReorderLockButton(orderLocked)
                TextButton(onClick = saveAndLeave) {
                    Text(stringResource(R.string.done))
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { showIconPicker = true }) {
                    Icon(
                        (d.day.icon ?: dev.hinny.skrot.data.model.ProgramIcon.BARBELL).vector(),
                        stringResource(R.string.icon),
                    )
                }
                Spacer(Modifier.width(4.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; vm.updateDayFields(name = it) },
                    label = { Text(stringResource(R.string.name)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        item {
            OutlinedTextField(
                value = description,
                onValueChange = { description = it; vm.updateDayFields(description = it) },
                label = { Text(stringResource(R.string.description)) },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        val blocks = d.blocks
        items(blocks.size) { blockIndex ->
            val block = blocks[blockIndex]
            val blockPos = block.first().planned.blockPos
            Card(
                Modifier
                    .fillMaxWidth()
                    .then(
                        if (orderLocked.value) Modifier
                        else Modifier.reorderableRow(blockReorder, blockIndex, blocks.size)
                    )
            ) {
                Column(Modifier.padding(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!orderLocked.value) {
                            ReorderHandle(blockReorder, blockIndex, blocks.size)
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (block.size > 1) stringResource(R.string.superset)
                            else stringResource(R.string.exercise),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        if (blockIndex > 0) {
                            TextButton(onClick = { vm.linkWithPrevious(blockPos) }) {
                                Text(stringResource(R.string.link_superset))
                            }
                        }
                    }
                    block.forEach { pe ->
                        // Keyed by the exercise, not by its slot: reordering
                        // blocks otherwise leaves an editor holding the drag
                        // state of whichever exercise used to sit here.
                        key(pe.planned.id) {
                            PlannedExerciseEditor(
                                pe = pe,
                                settings = settings,
                                inSuperset = block.size > 1,
                                orderLocked = orderLocked.value,
                                vm = vm,
                            )
                        }
                    }
                    TextButton(onClick = { pickerTarget = blockPos }) {
                        Text(stringResource(R.string.add_superset_exercise))
                    }
                }
            }
        }

        item {
            OutlinedButton(
                onClick = { pickerTarget = null },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.add_exercise)) }
            Spacer(Modifier.height(60.dp))
        }
    }

    if (hasPendingChanges) {
        PendingChangesBar(onApply = { vm.applyChanges() }, onCancel = { vm.cancelChanges() })
    }
    }

    if (showIconPicker) {
        IconPickerDialog(
            onPick = { icon ->
                vm.updateIcon(icon)
                showIconPicker = false
            },
            onDismiss = { showIconPicker = false },
        )
    }

    if (pickerTarget != -1 || pickerTarget == null) {
        // pickerTarget: null = add as new block; >= 0 = add into that block
        val target = pickerTarget
        if (target == null || target >= 0) {
            ExercisePickerDialog(
                exercises = exercises,
                onPick = {
                    vm.addExercise(it, target)
                    pickerTarget = -1
                },
                onCreate = { new ->
                    vm.createCustomExercise(new) { created ->
                        vm.addExercise(created, target)
                    }
                    pickerTarget = -1
                },
                onDismiss = { pickerTarget = -1 },
            )
        }
    }
}

@Composable
private fun PlannedExerciseEditor(
    pe: PlannedExerciseWithDetails,
    settings: Settings,
    inSuperset: Boolean,
    orderLocked: Boolean,
    vm: DayEditorViewModel,
) {
    val setReorder = rememberReorderState { from, to -> vm.moveSet(pe.planned.id, from, to) }

    Column(Modifier.padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                pe.exercise.displayName(),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            if (inSuperset) {
                TextButton(onClick = { vm.unlink(pe) }) {
                    Text(stringResource(R.string.unlink))
                }
            }
            IconButton(onClick = { vm.removeExercise(pe) }) {
                Icon(Icons.Filled.Delete, stringResource(R.string.delete))
            }
        }
        val sets = pe.sortedSets
        sets.forEachIndexed { index, set ->
            PlannedSetRow(
                set = set,
                measurement = pe.exercise.measurementType,
                settings = settings,
                orderLocked = orderLocked,
                reorder = setReorder,
                index = index,
                count = sets.size,
                vm = vm,
            )
        }
        TextButton(onClick = { vm.addSet(pe) }) {
            Text(stringResource(R.string.add_set))
        }
    }
}

@Composable
private fun PlannedSetRow(
    set: PlannedSet,
    measurement: MeasurementType,
    settings: Settings,
    orderLocked: Boolean,
    reorder: ReorderState,
    index: Int,
    count: Int,
    vm: DayEditorViewModel,
) {
    var targetText by remember(set.id) { mutableStateOf(set.targetRepsMin?.toString() ?: "") }
    var loadText by remember(set.id) {
        mutableStateOf(
            set.targetLoad?.let { Units.formatValue(Units.toDisplay(it, settings.unit, measurement)) }
                ?: ""
        )
    }
    var restText by remember(set.id) { mutableStateOf(set.restSec.toString()) }

    // The three fields are weighted rather than fixed-width so the drag handle
    // fits on a narrow phone instead of pushing the delete button off the row —
    // the same bargain the logging screen's set row makes.
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (orderLocked) Modifier
                else Modifier.reorderableRow(reorder, index, count)
            ),
    ) {
        if (!orderLocked) {
            ReorderHandle(reorder, index, count)
        }
        val typeLabel = when (set.setType) {
            SetType.WARMUP -> stringResource(R.string.set_marker_warmup)
            SetType.STANDARD -> stringResource(R.string.set_marker_standard)
            SetType.DROP_SET -> stringResource(R.string.set_marker_drop)
            SetType.FAILURE -> stringResource(R.string.set_marker_failure)
        }
        AssistChip(
            onClick = {
                val next = when (set.setType) {
                    SetType.WARMUP -> SetType.STANDARD
                    SetType.STANDARD -> SetType.DROP_SET
                    SetType.DROP_SET -> SetType.FAILURE
                    SetType.FAILURE -> SetType.WARMUP
                }
                // FAILURE sets are AMRAP: no rep target.
                vm.updateSet(
                    if (next == SetType.FAILURE) set.copy(setType = next, targetRepsMin = null)
                    else set.copy(setType = next)
                )
            },
            label = { Text(typeLabel) },
        )
        if (set.setType != SetType.FAILURE) {
            OutlinedTextField(
                value = targetText,
                onValueChange = {
                    targetText = it.filter(Char::isDigit).take(3)
                    vm.updateSet(set.copy(targetRepsMin = targetText.toIntOrNull()))
                },
                label = { Text(stringResource(R.string.target_min), style = MaterialTheme.typography.labelSmall) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        } else {
            Text(stringResource(R.string.amrap), modifier = Modifier.weight(1f))
        }
        OutlinedTextField(
            value = loadText,
            onValueChange = { text ->
                loadText = text.filter { it.isDigit() || it == '.' || it == ',' }
                val parsed = loadText.replace(',', '.').toDoubleOrNull()
                vm.updateSet(
                    set.copy(targetLoad = parsed?.let { Units.fromDisplay(it, settings.unit, measurement) })
                )
            },
            label = {
                Text(
                    loadFieldLabel(measurement, settings.unit),
                    style = MaterialTheme.typography.labelSmall,
                )
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.weight(1.1f),
        )
        OutlinedTextField(
            value = restText,
            onValueChange = {
                restText = it.filter(Char::isDigit)
                vm.updateSet(set.copy(restSec = restText.toIntOrNull() ?: 0))
            },
            label = { Text(stringResource(R.string.rest_s), style = MaterialTheme.typography.labelSmall) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = { vm.removeSet(set) }, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Filled.Close, stringResource(R.string.delete))
        }
    }
}

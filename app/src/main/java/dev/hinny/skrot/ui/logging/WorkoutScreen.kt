package dev.hinny.skrot.ui.logging

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import dev.hinny.skrot.AppContainer
import dev.hinny.skrot.R
import dev.hinny.skrot.data.model.LoggedSet
import dev.hinny.skrot.data.model.MeasurementType
import dev.hinny.skrot.data.model.PlannedSet
import dev.hinny.skrot.data.model.SessionExerciseWithDetails
import dev.hinny.skrot.data.model.SetType
import dev.hinny.skrot.data.prefs.Settings
import dev.hinny.skrot.domain.PlateCalculator
import dev.hinny.skrot.domain.ProgressionSuggestion
import dev.hinny.skrot.domain.Units
import dev.hinny.skrot.domain.VolumeCalculator
import dev.hinny.skrot.ui.Routes
import dev.hinny.skrot.ui.common.CoachMessages
import dev.hinny.skrot.ui.common.CompactNumberField
import dev.hinny.skrot.ui.common.CompactValueButton
import dev.hinny.skrot.ui.common.ConfirmDialog
import dev.hinny.skrot.ui.common.ExercisePickerDialog
import dev.hinny.skrot.ui.common.RememberSwapDialog
import dev.hinny.skrot.ui.common.ReorderHandle
import dev.hinny.skrot.ui.common.ReorderState
import dev.hinny.skrot.ui.common.SwapMemory
import dev.hinny.skrot.ui.common.rememberReorderState
import dev.hinny.skrot.ui.common.reorderableRow
import dev.hinny.skrot.ui.common.StepperNumberField
import dev.hinny.skrot.ui.common.cuesFor
import dev.hinny.skrot.ui.common.displayCues
import dev.hinny.skrot.ui.common.displayInstructions
import dev.hinny.skrot.ui.common.displayName
import dev.hinny.skrot.ui.common.loadFieldLabel
import dev.hinny.skrot.ui.containerViewModel
import dev.hinny.skrot.data.model.Equipment
import dev.hinny.skrot.data.model.Exercise
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutScreen(
    container: AppContainer,
    settings: Settings,
    nav: NavHostController,
    sessionId: Long,
) {
    val vm = containerViewModel(container, key = "workout_$sessionId") { c, _ ->
        WorkoutViewModel(c, sessionId)
    }
    val content by vm.session.collectAsState()
    val plannedSets by vm.plannedSetsByPe.collectAsState()
    val suggestions by vm.suggestions.collectAsState()
    val groupOptions by vm.groupOptions.collectAsState()
    val lastSessionSets by vm.lastSessionSets.collectAsState()
    val gymName by vm.gymName.collectAsState()
    val availableAtGym by vm.availableAtGym.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    var showAddExercise by remember { mutableStateOf(false) }
    var showLeave by remember { mutableStateOf(false) }
    // Index of the block a picked exercise joins as a superset partner; null
    // means the picker (when open) adds a new block instead.
    var addToBlockIndex by remember { mutableStateOf<Int?>(null) }
    var showDiscard by remember { mutableStateOf(false) }
    var showFinish by remember { mutableStateOf(false) }
    var sessionMenuOpen by remember { mutableStateOf(false) }
    var showApplyToPlan by remember { mutableStateOf(false) }
    var showSaveAsProgram by remember { mutableStateOf(false) }
    var allExercises by remember { mutableStateOf(listOf<Exercise>()) }
    var elapsed by remember { mutableLongStateOf(0L) }

    // Root-relative bounds of the list and of each set row, recorded as they are
    // laid out, so the current set can be scrolled to the middle of the screen.
    val listState = rememberLazyListState()
    val rowBounds = remember { mutableStateMapOf<Long, IntRange>() }
    val listBounds = remember { mutableStateOf<IntRange?>(null) }
    // Per exercise section: the whole section and its title row, for the
    // pinned name that stands in for a title scrolled off the top.
    val sectionBounds = remember { mutableStateMapOf<Long, IntRange>() }
    val headerBounds = remember { mutableStateMapOf<Long, IntRange>() }
    val blockReorder = rememberReorderState { from, to -> vm.moveBlock(from, to) }

    // Keep the screen awake during an active workout (configurable).
    val view = LocalView.current
    DisposableEffect(settings.keepScreenOn) {
        view.keepScreenOn = settings.keepScreenOn
        onDispose { view.keepScreenOn = false }
    }

    // Back mid-workout does not lose anything — the session stays open — but
    // landing on Home without meaning to is disorienting enough to ask first.
    BackHandler(enabled = settings.confirmExitWorkout) { showLeave = true }

    LaunchedEffect(Unit) {
        container.observeExercises().collect { allExercises = it }
    }

    // Elapsed clock + coach idle checks
    LaunchedEffect(content?.session?.startedAt) {
        while (true) {
            content?.session?.let { elapsed = System.currentTimeMillis() - it.startedAt }
            delay(1000)
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            vm.onIdleTick()
        }
    }

    val prPrefix = stringResource(R.string.new_pr)
    // Each message is shown from its own coroutine. showSnackbar suspends until
    // the message is gone, so awaiting it here would hold every later event —
    // Finished included — behind a coach line until it timed out, or for good
    // when coach messages wait to be dismissed. The host queues them itself.
    LaunchedEffect(Unit) {
        vm.events.collect { event ->
            when (event) {
                is WorkoutEvent.Finished -> {
                    snackbar.currentSnackbarData?.dismiss()
                    nav.navigate(Routes.summary(event.sessionId, event.coach)) {
                        popUpTo(Routes.HOME)
                    }
                }

                is WorkoutEvent.Pr -> launch {
                    if (settings.hapticFeedback) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                    snackbar.showSnackbar("$prPrefix ${event.exerciseName}")
                }

                is WorkoutEvent.Coach -> launch {
                    val cueList = event.exercise?.cuesFor(settings.exerciseNameLanguage)
                    val message = if (cueList != null) {
                        CoachMessages.cues(context, settings.coachPersonality, cueList)
                    } else {
                        CoachMessages.random(context, settings.coachPersonality, event.trigger)
                    }
                    // A list of three cues takes longer to read than a one-liner,
                    // so it gets twice the time and a way to send it off early.
                    val seconds =
                        if (cueList != null) settings.coachMessageSeconds * 2
                        else settings.coachMessageSeconds
                    message?.let {
                        // 0 seconds means it waits for you; anything else is
                        // shown indefinitely and taken away on a timer.
                        if (seconds <= 0) {
                            snackbar.showSnackbar(
                                message = it,
                                withDismissAction = true,
                                duration = SnackbarDuration.Indefinite,
                            )
                        } else {
                            withTimeoutOrNull(seconds * 1000L) {
                                snackbar.showSnackbar(
                                    message = it,
                                    withDismissAction = cueList != null,
                                    duration = SnackbarDuration.Indefinite,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.workout))
                        Text(
                            formatElapsed(elapsed),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                },
                actions = {
                    val bar = content
                    if (bar != null) {
                        IconButton(onClick = { vm.toggleLock() }) {
                            Icon(
                                if (bar.session.locked) Icons.Filled.Lock else Icons.Filled.LockOpen,
                                contentDescription = stringResource(
                                    if (bar.session.locked) R.string.unlock_session
                                    else R.string.lock_session
                                ),
                            )
                        }
                    }
                    // Always present, because Discard lives in here now: as a bare
                    // icon it sat one thumb-width from Finish, and the two do
                    // opposite things to the workout.
                    IconButton(onClick = { sessionMenuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, stringResource(R.string.more))
                    }
                    DropdownMenu(
                        expanded = sessionMenuOpen,
                        onDismissRequest = { sessionMenuOpen = false },
                    ) {
                        // Write the whole session structure back to the routine day
                        // it came from — the per-change actions further down cover
                        // one edit at a time.
                        if (bar?.session?.routineDayId != null && !bar.session.locked) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.update_program_day)) },
                                onClick = {
                                    sessionMenuOpen = false
                                    showApplyToPlan = true
                                },
                            )
                        }
                        // Started from scratch: no day to write back to, but it
                        // can become one.
                        if (bar != null && bar.session.routineId == null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.save_as_program)) },
                                onClick = {
                                    sessionMenuOpen = false
                                    showSaveAsProgram = true
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(R.string.discard_workout),
                                    color = MaterialTheme.colorScheme.error,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            },
                            onClick = {
                                sessionMenuOpen = false
                                showDiscard = true
                            },
                        )
                    }
                    // "Finish" for the session, "Done" for a set — using the same
                    // word for both was a coin toss every time.
                    Button(onClick = { showFinish = true }) {
                        Text(stringResource(R.string.finish))
                    }
                },
            )
        },
    ) { padding ->
        val session = content
        if (session == null) {
            Spacer(Modifier.padding(padding))
            return@Scaffold
        }
        val locked = session.session.locked
        val removedMsg = stringResource(R.string.exercise_removed)
        val applyLabel = stringResource(R.string.apply_future_sessions)
        val noWorkingSetMsg = stringResource(R.string.warmup_needs_working_set)
        val blocks = session.blocks
        // The single set to do next in the whole session: the first block
        // (in order) with an incomplete set, alternating within a superset
        // (A1, B1, A2, B2, ...). Only one set is ever "current" at a time —
        // not one per exercise/block.
        val currentSetId = blocks.firstNotNullOfOrNull { block ->
            block
                .flatMapIndexed { exIndex, se ->
                    se.sortedSets.mapIndexedNotNull { setIndex, s ->
                        if (!s.completed) Triple(setIndex, exIndex, s.id) else null
                    }
                }
                .minWithOrNull(compareBy({ it.first }, { it.second }))
        }?.third

        // The exercise the current set belongs to; the coach reads its cues
        // out when it changes to one that hasn't started yet.
        val currentExerciseId = currentSetId?.let { id ->
            session.exercises.find { se -> se.sets.any { it.id == id } }?.sessionExercise?.id
        }
        LaunchedEffect(currentExerciseId) { vm.onCurrentExerciseChanged(currentExerciseId) }

        // Finishing a set moves "current" to the next one, which is often just
        // off-screen. Pull it back to the middle so the next set is always in
        // reach without scrolling.
        LaunchedEffect(currentSetId) {
            val id = currentSetId ?: return@LaunchedEffect
            delay(CENTER_SCROLL_SETTLE_MS)
            if (rowBounds[id] == null) {
                // Not composed yet: jump to its block first, then centre it.
                val blockIndex = blocks.indexOfFirst { block ->
                    block.any { se -> se.sets.any { it.id == id } }
                }
                if (blockIndex < 0) return@LaunchedEffect
                listState.animateScrollToItem(blockIndex + if (locked) 1 else 0)
                delay(CENTER_SCROLL_SETTLE_MS)
            }
            val row = rowBounds[id] ?: return@LaunchedEffect
            val list = listBounds.value ?: return@LaunchedEffect
            val delta = ((row.first + row.last) / 2 - (list.first + list.last) / 2).toFloat()
            if (abs(delta) > CENTER_SCROLL_THRESHOLD_PX) listState.animateScrollBy(delta)
        }

        // Clipped so a pinned title being pushed out slides under the top bar
        // rather than over it.
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .clipToBounds(),
        ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp)
                .onGloballyPositioned { coords ->
                    val top = coords.positionInRoot().y.roundToInt()
                    listBounds.value = top..(top + coords.size.height)
                },
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (locked) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Filled.Lock,
                                contentDescription = null,
                                modifier = Modifier.padding(start = 10.dp),
                            )
                            Text(
                                stringResource(R.string.session_locked_hint),
                                modifier = Modifier.padding(10.dp),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
            items(blocks.size) { blockIndex ->
                val block = blocks[blockIndex]
                val exerciseReorder = rememberReorderState { from, to ->
                    vm.moveExerciseInBlock(blockIndex, from, to)
                }
                Card(Modifier.reorderableRow(blockReorder, blockIndex, blocks.size)) {
                    Column(Modifier.padding(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!locked) {
                                ReorderHandle(blockReorder, blockIndex, blocks.size)
                                Spacer(Modifier.width(6.dp))
                            }
                            if (block.size > 1) {
                                Text(
                                    stringResource(R.string.superset),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            if (!locked && blockIndex > 0) {
                                TextButton(onClick = { vm.linkWithPrevious(blockIndex) }) {
                                    Text(
                                        stringResource(R.string.link_superset),
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                }
                            }
                        }
                        block.forEachIndexed { exerciseIndex, se ->
                            ExerciseSection(
                                se = se,
                                vm = vm,
                                settings = settings,
                                plannedSets = se.sessionExercise.plannedExerciseId
                                    ?.let { plannedSets[it] } ?: emptyList(),
                                suggestion = suggestions[se.sessionExercise.id],
                                swapOptions = groupOptions[se.sessionExercise.id] ?: emptyList(),
                                allExercises = allExercises,
                                gymName = gymName,
                                availableAtGym = availableAtGym,
                                currentSetId = currentSetId,
                                hasRoutineDay = session.session.routineDayId != null,
                                locked = locked,
                                rowBounds = rowBounds,
                                sectionBounds = sectionBounds,
                                headerBounds = headerBounds,
                                // Only supersets need per-exercise reordering; a
                                // lone exercise moves with its block.
                                blockReorder = exerciseReorder.takeIf { block.size > 1 },
                                indexInBlock = exerciseIndex,
                                blockSize = block.size,
                                lastSets = lastSessionSets[se.sessionExercise.id] ?: emptyList(),
                                onAddWarmups = {
                                    scope.launch {
                                        if (vm.addWarmupSets(se) == 0) {
                                            snackbar.showSnackbar(noWorkingSetMsg)
                                        }
                                    }
                                },
                                onRemove = { removed ->
                                    val peId = removed.sessionExercise.plannedExerciseId
                                    vm.removeExercise(removed)
                                    // Session-only by default; the snackbar action also
                                    // removes it from the routine for future sessions.
                                    if (peId != null) {
                                        scope.launch {
                                            val result = snackbar.showSnackbar(
                                                message = removedMsg,
                                                actionLabel = applyLabel,
                                                duration = SnackbarDuration.Long,
                                            )
                                            if (result == SnackbarResult.ActionPerformed) {
                                                vm.deletePlannedExercise(peId)
                                            }
                                        }
                                    }
                                },
                            )
                        }
                        if (!locked) {
                            TextButton(onClick = { addToBlockIndex = blockIndex }) {
                                Text(
                                    stringResource(R.string.add_superset_exercise),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        }
                    }
                }
            }
            item {
                OutlinedButton(
                    onClick = { showAddExercise = true },
                    enabled = !locked,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.add_exercise)) }
            }
            item {
                var note by remember(session.session.id) {
                    mutableStateOf(session.session.note)
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it; vm.setSessionNote(it) },
                    label = { Text(stringResource(R.string.session_note)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(80.dp))
            }
        }
        if (settings.stickyExerciseHeader) {
            StickyExerciseHeader(
                exercises = blocks.flatten(),
                listBounds = listBounds,
                sectionBounds = sectionBounds,
                headerBounds = headerBounds,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }
        }
    }

    if (showAddExercise || addToBlockIndex != null) {
        val intoBlock = addToBlockIndex
        fun closePicker() {
            showAddExercise = false
            addToBlockIndex = null
        }
        ExercisePickerDialog(
            exercises = allExercises,
            title = stringResource(
                if (intoBlock != null) R.string.add_superset_exercise else R.string.pick_exercise
            ),
            onPick = { vm.addExercise(it, intoBlock); closePicker() },
            onCreate = { new ->
                closePicker()
                scope.launch {
                    val id = container.db.exerciseDao().insert(
                        Exercise(
                            nameEn = new.name, nameSv = new.name,
                            muscleGroup = new.muscle,
                            equipment = new.equipment,
                            measurementType = new.measurement,
                            isCustom = true,
                        )
                    )
                    container.db.exerciseDao().byId(id)?.let { vm.addExercise(it, intoBlock) }
                }
            },
            onDismiss = { closePicker() },
        )
    }
    if (showLeave) {
        AlertDialog(
            onDismissRequest = { showLeave = false },
            title = { Text(stringResource(R.string.leave_workout)) },
            text = { Text(stringResource(R.string.leave_workout_body)) },
            confirmButton = {
                TextButton(onClick = {
                    showLeave = false
                    nav.popBackStack()
                }) { Text(stringResource(R.string.leave)) }
            },
            dismissButton = {
                TextButton(onClick = { showLeave = false }) {
                    Text(stringResource(R.string.stay))
                }
            },
        )
    }
    if (showDiscard) {
        AlertDialog(
            onDismissRequest = { showDiscard = false },
            title = { Text(stringResource(R.string.discard_workout)) },
            text = { Text(stringResource(R.string.discard_workout_warning)) },
            confirmButton = {
                TextButton(onClick = {
                    showDiscard = false
                    vm.discard()
                    nav.popBackStack(Routes.HOME, inclusive = false)
                }) { Text(stringResource(R.string.discard)) }
            },
            dismissButton = {
                TextButton(onClick = { showDiscard = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
    if (showSaveAsProgram) {
        SaveAsProgramDialog(
            onDismiss = { showSaveAsProgram = false },
            onSave = { programName, dayName ->
                showSaveAsProgram = false
                vm.saveAsProgram(programName, dayName) {
                    scope.launch {
                        snackbar.showSnackbar(
                            context.getString(R.string.saved_as_program, programName),
                        )
                    }
                }
            },
        )
    }
    if (showApplyToPlan) {
        ConfirmDialog(
            title = stringResource(R.string.update_program_day),
            text = stringResource(R.string.update_program_day_warning),
            onConfirm = { vm.applySessionToPlan() },
            onDismiss = { showApplyToPlan = false },
        )
    }
    if (showFinish) {
        val session = content
        AlertDialog(
            onDismissRequest = { showFinish = false },
            title = {
                Text(
                    stringResource(
                        if (settings.celebrateWorkoutFinish) R.string.workout_completed
                        else R.string.finish_workout
                    )
                )
            },
            text = if (settings.celebrateWorkoutFinish && session != null) {
                {
                    Text(
                        stringResource(
                            R.string.workout_completed_body,
                            VolumeCalculator.completedSetCount(session),
                            Units.formatWeight(
                                VolumeCalculator.sessionVolumeKg(
                                    session,
                                    settings.bodyweightFallbackKg,
                                ),
                                settings.unit,
                            ),
                            formatElapsed(elapsed),
                        )
                    )
                }
            } else null,
            confirmButton = {
                TextButton(onClick = { showFinish = false; vm.finish() }) {
                    Text(stringResource(R.string.finish))
                }
            },
            dismissButton = {
                TextButton(onClick = { showFinish = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

/** What the pinned header shows, and how far the next title has pushed it up. */
private data class PinnedHeader(val se: SessionExerciseWithDetails, val pushPx: Int)

/**
 * The exercise title, stuck to the top of the list the way a sticky header
 * behaves: it takes over the moment the real title row reaches the top edge
 * and stays while any of that exercise's sets are still there; when the next
 * exercise's title arrives it pushes this one up and out, then takes its
 * place. Drawn in the card's own colour and width so it reads as the card's
 * title held in place rather than a banner laid over it.
 *
 * Bounds are root-relative and refreshed on every scroll frame by the
 * sections themselves; [exercises] must be in display order for the
 * hand-over to find the right neighbour. The derived state keeps this from
 * recomposing except while the answer is actually changing.
 */
@Composable
private fun StickyExerciseHeader(
    exercises: List<SessionExerciseWithDetails>,
    listBounds: State<IntRange?>,
    sectionBounds: SnapshotStateMap<Long, IntRange>,
    headerBounds: SnapshotStateMap<Long, IntRange>,
    modifier: Modifier = Modifier,
) {
    var height by remember { mutableIntStateOf(0) }
    val pinned by remember(exercises) {
        derivedStateOf {
            val top = listBounds.value?.first ?: return@derivedStateOf null
            val index = exercises.indexOfFirst { se ->
                val id = se.sessionExercise.id
                val section = sectionBounds[id] ?: return@indexOfFirst false
                val header = headerBounds[id] ?: return@indexOfFirst false
                header.first <= top && section.last > top
            }
            if (index < 0) return@derivedStateOf null
            val nextTop = exercises.getOrNull(index + 1)
                ?.let { headerBounds[it.sessionExercise.id]?.first }
            val push = if (nextTop != null && height > 0) minOf(0, nextTop - (top + height)) else 0
            PinnedHeader(exercises[index], push)
        }
    }
    val (se, push) = pinned ?: return
    Surface(
        shape = CardDefaults.shape,
        color = CardDefaults.cardColors().containerColor,
        shadowElevation = 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .offset { IntOffset(0, push) }
            .onSizeChanged { height = it.height },
    ) {
        Text(
            se.exercise.displayName(),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
        )
    }
}

private fun formatElapsed(ms: Long): String {
    val totalSec = ms / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

@Composable
private fun ExerciseSection(
    se: SessionExerciseWithDetails,
    vm: WorkoutViewModel,
    settings: Settings,
    plannedSets: List<PlannedSet>,
    suggestion: ProgressionSuggestion?,
    swapOptions: List<Exercise>,
    allExercises: List<Exercise>,
    gymName: String?,
    availableAtGym: Set<Long>,
    currentSetId: Long?,
    hasRoutineDay: Boolean,
    locked: Boolean,
    rowBounds: SnapshotStateMap<Long, IntRange>,
    sectionBounds: SnapshotStateMap<Long, IntRange>,
    headerBounds: SnapshotStateMap<Long, IntRange>,
    blockReorder: ReorderState?,
    indexInBlock: Int,
    blockSize: Int,
    lastSets: List<LoggedSet>,
    onAddWarmups: () -> Unit,
    onRemove: (SessionExerciseWithDetails) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    var swapOpen by remember { mutableStateOf(false) }
    var noteOpen by remember { mutableStateOf(false) }
    var nextTimeOpen by remember { mutableStateOf(false) }
    var instructionsOpen by remember { mutableStateOf(false) }
    val instructions = se.exercise.displayInstructions()
    val cues = se.exercise.displayCues()
    var removeSetOpen by remember { mutableStateOf(false) }
    var swapPickerOpen by remember { mutableStateOf(false) }
    // The swap just made (original to picked), awaiting "remember this?".
    var rememberSwap by remember { mutableStateOf<Pair<Exercise, Exercise>?>(null) }

    // The swap itself is done at once and session-only; the dialog that follows
    // decides what outlives the session. Dismissing it remembers nothing.
    fun swapTo(picked: Exercise) {
        val original = se.exercise
        if (picked.id == original.id) return
        vm.swapExercise(se, picked)
        rememberSwap = original to picked
    }

    val setReorder = rememberReorderState { from, to ->
        vm.moveSet(se.sessionExercise.id, from, to)
    }

    // A section scrolled out of the lazy list is disposed without a final
    // position report, so its last known bounds must not linger and claim
    // the pinned header for an exercise that is nowhere on screen.
    val seId = se.sessionExercise.id
    DisposableEffect(seId) {
        onDispose {
            sectionBounds.remove(seId)
            headerBounds.remove(seId)
        }
    }

    Column(
        Modifier
            .padding(vertical = 4.dp)
            .then(
                if (blockReorder != null) {
                    Modifier.reorderableRow(blockReorder, indexInBlock, blockSize)
                } else {
                    Modifier
                }
            )
            .onGloballyPositioned { coords ->
                val top = coords.positionInRoot().y.roundToInt()
                sectionBounds[seId] = top..(top + coords.size.height)
            },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.onGloballyPositioned { coords ->
                val top = coords.positionInRoot().y.roundToInt()
                headerBounds[seId] = top..(top + coords.size.height)
            },
        ) {
            if (blockReorder != null && !locked) {
                ReorderHandle(blockReorder, indexInBlock, blockSize)
                Spacer(Modifier.width(6.dp))
            }
            Text(
                se.exercise.displayName(),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Filled.MoreVert, stringResource(R.string.more))
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                // Swapping stays available in a locked session: the lock guards
                // against stray taps on the row, and this sits behind a menu.
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.swap_exercise)) },
                    onClick = { menuOpen = false; swapOpen = true },
                )
                if (blockSize > 1) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.unlink)) },
                        enabled = !locked,
                        onClick = { menuOpen = false; vm.unlink(se) },
                    )
                }
                if (settings.warmupGenerator) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.add_warmup_sets)) },
                        enabled = !locked,
                        onClick = { menuOpen = false; onAddWarmups() },
                    )
                }
                if (instructions.isNotBlank() || cues.isNotEmpty()) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.instructions)) },
                        onClick = { menuOpen = false; instructionsOpen = true },
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.exercise_note)) },
                    onClick = { menuOpen = false; noteOpen = true },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.next_time_note)) },
                    onClick = { menuOpen = false; nextTimeOpen = true },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.remove_exercise)) },
                    enabled = !locked,
                    onClick = { menuOpen = false; onRemove(se) },
                )
            }
        }

        if (se.exercise.nextTimeNote.isNotBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.15f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
            ) {
                Text(
                    stringResource(R.string.note_prefix, se.exercise.nextTimeNote),
                    modifier = Modifier.padding(8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        if (suggestion != null) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
            ) {
                Row(
                    Modifier.padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        when (suggestion) {
                            is ProgressionSuggestion.IncreaseLoad -> stringResource(
                                R.string.suggestion_increase,
                                Units.formatLoad(suggestion.toLoad, settings.unit, se.exercise.measurementType),
                            )

                            is ProgressionSuggestion.AddRep -> stringResource(
                                R.string.suggestion_add_rep,
                                suggestion.toReps,
                            )
                        },
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    TextButton(onClick = { vm.acceptSuggestion(se, suggestion) }) {
                        Text(stringResource(R.string.accept))
                    }
                    TextButton(onClick = { vm.dismissSuggestion(se.sessionExercise.id) }) {
                        Text(stringResource(R.string.dismiss))
                    }
                }
            }
        }

        val sets = se.sortedSets
        // Pair each set with the same-numbered set of the same type from last
        // time — the pairing the prefill already uses when a session is created,
        // so the reference on screen is the number that was prefilled.
        val previousBySetId = remember(sets, lastSets) {
            val counters = mutableMapOf<SetType, Int>()
            sets.associate { s ->
                val typeIndex = counters.getOrDefault(s.setType, 0)
                counters[s.setType] = typeIndex + 1
                s.id to lastSets.filter { it.setType == s.setType }.getOrNull(typeIndex)
            }
        }
        var standardCounter = 0
        sets.forEachIndexed { setIndex, set ->
            val number = if (set.setType == SetType.STANDARD) ++standardCounter else null
            SetRow(
                se = se,
                set = set,
                number = number,
                planned = plannedSets.find { it.position == set.position },
                previous = previousBySetId[set.id],
                settings = settings,
                vm = vm,
                isCurrent = set.id == currentSetId,
                locked = locked,
                rowBounds = rowBounds,
                reorder = setReorder,
                index = setIndex,
                count = sets.size,
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { vm.addSet(se) }, enabled = !locked) {
                Text(stringResource(R.string.add_set))
            }
            TextButton(
                onClick = { vm.addSet(se, SetType.DROP_SET, sets.lastOrNull()) },
                enabled = !locked,
            ) {
                Text(stringResource(R.string.add_drop_set))
            }
            TextButton(
                onClick = { removeSetOpen = true },
                enabled = !locked && sets.isNotEmpty(),
            ) {
                Text(stringResource(R.string.remove_set_button))
            }
        }

        // Session edits are session-only by default; these discreet actions
        // write the change back to the routine for future sessions.
        val peId = se.sessionExercise.plannedExerciseId
        if (!locked && peId != null && plannedSets.isNotEmpty() && plannedSets.size != sets.size) {
            TextButton(onClick = { vm.applySetsToPlan(se) }) {
                Text(
                    stringResource(R.string.apply_future_sessions),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        } else if (!locked && peId == null && hasRoutineDay) {
            TextButton(onClick = { vm.addExerciseToPlan(se) }) {
                Text(
                    stringResource(R.string.apply_future_sessions),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }

    if (swapOpen) {
        SwapExerciseDialog(
            options = swapOptions,
            onSwap = { option ->
                swapOpen = false
                swapTo(option)
            },
            onPickOther = {
                swapOpen = false
                swapPickerOpen = true
            },
            onDismiss = { swapOpen = false },
        )
    }
    if (swapPickerOpen) {
        ExercisePickerDialog(
            exercises = allExercises,
            title = stringResource(R.string.swap_exercise),
            availableIds = availableAtGym.takeIf { it.isNotEmpty() },
            onPick = {
                swapPickerOpen = false
                swapTo(it)
            },
            onDismiss = { swapPickerOpen = false },
        )
    }
    rememberSwap?.let { (original, picked) ->
        val peId = se.sessionExercise.plannedExerciseId
        val offered = buildSet {
            if (gymName != null && picked.id !in availableAtGym) add(SwapMemory.ADD_TO_GYM)
            if (peId != null) add(SwapMemory.SAVE_TO_PLAN)
            if (gymName != null && peId != null) add(SwapMemory.ALWAYS_AT_GYM)
            if (original.groupId == null || picked.groupId != original.groupId) {
                add(SwapMemory.LINK_EQUIVALENT)
            }
        }
        if (offered.isEmpty()) {
            rememberSwap = null
        } else {
            RememberSwapDialog(
                original = original,
                picked = picked,
                gymName = gymName,
                offered = offered,
                // A mid-session swap is often a one-off (the machine was taken);
                // only the fact about the gym is assumed worth keeping.
                defaults = setOf(SwapMemory.ADD_TO_GYM),
                onDone = { chosen ->
                    rememberSwap = null
                    if (chosen.isNotEmpty()) vm.rememberSwap(se, original, picked, chosen)
                },
                onDismiss = { rememberSwap = null },
            )
        }
    }
    if (removeSetOpen) {
        RemoveSetDialog(
            se = se,
            settings = settings,
            onRemove = { vm.removeSet(se, it) },
            onDismiss = { removeSetOpen = false },
        )
    }
    if (noteOpen) {
        TextInputDialog(
            title = stringResource(R.string.exercise_note),
            initial = se.sessionExercise.note,
            onSave = { vm.setExerciseNote(se, it) },
            onDismiss = { noteOpen = false },
        )
    }
    if (nextTimeOpen) {
        TextInputDialog(
            title = stringResource(R.string.next_time_note),
            initial = se.exercise.nextTimeNote,
            onSave = { vm.setNextTimeNote(se.exercise, it) },
            onDismiss = { nextTimeOpen = false },
        )
    }
    if (instructionsOpen) {
        AlertDialog(
            onDismissRequest = { instructionsOpen = false },
            title = { Text(se.exercise.displayName()) },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                ) {
                    if (instructions.isNotBlank()) {
                        Text(instructions, style = MaterialTheme.typography.bodyMedium)
                    }
                    cues.forEach { cue ->
                        Text("• $cue", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { instructionsOpen = false }) {
                    Text(stringResource(R.string.ok))
                }
            },
        )
    }
}

/**
 * Swap dialog: group equivalents up front, the whole library one tap further.
 * Whether the swap outlives this session is asked afterwards, in the same
 * "remember this swap?" dialog the start flow uses.
 */
@Composable
private fun SwapExerciseDialog(
    options: List<Exercise>,
    onSwap: (Exercise) -> Unit,
    onPickOther: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.swap_exercise)) },
        text = {
            Column {
                options.forEach { option ->
                    TextButton(
                        onClick = { onSwap(option) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(option.displayName(), modifier = Modifier.weight(1f))
                    }
                }
                OutlinedButton(
                    onClick = onPickOther,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.pick_another_exercise)) }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/**
 * Set removal, picked explicitly from a list. Replaces a swipe gesture that was
 * both undiscoverable and the only swipe action in the app.
 */
@Composable
private fun RemoveSetDialog(
    se: SessionExerciseWithDetails,
    settings: Settings,
    onRemove: (LoggedSet) -> Unit,
    onDismiss: () -> Unit,
) {
    val sets = se.sortedSets
    var standardCounter = 0
    val labels = sets.map { set ->
        when (set.setType) {
            SetType.WARMUP -> stringResource(R.string.set_marker_warmup)
            SetType.STANDARD -> (++standardCounter).toString()
            SetType.DROP_SET -> stringResource(R.string.set_marker_drop)
            SetType.FAILURE -> stringResource(R.string.set_marker_failure)
        }
    }
    val completedNote = stringResource(R.string.set_completed_note)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.remove_set)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.remove_set_pick),
                    style = MaterialTheme.typography.bodySmall,
                )
                sets.forEachIndexed { index, set ->
                    val summary = buildString {
                        append(labels[index])
                        append("  ")
                        append(Units.formatLoad(set.load, settings.unit, se.exercise.measurementType))
                        append(" × ")
                        append(set.reps)
                        if (set.completed) append("  ($completedNote)")
                    }
                    TextButton(
                        onClick = { onRemove(set); onDismiss() },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(summary, modifier = Modifier.weight(1f))
                        Icon(Icons.Filled.Delete, contentDescription = null)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
fun TextInputDialog(
    title: String,
    initial: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            // Without an explicit width this takes its intrinsic size and types
            // notes through a slot narrower than the dialog around it.
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(text); onDismiss() }) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun SetRow(
    se: SessionExerciseWithDetails,
    set: LoggedSet,
    number: Int?,
    planned: PlannedSet?,
    previous: LoggedSet?,
    settings: Settings,
    vm: WorkoutViewModel,
    isCurrent: Boolean,
    locked: Boolean,
    rowBounds: SnapshotStateMap<Long, IntRange>,
    reorder: ReorderState,
    index: Int,
    count: Int,
) {
    val measurement = se.exercise.measurementType
    var loadText by remember(set.id) {
        mutableStateOf(
            if (set.load == 0.0 && !set.completed && measurement == MeasurementType.BODYWEIGHT) ""
            else Units.formatValue(Units.toDisplay(set.load, settings.unit, measurement))
        )
    }
    var repsText by remember(set.id) {
        mutableStateOf(if (set.reps == 0 && !set.completed) "" else set.reps.toString())
    }
    var targetOpen by remember { mutableStateOf(false) }
    var restOpen by remember { mutableStateOf(false) }

    fun currentLoadKg(): Double {
        val raw = loadText.replace(',', '.').toDoubleOrNull() ?: 0.0
        return Units.fromDisplay(raw, settings.unit, measurement)
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .reorderableRow(reorder, index, count)
            .onGloballyPositioned { coords ->
                val top = coords.positionInRoot().y.roundToInt()
                rowBounds[set.id] = top..(top + coords.size.height)
            },
    ) {
        if (!locked) {
            ReorderHandle(reorder, index, count)
        }

        // The set to do next is boxed in the accent color — the old tinted
        // fill alone was too easy to lose track of mid-workout.
        Surface(
            color = if (isCurrent) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            } else {
                Color.Transparent
            },
            shape = RoundedCornerShape(10.dp),
            border = if (isCurrent) {
                BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
            } else {
                null
            },
            modifier = Modifier.weight(1f),
        ) {
            SetRowContent(
                se = se,
                set = set,
                number = number,
                planned = planned,
                previous = previous,
                settings = settings,
                vm = vm,
                isCurrent = isCurrent,
                locked = locked,
                loadText = loadText,
                onLoadText = { loadText = it },
                repsText = repsText,
                onRepsText = { repsText = it },
                currentLoadKg = ::currentLoadKg,
                onOpenTarget = { targetOpen = true },
                onOpenRest = { restOpen = true },
            )
        }
    }

    if (targetOpen) {
        TargetDialog(
            initial = set.targetReps ?: planned?.targetRepsMin,
            canApplyToPlan = se.sessionExercise.plannedExerciseId != null,
            onSave = { reps, applyToPlan -> vm.updateTarget(se, set, reps, applyToPlan) },
            onDismiss = { targetOpen = false },
        )
    }
    if (restOpen) {
        RestDialog(
            initial = set.restSec,
            step = settings.timerAdjustStepSec,
            canApplyToPlan = se.sessionExercise.plannedExerciseId != null,
            onSave = { sec, applyToPlan -> vm.updateRest(se, set, sec, applyToPlan) },
            onDismiss = { restOpen = false },
        )
    }
}

@Composable
private fun SetRowContent(
    se: SessionExerciseWithDetails,
    set: LoggedSet,
    number: Int?,
    planned: PlannedSet?,
    previous: LoggedSet?,
    settings: Settings,
    vm: WorkoutViewModel,
    isCurrent: Boolean,
    locked: Boolean,
    loadText: String,
    onLoadText: (String) -> Unit,
    repsText: String,
    onRepsText: (String) -> Unit,
    currentLoadKg: () -> Double,
    onOpenTarget: () -> Unit,
    onOpenRest: () -> Unit,
) {
    val measurement = se.exercise.measurementType
    val isLevel = measurement == MeasurementType.MACHINE_LEVEL
    val focusManager = LocalFocusManager.current
    val haptics = LocalHapticFeedback.current

    // Finishing a set drops focus: leaving the cursor in a field keeps the
    // keyboard up over half the screen for no reason.
    fun finishSet() {
        focusManager.clearFocus()
        if (settings.hapticFeedback) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        vm.completeSet(se, set, currentLoadKg(), repsText.toIntOrNull() ?: 0)
    }

    Column(Modifier.padding(vertical = 4.dp, horizontal = 4.dp)) {
    // Everything but the type marker and the trailing button is weighted, so the
    // row fits any phone width instead of pushing the Done button off-screen.
    Row(
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        // Set type marker; tap cycles warmup -> standard -> drop -> failure
        val typeLabel = when (set.setType) {
            SetType.WARMUP -> stringResource(R.string.set_marker_warmup)
            SetType.STANDARD -> number?.toString() ?: "·"
            SetType.DROP_SET -> stringResource(R.string.set_marker_drop)
            SetType.FAILURE -> stringResource(R.string.set_marker_failure)
        }
        SetTypeMarker(
            label = typeLabel,
            enabled = !locked,
            onClick = {
                val next = when (set.setType) {
                    SetType.WARMUP -> SetType.STANDARD
                    SetType.STANDARD -> SetType.DROP_SET
                    SetType.DROP_SET -> SetType.FAILURE
                    SetType.FAILURE -> SetType.WARMUP
                }
                vm.setSetType(set, next)
            },
        )

        val loadLabel = loadFieldLabel(measurement, settings.unit)
        // In "steppers replace typing" mode the field is display only.
        val typeLoad = !(settings.steppersReplaceTyping && settings.stepperLoad)
        val typeReps = !(settings.steppersReplaceTyping && settings.stepperReps)
        CompactNumberField(
            value = loadText,
            onValueChange = {
                onLoadText(limitLoadInput(it))
                vm.updateSetValues(set, currentLoadKg(), repsText.toIntOrNull() ?: 0)
            },
            label = loadLabel,
            decimal = !isLevel,
            enabled = typeLoad,
            selectAllOnFocus = settings.selectAllOnFocus,
            modifier = Modifier.weight(1.25f),
        )
        CompactNumberField(
            value = repsText,
            onValueChange = {
                val filtered = it.filter { c -> c.isDigit() }.take(MAX_INPUT_DIGITS)
                onRepsText(filtered)
                vm.updateSetValues(set, currentLoadKg(), filtered.toIntOrNull() ?: 0)
            },
            label = stringResource(R.string.reps),
            enabled = typeReps,
            selectAllOnFocus = settings.selectAllOnFocus,
            modifier = Modifier.weight(1f),
        )

        // Target sits directly right of the actual reps: the number you are
        // aiming for next to the number you just entered. A target edited in
        // this session shadows the plan's.
        val target = set.targetReps ?: planned?.targetRepsMin
        val targetText = when {
            set.setType == SetType.FAILURE -> stringResource(R.string.amrap)
            target != null -> "$target"
            else -> "—"
        }
        CompactValueButton(
            value = targetText,
            label = stringResource(R.string.target_short),
            onClick = onOpenTarget,
            enabled = !locked && set.setType != SetType.FAILURE,
            modifier = Modifier.weight(0.9f),
        )
        CompactValueButton(
            value = "${set.restSec}s",
            label = stringResource(R.string.rest_s),
            onClick = onOpenRest,
            enabled = !locked,
            modifier = Modifier.weight(0.9f),
        )

        Box(
            modifier = Modifier
                .width(64.dp)
                .height(40.dp),
            contentAlignment = Alignment.Center,
        ) {
            when {
                set.completed -> IconButton(
                    onClick = { vm.uncompleteSet(set) },
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        Icons.Filled.CheckCircle,
                        contentDescription = stringResource(R.string.undo_set),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }

                isCurrent -> Button(
                    onClick = ::finishSet,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        stringResource(R.string.finish_set),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                    )
                }

                else -> IconButton(
                    onClick = ::finishSet,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = stringResource(R.string.finish_set),
                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f),
                    )
                }
            }
        }
    }
    if (settings.stepperLoad || settings.stepperReps) {
        // Load steps by the exercise's own increment when it has one, else the
        // unit's usual plate/level step; reps always by one.
        val loadStep = se.exercise.progressionIncrement
            ?.let { Units.toDisplay(it, settings.unit, measurement) }
            ?: Units.stepSize(settings.unit, measurement)
        SetStepperRow(
            showLoad = settings.stepperLoad,
            showReps = settings.stepperReps,
            onLoad = { direction ->
                val current = loadText.replace(',', '.').toDoubleOrNull() ?: 0.0
                var next = current + direction * loadStep
                // Assistance on a bodyweight exercise is a negative load; nothing else is.
                if (measurement != MeasurementType.BODYWEIGHT) next = next.coerceAtLeast(0.0)
                val text = Units.formatValue(next)
                onLoadText(text)
                val kg = Units.fromDisplay(text.toDoubleOrNull() ?: 0.0, settings.unit, measurement)
                vm.updateSetValues(set, kg, repsText.toIntOrNull() ?: 0)
            },
            onReps = { direction ->
                val next = ((repsText.toIntOrNull() ?: 0) + direction).coerceAtLeast(0)
                onRepsText(next.toString())
                vm.updateSetValues(set, currentLoadKg(), next)
            },
        )
    }
    SetRowFooter(se, set, previous, settings, isCurrent)
    }
}

/**
 * The optional +/- row under a set's fields, one pair under the load slot and
 * one under the reps slot, spaced exactly like the row above so each pair sits
 * under the number it changes. The row itself is too tight for the buttons.
 */
@Composable
private fun SetStepperRow(
    showLoad: Boolean,
    showReps: Boolean,
    onLoad: (direction: Int) -> Unit,
    onReps: (direction: Int) -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 3.dp),
    ) {
        Spacer(Modifier.width(34.dp))
        Box(Modifier.weight(1.25f)) { if (showLoad) StepperPair(onLoad) }
        Box(Modifier.weight(1f)) { if (showReps) StepperPair(onReps) }
        Spacer(Modifier.weight(0.9f))
        Spacer(Modifier.weight(0.9f))
        Spacer(Modifier.width(64.dp))
    }
}

/** A minus and a plus sharing one rounded box, each half its own target. */
@Composable
private fun StepperPair(onStep: (direction: Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .height(30.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.surfaceVariant),
    ) {
        @Composable
        fun Half(label: String, contentDescription: String, direction: Int) {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clickable(onClickLabel = contentDescription) { onStep(direction) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        Half("−", stringResource(R.string.decrease), -1)
        Spacer(
            Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(colors.outline.copy(alpha = 0.4f)),
        )
        Half("+", stringResource(R.string.increase), +1)
    }
}

/** Equipment that means the load is split across two ends of a bar. */
private val BAR_EQUIPMENT = setOf(Equipment.BARBELL, Equipment.EZ_BAR, Equipment.SMITH_MACHINE)

/**
 * The small grey line under a set: what this set was last time, and — on the
 * set you are actually about to do — what to hang on the bar for it. Renders
 * nothing at all when both are switched off, so rows stay one line high.
 */
@Composable
private fun SetRowFooter(
    se: SessionExerciseWithDetails,
    set: LoggedSet,
    previous: LoggedSet?,
    settings: Settings,
    isCurrent: Boolean,
) {
    val measurement = se.exercise.measurementType
    val previousText = previous
        ?.takeIf { settings.showLastSessionValues }
        ?.let {
            stringResource(
                R.string.last_session_set,
                Units.formatLoad(it.load, settings.unit, measurement),
                it.reps,
            )
        }

    // Plates are for the bar you are walking up to, so this only shows on the
    // current set rather than turning every row into two lines.
    val platesText = if (
        settings.plateCalculator &&
        isCurrent &&
        measurement == MeasurementType.WEIGHT_KG &&
        se.exercise.equipment.any { it in BAR_EQUIPMENT }
    ) {
        // Computed in the display unit: a lifter reading "20" wants the disc
        // stamped 20, not its conversion.
        val total = Units.toDisplay(set.load, settings.unit, measurement)
        val bar = Units.toDisplay(settings.barWeightKg, settings.unit, measurement)
        PlateCalculator.forTotal(total, bar, PlateCalculator.platesFor(settings.unit))
            ?.let { loading ->
                when {
                    loading.perSide.isEmpty() -> stringResource(R.string.plates_bar_only)
                    else -> {
                        val discs = loading.perSideGrouped.joinToString(" + ") { (plate, count) ->
                            if (count > 1) "${Units.formatValue(plate)}×$count"
                            else Units.formatValue(plate)
                        }
                        stringResource(
                            if (loading.isExact) R.string.plates_per_side
                            else R.string.plates_per_side_approx,
                            discs,
                        )
                    }
                }
            }
    } else null

    val parts = listOfNotNull(previousText, platesText)
    if (parts.isEmpty()) return
    Text(
        parts.joinToString("   ·   "),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        // Indented past the set-type marker so it lines up under the numbers.
        modifier = Modifier.padding(start = 38.dp, top = 1.dp),
    )
}

/** Digits allowed in the load and reps fields; three is plenty for both. */
private const val MAX_INPUT_DIGITS = 3

/** Time given to layout (and the keyboard) to settle before measuring for the centre scroll. */
private const val CENTER_SCROLL_SETTLE_MS = 80L

/** Don't bother animating a scroll shorter than this; it just looks like jitter. */
private const val CENTER_SCROLL_THRESHOLD_PX = 24f

/**
 * Keeps the load field narrow: at most three whole digits plus one decimal,
 * with an optional leading minus for bodyweight assistance.
 */
private fun limitLoadInput(text: String): String {
    val cleaned = text.filter { it.isDigit() || it == '.' || it == ',' || it == '-' }
    val negative = cleaned.startsWith("-")
    val body = if (negative) cleaned.drop(1) else cleaned
    val separator = body.indexOfFirst { it == '.' || it == ',' }
    val whole: String
    val fraction: String
    if (separator < 0) {
        whole = body.filter(Char::isDigit).take(MAX_INPUT_DIGITS)
        fraction = ""
    } else {
        whole = body.take(separator).filter(Char::isDigit).take(MAX_INPUT_DIGITS)
        fraction = body.drop(separator + 1).filter(Char::isDigit).take(1)
    }
    val separatorText = if (separator < 0) "" else body[separator].toString()
    return (if (negative) "-" else "") + whole + separatorText + fraction
}

/** Compact square marker for the set type; tapping it cycles the type. */
@Composable
private fun SetTypeMarker(label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(34.dp, 40.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(
                enabled = enabled,
                onClickLabel = stringResource(R.string.set_type),
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Target edit for one set. Session-only unless "apply to future sessions" is
 * ticked — the same choice the rest dialog offers. Targets used to rewrite the
 * plan unconditionally, which made the two dialogs behave differently for no
 * reason anyone could name.
 */
@Composable
private fun TargetDialog(
    initial: Int?,
    canApplyToPlan: Boolean,
    onSave: (reps: Int?, applyToPlan: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var targetText by remember { mutableStateOf(initial?.toString() ?: "") }
    var applyToPlan by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.target_reps)) },
        text = {
            Column {
                OutlinedTextField(
                    value = targetText,
                    onValueChange = { targetText = it.filter(Char::isDigit).take(3) },
                    label = { Text(stringResource(R.string.target_min)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.width(110.dp),
                )
                if (canApplyToPlan) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = applyToPlan,
                            onCheckedChange = { applyToPlan = it },
                        )
                        Text(
                            stringResource(R.string.apply_future_sessions),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(targetText.toIntOrNull(), applyToPlan)
                onDismiss()
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun RestDialog(
    initial: Int,
    step: Int,
    canApplyToPlan: Boolean,
    onSave: (restSec: Int, applyToPlan: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var value by remember { mutableStateOf(initial.toString()) }
    var applyToPlan by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rest_duration)) },
        text = {
            Column {
                Text(stringResource(R.string.rest_zero_hint), style = MaterialTheme.typography.bodySmall)
                StepperNumberField(
                    value = value,
                    onValueChange = { value = it },
                    step = step.toDouble(),
                    label = stringResource(R.string.seconds),
                    integerOnly = true,
                )
                if (canApplyToPlan) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = applyToPlan,
                            onCheckedChange = { applyToPlan = it },
                        )
                        Text(
                            stringResource(R.string.apply_future_sessions),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave((value.toIntOrNull() ?: initial).coerceAtLeast(0), applyToPlan)
                onDismiss()
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

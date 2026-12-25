package dev.hinny.skrot.ui.gyms

import dev.hinny.skrot.ui.common.FabClearance
import androidx.compose.foundation.layout.PaddingValues
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Redo
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.hinny.skrot.AppContainer
import dev.hinny.skrot.R
import dev.hinny.skrot.data.model.Equipment
import dev.hinny.skrot.data.model.Exercise
import dev.hinny.skrot.data.model.Gym
import dev.hinny.skrot.data.model.GymExercise
import dev.hinny.skrot.data.prefs.Settings
import dev.hinny.skrot.ui.common.EditHistory
import dev.hinny.skrot.ui.common.PendingChangesBar
import dev.hinny.skrot.ui.common.UnsavedChangesGuard
import dev.hinny.skrot.ui.common.ReorderHandle
import dev.hinny.skrot.ui.common.ReorderLockButton
import dev.hinny.skrot.ui.common.rememberReorderLock
import dev.hinny.skrot.ui.common.rememberReorderState
import dev.hinny.skrot.ui.common.reorderableRow
import dev.hinny.skrot.ui.common.displayName
import dev.hinny.skrot.ui.common.ExerciseMeta
import dev.hinny.skrot.ui.common.equipmentLabel
import dev.hinny.skrot.ui.containerViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

@OptIn(ExperimentalCoroutinesApi::class)
class GymsViewModel(private val container: AppContainer) : ViewModel() {
    private val db = container.db
    val gyms = MutableStateFlow<List<Gym>>(emptyList())
    val exercises = MutableStateFlow<List<Exercise>>(emptyList())

    private val editingGymId = MutableStateFlow<Long?>(null)

    /**
     * The gym being edited, as a working copy. Edits stay here until Apply, so
     * a half-typed name never reaches the pickers that read the gym list.
     */
    val editingGym = MutableStateFlow<Gym?>(null)
    val editingAvailable = MutableStateFlow<Set<Long>>(emptySet())

    /**
     * A gym's editable state is its own row plus the set of exercises marked
     * available there, so both travel together as one undoable snapshot.
     */
    val edits = EditHistory<Pair<Gym, Set<Long>>>()
    val confirmEdits = edits.confirmEdits
    val hasPendingChanges = edits.hasPendingChanges
    val canUndo = edits.canUndo
    val canRedo = edits.canRedo
    val revision = edits.revision

    /** The live draft as one value, for comparing against the baseline. */
    private fun snapshot(): Pair<Gym, Set<Long>>? =
        editingGym.value?.let { it to editingAvailable.value }

    init {
        viewModelScope.launch { db.gymDao().observeAll().collect { gyms.value = it } }
        viewModelScope.launch { container.observeExercises().collect { exercises.value = it } }
        viewModelScope.launch {
            editingGymId.flatMapLatest { id ->
                if (id == null) {
                    flowOf<Pair<Gym?, Set<Long>>>(null to emptySet())
                } else {
                    combine(
                        db.gymDao().observeById(id),
                        db.gymDao().observeExerciseIdsAt(id),
                    ) { gym, ids -> gym to ids.toSet() }
                }
            }.collect { (gym, available) ->
                // What the database holds is the baseline. It is adopted into
                // the draft only when a different gym is opened: otherwise the
                // write from Apply would land back on top of edits made since.
                val switchedGym = gym == null || edits.baseline?.first?.id != gym.id
                edits.rebaseline(gym?.let { it to available })
                if (switchedGym) {
                    editingGym.value = gym
                    editingAvailable.value = available
                    edits.clearHistory()
                }
                edits.refresh(snapshot())
            }
        }
        viewModelScope.launch {
            container.settings.settings.collect {
                edits.confirmEdits.value = it.confirmLibraryEdits
                // Turning confirmation off commits what is already drafted
                // rather than stranding it with no bar left to Apply from.
                if (!it.confirmLibraryEdits) applyChanges()
                edits.refresh(snapshot())
            }
        }
    }

    /**
     * Every mutation below (rename, toggle an exercise, bulk-add, ...) changes
     * the draft only; [applyChanges] is the single place that writes.
     */
    private fun edit(transform: (Gym, Set<Long>) -> Pair<Gym, Set<Long>>) {
        val (gym, available) = snapshot() ?: return
        val (newGym, newAvailable) = transform(gym, available)
        if (newGym == gym && newAvailable == available) return
        edits.push(gym to available)
        editingGym.value = newGym
        editingAvailable.value = newAvailable
        edits.refresh(newGym to newAvailable)
        if (!confirmEdits.value) applyChanges()
    }

    /**
     * Writes the draft: the gym row, then the availability list as a diff.
     *
     * @param onWritten runs once the draft is on disk
     */
    fun applyChanges(onWritten: () -> Unit = {}) {
        // One write at a time, each taking the draft as it is by then.
        viewModelScope.launch {
            edits.writeLock.withLock { write() }
            onWritten()
        }
    }

    private suspend fun write() {
        val (gym, available) = snapshot() ?: return
        val baseline = edits.baseline
        if (baseline?.first == gym && baseline.second == available) return
        db.gymDao().update(gym)
        val current = db.gymDao().exerciseIdsAt(gym.id).toSet()
        for (id in current - available) db.gymDao().removeExercise(gym.id, id)
        val toAdd = available - current
        if (toAdd.isNotEmpty()) {
            db.gymDao().addExercises(toAdd.map { GymExercise(gym.id, it) })
        }
        edits.rebaseline(gym to available)
    }

    /** Throws the draft away. Nothing was written, so there is nothing to undo. */
    fun cancelChanges() {
        val (gym, available) = edits.baseline ?: return
        editingGym.value = gym
        editingAvailable.value = available
        edits.clearHistory()
        edits.refresh(gym to available)
    }

    fun undo() {
        val (gym, available) = edits.undo(snapshot() ?: return) ?: return
        editingGym.value = gym
        editingAvailable.value = available
        edits.refresh(gym to available)
        if (!confirmEdits.value) applyChanges()
    }

    fun redo() {
        val (gym, available) = edits.redo(snapshot() ?: return) ?: return
        editingGym.value = gym
        editingAvailable.value = available
        edits.refresh(gym to available)
        if (!confirmEdits.value) applyChanges()
    }

    /** Reorders gyms; the list is presented in [Gym.position] order. */
    fun move(from: Int, to: Int) {
        val current = gyms.value
        if (from !in current.indices || to !in current.indices || from == to) return
        viewModelScope.launch {
            val reordered = current.toMutableList()
            reordered.add(to, reordered.removeAt(from))
            reordered.forEachIndexed { index, gym ->
                if (gym.position != index) db.gymDao().update(gym.copy(position = index))
            }
        }
    }

    fun enterEditing(gymId: Long) {
        editingGymId.value = gymId
    }

    fun exitEditing() {
        editingGymId.value = null
    }

    fun create(name: String) {
        viewModelScope.launch {
            val makeDefault = gyms.value.isEmpty()
            val id = db.gymDao().insert(Gym(name = name, isDefault = makeDefault))
            editingGymId.value = id
        }
    }

    fun rename(gym: Gym, name: String) {
        // Renaming a gym from the list that is not the one open in the editor
        // is not a drafted edit; there is no Apply bar to confirm it with.
        if (gym.id != editingGym.value?.id) {
            viewModelScope.launch { db.gymDao().update(gym.copy(name = name)) }
            return
        }
        edit { current, available -> current.copy(name = name) to available }
    }

    fun delete(gym: Gym) {
        viewModelScope.launch {
            db.routineDao().clearDefaultGym(gym.id)
            db.gymDao().delete(gym)
            if (editingGymId.value == gym.id) editingGymId.value = null
        }
    }

    fun setDefault(gym: Gym) {
        viewModelScope.launch { db.gymDao().setDefault(gym.id) }
    }

    fun toggleExercise(gymId: Long, exerciseId: Long, available: Boolean) {
        edit { gym, current ->
            gym to if (available) current + exerciseId else current - exerciseId
        }
    }

    /** Bulk helper: mark every exercise with this equipment as available. */
    fun addAllWithEquipment(gymId: Long, equipment: Equipment) {
        val ids = exercises.value.filter { equipment in it.equipment }.map { it.id }
        edit { gym, current -> gym to current + ids }
    }

    fun addAll(gymId: Long) {
        val ids = exercises.value.map { it.id }
        edit { gym, current -> gym to current + ids }
    }
}

@Composable
fun GymsScreen(container: AppContainer, settings: Settings) {
    val vm = containerViewModel(container) { c, _ -> GymsViewModel(c) }
    val gyms by vm.gyms.collectAsState()
    val gymReorder = rememberReorderState { from, to -> vm.move(from, to) }
    val orderLocked = rememberReorderLock(settings.listsLockedByDefault)
    val exercises by vm.exercises.collectAsState()
    val editing by vm.editingGym.collectAsState()
    val available by vm.editingAvailable.collectAsState()
    val hasPendingChanges by vm.hasPendingChanges.collectAsState()
    val canUndo by vm.canUndo.collectAsState()
    val revision by vm.revision.collectAsState()
    val canRedo by vm.canRedo.collectAsState()
    var showCreate by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }

    val gym = editing
    if (gym == null) {
        Scaffold(
            floatingActionButton = {
                ExtendedFloatingActionButton(onClick = { showCreate = true }) {
                    Icon(Icons.Filled.Add, null)
                    Text(stringResource(R.string.new_gym))
                }
            },
        ) { padding ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 16.dp),
                contentPadding = PaddingValues(bottom = FabClearance),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.gyms),
                            style = MaterialTheme.typography.headlineMedium,
                            modifier = Modifier
                                .weight(1f)
                                .padding(vertical = 12.dp),
                        )
                        ReorderLockButton(orderLocked)
                    }
                    Text(
                        stringResource(R.string.gyms_hint),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                items(gyms.size) { i ->
                    val g = gyms[i]
                    Card(
                        Modifier
                            .fillMaxWidth()
                            .then(
                                if (orderLocked.value) Modifier
                                else Modifier.reorderableRow(gymReorder, i, gyms.size)
                            )
                            .clickable { vm.enterEditing(g.id) },
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (!orderLocked.value) {
                                ReorderHandle(gymReorder, i, gyms.size)
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(
                                g.name,
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { vm.setDefault(g) }) {
                                if (g.isDefault) {
                                    Icon(
                                        Icons.Filled.Star,
                                        stringResource(R.string.default_gym),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                } else {
                                    Icon(Icons.Outlined.StarOutline, stringResource(R.string.set_default))
                                }
                            }
                            IconButton(onClick = { vm.delete(g) }) {
                                Icon(Icons.Filled.Delete, stringResource(R.string.delete))
                            }
                        }
                    }
                }
            }
        }
    } else {
        // Gym editor: which exercises are available here
        var name by remember(gym.id, revision) { mutableStateOf(gym.name) }
        // Closing the editor keeps the draft rather than losing it: Done
        // applies it, and Back asks — or, with nothing pending, goes back to
        // the gym list rather than off the screen altogether.
        val saveAndClose = { vm.applyChanges { vm.exitEditing() } }
        BackHandler(enabled = !hasPendingChanges) { vm.exitEditing() }
        UnsavedChangesGuard(
            hasPendingChanges = hasPendingChanges,
            onSave = saveAndClose,
            onDiscard = {
                vm.cancelChanges()
                vm.exitEditing()
            },
        )
        val exerciseNames = exercises.associateWith { it.displayName() }
        Column(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 12.dp),
                ) {
                    IconButton(onClick = { vm.undo() }, enabled = canUndo) {
                        Icon(Icons.Filled.Undo, stringResource(R.string.undo))
                    }
                    IconButton(onClick = { vm.redo() }, enabled = canRedo) {
                        Icon(Icons.Filled.Redo, stringResource(R.string.redo))
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = saveAndClose) {
                        Text(stringResource(R.string.done))
                    }
                }
            }
            item {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; vm.rename(gym, it) },
                    label = { Text(stringResource(R.string.name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                Text(
                    stringResource(R.string.available_exercises, available.size),
                    style = MaterialTheme.typography.titleSmall,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    FilterChip(
                        selected = false,
                        onClick = { vm.addAll(gym.id) },
                        label = { Text(stringResource(R.string.select_all)) },
                    )
                    Equipment.entries.forEach { eq ->
                        FilterChip(
                            selected = false,
                            onClick = { vm.addAllWithEquipment(gym.id, eq) },
                            label = { Text(stringResource(R.string.all_of, equipmentLabel(eq).lowercase())) },
                        )
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(R.string.search)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            val filtered = exercises.filter {
                query.isBlank() || (exerciseNames[it] ?: "").contains(query, ignoreCase = true)
            }
            items(filtered.size) { i ->
                val e = filtered[i]
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { vm.toggleExercise(gym.id, e.id, e.id !in available) },
                ) {
                    Checkbox(
                        checked = e.id in available,
                        onCheckedChange = { vm.toggleExercise(gym.id, e.id, it) },
                    )
                    Spacer(Modifier.width(4.dp))
                    Column {
                        Text(e.displayName())
                        ExerciseMeta(e)
                    }
                }
            }
            item { Spacer(Modifier.height(40.dp)) }
        }
        if (hasPendingChanges) {
            PendingChangesBar(onApply = { vm.applyChanges() }, onCancel = { vm.cancelChanges() })
        }
        }
    }

    if (showCreate) {
        var newName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text(stringResource(R.string.new_gym)) },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text(stringResource(R.string.name)) },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newName.isNotBlank()) {
                        vm.create(newName.trim())
                        showCreate = false
                    }
                }) { Text(stringResource(R.string.create)) }
            },
            dismissButton = {
                TextButton(onClick = { showCreate = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

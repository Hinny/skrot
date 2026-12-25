package dev.hinny.skrot.domain

import dev.hinny.skrot.data.model.LoggedSet
import dev.hinny.skrot.data.model.PlannedSet
import dev.hinny.skrot.data.model.SetType

/**
 * Turns the sets of a workout done from scratch into the planned sets of a new
 * program day, so "save as program" gives you back what you just did.
 *
 * Reps that were actually entered become the target (the bottom of the range,
 * where progression starts counting from); a failure set has no target, as in
 * the day editor. Loads are not planned: the program pre-fills from the last
 * session like any other, and this session is now that last session.
 */
object ProgramFromSession {

    fun plannedSets(plannedExerciseId: Long, logged: List<LoggedSet>): List<PlannedSet> =
        logged.sortedBy { it.position }.mapIndexed { index, set ->
            PlannedSet(
                plannedExerciseId = plannedExerciseId,
                position = index,
                setType = set.setType,
                targetRepsMin = when {
                    set.setType == SetType.FAILURE -> null
                    set.reps > 0 -> set.reps
                    else -> set.targetReps
                },
                restSec = set.restSec,
            )
        }
}

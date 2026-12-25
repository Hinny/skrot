package dev.hinny.skrot.data.db

import androidx.room.withTransaction
import dev.hinny.skrot.data.model.PlannedExercise
import dev.hinny.skrot.data.model.Routine
import dev.hinny.skrot.data.model.RoutineDay
import dev.hinny.skrot.domain.ProgramFromSession

/**
 * Saves a workout that was started from scratch as a new one-day program, and
 * makes the session belong to it, as if it had been started from that day.
 *
 * The link is the point: the next time the day is started it pre-fills from
 * this session, the session shows up under the program in history, and a
 * session still in progress gets "Update program day" for any changes made
 * after saving.
 *
 * Supersets and set order come across as they are in the session. The new
 * program is not made active; that stays a choice made in the program list.
 *
 * @return the new program's id, or null if the session is gone or already
 *   belongs to a program
 */
suspend fun SkrotDatabase.saveSessionAsProgram(
    sessionId: Long,
    programName: String,
    dayName: String,
): Long? = withTransaction {
    val sessions = sessionDao()
    val routines = routineDao()
    val content = sessions.sessionWithContent(sessionId) ?: return@withTransaction null
    if (content.session.routineId != null) return@withTransaction null

    val routineId = routines.insert(
        Routine(
            name = programName,
            position = routines.nextPosition(),
            defaultGymId = content.session.gymId?.takeIf { !content.session.temporaryVisit },
        )
    )
    val dayId = routines.insertDay(RoutineDay(routineId = routineId, name = dayName))

    content.blocks.forEachIndexed { blockIndex, block ->
        block.forEachIndexed { inBlockIndex, se ->
            val peId = routines.insertPlannedExercise(
                PlannedExercise(
                    dayId = dayId,
                    exerciseId = se.exercise.id,
                    blockPos = blockIndex,
                    inBlockPos = inBlockIndex,
                )
            )
            ProgramFromSession.plannedSets(peId, se.sets).forEach { routines.insertPlannedSet(it) }
            sessions.updateSessionExercise(se.sessionExercise.copy(plannedExerciseId = peId))
        }
    }
    sessions.updateSession(content.session.copy(routineId = routineId, routineDayId = dayId))
    routineId
}

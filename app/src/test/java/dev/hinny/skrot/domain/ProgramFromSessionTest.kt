package dev.hinny.skrot.domain

import dev.hinny.skrot.data.model.LoggedSet
import dev.hinny.skrot.data.model.SetType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProgramFromSessionTest {

    private fun logged(position: Int, reps: Int, type: SetType = SetType.STANDARD, rest: Int = 90) =
        LoggedSet(
            sessionExerciseId = 1,
            position = position,
            setType = type,
            reps = reps,
            restSec = rest,
        )

    @Test
    fun `entered reps become the target and order is kept`() {
        val planned = ProgramFromSession.plannedSets(
            plannedExerciseId = 7,
            logged = listOf(logged(1, 8, rest = 120), logged(0, 10, SetType.WARMUP, rest = 60)),
        )
        assertEquals(listOf(0, 1), planned.map { it.position })
        assertEquals(listOf(SetType.WARMUP, SetType.STANDARD), planned.map { it.setType })
        assertEquals(listOf(10, 8), planned.map { it.targetRepsMin })
        assertEquals(listOf(60, 120), planned.map { it.restSec })
        assertEquals(listOf(7L, 7L), planned.map { it.plannedExerciseId })
    }

    @Test
    fun `failure sets have no target`() {
        val planned = ProgramFromSession.plannedSets(1, listOf(logged(0, 15, SetType.FAILURE)))
        assertNull(planned.single().targetRepsMin)
    }

    @Test
    fun `a set with no reps falls back to its session target`() {
        val set = logged(0, 0).copy(targetReps = 12)
        assertEquals(12, ProgramFromSession.plannedSets(1, listOf(set)).single().targetRepsMin)
        assertNull(ProgramFromSession.plannedSets(1, listOf(logged(0, 0))).single().targetRepsMin)
    }
}

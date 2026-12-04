package org.petkitlocal.feature.device.feeder

import java.time.DayOfWeek
import java.time.LocalTime
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.petkitlocal.core.domain.model.Meal
import org.petkitlocal.core.domain.model.Portions

/** The weekly plan edited day by day (issue #128): what each edit does to the draft. */
class PlanDraftTest {
    private val week = PlanDraft(FeederFixtures.dualPlan.groups, dual = true)

    private fun PlanDraft.edits(vararg edits: PlanEdit) = edits.fold(this) { draft, edit -> draft.apply(edit) }

    @Test
    fun `the week has every day's meals, and a day opens with its own`() {
        assertEquals(listOf(LocalTime.of(7, 30)), week.meals(DayOfWeek.MONDAY).map { it.time })
        assertEquals(2, week.meals(DayOfWeek.SUNDAY).size)

        val open = week.apply(PlanEdit.OpenDay(DayOfWeek.SATURDAY)).day!!
        assertEquals(week.meals(DayOfWeek.SATURDAY), open.meals)
        assertFalse(open.changed)
    }

    @Test
    fun `a new meal takes its place in time order, the day then asks before being left`() {
        val draft = week.edits(
            PlanEdit.OpenDay(DayOfWeek.MONDAY),
            PlanEdit.AddMeal,
            PlanEdit.MealTime(LocalTime.of(6, 0)),
            PlanEdit.ConfirmMeal,
        )
        val day = draft.day!!
        assertEquals(listOf(LocalTime.of(6, 0), LocalTime.of(7, 30)), day.meals.map { it.time })
        assertNull(day.id(0))
        assertTrue(day.changed)

        assertTrue(draft.apply(PlanEdit.CloseDay()).day!!.discarding)
        assertFalse(draft.edits(PlanEdit.CloseDay(), PlanEdit.KeepEditing).day!!.discarding)
        assertNull(draft.apply(PlanEdit.CloseDay(force = true)).day)
        // Left without saving: the week is as it was.
        assertEquals(week.week, draft.apply(PlanEdit.CloseDay(force = true)).week)
    }

    @Test
    fun `a meal giving nothing or at a time already taken stays open with its problem`() {
        val nothing = week.edits(
            PlanEdit.OpenDay(DayOfWeek.SUNDAY),
            PlanEdit.EditMeal(0),
            PlanEdit.MealPortions(1, 0),
            PlanEdit.MealPortions(2, 0),
            PlanEdit.ConfirmMeal,
        ).day!!
        assertEquals(MealProblem.NothingServed, nothing.meal?.problem)
        assertFalse(nothing.changed)

        val twice = week.edits(
            PlanEdit.OpenDay(DayOfWeek.SUNDAY),
            PlanEdit.EditMeal(0),
            PlanEdit.MealTime(LocalTime.of(18, 0)),
            PlanEdit.ConfirmMeal,
        ).day!!
        assertEquals(MealProblem.SameTime, twice.meal?.problem)
        // A change clears it.
        assertNull(
            week.edits(
                PlanEdit.OpenDay(DayOfWeek.SUNDAY),
                PlanEdit.EditMeal(0),
                PlanEdit.MealTime(LocalTime.of(18, 0)),
                PlanEdit.ConfirmMeal,
                PlanEdit.MealTime(LocalTime.of(19, 0)),
            ).day!!.meal?.problem,
        )
    }

    @Test
    fun `deleting a meal asks first, then removes it`() {
        val asked = week.edits(PlanEdit.OpenDay(DayOfWeek.SUNDAY), PlanEdit.EditMeal(1), PlanEdit.DeleteMeal())
        assertTrue(asked.day!!.meal!!.deleting)
        assertFalse(asked.apply(PlanEdit.CancelDelete).day!!.meal!!.deleting)

        val removed = asked.apply(PlanEdit.DeleteMeal(confirmed = true)).day!!
        assertEquals(listOf(LocalTime.of(8, 0)), removed.meals.map { it.time })
        assertNull(removed.meal)
        assertTrue(removed.changed)
    }

    @Test
    fun `a day of 24 meals says so rather than add one`() {
        val full = List(24) { Meal(null, LocalTime.of(it, 0), Portions.Dual(1, 0)) }
        val draft = week.copy(week = week.week + (DayOfWeek.MONDAY to full))
            .edits(PlanEdit.OpenDay(DayOfWeek.MONDAY), PlanEdit.AddMeal)
        assertTrue(draft.day!!.full)
        assertNull(draft.day.meal)
    }

    @Test
    fun `saving applies the day to the days chosen, as new meals there`() {
        val draft = week.edits(
            PlanEdit.OpenDay(DayOfWeek.SUNDAY),
            PlanEdit.SaveDay,
            PlanEdit.ToggleApply(DayOfWeek.WEDNESDAY),
            PlanEdit.ToggleApply(DayOfWeek.FRIDAY),
            PlanEdit.ToggleApply(DayOfWeek.FRIDAY),
        )
        assertEquals(setOf(DayOfWeek.WEDNESDAY), draft.day!!.applying)

        val saved = draft.saved()
        assertEquals(
            saved.getValue(DayOfWeek.SUNDAY).map {
                it.time
            },
            saved.getValue(DayOfWeek.WEDNESDAY).map { it.time },
        )
        assertTrue(saved.getValue(DayOfWeek.WEDNESDAY).all { it.id == null })
        assertEquals(week.meals(DayOfWeek.SUNDAY), saved.getValue(DayOfWeek.SUNDAY))
        assertEquals(week.meals(DayOfWeek.FRIDAY), saved.getValue(DayOfWeek.FRIDAY))

        assertEquals(DayOfWeek.entries.toSet() - DayOfWeek.SUNDAY, draft.apply(PlanEdit.ApplyToAll).day!!.applying)
        assertEquals(emptySet<DayOfWeek>(), draft.apply(PlanEdit.ApplyToNone).day!!.applying)
        assertNull(draft.apply(PlanEdit.DismissApply).day!!.applying)
    }

    @Test
    fun `every day opens with today's meals and saves them to all seven days, asking first when they differ`() {
        assertFalse(week.sameEveryDay)
        val open = week.edits(PlanEdit.OpenAllDays(DayOfWeek.SUNDAY), PlanEdit.EditMeal(0), PlanEdit.MealPortions(1, 3))
            .apply(PlanEdit.ConfirmMeal)
        val day = open.day!!
        assertTrue(day.allDays)
        assertEquals(week.meals(DayOfWeek.SUNDAY).size, day.meals.size)

        val asked = open.apply(PlanEdit.AskReplace)
        assertTrue(asked.day!!.replacing)
        assertFalse(asked.apply(PlanEdit.KeepEditing).day!!.replacing)

        val saved = asked.apply(PlanEdit.SaveDay)
        assertEquals(DayOfWeek.entries.toSet() - DayOfWeek.SUNDAY, saved.day!!.applying)
        val after = PlanDraft(saved.saved(), dual = true)
        assertTrue(after.sameEveryDay)
        assertEquals(
            day.meals.map { it.time to it.portions },
            after.meals(DayOfWeek.WEDNESDAY).map {
                it.time to
                    it.portions
            },
        )
    }

    private fun DayDraft.id(index: Int): String? = meals[index].id
}

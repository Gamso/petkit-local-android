package org.petkitlocal.feature.device.feeder

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.petkitlocal.core.domain.DomainError
import org.petkitlocal.core.domain.devicepage.DevicePart
import org.petkitlocal.core.domain.devicepage.Hotspot
import org.petkitlocal.core.domain.feeder.FeedProblem
import org.petkitlocal.core.domain.feeder.FeederDayFilter
import org.petkitlocal.core.domain.feeder.FeederPage
import org.petkitlocal.core.domain.feeder.FeedingPlanRules
import org.petkitlocal.core.domain.model.DeferredFeedRequest
import org.petkitlocal.core.domain.model.FeedingGroup
import org.petkitlocal.core.domain.model.Meal
import org.petkitlocal.core.domain.model.Portions
import org.petkitlocal.feature.device.common.CommandState
import org.petkitlocal.feature.device.litter.PageLoadState

/**
 * What the feeder page shows: [page] is the caches (null until read, or when the device is gone,
 * which [loaded] tells apart); [commands] is what its buttons and writes did (the plan and the
 * one-off feeds included); the rest is the page's own state, the forms being edited among it.
 */
data class FeederUiState(
    val page: FeederPage? = null,
    override val loaded: Boolean = false,
    override val refreshing: Boolean = false,
    override val refreshError: DomainError? = null,
    /** The live socket cannot reach the server: what is shown is the last known data. */
    val liveUnreachable: Boolean = false,
    val commands: CommandState = CommandState(),
    /** The phone's time zone and local day, which times and "today" are shown in. */
    val zone: ZoneId = ZoneId.systemDefault(),
    val today: LocalDate = LocalDate.now(zone),
    val openPart: DevicePart? = null,
    val planDraft: PlanDraft? = null,
    val serveDraft: ServeDraft? = null,
    /** The chip picked over the day's list. */
    val dayFilter: FeederDayFilter = FeederDayFilter.All,
    /** The pet the meals-eaten chart shows alone; null shows every pet. */
    val petFilter: Long? = null,
) : PageLoadState {
    val offline: Boolean get() = liveUnreachable || refreshError is DomainError.Network

    val openHotspot: Hotspot? get() = page?.hotspots?.firstOrNull { it.part == openPart }

    /** The chip the day's list follows: All when the one picked is not offered. */
    val shownDayFilter: FeederDayFilter
        get() = dayFilter.takeIf { it in page?.day?.filters.orEmpty() } ?: FeederDayFilter.All

    /** Whether the command or write [key] is in flight. */
    fun sending(key: String): Boolean = key in commands.sending
}

/**
 * The weekly plan being edited, day by day as PetKit's app does (issue #128): [week] holds every
 * day's meals as last read or saved, [day] the day open, if any. Saving a day sends the whole
 * week, folded back into the API's groups ([FeedingPlanRules.groups]).
 */
data class PlanDraft(val week: Map<DayOfWeek, List<Meal>>, val dual: Boolean, val day: DayDraft? = null) {
    constructor(groups: List<FeedingGroup>, dual: Boolean) : this(FeedingPlanRules.byDay(groups), dual)

    fun meals(day: DayOfWeek): List<Meal> = week[day].orEmpty()

    /** Whether every day serves the same meals, at the same times and portions. */
    val sameEveryDay: Boolean
        get() = DayOfWeek.entries.map { day -> meals(day).map { it.time to it.portions } }.distinct().size == 1

    /** The week once the open day's meals are given to it and to the days it is applied to. */
    fun saved(): Map<DayOfWeek, List<Meal>> {
        val open = day ?: return week
        val to = open.applying.orEmpty() + open.day
        return week + to.associateWith { target ->
            // A day the meals are copied to takes them as new: their ids are the open day's.
            if (target == open.day) open.meals else open.meals.map { it.copy(id = null) }
        }
    }
}

/**
 * One day's meals being edited: [meal] is the meal sheet open over it, [applying] the days chosen
 * in "apply to other days" while that question is open, [discarding] the question asked when the
 * day is left with changes, [full] that a meal was asked for past the day's 24, and [refusal]
 * the server's answer to the last save. With [allDays], the meals are every day's: opened from
 * [day]'s, saved to all seven, after [replacing] asked to replace days that differ.
 */
data class DayDraft(
    val day: DayOfWeek,
    val meals: List<Meal>,
    val changed: Boolean = false,
    val meal: MealDraft? = null,
    val applying: Set<DayOfWeek>? = null,
    val discarding: Boolean = false,
    val full: Boolean = false,
    val refusal: DomainError? = null,
    val allDays: Boolean = false,
    val replacing: Boolean = false,
)

/**
 * The meal sheet: [index] is the meal's place in the day, null for a new one. Its [problem]
 * shows once OK was pressed; [deleting] is the confirmation of its removal.
 */
data class MealDraft(
    val index: Int?,
    val id: String?,
    val time: LocalTime,
    val portions: Portions,
    val problem: MealProblem? = null,
    val deleting: Boolean = false,
)

/** Why a meal cannot be kept as it is. */
enum class MealProblem {
    NothingServed,
    SameTime,
}

/**
 * The serve sheet (issue #128): a meal now, or [later] at [date] and [time]. Its [portions] are
 * per hopper on a Dual-Hopper; now, they are bounded by the hoppers' own settings. Its problems
 * show once it was submitted; a [refusal] is the server's answer.
 */
data class ServeDraft(
    val later: Boolean,
    val date: LocalDate,
    val time: LocalTime,
    val portions: Portions,
    val checked: Boolean = false,
    val problems: Set<FeedProblem> = emptySet(),
    val refusal: DomainError? = null,
) {
    val request: DeferredFeedRequest get() = DeferredFeedRequest(date, time, portions)

    val shownProblems: Set<FeedProblem> get() = if (checked) problems else emptySet()
}

/** One change to a [PlanDraft]: opening a day, editing its meals, saving it to other days. */
sealed interface PlanEdit {
    data class OpenDay(val day: DayOfWeek) : PlanEdit

    /** "Every day": the meals of [today], to be saved to all seven days. */
    data class OpenAllDays(val today: DayOfWeek) : PlanEdit

    /** Back to the week: asks first when the day has changes, unless [force]d. */
    data class CloseDay(val force: Boolean = false) : PlanEdit

    data object KeepEditing : PlanEdit

    data object AddMeal : PlanEdit

    data class EditMeal(val index: Int) : PlanEdit

    data class MealTime(val time: LocalTime) : PlanEdit

    /** [hopper] is 1 or 2 on a Dual-Hopper, ignored on a single one. */
    data class MealPortions(val hopper: Int, val portions: Int) : PlanEdit

    /** OK on the meal sheet: kept in the day unless it has a problem, which it then shows. */
    data object ConfirmMeal : PlanEdit

    data object DismissMeal : PlanEdit

    /** Asks to remove the meal open, or ([confirmed]) removes it. */
    data class DeleteMeal(val confirmed: Boolean = false) : PlanEdit

    data object CancelDelete : PlanEdit

    /** Save on the day: asks which other days take its meals; every day's go to all seven. */
    data object SaveDay : PlanEdit

    /** Save on every day's meals while the days differ: asks before replacing them. */
    data object AskReplace : PlanEdit

    data class ToggleApply(val day: DayOfWeek) : PlanEdit

    data object ApplyToAll : PlanEdit

    /** "Tuesday only": no other day takes the meals. */
    data object ApplyToNone : PlanEdit

    data object DismissApply : PlanEdit
}

/** Applies [edit] to [draft]; an edit with nothing open to change changes nothing. */
@Suppress("CyclomaticComplexMethod") // One branch per edit.
internal fun PlanDraft.apply(edit: PlanEdit): PlanDraft {
    fun day(change: (DayDraft) -> DayDraft?) = copy(day = day?.let(change))

    fun meal(change: (MealDraft) -> MealDraft?) = day { it.copy(meal = it.meal?.let(change)) }

    return when (edit) {
        is PlanEdit.OpenDay -> copy(day = DayDraft(edit.day, meals(edit.day)))

        is PlanEdit.OpenAllDays -> copy(day = DayDraft(edit.today, meals(edit.today), allDays = true))

        is PlanEdit.CloseDay -> day { open -> if (open.changed && !edit.force) open.copy(discarding = true) else null }

        PlanEdit.KeepEditing -> day { it.copy(discarding = false, replacing = false) }

        PlanEdit.AddMeal -> day { open ->
            if (open.meals.size >= FeedingPlanRules.MAX_MEALS) return@day open.copy(full = true)
            val meal = FeedingPlanRules.newMeal(open.meals, dual)
            open.copy(meal = MealDraft(null, null, meal.time, meal.portions))
        }

        is PlanEdit.EditMeal -> day { open ->
            open.meals.getOrNull(edit.index)?.let {
                open.copy(meal = MealDraft(edit.index, it.id, it.time, it.portions))
            }
                ?: open
        }

        is PlanEdit.MealTime -> meal { it.copy(time = edit.time, problem = null) }

        is PlanEdit.MealPortions -> meal {
            it.copy(portions = it.portions.with(edit.hopper, edit.portions), problem = null)
        }

        PlanEdit.ConfirmMeal -> day { open -> open.confirm() }

        PlanEdit.DismissMeal -> day { it.copy(meal = null) }

        is PlanEdit.DeleteMeal -> day { open ->
            val meal = open.meal ?: return@day open
            when {
                meal.index == null -> open.copy(meal = null)

                !edit.confirmed -> open.copy(meal = meal.copy(deleting = true))

                else -> open.copy(
                    meals = open.meals.filterIndexed { i, _ -> i != meal.index },
                    meal = null,
                    changed = true,
                    full = false,
                    refusal = null,
                )
            }
        }

        PlanEdit.CancelDelete -> meal { it.copy(deleting = false) }

        PlanEdit.SaveDay -> day { open ->
            if (open.allDays) {
                open.copy(applying = DayOfWeek.entries.toSet() - open.day, replacing = false)
            } else {
                open.copy(applying = emptySet())
            }
        }

        PlanEdit.AskReplace -> day { it.copy(replacing = true) }

        is PlanEdit.ToggleApply -> day { open ->
            val chosen = open.applying ?: return@day open
            open.copy(applying = if (edit.day in chosen) chosen - edit.day else chosen + edit.day)
        }

        PlanEdit.ApplyToAll -> day { open ->
            open.applying?.let { open.copy(applying = DayOfWeek.entries.toSet() - open.day) } ?: open
        }

        PlanEdit.ApplyToNone -> day { open -> open.applying?.let { open.copy(applying = emptySet()) } ?: open }

        PlanEdit.DismissApply -> day { it.copy(applying = null) }
    }
}

/** The meal sheet's OK: the meal in its place, the day kept in time order, or the sheet's problem. */
private fun DayDraft.confirm(): DayDraft {
    val meal = this.meal ?: return this
    val others = meals.filterIndexed { i, _ -> i != meal.index }
    val problem = when {
        meal.portions.total == 0 -> MealProblem.NothingServed
        others.any { it.time == meal.time } -> MealProblem.SameTime
        else -> null
    }
    if (problem != null) return copy(meal = meal.copy(problem = problem))
    val kept = Meal(meal.id, meal.time, meal.portions)
    val all = if (meal.index == null) meals + kept else meals.mapIndexed { i, m -> if (i == meal.index) kept else m }
    return copy(meals = all.sortedBy { it.time }, meal = null, changed = true, refusal = null)
}

/** [this] with [hopper]'s count (1 or 2; any for a single hopper) set to [count], within 0..255. */
internal fun Portions.with(hopper: Int, count: Int): Portions {
    val bounded = count.coerceIn(0, Portions.MAX)
    return when (this) {
        is Portions.Single -> Portions.Single(bounded)
        is Portions.Dual -> if (hopper == 2) copy(hopper2 = bounded) else copy(hopper1 = bounded)
    }
}

/** [hopper]'s count (1 or 2); a single hopper's one count whichever is asked. */
internal fun Portions.of(hopper: Int): Int = when (this) {
    is Portions.Single -> amount
    is Portions.Dual -> if (hopper == 2) hopper2 else hopper1
}

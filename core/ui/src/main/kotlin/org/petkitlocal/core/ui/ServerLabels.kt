package org.petkitlocal.core.ui

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import java.util.Locale
import org.petkitlocal.core.domain.activity.StepLabel

/**
 * The labels the server sends in English (entity and action names, select options, event kinds),
 * in the app's language, found by their stable keys (SPEC.md §7). A key this app does not know
 * yet shows the server's own text: a missing translation is a bug report, never a crash or a
 * blank. Device and pet names are user data and never pass through here.
 *
 * Usable outside Compose too (notifications build their text with it), from any [Resources].
 */
@Suppress("TooManyFunctions") // One per kind of label the server sends, each found by its own key.
class ServerLabels(private val resources: Resources) {
    /** `Entity.name`, by `Entity.key`. */
    fun entity(key: String, serverName: String): String = translate(EntityLabels, key, serverName)

    /** `Action.name`, by `Action.key`. */
    fun action(key: String, serverName: String): String = translate(ActionLabels, key, serverName)

    /**
     * `Action.description`, by `Action.key`: null when the server sends none, so the app never
     * describes an action the server does not.
     */
    fun actionDescription(key: String, serverDescription: String?): String? =
        serverDescription?.let { translate(ActionDescriptionLabels, key, it) }

    /**
     * A select's option or a sensor's `display` text, which is its own key: named as the select
     * [entityKey] names it where that differs from the shared name (a CTW3's `ctw3_mode` says
     * continuous for `normal`).
     */
    fun option(value: String, entityKey: String? = null): String =
        entityKey?.let { EntityOptionLabels[it]?.get(value) }?.let(resources::getString)
            ?: translate(OptionLabels, value, value)

    /** A History filter chip, by its `TimelineFilter` value. */
    fun filter(key: String): String = translate(FilterLabels, key, key)

    /** `TimelineItem.event_kind`; [serverLabel] is the card's own `label`, when it has one. */
    fun eventKind(kind: String, serverLabel: String?): String = translate(EventKindLabels, kind, serverLabel ?: kind)

    /**
     * What a card is about: its [kind], and for an error the part to close or put back when it is
     * known on [deviceType] ("Error: the side cover is not closed").
     */
    fun event(kind: String, serverLabel: String?, deviceType: String?): String =
        serverLabel?.let { errorCause(it, deviceType) } ?: eventKind(kind, serverLabel)

    /**
     * The `error` entity's text, the device's own fault names separated by commas: those that mean
     * an open or missing part on [deviceType] say so, the others stay as they are.
     */
    fun deviceError(message: String, deviceType: String?): String = openParts(message, deviceType) ?: message

    /** `EventField.label`, by `EventField.key`. */
    fun eventField(key: String, serverLabel: String): String = translate(EventFieldLabels, key, serverLabel)

    /**
     * A word an `EventField.text` is made of ("yes", "completed", "Auto"), or a fault that is an
     * open part on [deviceType]; anything else as it is.
     */
    fun eventFieldValue(text: String, deviceType: String? = null): String =
        openParts(text, deviceType) ?: EventFieldValueLabels[text]?.let(resources::getString) ?: option(text)

    /**
     * A completion's label read by [StepLabel]: "Cleaning done", "Deodorizing failed",
     * "Meal failed: bowl not empty", "Meal cut short: hopper 1 empty". [serverLabel] for a label
     * not read, or an operation this app does not know; a reason it does not know is kept in the
     * server's words. An error's label is read too, for a part that is open on [deviceType].
     */
    fun step(parsed: StepLabel?, serverLabel: String, deviceType: String? = null): String {
        val operation = parsed?.let { StepOperationLabels[it.operation] }
        val reason = parsed?.reason
        return when {
            parsed == null -> errorCause(serverLabel, deviceType) ?: serverLabel

            operation == null -> serverLabel

            parsed.done -> resources.getString(operation.done)

            parsed.partial -> partial(operation, reason) ?: serverLabel

            reason == null -> resources.getString(R.string.server_step_failed, resources.getString(operation.name))

            else -> resources.getString(
                R.string.server_step_failed_because,
                resources.getString(operation.name),
                openParts(reason, deviceType) ?: StepReasonLabels[reason]?.let(resources::getString) ?: reason,
            )
        }
    }

    /** [operation] cut short, with [reason] when it is known; null when it has no such line. */
    private fun partial(operation: StepOperation, reason: String?): String? {
        val line = operation.partial?.let(resources::getString)
        if (line == null || reason == null) return line
        val why = StepReasonLabels[reason]?.let(resources::getString) ?: reason
        return resources.getString(R.string.server_step_because, line, why)
    }

    /** Whether [key] of that kind has a translation: for tests and for reporting gaps. */
    fun knowsEntity(key: String): Boolean = key in EntityLabels

    /** Whether an event field [key] has a translation: the detail sheet shows those first. */
    fun knowsEventField(key: String): Boolean = key in EventFieldLabels

    /** "Error - hall sensor (T)" as a sentence; null unless its cause is an open part on [deviceType]. */
    private fun errorCause(serverLabel: String, deviceType: String?): String? {
        val sentence = ErrorCauseLabels[serverLabel.substringBefore(CAUSE_SEPARATOR)] ?: return null
        val cause = openParts(serverLabel.substringAfter(CAUSE_SEPARATOR, ""), deviceType) ?: return null
        return resources.getString(sentence, cause)
    }

    /** [faults], separated by commas, with the open parts named; null when none of them is one. */
    private fun openParts(faults: String, deviceType: String?): String? {
        val parts = OpenPartLabels[deviceType?.lowercase(Locale.ROOT)] ?: return null
        val names = faults.split(',').map(String::trim)
        val labels = names.map { parts[it.lowercase(Locale.ROOT)] }
        if (labels.all { it == null }) return null
        return names.zip(labels) { name, label -> label?.let(resources::getString) ?: name }.joinToString()
    }

    private fun translate(labels: Map<String, Int>, key: String, fallback: String): String =
        labels[key]?.let(resources::getString) ?: fallback

    private companion object {
        const val CAUSE_SEPARATOR = " - "
    }
}

/** [ServerLabels] for the current configuration; a language change gives a new one. */
@Composable
fun rememberServerLabels(): ServerLabels {
    // LocalResources follows configuration changes (a language switch) where the context does not.
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    return remember(resources, configuration) { ServerLabels(resources) }
}

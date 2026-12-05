package org.petkitlocal.feature.device.settings

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.petkitlocal.core.domain.Outcome
import org.petkitlocal.core.domain.device.SetDeviceTimezoneUseCase
import org.petkitlocal.feature.device.R
import org.petkitlocal.feature.device.common.CommandSubject
import org.petkitlocal.feature.device.common.DeviceCommandController

/**
 * The editor of a device's clock (issue #131). A value goes through the screen's [commands], whose
 * banner says how it went out; the editor stays open until the server took it, saying in place
 * why not, as [SettingEditorController] does for a setting.
 */
internal class TimezoneEditorController(
    private val scope: CoroutineScope,
    private val deviceId: Long,
    private val commands: DeviceCommandController,
    private val setTimezone: SetDeviceTimezoneUseCase,
) {
    private val mutableOpen = MutableStateFlow<TimezoneEditorState?>(null)

    /** The editor while open; null when closed. */
    val open: StateFlow<TimezoneEditorState?> = mutableOpen.asStateFlow()

    fun onEdit() {
        mutableOpen.value = TimezoneEditorState()
    }

    fun onDismiss() {
        mutableOpen.value = null
    }

    /** A fixed offset, or automatic ([hours] null); nothing while a value is in flight. */
    fun onSave(hours: Double?) {
        if (mutableOpen.value?.saving != false) return
        mutableOpen.value = TimezoneEditorState(saving = true)
        scope.launch {
            val result = commands.report(SUBJECT, reportFailure = false) { setTimezone(deviceId, hours) }
            mutableOpen.update { open ->
                when {
                    open == null -> null
                    result is Outcome.Failure -> TimezoneEditorState(error = result.error)
                    else -> null
                }
            }
        }
    }

    companion object {
        val SUBJECT = CommandSubject.Labelled("timezone", "Time zone", R.string.device_timezone_title)
    }
}

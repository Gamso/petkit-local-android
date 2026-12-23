package org.petkitlocal.push

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.petkitlocal.core.domain.litter.ExitMaintenanceUseCase
import org.petkitlocal.core.domain.litter.MaintenanceExitResult
import org.petkitlocal.core.domain.litter.MaintenanceReminderPlan
import org.petkitlocal.core.domain.litter.PlanMaintenanceReminderUseCase
import org.petkitlocal.core.domain.litter.TakeMaintenanceRemindersUseCase
import org.petkitlocal.core.domain.notifications.ObserveNotificationServiceWantedUseCase

/**
 * Reminds the user of a litter box left in maintenance (issue #155), once, half an hour after it
 * started, while the phone is signed in with notifications on. The app calls [start] once, at its
 * start. It is the phone's own reminder, not one of the server's alerts: an Android alarm wakes
 * [MaintenanceReceiver], which asks the server before anything is shown. The alarm is inexact
 * (Android may ring it a few minutes late), so it needs no permission; lost at a reboot, it is
 * set again at the app's next start, which boot itself causes ([StartReceiver]).
 */
@Singleton
class MaintenanceReminderController @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val wanted: ObserveNotificationServiceWantedUseCase,
    private val plan: PlanMaintenanceReminderUseCase,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun start() {
        val notifications = MaintenanceNotifications(context)
        scope.launch {
            combine(wanted(), plan()) { on, plan -> if (on) plan else MaintenanceReminderPlan() }.collect { plan ->
                MaintenanceAlarm.set(context, plan.next)
                plan.over.forEach(notifications::cancel)
            }
        }
    }
}

/** The one alarm, at the earliest reminder due. */
internal object MaintenanceAlarm {
    fun set(context: Context, at: Instant?) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, MaintenanceReceiver::class.java).setAction(MaintenanceReceiver.REMIND),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (at == null) {
            alarms.cancel(intent)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), intent)
        }
    }
}

/** The alarm, and "Exit maintenance" on the reminder it shows. Not exported: only the app sends these. */
@AndroidEntryPoint
class MaintenanceReceiver : BroadcastReceiver() {
    @Inject lateinit var wanted: ObserveNotificationServiceWantedUseCase

    @Inject lateinit var take: TakeMaintenanceRemindersUseCase

    @Inject lateinit var exit: ExitMaintenanceUseCase

    override fun onReceive(context: Context, intent: Intent) {
        val deviceId = intent.getLongExtra(DEVICE_ID, NO_DEVICE)
        val notifications = MaintenanceNotifications(context)
        when {
            intent.action == REMIND -> work { if (wanted().first()) take().forEach(notifications::remind) }

            intent.action == EXIT && deviceId != NO_DEVICE -> work {
                val name = intent.getStringExtra(DEVICE_NAME).orEmpty()
                notifications.exiting(deviceId, name)
                when (exit(deviceId)) {
                    MaintenanceExitResult.Confirmed -> notifications.cancel(deviceId)

                    MaintenanceExitResult.Unconfirmed ->
                        notifications.stillOn(deviceId, name, R.string.push_maintenance_unconfirmed)

                    is MaintenanceExitResult.NotSent ->
                        notifications.stillOn(deviceId, name, R.string.push_maintenance_not_sent)
                }
            }
        }
    }

    /** Keeps the process up while [block] talks to the server: well within the minute Android allows. */
    private fun work(block: suspend () -> Unit) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            try {
                block()
            } finally {
                pending.finish()
            }
        }
    }

    internal companion object {
        const val REMIND = "org.petkitlocal.push.MAINTENANCE_REMIND"
        const val EXIT = "org.petkitlocal.push.MAINTENANCE_EXIT"
        const val DEVICE_ID = "deviceId"
        const val DEVICE_NAME = "deviceName"
        const val NO_DEVICE = -1L
    }
}

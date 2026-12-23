package org.petkitlocal.push

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.time.Instant
import java.util.Date
import org.petkitlocal.core.domain.litter.MaintenanceReminder
import org.petkitlocal.core.domain.notifications.NotificationTarget

/** The reminder of a box left in maintenance: one per box, which each new state replaces. */
class MaintenanceNotifications(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    fun remind(reminder: MaintenanceReminder) {
        val text = context.getString(
            if (reminder.checked) R.string.push_maintenance_text else R.string.push_maintenance_unchecked,
            timeOf(reminder.since),
        )
        post(reminder.device.id, reminder.device.modelName, text, exit = true)
    }

    /** "Exit maintenance" was pressed: what became of it follows on the same notification. */
    fun exiting(deviceId: Long, name: String) =
        post(deviceId, name, context.getString(R.string.push_maintenance_exiting), exit = false, silent = true)

    /** The box is still in maintenance as far as the phone knows, and [text] says why. */
    fun stillOn(deviceId: Long, name: String, text: Int) = post(deviceId, name, context.getString(text), exit = true)

    fun cancel(deviceId: Long) = manager.cancel(TAG, NotificationPoster.androidId(deviceId))

    private fun post(deviceId: Long, name: String, text: String, exit: Boolean, silent: Boolean = false) {
        if (!context.notificationsAllowed()) return
        // The service may never have run: the channel has to exist first.
        NotificationChannels.ensure(context)
        val builder = NotificationCompat.Builder(context, NotificationChannels.MAINTENANCE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.push_maintenance_title, name))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setSilent(silent)
            .setAutoCancel(true)
            .setContentIntent(
                context.openApp(NotificationTarget.Device(deviceId), NotificationPoster.androidId(deviceId)),
            )
        if (exit) builder.addAction(0, context.getString(R.string.push_maintenance_exit), exitIntent(deviceId, name))
        @Suppress("MissingPermission") // Checked by notificationsAllowed().
        manager.notify(TAG, NotificationPoster.androidId(deviceId), builder.build())
    }

    private fun exitIntent(deviceId: Long, name: String): PendingIntent = PendingIntent.getBroadcast(
        context,
        NotificationPoster.androidId(deviceId),
        Intent(context, MaintenanceReceiver::class.java)
            .setAction(MaintenanceReceiver.EXIT)
            .putExtra(MaintenanceReceiver.DEVICE_ID, deviceId)
            .putExtra(MaintenanceReceiver.DEVICE_NAME, name),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** As the phone writes a time of day, 24-hour clock or not. */
    private fun timeOf(at: Instant): String = DateFormat.getTimeFormat(context).format(Date.from(at))

    companion object {
        /** Apart from the server's alerts, whose ids are the server's own. */
        const val TAG = "maintenance"
    }
}

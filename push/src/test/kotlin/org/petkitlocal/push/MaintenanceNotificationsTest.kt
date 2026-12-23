package org.petkitlocal.push

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.petkitlocal.core.domain.litter.MaintenanceReminder
import org.petkitlocal.core.domain.model.Device
import org.petkitlocal.core.domain.model.DeviceFamily
import org.petkitlocal.core.domain.model.DeviceTransport
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The reminder of a box left in maintenance, as Android gets it. */
@RunWith(RobolectricTestRunner::class)
class MaintenanceNotificationsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val notifications = MaintenanceNotifications(app)
    private val since = Instant.parse("2026-11-15T09:00:00Z")
    private val box = Device(
        id = 1002,
        type = "t4",
        modelName = "Pura Max",
        family = DeviceFamily.LitterBox,
        online = true,
        transport = DeviceTransport.Http,
        lastSeen = null,
        firmware = null,
        isCamera = false,
    )

    @Before
    fun allow() = shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

    private fun posted(): Notification? = shadowOf(manager).getNotification(MaintenanceNotifications.TAG, 1002)

    private fun title() = posted()?.extras?.getString(Notification.EXTRA_TITLE)

    private fun text() = posted()?.extras?.getString(Notification.EXTRA_TEXT).orEmpty()

    @Test
    fun `it names the box, opens its page, and offers the way out`() {
        notifications.remind(MaintenanceReminder(box, since, checked = true))

        assertEquals("Pura Max is still in maintenance", title())
        assertTrue(text(), text().contains("will not clean"))
        val open = shadowOf(posted()!!.contentIntent).savedIntent
        assertEquals("petkitlocal://open/device/1002", open.dataString)
        val action = posted()!!.actions.single()
        assertEquals("Exit maintenance", action.title)
        val exit = shadowOf(action.actionIntent).savedIntent
        assertEquals(MaintenanceReceiver::class.java.name, exit.component?.className)
        assertEquals(1002L, exit.getLongExtra(MaintenanceReceiver.DEVICE_ID, 0))
        assertEquals(NotificationChannels.MAINTENANCE, posted()!!.channelId)
    }

    @Test
    @Config(qualifiers = "fr")
    fun `it owns up to a server it could not ask`() {
        notifications.remind(MaintenanceReminder(box, since, checked = false))
        assertEquals("Pura Max est toujours en maintenance", title())
        assertTrue(text(), text().contains("injoignable"))
    }

    @Test
    fun `the way out follows on the same notification, and nothing is posted without the permission`() {
        notifications.exiting(1002, "Pura Max")
        assertTrue(text(), text().startsWith("Request sent"))
        assertEquals(0, posted()!!.actions?.size ?: 0)
        notifications.stillOn(1002, "Pura Max", R.string.push_maintenance_unconfirmed)
        assertEquals(1, posted()!!.actions.size)
        assertEquals(1, shadowOf(manager).size())
        notifications.cancel(1002)
        assertNull(posted())

        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notifications.exiting(1002, "Pura Max")
        assertNull(posted())
    }

    @Test
    fun `one alarm at a time, taken away when there is nothing to remind of`() {
        val alarms = shadowOf(app.getSystemService(AlarmManager::class.java))
        MaintenanceAlarm.set(app, since)
        MaintenanceAlarm.set(app, since.plusSeconds(60))
        assertEquals(listOf(since.plusSeconds(60).toEpochMilli()), alarms.scheduledAlarms.map { it.triggerAtMs })
        MaintenanceAlarm.set(app, null)
        assertTrue(alarms.scheduledAlarms.isEmpty())
    }
}

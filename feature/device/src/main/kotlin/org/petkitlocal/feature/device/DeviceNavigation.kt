package org.petkitlocal.feature.device

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import java.time.LocalDate
import kotlinx.serialization.Serializable
import org.petkitlocal.core.domain.model.MediaFile
import org.petkitlocal.feature.device.litter.guide.AddLitterRoute
import org.petkitlocal.feature.device.litter.guide.DumpGuideRoute
import org.petkitlocal.feature.device.quickactions.QuickActionsHost
import org.petkitlocal.feature.device.settings.DeviceSettingsRoute

/** The screen of one device: its family's own, or the generic one ([DeviceRoute]). */
@Serializable
data class DeviceDestination(val deviceId: Long)

/** The settings of one device, from its settable entities. */
@Serializable
data class DeviceSettingsDestination(val deviceId: Long)

/** The step-by-step guide to emptying a litter box's drum. */
@Serializable
data class DumpGuideDestination(val deviceId: Long)

/** The guide to adding litter: into maintenance, pour, out of it, level. */
@Serializable
data class AddLitterDestination(val deviceId: Long)

fun NavController.navigateToDevice(deviceId: Long) = navigate(DeviceDestination(deviceId))

fun NavController.navigateToDeviceSettings(deviceId: Long) = navigate(DeviceSettingsDestination(deviceId))

fun NavController.navigateToDumpGuide(deviceId: Long) =
    navigate(DumpGuideDestination(deviceId)) { launchSingleTop = true }

/** The emptying guide hands over at its last step: Back then leads to the page, not to a finished guide. */
fun NavController.navigateToAddLitter(deviceId: Long) = navigate(AddLitterDestination(deviceId)) {
    popUpTo<DumpGuideDestination> { inclusive = true }
    launchSingleTop = true
}

/** Where a device screen leads; the app wires each to a destination. */
data class DeviceNavigation(
    val onBack: () -> Unit = {},
    val onOpenSettings: (deviceId: Long) -> Unit = {},
    /**
     * History, narrowed to this device: the litter box and feeder pages lead there from their
     * activity and action sheet.
     */
    val onOpenHistory: (deviceId: Long) -> Unit = {},
    /** History, narrowed to this device and opened on [day]: the litter box's day card leads there. */
    val onOpenHistoryOn: (deviceId: Long, day: LocalDate) -> Unit = { deviceId, _ -> onOpenHistory(deviceId) },
    /** Another device's screen: a Bluetooth accessory's from its parent, and the other way round. */
    val onOpenDevice: (deviceId: Long) -> Unit = {},
    /** One of a camera's recent clips, in the clip player. */
    val onOpenClip: (MediaFile) -> Unit = {},
    /** The guides a litter box page opens (issue #155). */
    val onOpenDumpGuide: (deviceId: Long) -> Unit = {},
    val onOpenAddLitter: (deviceId: Long) -> Unit = {},
)

fun NavGraphBuilder.deviceScreen(navigation: DeviceNavigation) {
    // Every family's page gets the user's quick actions from the host around it (issue #40).
    composable<DeviceDestination> { QuickActionsHost { DeviceRoute(navigation) } }
}

fun NavGraphBuilder.deviceSettingsScreen(onBack: () -> Unit) {
    composable<DeviceSettingsDestination> { QuickActionsHost { DeviceSettingsRoute(onBack = onBack) } }
}

fun NavGraphBuilder.litterGuideScreens(onBack: () -> Unit, onAddLitter: (deviceId: Long) -> Unit) {
    composable<DumpGuideDestination> { DumpGuideRoute(onBack = onBack, onAddLitter = onAddLitter) }
    composable<AddLitterDestination> { AddLitterRoute(onBack = onBack) }
}

/** What each destination of this module calls its device, and so the argument its view model reads. */
internal const val DEVICE_ID_KEY = "deviceId"

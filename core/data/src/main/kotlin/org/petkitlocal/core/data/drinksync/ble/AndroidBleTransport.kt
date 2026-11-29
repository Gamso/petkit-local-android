package org.petkitlocal.core.data.drinksync.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.petkitlocal.core.domain.drinksync.BluetoothAvailability
import org.petkitlocal.core.domain.drinksync.FountainLinkFailure

/**
 * [BleTransport] on Android's own Bluetooth API (no library): a scan filtered on the fountain's
 * address (skipped when the fountain is already connected to the phone, see [isConnected]), then
 * GATT over LE as PetKit's app opens it (`PetkitBleClientImpl.connect`:
 * `connectGatt(context, false, callback, TRANSPORT_LE)`; `onServicesDiscovered`: notifications on
 * the notify characteristic through its 0x2902 descriptor; `GattCallback.onDescriptorWrite`:
 * `requestMtu(255)`), each step waiting for the one before it (see [AndroidBleLink]).
 *
 * Each step and its status is logged under the tag `PetkitBle` (scan, connection, services, the
 * notifications' descriptor, MTU, each write's command number), so a failure in the field says
 * where it stopped. Never a frame's bytes, a payload or the secret.
 *
 * The screen has checked the permissions (`BluetoothAccess`); one revoked meanwhile surfaces as
 * a [SecurityException], said as [FountainLinkFailure.PermissionMissing].
 */
@SuppressLint("MissingPermission") // Checked before a sync starts; a SecurityException is mapped.
class AndroidBleTransport @Inject constructor(@ApplicationContext private val context: Context) : BleTransport {
    private val adapter: BluetoothAdapter?
        get() = context.getSystemService(BluetoothManager::class.java)?.adapter

    override fun availability(): BluetoothAvailability {
        val adapter = adapter
        return when {
            adapter == null || !context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE) ->
                BluetoothAvailability.Unavailable

            adapter.isEnabled -> BluetoothAvailability.Ready

            else -> BluetoothAvailability.Off
        }
    }

    override suspend fun connect(mac: String): BleLink = try {
        val adapter = adapter ?: throw BleLinkException(FountainLinkFailure.BluetoothUnavailable, "no adapter")
        if (!adapter.isEnabled) throw BleLinkException(FountainLinkFailure.BluetoothOff, "Bluetooth is off")
        val address = mac.uppercase()
        if (!BluetoothAdapter.checkBluetoothAddress(address)) {
            throw BleLinkException(FountainLinkFailure.NotFound, "not a Bluetooth address")
        }
        if (isConnected(address)) {
            Log.d(TAG, "already connected to the phone: no scan")
            open(adapter.getRemoteDevice(address))
        } else {
            Log.d(TAG, "scan started")
            val device = withTimeoutOrNull(SCAN_TIMEOUT_MS) { scan(adapter, address) }
            if (device == null) {
                Log.d(TAG, "scan timed out")
                throw BleLinkException(FountainLinkFailure.NotFound, "not found within ${SCAN_TIMEOUT_MS / MS_PER_S} s")
            }
            Log.d(TAG, "fountain found")
            open(device)
        }
    } catch (e: SecurityException) {
        throw BleLinkException(FountainLinkFailure.PermissionMissing, "a Bluetooth permission is missing", e)
    }

    /**
     * Whether the fountain already has a GATT link to this phone, typically held by PetKit's own
     * app in the background. A connected CTW3 stops advertising, so a scan would never see it; but
     * Android shares the one LE link between client apps, so connecting to it directly works.
     */
    private fun isConnected(address: String): Boolean = context.getSystemService(BluetoothManager::class.java)
        ?.getConnectedDevices(BluetoothProfile.GATT)
        .orEmpty()
        .any { it.address.equals(address, ignoreCase = true) }

    /** The first advertisement from [address]; the scan stops with it, or when cancelled. */
    private suspend fun scan(adapter: BluetoothAdapter, address: String): BluetoothDevice =
        suspendCancellableCoroutine { continuation ->
            val scanner = adapter.bluetoothLeScanner
                ?: throw BleLinkException(FountainLinkFailure.BluetoothOff, "no scanner: Bluetooth is off")
            val over = AtomicBoolean(false)
            val callback = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    if (result.device.address.equals(address, ignoreCase = true) && over.compareAndSet(false, true)) {
                        stop(scanner, this)
                        continuation.resume(result.device)
                    }
                }

                override fun onScanFailed(errorCode: Int) {
                    Log.d(TAG, "scan failed ($errorCode)")
                    if (over.compareAndSet(false, true)) {
                        continuation.resumeWithException(
                            BleLinkException(FountainLinkFailure.NotFound, "the scan failed ($errorCode)"),
                        )
                    }
                }
            }
            continuation.invokeOnCancellation { if (over.compareAndSet(false, true)) stop(scanner, callback) }
            scanner.startScan(
                listOf(ScanFilter.Builder().setDeviceAddress(address).build()),
                ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),
                callback,
            )
        }

    private fun stop(scanner: android.bluetooth.le.BluetoothLeScanner, callback: ScanCallback) {
        try {
            scanner.stopScan(callback)
        } catch (_: IllegalStateException) {
            // Bluetooth went off meanwhile: there is no scan to stop.
        }
    }

    /** Connects, once more after Android's common first-try failure (status 133). */
    private suspend fun open(device: BluetoothDevice): BleLink {
        var last = BleLinkException(FountainLinkFailure.ConnectionLost, "no connection")
        repeat(CONNECT_ATTEMPTS) { n ->
            when (val attempt = attempt(device)) {
                is Attempt.Open -> return attempt.link

                is Attempt.Failed -> {
                    Log.d(TAG, "connection attempt ${n + 1} failed: ${attempt.failure.message}")
                    last = attempt.failure
                }
            }
        }
        throw last
    }

    private sealed interface Attempt {
        class Open(val link: BleLink) : Attempt

        class Failed(val failure: BleLinkException) : Attempt
    }

    /** One connection attempt; a link that did not open is closed, whatever stopped it (cancellation too). */
    private suspend fun attempt(device: BluetoothDevice): Attempt {
        val link = AndroidBleLink(context, device)
        var opened = false
        return try {
            val ready = withTimeoutOrNull(CONNECT_TIMEOUT_MS) { link.open() } != null
            opened = ready
            if (ready) {
                Attempt.Open(link)
            } else {
                Attempt.Failed(
                    BleLinkException(
                        FountainLinkFailure.NotFound,
                        "no connection within ${CONNECT_TIMEOUT_MS / MS_PER_S} s",
                    ),
                )
            }
        } catch (e: BleLinkException) {
            Attempt.Failed(e)
        } finally {
            if (!opened) link.close()
        }
    }

    private companion object {
        /** PetKit's own scan for a CTW3 (`PetkitBleParameter.PETKIT_CTW3_SCAN_TIME`, 30 000 ms). */
        const val SCAN_TIMEOUT_MS = 30_000L
        const val CONNECT_TIMEOUT_MS = 20_000L
        const val CONNECT_ATTEMPTS = 2
        const val MS_PER_S = 1000
    }
}

/**
 * One GATT connection to a fountain, its callbacks turned into suspending calls and a channel.
 *
 * Android's GATT client runs one operation at a time, so [open] runs them strictly in turn, each
 * waiting for its callback: service discovery, the notify characteristic's 0x2902 write, the MTU
 * request. Each [write] then waits for its own callback. An operation refused as busy is retried
 * briefly ([startWhileBusy]) before the link gives up.
 */
@SuppressLint("MissingPermission")
private class AndroidBleLink(private val context: Context, private val device: BluetoothDevice) : BleLink {
    override val notifications = Channel<ByteArray>(Channel.UNLIMITED)

    @Volatile
    override var mtu: Int = PetkitGatt.DEFAULT_MTU
        private set

    private val connected = CompletableDeferred<Unit>()
    private val discovered = CompletableDeferred<Int>()
    private val descriptorWritten = CompletableDeferred<Int>()
    private val mtuChanged = CompletableDeferred<Int>()
    private val writeLock = Mutex()

    @Volatile
    private var pendingWrite: CompletableDeferred<Int>? = null

    @Volatile
    private var gatt: BluetoothGatt? = null
    private var writeCharacteristic: BluetoothGattCharacteristic? = null

    /** The characteristic listened on (`GattRolePicker`): `aaa2` unless the fountain says otherwise. */
    @Volatile
    private var notifyUuid: java.util.UUID = PetkitGatt.NOTIFY

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            Log.d(TAG, "connection state $newState, status $status")
            when {
                newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS ->
                    connected.complete(Unit)

                newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS ->
                    lost("disconnected (status $status)")
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            discovered.complete(status)
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (descriptor.uuid == PetkitGatt.CLIENT_CONFIG) descriptorWritten.complete(status)
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            Log.d(TAG, "MTU $mtu, status $status")
            if (status == BluetoothGatt.GATT_SUCCESS) this@AndroidBleLink.mtu = mtu
            mtuChanged.complete(status)
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            if (characteristic.uuid == notifyUuid) notifications.trySend(value.copyOf())
        }

        @Deprecated("Called below Android 13 only")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (characteristic.uuid == notifyUuid) characteristic.value?.let { notifications.trySend(it.copyOf()) }
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            pendingWrite?.complete(status)
        }
    }

    // Deprecated in SDK 37 for a settings-object variant that Android 10-16 lack: this is PetKit's own call.
    @Suppress("DEPRECATION")
    suspend fun open() {
        Log.d(TAG, "connecting")
        val gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            ?: throw BleLinkException(FountainLinkFailure.ConnectionLost, "connectGatt failed")
        this.gatt = gatt
        connected.await()
        val notify = discoverServices(gatt)
        enableNotifications(gatt, notify)
        negotiateMtu(gatt)
        Log.d(TAG, "ready, MTU $mtu")
    }

    /** The PetKit service discovered; returns its notify characteristic. */
    private suspend fun discoverServices(gatt: BluetoothGatt): BluetoothGattCharacteristic {
        val start = startOrRetry("service discovery") { GattStart.ofBoolean(gatt.discoverServices()) }
        Log.d(TAG, "service discovery: $start")
        if (start != GattStart.Started) throw lostException("service discovery did not start ($start)")
        val status = discovered.await()
        val service = gatt.getService(PetkitGatt.SERVICE)
        val characteristics = service?.characteristics.orEmpty()
        characteristics.forEach { Log.d(TAG, "characteristic ${it.uuid}: properties 0x${it.properties.toString(HEX)}") }
        val roles = GattRolePicker.pick(
            characteristics.map { GattCharacteristicInfo(it.uuid, it.properties) },
            PetkitGatt.WRITE,
            PetkitGatt.NOTIFY,
        )
        val write = roles.write?.let { service?.getCharacteristic(it) }
        val notify = roles.notify?.let { service?.getCharacteristic(it) }
        Log.d(
            TAG,
            "services: status $status, PetKit service ${service != null}, write ${roles.write}, notify ${roles.notify}",
        )
        if (status != BluetoothGatt.GATT_SUCCESS || write == null || notify == null) {
            throw lostException("no PetKit service")
        }
        writeCharacteristic = write
        notifyUuid = notify.uuid
        return notify
    }

    /** Notifications on, the 0x2902 write awaited: going on without them, the session would hear nothing. */
    private suspend fun enableNotifications(gatt: BluetoothGatt, notify: BluetoothGattCharacteristic) {
        if (!gatt.setCharacteristicNotification(notify, true)) {
            Log.d(TAG, "notifications refused by the phone")
            throw lostException("notifications could not be enabled")
        }
        val config = notify.getDescriptor(PetkitGatt.CLIENT_CONFIG)
        if (config == null) {
            Log.d(TAG, "no 0x2902 descriptor: going on without writing it")
            return
        }
        writeClientConfig(gatt, config)
    }

    private suspend fun writeClientConfig(gatt: BluetoothGatt, config: BluetoothGattDescriptor) {
        val start = startOrRetry("descriptor write") { writeDescriptor(gatt, config) }
        Log.d(TAG, "descriptor write: $start")
        if (start != GattStart.Started) {
            throw lostException("the notifications' descriptor write did not start ($start)")
        }
        val status = descriptorWritten.await()
        Log.d(TAG, "descriptor written, status $status")
        if (status != BluetoothGatt.GATT_SUCCESS) {
            throw lostException("the notifications' descriptor write failed ($status)")
        }
    }

    /** PetKit's MTU; a request the phone refuses leaves the default, as before. */
    private suspend fun negotiateMtu(gatt: BluetoothGatt) {
        val start = startOrRetry("MTU request") { GattStart.ofBoolean(gatt.requestMtu(PetkitGatt.REQUESTED_MTU)) }
        Log.d(TAG, "MTU request: $start")
        if (start == GattStart.Started) mtuChanged.await()
    }

    override suspend fun write(bytes: ByteArray) = writeLock.withLock {
        val gatt = gatt ?: throw lostException("not connected")
        val characteristic = writeCharacteristic ?: throw lostException("no write characteristic")
        val cmd = PetkitFrames.cmdOf(bytes)
        // A frame is at most 17 bytes, under any MTU; cut it all the same if it were longer.
        val chunk = (mtu - ATT_HEADER).coerceAtLeast(PetkitGatt.DEFAULT_MTU - ATT_HEADER)
        val parts = bytes.toList().chunked(chunk)
        parts.forEachIndexed { index, part ->
            val what = "write cmd $cmd (${index + 1}/${parts.size})"
            val done = CompletableDeferred<Int>()
            pendingWrite = done
            val start = startOrRetry(what) { send(gatt, characteristic, part.toByteArray()) }
            Log.d(TAG, "$what: $start")
            if (start != GattStart.Started) throw lostException("the write did not start ($start)")
            val status = withTimeoutOrNull(WRITE_TIMEOUT_MS) { done.await() }
                ?: throw BleLinkException(FountainLinkFailure.Timeout, "the write did not complete")
            Log.d(TAG, "$what: status $status")
            if (status != BluetoothGatt.GATT_SUCCESS) throw lostException("the write failed ($status)")
        }
    }

    override fun close() {
        Log.d(TAG, "closing")
        notifications.close()
        connected.cancel()
        discovered.cancel()
        descriptorWritten.cancel()
        mtuChanged.cancel()
        pendingWrite?.cancel()
        gatt?.let {
            it.disconnect()
            it.close()
        }
        gatt = null
    }

    private fun lost(why: String) {
        val failure = lostException(why)
        connected.completeExceptionally(failure)
        discovered.completeExceptionally(failure)
        descriptorWritten.completeExceptionally(failure)
        mtuChanged.completeExceptionally(failure)
        pendingWrite?.completeExceptionally(failure)
        notifications.close(failure)
    }

    private fun lostException(why: String) = BleLinkException(FountainLinkFailure.ConnectionLost, why)

    /** [start], retried while the client is busy; each retry is logged. */
    private suspend fun startOrRetry(what: String, start: () -> GattStart): GattStart =
        startWhileBusy(onBusy = { attempt, answer -> Log.d(TAG, "$what: $answer on attempt $attempt, retrying") }) {
            start()
        }

    private companion object {
        const val ATT_HEADER = 3
        const val HEX = 16
        const val WRITE_TIMEOUT_MS = 5_000L
    }
}

/** The one logcat tag of the fountain's Bluetooth steps: steps and status codes only, never data. */
private const val TAG = "PetkitBle"

/** Turns the fountain's notifications on through its 0x2902 descriptor. */
@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
private fun writeDescriptor(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor): GattStart {
    val enable = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        GattStart.ofStatusCode(gatt.writeDescriptor(descriptor, enable))
    } else {
        descriptor.value = enable
        GattStart.ofBoolean(gatt.writeDescriptor(descriptor))
    }
}

/** The app writes with the characteristic's default type: with a response when it takes one. */
@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
private fun send(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray): GattStart {
    val type = if (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) {
        BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
    } else {
        BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
    }
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        GattStart.ofStatusCode(gatt.writeCharacteristic(characteristic, value, type))
    } else {
        characteristic.writeType = type
        characteristic.value = value
        GattStart.ofBoolean(gatt.writeCharacteristic(characteristic))
    }
}

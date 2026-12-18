package at.heinz.deviceai.car

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.os.Build
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/**
 * The real transport of the car lane: Bluetooth Classic with the serial port profile (RFCOMM, service UUID
 * 00001101-0000-1000-8000-00805F9B34FB) to an ELM327-type plug that the owner has ALREADY paired in Android's
 * Bluetooth settings.
 *
 * What it never does: search for devices (no discovery, so neither the scan permission nor a location is needed),
 * pair, switch Bluetooth on, use a hidden or insecure channel, or keep a connection open after a read. Permissions:
 * BLUETOOTH_CONNECT from Android 12 on (asked at runtime by the lane), BLUETOOTH up to Android 11 (granted at
 * install). [open] and the returned link block; they run on the lane's work thread only.
 */
@SuppressLint("MissingPermission")
internal class AndroidObdTransport(context: Context) : CarAdapterPort {
    private val app: Context = context.applicationContext

    private fun adapter(): BluetoothAdapter? = (app.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    override fun permissions(): List<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) listOf(CONNECT_PERMISSION) else emptyList()

    override fun radio(): CarRadio {
        val adapter = adapter() ?: return CarRadio.NONE
        return if (adapter.isEnabled) CarRadio.ON else CarRadio.OFF
    }

    override fun paired(): List<CarAdapterCandidate> {
        val devices = adapter()?.bondedDevices ?: return emptyList()
        return devices.mapNotNull { device ->
            val name = device.name?.trim().orEmpty()
            if (name.isEmpty()) null
            // An unknown type is tried as Classic; only a device known to be Low Energy only is left out.
            else CarAdapterCandidate(name.take(MAX_NAME), device.address, device.type != BluetoothDevice.DEVICE_TYPE_LE)
        }.sortedBy { it.name.lowercase() }
    }

    override fun open(candidate: CarAdapterCandidate): CarLink = open(candidate, CarReadStop())

    override fun open(candidate: CarAdapterCandidate, stop: CarReadStop): CarLink {
        val adapter = adapter() ?: throw IOException("Kein Bluetooth")
        if (!adapter.isEnabled) throw IOException("Bluetooth ist aus")
        if (!BluetoothAdapter.checkBluetoothAddress(candidate.address)) throw IOException("Ungültige Adresse")
        val socket = adapter.getRemoteDevice(candidate.address).createRfcommSocketToServiceRecord(SERIAL_PORT)
        // The owner's STOP closes the socket and so ends connect() at once; stopped already: not even tried.
        if (!stop.hold(socket)) throw IOException("Mit STOPP beendet")
        try {
            connect(socket)
        } finally {
            stop.release(socket)
        }
        return try {
            BluetoothCarLink(socket)
        } catch (error: IOException) {
            runCatching { socket.close() }
            throw error
        }
    }

    /** connect() has no time limit of its own; a watchdog closes the socket after [CONNECT_TIMEOUT_MS]. */
    private fun connect(socket: BluetoothSocket) {
        val lock = Any()
        var finished = false
        var timedOut = false
        val watchdog = Thread({
            try {
                Thread.sleep(CONNECT_TIMEOUT_MS)
            } catch (_: InterruptedException) {
                return@Thread
            }
            synchronized(lock) {
                if (!finished) {
                    timedOut = true
                    runCatching { socket.close() }
                }
            }
        }, "continuum-obd-connect")
        watchdog.isDaemon = true
        watchdog.start()
        try {
            socket.connect()
        } catch (error: IOException) {
            runCatching { socket.close() }
            throw if (synchronized(lock) { timedOut }) IOException("Zeitlimit beim Verbinden", error) else error
        } catch (error: RuntimeException) {
            runCatching { socket.close() }
            throw error
        } finally {
            synchronized(lock) { finished = true }
            watchdog.interrupt()
        }
        if (synchronized(lock) { timedOut }) {
            runCatching { socket.close() }
            throw IOException("Zeitlimit beim Verbinden")
        }
    }

    /** The open connection. Reads poll [InputStream.available] so that no read ever blocks without a limit. */
    private class BluetoothCarLink(private val socket: BluetoothSocket) : CarLink {
        private val input: InputStream = socket.inputStream
        private val output: OutputStream = socket.outputStream
        private val buffer = ByteArray(BUFFER)

        override fun write(text: String) {
            output.write(text.toByteArray(Charsets.US_ASCII))
            output.flush()
        }

        override fun read(waitMs: Long): String {
            val until = System.nanoTime() + waitMs.coerceAtLeast(0L) * 1_000_000L
            while (true) {
                val available = input.available()
                if (available > 0) {
                    val count = input.read(buffer, 0, minOf(available, buffer.size))
                    if (count < 0) throw IOException("Verbindung beendet")
                    // One byte, one character: the plug speaks ASCII, anything else is judged by the session.
                    return String(buffer, 0, count, Charsets.ISO_8859_1)
                }
                if (System.nanoTime() >= until) return ""
                try {
                    Thread.sleep(POLL_MS)
                } catch (error: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw IOException("Unterbrochen", error)
                }
            }
        }

        override fun close() {
            runCatching { input.close() }
            runCatching { output.close() }
            runCatching { socket.close() }
        }
    }

    companion object {
        /** The serial port profile's service class (Bluetooth SIG, "Serial Port", 0x1101 on the base UUID). */
        val SERIAL_PORT: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        /** As a string, so the lint check of new APIs does not flag the constant on older versions. */
        const val CONNECT_PERMISSION = "android.permission.BLUETOOTH_CONNECT"
        const val CONNECT_TIMEOUT_MS = 12_000L
        private const val POLL_MS = 15L
        private const val BUFFER = 1_024
        private const val MAX_NAME = 60
    }
}

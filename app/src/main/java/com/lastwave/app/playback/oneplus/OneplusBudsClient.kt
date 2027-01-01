package com.lastwave.app.playback.oneplus

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.RequiresPermission
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

data class OneplusBatteryLevel(val percent: Int?, val charging: Boolean = false)

enum class OneplusConnection { IDLE, CONNECTING, CONNECTED, FAILED }

data class OneplusBudsState(
    val connection: OneplusConnection = OneplusConnection.IDLE,
    val model: OneplusModel? = null,
    val productId: String? = null,
    val batteryLeft: OneplusBatteryLevel? = null,
    val batteryRight: OneplusBatteryLevel? = null,
    val batteryCase: OneplusBatteryLevel? = null,
    val noiseIndex: Int? = null,
    val noiseType: Int = 1,
    val presetIndex: Int? = null,
    val gameMode: Boolean? = null,
    val errorMessage: String? = null,
)

/**
 * One RFCOMM control session with OnePlus/OPPO buds over the HeyMelody protocol
 * ([OneplusProtocol]). Only one app can hold the SPP channel at a time: close HeyMelody
 * (or a vendor companion) before connecting here. Audio is unaffected — this channel only
 * reads battery/noise/preset state and writes the buds-side settings.
 *
 * Reads are sent 200 ms apart as HeyMelody sends them. Every control is gated on the model's
 * catalog entry; a setting whose read is never answered stays unknown in [state] and the UI
 * leaves it disabled instead of guessing.
 */
class OneplusBudsClient(
    private val device: BluetoothDevice,
    initialModel: OneplusModel?,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val parser = OneplusParser()
    private val writeMutex = Mutex()
    private val sequence = AtomicInteger(-1)

    @Volatile
    private var socket: BluetoothSocket? = null

    @Volatile
    private var closed = false

    @Volatile
    private var capabilities: Set<Int>? = null

    private val _state = MutableStateFlow(
        OneplusBudsState(model = initialModel)
    )
    val state: StateFlow<OneplusBudsState> = _state.asStateFlow()

    private fun nextPacket(command: Int, vararg payload: Int): OneplusPacket =
        OneplusPacket(
            command,
            sequence.updateAndGet { (it + 1) % 256 },
            ByteArray(payload.size) { payload[it].toByte() },
        )

    /** Opens the channel, sends the opening reads, then reads replies until closed. */
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    fun start() {
        _state.update { it.copy(connection = OneplusConnection.CONNECTING, errorMessage = null) }
        scope.launch {
            try {
                connectSocket()
                _state.update { it.copy(connection = OneplusConnection.CONNECTED) }
                sendStartReads()
                readLoop()
            } catch (e: Exception) {
                if (!closed) {
                    _state.update {
                        it.copy(
                            connection = OneplusConnection.FAILED,
                            errorMessage = e.message ?: e.javaClass.simpleName,
                        )
                    }
                }
            }
        }
    }

    fun close() {
        closed = true
        runCatching { socket?.close() }
        socket = null
        scope.cancel()
    }

    private suspend fun connectSocket() {
        // HeyMelody allows the protocol's own service, else 00001107 when that is all the
        // buds list (e.g. OPPO Enco Buds2 Pro). Prefer whichever the device actually lists.
        val listed = runCatching { device.uuids?.map { it.toString().uppercase() }.orEmpty() }
            .getOrDefault(emptyList())
        val candidates = if (OneplusWire.SPP_UUID.uppercase() !in listed &&
            OneplusWire.SPP_UUID_FALLBACK.uppercase() in listed
        ) {
            listOf(OneplusWire.SPP_UUID_FALLBACK, OneplusWire.SPP_UUID)
        } else {
            listOf(OneplusWire.SPP_UUID, OneplusWire.SPP_UUID_FALLBACK)
        }
        var failure: IOException? = null
        for (uuid in candidates) {
            for (insecure in listOf(false, true)) {
                if (closed) throw IOException("Closed")
                val tried = runCatching {
                    val service = UUID.fromString(uuid)
                    if (insecure) {
                        device.createInsecureRfcommSocketToServiceRecord(service)
                    } else {
                        device.createRfcommSocketToServiceRecord(service)
                    }
                }.getOrNull() ?: continue
                try {
                    tried.connect()
                    socket = tried
                    return
                } catch (e: IOException) {
                    failure = e
                    runCatching { tried.close() }
                    delay(250)
                }
            }
        }
        throw failure ?: IOException("No control channel could be opened")
    }

    private suspend fun sendStartReads() {
        val model = _state.value.model
        val reads = buildList {
            add(nextPacket(OneplusCommand.CAPABILITIES))
            add(nextPacket(OneplusCommand.VENDOR, 0xFF, 0xFF))
            add(nextPacket(OneplusCommand.BATTERY))
            add(nextPacket(OneplusCommand.PRODUCT))
            add(nextPacket(OneplusCommand.MTU, 0x00, 0x02))
            if (model != null && model.noise.isNotEmpty()) {
                add(nextPacket(OneplusCommand.TYPED_NOISE, 1, 1))
            }
            if (model != null && model.presets.isNotEmpty()) {
                add(nextPacket(OneplusCommand.EQ_PRESET))
            }
            if (model?.gameMode == true) {
                add(nextPacket(OneplusCommand.SWITCHES, 1, GAME_MODE_ID))
            }
        }
        for (packet in reads) {
            send(packet)
            delay(200)
        }
    }

    private suspend fun readLoop() {
        val input = socket?.inputStream ?: throw IOException("No input stream")
        val buffer = ByteArray(1024)
        while (!closed) {
            val read = input.read(buffer)
            if (read < 0) throw IOException("Connection closed by the earbuds")
            if (read == 0) continue
            for (packet in parser.feed(buffer.copyOf(read))) {
                apply(packet)
            }
        }
    }

    private suspend fun apply(packet: OneplusPacket) {
        if (!packet.response) {
            // Push events registered via 0205/0201: 1 = battery changed, 3 = noise mode changed on the buds.
            if (packet.command == OneplusCommand.EVENT) {
                when (packet.payload.firstOrNull()?.toInt()) {
                    EVENT_BATTERY -> OneplusParse.batteryRecords(packet.payload, 1)?.let(::applyBattery)
                    EVENT_NOISE -> {
                        val d = packet.payload
                        val reading = if (d.size == 3 && d[1].toInt() == 1) {
                            OneplusParse.noiseReading(
                                byteArrayOf(0, 1, _state.value.noiseType.toByte(), d[2]),
                                _state.value.noiseType,
                            )
                        } else {
                            OneplusParse.noiseReading(d, _state.value.noiseType)
                        }
                        reading?.let(::applyNoise)
                    }
                }
            }
            return
        }
        if (packet.payload.firstOrNull()?.toInt() != 0) return
        when (packet.id) {
            OneplusCommand.CAPABILITIES -> {
                capabilities = OneplusParse.capabilityBits(packet.payload)
                // Ask which events the buds can push, then register battery + noise.
                if (_state.value.model?.noise?.isNotEmpty() == true) {
                    send(nextPacket(OneplusCommand.EVENT_LIST))
                }
            }
            OneplusCommand.EVENT_LIST -> registerEvents(OneplusParse.eventCodes(packet.payload))
            OneplusCommand.BATTERY -> OneplusParse.batteryReply(packet.payload)?.let(::applyBattery)
            OneplusCommand.PRODUCT -> OneplusParse.productId(packet.payload)?.let { id ->
                val byProduct = OneplusModels.byId(id)
                _state.update {
                    it.copy(productId = id, model = byProduct ?: it.model)
                }
            }
            OneplusCommand.TYPED_NOISE -> OneplusParse.noiseReading(
                packet.payload, _state.value.noiseType
            )?.let(::applyNoise)
            OneplusCommand.EQ_PRESET -> OneplusParse.presetIndex(packet.payload)?.let { index ->
                _state.update { it.copy(presetIndex = index) }
            }
            OneplusCommand.SWITCHES -> OneplusParse.switches(packet.payload)[GAME_MODE_ID]?.let { on ->
                _state.update { it.copy(gameMode = on) }
            }
        }
    }

    private suspend fun registerEvents(codes: List<Int>) {
        val wanted = codes.filter { it == EVENT_BATTERY || it == EVENT_NOISE }.distinct()
        if (wanted.isEmpty()) return
        if (CAPABILITY_EVENTS_BIT in capabilities.orEmpty()) {
            send(nextPacket(OneplusCommand.SET_EVENTS, wanted.size, *wanted.toIntArray()))
        } else {
            for (code in wanted) send(nextPacket(OneplusCommand.SET_EVENT, code))
        }
    }

    private fun applyBattery(entries: List<OneplusBatteryEntry>) {
        _state.update { state ->
            var next = state
            for (entry in entries) {
                val level = OneplusBatteryLevel(entry.percent, entry.charging)
                next = when (entry.type) {
                    1 -> next.copy(batteryLeft = level)
                    2 -> next.copy(batteryRight = level)
                    // The case reads 0% while both buds are out; realme Link hides that case, and so do we.
                    3 -> next.copy(
                        batteryCase = level.takeIf { it.percent in 1..100 } ?: next.batteryCase
                    )
                    else -> next
                }
            }
            next
        }
    }

    private fun applyNoise(reading: OneplusParse.NoiseReading) {
        _state.update { it.copy(noiseIndex = reading.index, noiseType = reading.type) }
    }

    private suspend fun send(packet: OneplusPacket) {
        val target = socket ?: throw IOException("Not connected")
        writeMutex.withLock {
            target.outputStream.write(packet.bytes())
            target.outputStream.flush()
        }
    }

    fun setNoiseKind(kind: OneplusNoiseKind) {
        val model = _state.value.model ?: return
        val index = model.indexForKind(kind) ?: return
        setNoiseIndex(index)
    }

    fun setNoiseIndex(index: Int) {
        scope.launch {
            runCatching {
                val type = _state.value.noiseType
                send(
                    OneplusPacket(
                        OneplusCommand.SET_NOISE,
                        sequence.updateAndGet { (it + 1) % 256 },
                        OneplusParse.noiseWritePayload(index, type),
                    )
                )
                _state.update { it.copy(noiseIndex = index) }
            }
        }
    }

    fun setPreset(index: Int) {
        scope.launch {
            runCatching {
                send(nextPacket(OneplusCommand.SET_EQ_PRESET, index))
                _state.update { it.copy(presetIndex = index) }
            }
        }
    }

    fun setGameMode(on: Boolean) {
        scope.launch {
            runCatching {
                send(nextPacket(OneplusCommand.SET_SWITCH, GAME_MODE_ID, if (on) 1 else 0))
                _state.update { it.copy(gameMode = on) }
            }
        }
    }

    companion object {
        /** Feature id of the game mode switch (`0403` writes it, `010D` reads it). */
        const val GAME_MODE_ID = 6
        private const val EVENT_BATTERY = 1
        private const val EVENT_NOISE = 3

        /** Capability bit 22 permits registering events in one `0205` write instead of one `0201` each. */
        private const val CAPABILITY_EVENTS_BIT = 22

        fun hasConnectPermission(context: Context): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                ContextCompat.checkSelfPermission(
                    context, Manifest.permission.BLUETOOTH_CONNECT
                ) == PackageManager.PERMISSION_GRANTED

        /**
         * The bonded OnePlus/OPPO buds to control, if any: matched by Bluetooth name against
         * the catalog. Null without the connect permission (Android 12+), so callers can ask
         * for it first and retry. No scanning — paired devices only.
         */
        @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
        fun supportedBonded(context: Context): Pair<BluetoothDevice, OneplusModel>? {
            if (!hasConnectPermission(context)) return null
            val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
                ?: return null
            val adapter = manager.adapter?.takeIf { it.isEnabled } ?: return null
            val bonded = runCatching { adapter.bondedDevices }.getOrNull() ?: return null
            for (device in bonded) {
                val name = runCatching { device.name }.getOrNull()
                val model = OneplusModels.fromName(name) ?: continue
                return device to model
            }
            return null
        }
    }
}

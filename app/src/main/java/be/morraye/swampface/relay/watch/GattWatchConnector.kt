package be.morraye.swampface.relay.watch

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * [WatchConnector] over Android's GATT client. It only connects to a watch the phone has already
 * paired, and never pairs, unpairs or touches the bond: the official app owns the pairing.
 */
class GattWatchConnector(private val context: Context) : WatchConnector {
  @SuppressLint("MissingPermission")
  override fun <T> withLink(address: String, block: (FtsLink) -> T): T {
    if (Build.VERSION.SDK_INT >= 31 &&
      context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
    ) {
      throw NoBluetoothPermission()
    }
    val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: throw BluetoothOff()
    if (!adapter.isEnabled) throw BluetoothOff()
    val device = adapter.bondedDevices.firstOrNull { it.address.equals(address, ignoreCase = true) }
      ?: throw NotPaired(address)
    val session = GattSession(context, device)
    try {
      session.open()
      return block(session)
    } finally {
      session.close()
    }
  }

  companion object {
    val SERVICE: UUID = UUID.fromString("0000FEBB-0000-1000-8000-00805F9B34FB")
    val VERSION: UUID = UUID.fromString("ADAF0001-4669-6C65-5472-616E73666572")
    val RAW_TRANSFER: UUID = UUID.fromString("ADAF0002-4669-6C65-5472-616E73666572")
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805F9B34FB")

    const val CONNECT_TIMEOUT_MS = 20_000L
    const val STEP_TIMEOUT_MS = 8_000L
    const val REPLY_TIMEOUT_MS = 6_000L
  }
}

/** One GATT connection, driven one step at a time: every call waits for its callback. */
@SuppressLint("MissingPermission")
@Suppress("DEPRECATION") // The pre-33 GATT calls still work everywhere and keep one code path.
private class GattSession(private val context: Context, private val device: BluetoothDevice) : FtsLink {
  private sealed interface Event {
    data class State(val status: Int, val connected: Boolean) : Event
    data class Mtu(val mtu: Int, val ok: Boolean) : Event
    data class Services(val ok: Boolean) : Event
    class Read(val value: ByteArray?) : Event
    data class DescriptorWritten(val ok: Boolean) : Event
    data class Written(val ok: Boolean) : Event
  }

  private val events = LinkedBlockingQueue<Event>()
  private val notifications = LinkedBlockingQueue<ByteArray>()
  private var gatt: BluetoothGatt? = null
  private var raw: BluetoothGattCharacteristic? = null

  override var mtu = 23
    private set
  override var protocolVersion = 0
    private set

  private val callback = object : BluetoothGattCallback() {
    override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
      events += Event.State(status, newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS)
    }

    override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
      events += Event.Mtu(mtu, status == BluetoothGatt.GATT_SUCCESS)
    }

    override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
      events += Event.Services(status == BluetoothGatt.GATT_SUCCESS)
    }

    @Deprecated("Still delivered on every API level")
    override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
      events += Event.Read(if (status == BluetoothGatt.GATT_SUCCESS) c.value?.copyOf() else null)
    }

    override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
      events += Event.DescriptorWritten(status == BluetoothGatt.GATT_SUCCESS)
    }

    override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
      events += Event.Written(status == BluetoothGatt.GATT_SUCCESS)
    }

    @Deprecated("Still delivered on every API level")
    override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
      if (c.uuid == GattWatchConnector.RAW_TRANSFER) c.value?.let { notifications += it.copyOf() }
    }
  }

  fun open() {
    val g = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
      ?: throw LinkUnavailable("Android would not start a connection")
    gatt = g
    val state = next<Event.State>(GattWatchConnector.CONNECT_TIMEOUT_MS, "connecting", connecting = true)
    if (!state.connected) throw LinkUnavailable("the watch turned the connection down (GATT status ${state.status})")

    mtu = if (g.requestMtu(247)) {
      try {
        next<Event.Mtu>(5_000, "the MTU request").let { if (it.ok) it.mtu else 23 }
      } catch (e: LinkLost) {
        if (gatt == null) throw e
        23
      }
    } else {
      23
    }

    if (!g.discoverServices()) throw LinkLost("service discovery would not start")
    if (!next<Event.Services>(15_000, "service discovery").ok) throw LinkLost("service discovery failed")
    val service = g.getService(GattWatchConnector.SERVICE)
      ?: throw NoFileService("this device has no File Transfer Service; is it the UNA watch?")
    val version = service.getCharacteristic(GattWatchConnector.VERSION)
      ?: throw NoFileService("the File Transfer Service has no Version characteristic")
    raw = service.getCharacteristic(GattWatchConnector.RAW_TRANSFER)
      ?: throw NoFileService("the File Transfer Service has no Raw Transfer characteristic")

    if (!g.readCharacteristic(version)) throw LinkLost("reading the FTS version would not start")
    val value = next<Event.Read>(GattWatchConnector.STEP_TIMEOUT_MS, "reading the FTS version").value
      ?: throw NoFileService("the watch refused file transfer on this link; is it still paired?")
    if (value.size < 4) throw NoFileService("the FTS version is ${value.size} bytes")
    protocolVersion = ByteBuffer.wrap(value).order(ByteOrder.LITTLE_ENDIAN).int

    g.setCharacteristicNotification(raw, true)
    val cccd = raw!!.getDescriptor(GattWatchConnector.CCCD)
      ?: throw NoFileService("Raw Transfer cannot notify")
    cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
    if (!g.writeDescriptor(cccd)) throw LinkLost("enabling notifications would not start")
    if (!next<Event.DescriptorWritten>(GattWatchConnector.STEP_TIMEOUT_MS, "enabling notifications").ok) {
      throw NoFileService("the watch refused notifications on Raw Transfer")
    }
    notifications.clear()
  }

  override fun send(request: ByteArray) {
    val g = gatt ?: throw LinkLost("not connected")
    val c = raw ?: throw LinkLost("not connected")
    c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
    c.value = request
    if (!g.writeCharacteristic(c)) throw LinkLost("Android refused to send a request")
    if (!next<Event.Written>(5_000, "sending a request").ok) throw LinkLost("sending a request failed")
  }

  override fun awaitReply(command: Int, step: String): ByteArray {
    val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(GattWatchConnector.REPLY_TIMEOUT_MS)
    while (true) {
      val left = deadline - System.nanoTime()
      val reply = if (left > 0) notifications.poll(left, TimeUnit.NANOSECONDS) else null
      if (reply == null) {
        val dropped = events.any { it is Event.State && !it.connected }
        throw LinkLost(
          if (dropped) "the connection dropped during $step"
          else "no answer from the watch to $step within ${GattWatchConnector.REPLY_TIMEOUT_MS / 1000} s",
        )
      }
      if (FtsWire.command(reply) == command) return reply
    }
  }

  fun close() {
    val g = gatt ?: return
    gatt = null
    try {
      g.disconnect()
    } catch (_: Exception) {
    }
    try {
      g.close()
    } catch (_: Exception) {
    }
  }

  /** Waits for the next event of type [E]; a disconnect on the way ends the session. */
  private inline fun <reified E : Event> next(timeoutMs: Long, step: String, connecting: Boolean = false): E {
    val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
    while (true) {
      val left = deadline - System.nanoTime()
      val event = if (left > 0) events.poll(left, TimeUnit.NANOSECONDS) else null
      if (event == null) {
        val what = "no answer from the watch to $step within ${timeoutMs / 1000} s"
        throw if (connecting) LinkUnavailable(what) else LinkLost(what)
      }
      if (event is E) return event
      if (event is Event.State && !event.connected) {
        val what = "the connection dropped during $step (GATT status ${event.status})"
        throw if (connecting) LinkUnavailable(what) else LinkLost(what)
      }
    }
  }
}

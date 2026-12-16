package be.morraye.swampface.relay.watch

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.ArrayDeque
import java.util.zip.CRC32

/**
 * A watch on the other end of an [FtsLink]: answers WRITE, WRITE_DATA and DIGEST the way the SDK's
 * Docs/BLE-File-Transfer-Service.md describes, and keeps the files it was given.
 */
class FakeWatch(
  override val protocolVersion: Int = 5,
  override val mtu: Int = 247,
  private val folders: Set<String> = setOf("/Apps/3D9F503CB56463EE"),
) : FtsLink {
  val files = mutableMapOf<String, ByteArray>()
  val mtimes = mutableMapOf<String, Long>()
  val sent = mutableListOf<ByteArray>()

  /** Flip bits in what DIGEST reports, as if the file arrived damaged. */
  var damageDigest = false

  /** Stop answering after this many requests, as if the link dropped. */
  var answerLimit = Int.MAX_VALUE

  private val replies = ArrayDeque<ByteArray>()
  private var writing: String? = null
  private var expected = 0
  private var buffer = ByteArray(0)

  override fun send(request: ByteArray) {
    sent += request
    if (sent.size > answerLimit) return
    val b = ByteBuffer.wrap(request).order(ByteOrder.LITTLE_ENDIAN)
    when (request[0].toInt() and 0xFF) {
      0x20 -> {
        val path = String(request, 20, b.getShort(2).toInt(), Charsets.UTF_8)
        if (path.substringBeforeLast('/') !in folders) {
          replies += pacing(status = 0x02, offset = 0, free = 0)
          return
        }
        writing = path
        expected = b.getInt(16)
        buffer = ByteArray(0)
        mtimes[path] = b.getLong(8)
        replies += pacing(status = 0x01, offset = 0, free = expected)
      }
      0x22 -> {
        val offset = b.getInt(4)
        val size = b.getInt(8)
        check(offset == buffer.size) { "chunks out of order" }
        check(request.size == 12 + size) { "dataSize does not match" }
        check(request.size <= mtu - 3) { "WRITE_DATA of ${request.size} bytes does not fit MTU $mtu" }
        buffer += request.copyOfRange(12, 12 + size)
        val free = expected - buffer.size
        if (free == 0) files[writing!!] = buffer
        replies += pacing(status = 0x01, offset = offset, free = free)
      }
      0x70 -> {
        val path = String(request, 4, b.getShort(2).toInt(), Charsets.UTF_8)
        val file = files[path]
        val crc = if (file == null) 0L else CRC32().apply { update(file) }.value
        replies += ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
          .put(0x71.toByte()).put(if (file == null) 0x03 else 0x01).putShort(0)
          .putInt(file?.size ?: 0).putInt((if (damageDigest) crc xor 0xFF else crc).toInt()).array()
      }
      else -> error("unexpected request ${request[0]}")
    }
  }

  override fun awaitReply(command: Int, step: String): ByteArray {
    while (replies.isNotEmpty()) {
      val reply = replies.poll()
      if ((reply[0].toInt() and 0xFF) == command) return reply
    }
    throw LinkLost("no answer to $step")
  }

  fun commandsSent(): List<Int> = sent.map { it[0].toInt() and 0xFF }

  private fun pacing(status: Int, offset: Int, free: Int) =
    ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN)
      .put(0x21.toByte()).put(status.toByte()).putShort(0)
      .putInt(offset).putLong(0).putInt(free).array()
}

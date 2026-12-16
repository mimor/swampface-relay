package be.morraye.swampface.relay.watch

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The few BLE File Transfer Service messages the relay needs: a fresh write, its data, and the
 * DIGEST check. Layouts follow the UNA SDK's Docs/BLE-File-Transfer-Service.md: little-endian,
 * packed, paths UTF-8 with their length in front.
 */
object FtsWire {
  const val WRITE = 0x20
  const val WRITE_PACING = 0x21
  const val WRITE_DATA = 0x22
  const val DIGEST = 0x70
  const val DIGEST_STATUS = 0x71

  const val STATUS_OK = 0x01
  const val STATUS_ERROR = 0x02
  const val STATUS_NO_FILE = 0x03
  const val STATUS_PROTOCOL = 0x04
  const val STATUS_READ_ONLY = 0x05

  /** Bytes in front of the data of a WRITE_DATA message. */
  const val WRITE_DATA_HEADER = 12

  data class WritePacing(val status: Int, val offset: Int, val freeSpace: Int)

  data class DigestStatus(val status: Int, val fileSize: Int, val crc32: Long)

  class MalformedReply(message: String) : IOException(message)

  /** WRITE at offset 0, which truncates whatever was there. */
  fun writeRequest(path: String, nowNanos: Long, totalSize: Int): ByteArray {
    val p = path.toByteArray(Charsets.UTF_8)
    return le(20 + p.size)
      .put(WRITE.toByte()).put(0).putShort(p.size.toShort())
      .putInt(0).putLong(nowNanos).putInt(totalSize)
      .put(p).array()
  }

  /** WRITE_DATA with [length] bytes of [data] starting at [from], placed at [offset] in the file. */
  fun writeData(offset: Int, data: ByteArray, from: Int, length: Int): ByteArray =
    le(WRITE_DATA_HEADER + length)
      .put(WRITE_DATA.toByte()).put(STATUS_OK.toByte()).putShort(0)
      .putInt(offset).putInt(length)
      .put(data, from, length).array()

  fun digestRequest(path: String): ByteArray {
    val p = path.toByteArray(Charsets.UTF_8)
    return le(4 + p.size).put(DIGEST.toByte()).put(0).putShort(p.size.toShort()).put(p).array()
  }

  fun parseWritePacing(reply: ByteArray): WritePacing {
    val b = wrap(reply, 20, "WRITE_PACING")
    return WritePacing(status = status(reply), offset = b.getInt(4), freeSpace = b.getInt(16))
  }

  fun parseDigestStatus(reply: ByteArray): DigestStatus {
    val b = wrap(reply, 12, "DIGEST_STATUS")
    return DigestStatus(
      status = status(reply),
      fileSize = b.getInt(4),
      crc32 = b.getInt(8).toLong() and 0xFFFFFFFFL,
    )
  }

  /** The command byte of any reply. */
  fun command(reply: ByteArray): Int = if (reply.isEmpty()) -1 else reply[0].toInt() and 0xFF

  private fun status(reply: ByteArray) = reply[1].toInt() and 0xFF

  private fun wrap(reply: ByteArray, size: Int, name: String): ByteBuffer {
    if (reply.size < size) throw MalformedReply("$name is ${reply.size} bytes, expected $size")
    return ByteBuffer.wrap(reply).order(ByteOrder.LITTLE_ENDIAN)
  }

  private fun le(size: Int) = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
}

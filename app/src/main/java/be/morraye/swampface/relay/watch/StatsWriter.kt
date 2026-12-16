package be.morraye.swampface.relay.watch

import java.util.zip.CRC32

/** A write the watch has confirmed with DIGEST. */
data class WriteReceipt(val bytes: Int, val protocolVersion: Int)

/**
 * Writes the stats file over an open [FtsLink] and checks it with DIGEST: WRITE, then WRITE_DATA
 * chunks one at a time, each waiting for its WRITE_PACING, then DIGEST. A watch too old for DIGEST
 * keeps the file but the write fails with [CannotVerify], since nothing confirms what arrived.
 */
class StatsWriter(private val nowMillis: () -> Long = System::currentTimeMillis) {
  fun write(link: FtsLink, path: String, content: ByteArray): WriteReceipt {
    require(StatsFilePath.isAllowed(path)) { "the relay only writes the stats file, not $path" }
    require(content.size in 1..MAX_BYTES) { "a stats file of ${content.size} bytes" }

    link.send(FtsWire.writeRequest(path, nowMillis() * 1_000_000L, content.size))
    val opened = FtsWire.parseWritePacing(link.awaitReply(FtsWire.WRITE_PACING, "the write request"))
    if (opened.status != FtsWire.STATUS_OK) {
      throw WatchRefused(
        "the watch refused to write $path (${statusName(opened.status)}); " +
          "is the face installed in ${path.substringBeforeLast('/')}?",
      )
    }

    val chunkMax = (link.mtu - 3 - FtsWire.WRITE_DATA_HEADER).coerceAtLeast(1)
    var offset = 0
    while (offset < content.size) {
      val length = minOf(chunkMax, content.size - offset)
      link.send(FtsWire.writeData(offset, content, offset, length))
      val ack = FtsWire.parseWritePacing(link.awaitReply(FtsWire.WRITE_PACING, "the data at offset $offset"))
      if (ack.status != FtsWire.STATUS_OK) {
        throw WatchRefused("the watch refused the data at offset $offset (${statusName(ack.status)})")
      }
      offset += length
      if (ack.freeSpace == 0) break
    }
    if (offset < content.size) throw LinkLost("the watch ended the write at $offset of ${content.size} bytes")

    if (link.protocolVersion < DIGEST_VERSION) throw CannotVerify(link.protocolVersion)

    link.send(FtsWire.digestRequest(path))
    val digest = FtsWire.parseDigestStatus(link.awaitReply(FtsWire.DIGEST_STATUS, "the DIGEST check"))
    val crc = CRC32().apply { update(content) }.value
    if (digest.status != FtsWire.STATUS_OK || digest.fileSize != content.size || digest.crc32 != crc) {
      throw NotVerified(
        "DIGEST does not match: the watch has ${digest.fileSize} bytes, CRC %08x (${statusName(digest.status)}); sent %d bytes, CRC %08x"
          .format(digest.crc32, content.size, crc),
      )
    }
    return WriteReceipt(content.size, link.protocolVersion)
  }

  companion object {
    /** The face refuses a stats file over 2048 bytes (docs/stats-file.md); stay clear of that edge. */
    const val MAX_BYTES = 2000

    /** The first FTS protocol version with DIGEST. */
    const val DIGEST_VERSION = 5

    fun statusName(status: Int): String = when (status) {
      FtsWire.STATUS_OK -> "OK"
      FtsWire.STATUS_ERROR -> "error"
      FtsWire.STATUS_NO_FILE -> "no such file"
      FtsWire.STATUS_PROTOCOL -> "protocol error"
      FtsWire.STATUS_READ_ONLY -> "read-only"
      else -> "status $status"
    }
  }
}

package be.morraye.swampface.relay.watch

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** Byte layouts from the SDK's Docs/BLE-File-Transfer-Service.md, written out by hand. */
class FtsWireTest {
  @Test
  fun writeRequestIsAFreshWriteWithMtimeSizeAndPath() {
    val bytes = FtsWire.writeRequest(
      path = "/Apps/AB/stats.json",
      nowNanos = 0x0102030405060708,
      totalSize = 0x1234,
    )
    val expected = byteArrayOf(
      0x20, 0x00, 19, 0x00, // command, reserved, pathLength 19
      0x00, 0x00, 0x00, 0x00, // offset 0: a fresh write that truncates
      0x08, 0x07, 0x06, 0x05, 0x04, 0x03, 0x02, 0x01, // currentTime, ns
      0x34, 0x12, 0x00, 0x00, // totalSize
    ) + "/Apps/AB/stats.json".toByteArray()
    assertArrayEquals(expected, bytes)
  }

  @Test
  fun writeDataCarriesItsOffsetAndLength() {
    val bytes = FtsWire.writeData(offset = 0x0100, data = byteArrayOf(9, 8, 7, 6), from = 1, length = 2)
    val expected = byteArrayOf(
      0x22, 0x01, 0x00, 0x00, // command, status OK, reserved
      0x00, 0x01, 0x00, 0x00, // offset 256
      0x02, 0x00, 0x00, 0x00, // dataSize 2
      8, 7,
    )
    assertArrayEquals(expected, bytes)
  }

  @Test
  fun digestRequestIsCommandAndPath() {
    val bytes = FtsWire.digestRequest("/Apps/AB/stats.json")
    val expected = byteArrayOf(0x70, 0x00, 19, 0x00) + "/Apps/AB/stats.json".toByteArray()
    assertArrayEquals(expected, bytes)
  }

  @Test
  fun pathLengthCountsUtf8BytesNotCharacters() {
    val bytes = FtsWire.digestRequest("/é")
    assertEquals(3, bytes[2].toInt())
  }

  @Test
  fun readsWritePacing() {
    val reply = byteArrayOf(
      0x21, 0x01, 0x00, 0x00,
      0x10, 0x00, 0x00, 0x00, // offset 16
      0, 0, 0, 0, 0, 0, 0, 0, // truncatedTime
      0x20, 0x01, 0x00, 0x00, // freeSpace 288
    )
    assertEquals(FtsWire.WritePacing(status = 1, offset = 16, freeSpace = 288), FtsWire.parseWritePacing(reply))
  }

  @Test
  fun readsDigestStatusWithAnUnsignedCrc() {
    val reply = byteArrayOf(
      0x71, 0x01, 0x00, 0x00,
      0xA0.toByte(), 0x00, 0x00, 0x00, // fileSize 160
      0xEF.toByte(), 0xBE.toByte(), 0xAD.toByte(), 0xDE.toByte(), // crc32 0xDEADBEEF
    )
    assertEquals(FtsWire.DigestStatus(status = 1, fileSize = 160, crc32 = 0xDEADBEEFL), FtsWire.parseDigestStatus(reply))
  }

  @Test(expected = FtsWire.MalformedReply::class)
  fun aShortReplyIsMalformed() {
    FtsWire.parseWritePacing(byteArrayOf(0x21, 0x01))
  }
}

package be.morraye.swampface.relay.watch

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class StatsWriterTest {
  private val path = "/Apps/3D9F503CB56463EE/stats.json"
  private val stats = """{"v":1,"ts":1765814280,"interval":10,"member":"mimor",""" +
    """"rank":{"score":718454,"tier":"Murk Beast"},"pass":{"tier":12,"of":15,"into":240,"span":750}}"""
  private val writer = StatsWriter(nowMillis = { 1_765_814_280_123L })

  @Test
  fun writesTheFileThenVerifiesItWithDigest() {
    val watch = FakeWatch()
    val receipt = writer.write(watch, path, stats.toByteArray())
    assertArrayEquals(stats.toByteArray(), watch.files[path])
    assertEquals(listOf(0x20, 0x22, 0x70), watch.commandsSent())
    assertEquals(WriteReceipt(bytes = stats.length, protocolVersion = 5), receipt)
  }

  @Test
  fun stampsTheFileWithTheTimeInNanoseconds() {
    val watch = FakeWatch()
    writer.write(watch, path, stats.toByteArray())
    assertEquals(1_765_814_280_123_000_000L, watch.mtimes[path])
  }

  @Test
  fun splitsTheDataToFitTheMtu() {
    val watch = FakeWatch(mtu = 23)
    writer.write(watch, path, stats.toByteArray())
    assertArrayEquals(stats.toByteArray(), watch.files[path])
    val chunks = watch.commandsSent().count { it == 0x22 }
    assertEquals((stats.length + 7) / 8, chunks)
  }

  @Test
  fun aWatchThatCannotVerifyFailsTheWriteButKeepsTheFile() {
    val watch = FakeWatch(protocolVersion = 4)
    try {
      writer.write(watch, path, stats.toByteArray())
      fail("an unchecked write counted as done")
    } catch (e: CannotVerify) {
      assertFalse(e.retryable)
      assertTrue(e.message!!, e.message!!.contains("v4"))
      assertFalse(0x70 in watch.commandsSent())
      assertArrayEquals(stats.toByteArray(), watch.files[path])
    }
  }

  @Test
  fun aDigestThatDoesNotMatchFailsTheWrite() {
    val watch = FakeWatch().apply { damageDigest = true }
    try {
      writer.write(watch, path, stats.toByteArray())
      fail("a damaged file passed")
    } catch (e: NotVerified) {
      assertTrue(e.message!!, e.message!!.contains("CRC"))
    }
  }

  @Test
  fun aMissingAppFolderIsReportedAsSuch() {
    val watch = FakeWatch(folders = emptySet())
    try {
      writer.write(watch, path, stats.toByteArray())
      fail("wrote into a missing folder")
    } catch (e: WatchRefused) {
      assertTrue(e.message!!, e.message!!.contains("/Apps/3D9F503CB56463EE"))
    }
  }

  @Test
  fun aSilentWatchMidWriteIsALostLink() {
    val watch = FakeWatch().apply { answerLimit = 1 }
    try {
      writer.write(watch, path, stats.toByteArray())
      fail("finished without answers")
    } catch (e: LinkLost) {
      assertTrue(e.retryable)
    }
  }

  @Test
  fun neverSendsAnythingForAnotherPath() {
    for (other in listOf("/Apps/3D9F503CB56463EE/main.app", "/System/settings.json", "/Apps/../stats.json")) {
      val watch = FakeWatch()
      try {
        writer.write(watch, other, stats.toByteArray())
        fail("wrote to $other")
      } catch (e: IllegalArgumentException) {
        assertTrue(watch.sent.isEmpty())
      }
    }
  }

  @Test(expected = IllegalArgumentException::class)
  fun refusesAStatsFileTooBigForTheFace() {
    writer.write(FakeWatch(), path, ByteArray(StatsWriter.MAX_BYTES + 1) { 'x'.code.toByte() })
  }
}

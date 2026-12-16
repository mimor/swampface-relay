package be.morraye.swampface.relay.watch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StatsDeliveryTest {
  private val watchAddress = "AA:BB:CC:DD:EE:FF"
  private val folder = "3D9F503CB56463EE"
  private val stats = """{"v":1,"ts":1765814280,"interval":10,"member":"mimor"}""".toByteArray()

  /** Each connection attempt in turn either reaches [FakeWatch] or fails with the given exception. */
  private class Connector(vararg val attempts: Any) : WatchConnector {
    val tried = mutableListOf<String>()

    override fun <T> withLink(address: String, block: (FtsLink) -> T): T {
      val next = attempts[tried.size]
      tried += address
      return when (next) {
        is FakeWatch -> block(next)
        is Exception -> throw next
        else -> error("bad attempt")
      }
    }
  }

  private val pauses = mutableListOf<Long>()

  private fun delivery(connector: WatchConnector) =
    StatsDelivery(connector, StatsWriter { 0L }, pause = { pauses += it })

  @Test
  fun writesOnTheFirstTryWhenTheWatchIsFree() {
    val watch = FakeWatch()
    val connector = Connector(watch)
    val result = delivery(connector).deliver(watchAddress, folder, stats)
    assertEquals(DeliveryResult.Delivered(WriteReceipt(stats.size, 5), attempts = 1), result)
    assertEquals(listOf(watchAddress), connector.tried)
    assertTrue(watch.files.containsKey("/Apps/$folder/stats.json"))
  }

  @Test
  fun triesAgainWhileTheOfficialAppHoldsTheWatch() {
    val held = LinkUnavailable("connection refused")
    val connector = Connector(held, held, FakeWatch())
    val result = delivery(connector).deliver(watchAddress, folder, stats)
    assertEquals(3, (result as DeliveryResult.Delivered).attempts)
    assertEquals(listOf(4_000L, 8_000L), pauses)
  }

  @Test
  fun givesUpAfterThreeTriesUntilTheNextInterval() {
    val held = LinkUnavailable("connection refused")
    val connector = Connector(held, held, held, FakeWatch())
    val result = delivery(connector).deliver(watchAddress, folder, stats)
    assertEquals(DeliveryResult.Failed(FailureReason.Watch(held, attempts = 3)), result)
    assertEquals(3, connector.tried.size)
    assertEquals(listOf(4_000L, 8_000L), pauses)
  }

  @Test
  fun aLinkLostMidWriteIsTriedAgain() {
    val dropping = FakeWatch().apply { answerLimit = 1 }
    val connector = Connector(dropping, FakeWatch())
    val result = delivery(connector).deliver(watchAddress, folder, stats)
    assertEquals(2, (result as DeliveryResult.Delivered).attempts)
  }

  @Test
  fun aRefusalIsNotTriedAgain() {
    val connector = Connector(FakeWatch(folders = emptySet()), FakeWatch())
    val result = delivery(connector).deliver(watchAddress, folder, stats)
    val reason = (result as DeliveryResult.Failed).reason as FailureReason.Watch
    assertTrue(reason.problem is WatchRefused)
    assertEquals(1, connector.tried.size)
    assertTrue(pauses.isEmpty())
  }

  @Test
  fun aWatchThatCannotVerifyIsAFailureNotTriedAgain() {
    val classic = FakeWatch(protocolVersion = 4)
    val connector = Connector(classic, FakeWatch())
    val result = delivery(connector).deliver(watchAddress, folder, stats)
    val reason = (result as DeliveryResult.Failed).reason as FailureReason.Watch
    assertTrue(reason.problem is CannotVerify)
    assertEquals(1, connector.tried.size)
    assertTrue(classic.files.containsKey("/Apps/$folder/stats.json"))
  }

  @Test
  fun anUnpairedWatchIsNotTriedAgain() {
    val connector = Connector(NotPaired(watchAddress), FakeWatch())
    delivery(connector).deliver(watchAddress, folder, stats)
    assertEquals(1, connector.tried.size)
  }

  @Test
  fun withoutAChosenWatchNothingConnects() {
    val connector = Connector(FakeWatch())
    assertEquals(DeliveryResult.Failed(FailureReason.NoWatchChosen), delivery(connector).deliver(null, folder, stats))
    assertTrue(connector.tried.isEmpty())
  }

  @Test
  fun anInvalidAppFolderNeverConnects() {
    val connector = Connector(FakeWatch())
    val result = delivery(connector).deliver(watchAddress, "../System", stats)
    assertEquals(DeliveryResult.Failed(FailureReason.InvalidAppFolder("../System")), result)
    assertTrue(connector.tried.isEmpty())
  }
}

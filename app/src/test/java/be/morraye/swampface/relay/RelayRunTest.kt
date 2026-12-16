package be.morraye.swampface.relay

import be.morraye.swampface.relay.stats.FetchResult
import be.morraye.swampface.relay.stats.HttpResponse
import be.morraye.swampface.relay.stats.StatsFetcher
import be.morraye.swampface.relay.watch.DeliveryResult
import be.morraye.swampface.relay.watch.FakeWatch
import be.morraye.swampface.relay.watch.FtsLink
import be.morraye.swampface.relay.watch.StatsDelivery
import be.morraye.swampface.relay.watch.StatsWriter
import be.morraye.swampface.relay.watch.WatchConnector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class RelayRunTest {
  private val fixture = javaClass.getResource("/users-response.json")!!.readText()
  private val watch = FakeWatch()
  private var connections = 0
  private val connector = object : WatchConnector {
    override fun <T> withLink(address: String, block: (FtsLink) -> T): T {
      connections++
      return block(watch)
    }
  }

  private class Record : RunRecord {
    override var member = "mimor"
    override var intervalMinutes = 10
    override var watchAddress: String? = "AA:BB:CC:DD:EE:FF"
    var fetch: FetchResult? = null
    var delivery: DeliveryResult? = null
    var at = 0L

    override fun fetched(result: FetchResult, atEpochSeconds: Long) {
      fetch = result
      at = atEpochSeconds
    }

    override fun delivered(result: DeliveryResult, atEpochSeconds: Long) {
      delivery = result
    }
  }

  private val record = Record()

  private fun run(status: Int = 200, network: Boolean = true) = RelayRun(
    StatsFetcher { if (network) HttpResponse(status, fixture) else throw IOException("offline") },
    StatsDelivery(connector, StatsWriter { 0L }, pause = {}),
    nowEpochSeconds = { 1_765_814_280L },
  ).run(record)

  @Test
  fun fetchesThenWritesTheStatsFileToTheWatch() {
    run()
    val fetched = record.fetch as FetchResult.Fetched
    assertEquals(fetched.statsFile, String(watch.files["/Apps/3D9F503CB56463EE/stats.json"]!!))
    assertTrue(record.delivery is DeliveryResult.Delivered)
    assertEquals(1_765_814_280L, record.at)
  }

  @Test
  fun whenTheFetchFailsTheWatchIsLeftAlone() {
    run(network = false)
    assertEquals(FetchResult.NoNetwork, record.fetch)
    assertNull(record.delivery)
    assertEquals(0, connections)
  }

  @Test
  fun withoutAMemberNothingHappens() {
    record.member = ""
    run()
    assertNull(record.fetch)
    assertEquals(0, connections)
  }
}

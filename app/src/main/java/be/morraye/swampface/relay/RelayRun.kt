package be.morraye.swampface.relay

import be.morraye.swampface.relay.stats.FetchResult
import be.morraye.swampface.relay.stats.StatsFetcher
import be.morraye.swampface.relay.watch.DeliveryResult
import be.morraye.swampface.relay.watch.StatsDelivery
import be.morraye.swampface.relay.watch.StatsFilePath

/** The settings a run reads and where it leaves what happened. */
interface RunRecord {
  val member: String
  val intervalMinutes: Int
  val watchAddress: String?

  fun fetched(result: FetchResult, atEpochSeconds: Long)
  fun delivered(result: DeliveryResult, atEpochSeconds: Long)
}

/** One relay run: fetch the member's stats, and when that worked carry them to the watch. */
class RelayRun(
  private val fetcher: StatsFetcher,
  private val delivery: StatsDelivery,
  private val nowEpochSeconds: () -> Long = { System.currentTimeMillis() / 1000 },
) {
  fun run(record: RunRecord) {
    // One run at a time per process: the watch takes one connection, and a manual run may meet a
    // scheduled one.
    synchronized(LOCK) {
      val member = record.member
      if (member.isEmpty()) return
      val result = fetcher.fetch(member, record.intervalMinutes, nowEpochSeconds())
      record.fetched(result, nowEpochSeconds())
      if (result !is FetchResult.Fetched) return
      val delivered = delivery.deliver(
        record.watchAddress,
        StatsFilePath.FACE_APP_ID,
        result.statsFile.toByteArray(),
      )
      record.delivered(delivered, nowEpochSeconds())
    }
  }

  private companion object {
    val LOCK = Any()
  }
}

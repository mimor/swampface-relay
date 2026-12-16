package be.morraye.swampface.relay.schedule

import android.content.Context
import android.util.Log
import androidx.work.Worker
import androidx.work.WorkerParameters
import be.morraye.swampface.relay.RelayRun
import be.morraye.swampface.relay.RelaySettings
import be.morraye.swampface.relay.SettingsRunRecord
import be.morraye.swampface.relay.stats.StatsFetcher
import be.morraye.swampface.relay.stats.UrlConnectionHttpGet
import be.morraye.swampface.relay.watch.GattWatchConnector
import be.morraye.swampface.relay.watch.StatsDelivery
import be.morraye.swampface.relay.watch.StatsWriter

/** One link of the relay's chain: a relay run, then the next run queued a refresh interval on. */
class RelayWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
  override fun doWork(): Result {
    val context = applicationContext
    val settings = RelaySettings(context)
    val run = RelayRun(
      StatsFetcher(UrlConnectionHttpGet()),
      StatsDelivery(GattWatchConnector(context), StatsWriter()),
    )
    try {
      RelayChain(WorkManagerJobQueue(context)).runThenQueueNext(
        slot = inputData.getInt(KEY_SLOT, 0),
        intervalMinutes = { settings.intervalMinutes },
      ) {
        run.run(SettingsRunRecord(context, settings))
      }
    } catch (e: Exception) {
      Log.w(TAG, "relay run failed", e)
    }
    // Success whatever happened: the next run is already queued, and a retry policy would only
    // start a second chain.
    return Result.success()
  }

  companion object {
    const val KEY_SLOT = "slot"
    private const val TAG = "SwampfaceRelay"
  }
}

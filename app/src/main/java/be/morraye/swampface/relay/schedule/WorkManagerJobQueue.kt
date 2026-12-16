package be.morraye.swampface.relay.schedule

import android.content.Context
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * [JobQueue] on WorkManager's one-off jobs. WorkManager keeps them in its own database and
 * reschedules them after a reboot, so the chain runs with the relay closed and survives restarts.
 */
class WorkManagerJobQueue(context: Context) : JobQueue {
  private val workManager = WorkManager.getInstance(context.applicationContext)

  override fun enqueue(name: String, delayMinutes: Long, slot: Int) =
    enqueue(name, delayMinutes, slot, ExistingWorkPolicy.REPLACE)

  /** KEEP leaves waiting or running work under [name] alone, and replaces finished work. */
  override fun enqueueUnlessPending(name: String, delayMinutes: Long, slot: Int) =
    enqueue(name, delayMinutes, slot, ExistingWorkPolicy.KEEP)

  private fun enqueue(name: String, delayMinutes: Long, slot: Int, policy: ExistingWorkPolicy) {
    val request = OneTimeWorkRequest.Builder(RelayWorker::class.java)
      .setInitialDelay(delayMinutes, TimeUnit.MINUTES)
      .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
      .setInputData(Data.Builder().putInt(RelayWorker.KEY_SLOT, slot).build())
      .build()
    workManager.enqueueUniqueWork(name, policy, request)
  }

  override fun cancel(name: String) {
    workManager.cancelUniqueWork(name)
  }

  /** Blocks briefly on WorkManager's database; call it off the main thread. */
  override fun isPending(name: String): Boolean =
    workManager.getWorkInfosForUniqueWork(name).get().any { !it.state.isFinished }
}

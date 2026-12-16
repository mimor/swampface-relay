package be.morraye.swampface.relay.schedule

/** Unique, persisted one-off jobs: queueing a name again replaces the job waiting under it. */
interface JobQueue {
  fun enqueue(name: String, delayMinutes: Long, slot: Int)

  /** Queues a job under [name] only when none is waiting or running under it already. */
  fun enqueueUnlessPending(name: String, delayMinutes: Long, slot: Int)

  fun cancel(name: String)

  /** Whether a job under [name] is waiting or running. */
  fun isPending(name: String): Boolean
}

/**
 * The relay's schedule. WorkManager will not repeat work more often than every 15 minutes, so
 * each run queues the next one-off run a refresh interval later. The two runs take turns under
 * two names, so the running job never replaces itself while it queues its successor.
 *
 * A run queues its successor only when nothing waits under that name already: Run now during a
 * run queues an immediate job, and the run in progress must not push it back an interval.
 */
class RelayChain(private val queue: JobQueue) {
  /** Clears the chain and runs once now; the chain carries on from there. */
  fun startNow() {
    stop()
    queue.enqueue(name(0), 0, 0)
  }

  /** Starts the chain if nothing is waiting or running, say after the user force-stopped the relay. */
  fun ensureRunning() {
    if (SLOTS.none { queue.isPending(name(it)) }) queue.enqueue(name(0), 0, 0)
  }

  fun stop() {
    SLOTS.forEach { queue.cancel(name(it)) }
  }

  /**
   * Runs one relay run for [slot], then queues the next under the other name, whether the run
   * worked or not, using the refresh interval as it stands after the run. A job already waiting
   * under that name, such as one Run now queued meanwhile, stays as it is.
   */
  fun runThenQueueNext(slot: Int, intervalMinutes: () -> Int, run: () -> Unit) {
    try {
      run()
    } finally {
      val next = 1 - slot
      queue.enqueueUnlessPending(name(next), intervalMinutes().toLong(), next)
    }
  }

  companion object {
    private val SLOTS = 0..1

    fun name(slot: Int) = "relay_run_$slot"
  }
}

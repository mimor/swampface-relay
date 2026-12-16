package be.morraye.swampface.relay.schedule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class RelayChainTest {
  /**
   * Unique one-off jobs by name, replaced when queued again (WorkManager's REPLACE) or left alone
   * (KEEP). A job that has started running is no longer in [pending].
   */
  private class Queue : JobQueue {
    val pending = linkedMapOf<String, Pair<Long, Int>>()
    val cancelled = mutableListOf<String>()

    override fun enqueue(name: String, delayMinutes: Long, slot: Int) {
      pending[name] = delayMinutes to slot
    }

    override fun enqueueUnlessPending(name: String, delayMinutes: Long, slot: Int) {
      pending.putIfAbsent(name, delayMinutes to slot)
    }

    override fun cancel(name: String) {
      cancelled += name
      pending.remove(name)
    }

    override fun isPending(name: String) = name in pending
  }

  private val queue = Queue()
  private val chain = RelayChain(queue)

  @Test
  fun startingRunsOnceRightAwayFromAClearedChain() {
    queue.pending["relay_run_1"] = 10L to 1
    chain.startNow()
    assertEquals(mapOf("relay_run_0" to (0L to 0)), queue.pending)
    assertTrue(queue.cancelled.containsAll(listOf("relay_run_0", "relay_run_1")))
  }

  @Test
  fun eachRunQueuesTheNextOneIntervalLaterUnderTheOtherName() {
    chain.runThenQueueNext(slot = 0, intervalMinutes = { 10 }) {}
    assertEquals(mapOf("relay_run_1" to (10L to 1)), queue.pending)
    chain.runThenQueueNext(slot = 1, intervalMinutes = { 10 }) {}
    assertEquals(10L to 0, queue.pending["relay_run_0"])
  }

  @Test
  fun theNextRunUsesTheIntervalAsItIsAfterThisRun() {
    var interval = 10
    chain.runThenQueueNext(slot = 0, intervalMinutes = { interval }) { interval = 30 }
    assertEquals(30L to 1, queue.pending["relay_run_1"])
  }

  @Test
  fun aRunThatThrowsStillQueuesTheNextOne() {
    try {
      chain.runThenQueueNext(slot = 0, intervalMinutes = { 10 }) { throw IllegalStateException("boom") }
      fail("the failure was swallowed")
    } catch (e: IllegalStateException) {
      assertEquals(10L to 1, queue.pending["relay_run_1"])
    }
  }

  @Test
  fun runNowDuringARunStillRunsRightAway() {
    chain.runThenQueueNext(slot = 1, intervalMinutes = { 10 }) { chain.startNow() }
    assertEquals(mapOf("relay_run_0" to (0L to 0)), queue.pending)
  }

  @Test
  fun runNowDuringARunUnderTheSameNameStillRunsRightAway() {
    chain.runThenQueueNext(slot = 0, intervalMinutes = { 10 }) { chain.startNow() }
    assertEquals(0L to 0, queue.pending["relay_run_0"])
  }

  @Test
  fun openingTheAppRestartsAChainThatWasLost() {
    chain.ensureRunning()
    assertEquals(mapOf("relay_run_0" to (0L to 0)), queue.pending)
  }

  @Test
  fun openingTheAppLeavesAChainThatIsAliveAlone() {
    queue.pending["relay_run_1"] = 7L to 1
    chain.ensureRunning()
    assertEquals(mapOf("relay_run_1" to (7L to 1)), queue.pending)
  }

  @Test
  fun stoppingCancelsBothNames() {
    chain.startNow()
    chain.stop()
    assertTrue(queue.pending.isEmpty())
  }
}

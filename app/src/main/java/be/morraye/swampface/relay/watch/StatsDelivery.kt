package be.morraye.swampface.relay.watch

sealed interface DeliveryResult {
  data class Delivered(val receipt: WriteReceipt, val attempts: Int) : DeliveryResult
  data class Failed(val reason: FailureReason) : DeliveryResult
}

sealed interface FailureReason {
  data object NoWatchChosen : FailureReason
  data class InvalidAppFolder(val folder: String) : FailureReason

  /** The last [problem] after [attempts] connections. */
  data class Watch(val problem: WatchException, val attempts: Int) : FailureReason
}

/**
 * Carries one stats file to the chosen watch: connect, write, verify, let go. When the watch
 * cannot be reached (most likely the official app holds it) it tries a few times with growing
 * pauses, then leaves the rest to the next refresh interval. Each attempt is a fresh connection.
 */
class StatsDelivery(
  private val connector: WatchConnector,
  private val writer: StatsWriter,
  private val pause: (Long) -> Unit = Thread::sleep,
  private val attempts: Int = 3,
  private val backoffMillis: Long = 4_000,
) {
  fun deliver(address: String?, appFolder: String, content: ByteArray): DeliveryResult {
    if (address.isNullOrBlank()) return DeliveryResult.Failed(FailureReason.NoWatchChosen)
    val path = StatsFilePath.inAppFolder(appFolder)
      ?: return DeliveryResult.Failed(FailureReason.InvalidAppFolder(appFolder))
    var attempt = 1
    while (true) {
      try {
        val receipt = connector.withLink(address) { link -> writer.write(link, path, content) }
        return DeliveryResult.Delivered(receipt, attempt)
      } catch (e: WatchException) {
        if (!e.retryable || attempt == attempts) {
          return DeliveryResult.Failed(FailureReason.Watch(e, attempt))
        }
      }
      pause(backoffMillis * attempt)
      attempt++
    }
  }
}

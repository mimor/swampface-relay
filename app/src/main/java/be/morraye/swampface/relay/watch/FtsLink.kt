package be.morraye.swampface.relay.watch

import java.io.IOException

/**
 * An open File Transfer Service link to the watch: requests go out on Raw Transfer, replies come
 * back as its notifications. The seam between the write sequence and the radio.
 */
interface FtsLink {
  /** The negotiated ATT MTU; a request may be at most `mtu - 3` bytes. */
  val mtu: Int

  /** The watch's FTS protocol version; DIGEST needs 5 or more. */
  val protocolVersion: Int

  /** Sends one request; throws [LinkLost] when the watch is gone. */
  fun send(request: ByteArray)

  /**
   * The next reply with [command], skipping any other; throws [LinkLost] naming [step] when none
   * comes in time.
   */
  fun awaitReply(command: Int, step: String): ByteArray
}

/** Opens a link to one paired watch, runs a block on it and always lets go again. */
interface WatchConnector {
  fun <T> withLink(address: String, block: (FtsLink) -> T): T
}

/** Something stopped the stats reaching the watch. [retryable] says whether trying again soon can help. */
sealed class WatchException(message: String, val retryable: Boolean) : IOException(message)

/** Bluetooth is off or missing on the phone. */
class BluetoothOff : WatchException("Bluetooth is off", retryable = false)

/** The relay may not use Bluetooth (Nearby devices permission). */
class NoBluetoothPermission : WatchException("no permission to use Bluetooth", retryable = false)

/** The chosen watch is not among the phone's paired devices. */
class NotPaired(address: String) : WatchException("$address is not paired with this phone", retryable = false)

/** The watch answered but has no File Transfer Service, or refuses it on this link. */
class NoFileService(detail: String) : WatchException(detail, retryable = false)

/**
 * The watch could not be reached or connected to: out of range, asleep, or held by the official
 * app. Worth a few more tries.
 */
class LinkUnavailable(detail: String) : WatchException(detail, retryable = true)

/** The link dropped or the watch went quiet partway through. */
class LinkLost(detail: String) : WatchException(detail, retryable = true)

/** The watch said no, for example because the app folder does not exist. */
class WatchRefused(detail: String) : WatchException(detail, retryable = false)

/**
 * The file was written, but the watch speaks an FTS version without DIGEST, so nothing confirms
 * it arrived whole. The file stays on the watch; trying again would not change the answer.
 */
class CannotVerify(val protocolVersion: Int) :
  WatchException("the watch speaks FTS v$protocolVersion and cannot check the write; DIGEST needs v5", retryable = false)

/** DIGEST says the file on the watch is not what was sent. */
class NotVerified(detail: String) : WatchException(detail, retryable = true)

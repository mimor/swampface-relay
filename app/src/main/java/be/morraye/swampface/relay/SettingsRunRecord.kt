package be.morraye.swampface.relay

import android.content.Context
import be.morraye.swampface.relay.stats.FetchResult
import be.morraye.swampface.relay.watch.BluetoothOff
import be.morraye.swampface.relay.watch.CannotVerify
import be.morraye.swampface.relay.watch.DeliveryResult
import be.morraye.swampface.relay.watch.FailureReason
import be.morraye.swampface.relay.watch.LinkLost
import be.morraye.swampface.relay.watch.LinkUnavailable
import be.morraye.swampface.relay.watch.NoBluetoothPermission
import be.morraye.swampface.relay.watch.NoFileService
import be.morraye.swampface.relay.watch.NotPaired
import be.morraye.swampface.relay.watch.NotVerified
import be.morraye.swampface.relay.watch.WatchRefused

/** A [RunRecord] kept in [RelaySettings], with problems worded for the relay's screen. */
class SettingsRunRecord(private val context: Context, private val settings: RelaySettings) : RunRecord {
  override val member get() = settings.member
  override val intervalMinutes get() = settings.intervalMinutes
  override val watchAddress get() = settings.watchAddress

  override fun fetched(result: FetchResult, atEpochSeconds: Long) {
    if (result is FetchResult.Fetched) settings.lastStatsFile = result.statsFile
    val problem = when (result) {
      is FetchResult.Fetched -> null
      is FetchResult.UnknownMember -> context.getString(R.string.problem_unknown_member, result.member)
      FetchResult.NoNetwork -> context.getString(R.string.problem_no_network)
      is FetchResult.ServerTrouble -> context.getString(R.string.problem_server, result.status)
      is FetchResult.EndpointChanged -> context.getString(R.string.problem_endpoint_changed, result.detail)
    }
    settings.lastAttempt = FetchAttempt(atEpochSeconds, problem)
  }

  override fun delivered(result: DeliveryResult, atEpochSeconds: Long) {
    when (result) {
      is DeliveryResult.Delivered -> {
        val size = context.getString(R.string.write_verified, result.receipt.bytes)
        val tries = if (result.attempts > 1) context.getString(R.string.write_tries, result.attempts) else ""
        settings.lastWrite = Stamped(atEpochSeconds, size + tries)
      }
      is DeliveryResult.Failed -> {
        settings.lastWriteFailure = Stamped(atEpochSeconds, describe(result.reason))
      }
    }
  }

  private fun describe(reason: FailureReason): String = when (reason) {
    FailureReason.NoWatchChosen -> context.getString(R.string.fail_no_watch)
    is FailureReason.InvalidAppFolder -> context.getString(R.string.fail_app_folder, reason.folder)
    is FailureReason.Watch -> when (val problem = reason.problem) {
      is BluetoothOff -> context.getString(R.string.fail_bluetooth_off)
      is NoBluetoothPermission -> context.getString(R.string.fail_permission)
      is NotPaired -> context.getString(R.string.fail_not_paired)
      is NoFileService -> context.getString(R.string.fail_no_service, problem.message)
      is LinkUnavailable, is LinkLost -> context.getString(R.string.fail_busy, reason.attempts, problem.message)
      is WatchRefused -> context.getString(R.string.fail_refused, problem.message)
      is NotVerified -> context.getString(R.string.fail_not_verified, reason.attempts, problem.message)
      is CannotVerify -> context.getString(R.string.fail_cannot_verify, problem.protocolVersion)
    }
  }
}

package be.morraye.swampface.relay

import android.content.Context
import android.content.SharedPreferences

/** Something that happened at [epochSeconds], with what the relay's screen says about it. */
data class Stamped(val epochSeconds: Long, val text: String)

/** When the last fetch finished, in epoch seconds, and what went wrong; [problem] is null when it worked. */
data class FetchAttempt(val epochSeconds: Long, val problem: String?)

/** The relay's settings and the last fetch, kept in SharedPreferences. */
class RelaySettings(context: Context) {
  private val prefs = context.getSharedPreferences("relay", Context.MODE_PRIVATE)

  var member: String
    get() = prefs.getString(KEY_MEMBER, "") ?: ""
    set(value) = prefs.edit().putString(KEY_MEMBER, value).apply()

  var intervalMinutes: Int
    get() = prefs.getInt(KEY_INTERVAL, RefreshInterval.DEFAULT_MINUTES)
    set(value) = prefs.edit().putInt(KEY_INTERVAL, value).apply()

  /** The last stats file fetched successfully, or null before the first one. */
  var lastStatsFile: String?
    get() = prefs.getString(KEY_STATS_FILE, null)
    set(value) = prefs.edit().putString(KEY_STATS_FILE, value).apply()

  /** The last fetch, successful or not; null before the first. */
  var lastAttempt: FetchAttempt?
    get() = if (prefs.contains(KEY_ATTEMPT)) {
      FetchAttempt(prefs.getLong(KEY_ATTEMPT, 0), prefs.getString(KEY_PROBLEM, null))
    } else {
      null
    }
    set(value) = prefs.edit().apply {
      if (value == null) {
        remove(KEY_ATTEMPT).remove(KEY_PROBLEM)
      } else {
        putLong(KEY_ATTEMPT, value.epochSeconds).putString(KEY_PROBLEM, value.problem)
      }
    }.apply()

  /** The paired watch's Bluetooth address, or null before one is chosen. */
  var watchAddress: String?
    get() = prefs.getString(KEY_WATCH, null)
    set(value) = prefs.edit().putString(KEY_WATCH, value).apply()

  /** When the stats last reached the watch and what that write said; null before the first. */
  var lastWrite: Stamped?
    get() = stamped(KEY_WRITE_TS, KEY_WRITE_DETAIL)
    set(value) = putStamped(KEY_WRITE_TS, KEY_WRITE_DETAIL, value)

  /** When writing to the watch last failed and why; null when it never has. */
  var lastWriteFailure: Stamped?
    get() = stamped(KEY_WRITE_FAILURE_TS, KEY_WRITE_FAILURE)
    set(value) = putStamped(KEY_WRITE_FAILURE_TS, KEY_WRITE_FAILURE, value)

  private fun stamped(timeKey: String, textKey: String): Stamped? {
    val at = prefs.getLong(timeKey, 0)
    return if (at == 0L) null else Stamped(at, prefs.getString(textKey, null).orEmpty())
  }

  private fun putStamped(timeKey: String, textKey: String, value: Stamped?) = prefs.edit().apply {
    if (value == null) {
      remove(timeKey).remove(textKey)
    } else {
      putLong(timeKey, value.epochSeconds).putString(textKey, value.text)
    }
  }.apply()

  fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
    prefs.registerOnSharedPreferenceChangeListener(listener)

  fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
    prefs.unregisterOnSharedPreferenceChangeListener(listener)

  companion object {
    private const val KEY_MEMBER = "member"
    private const val KEY_INTERVAL = "interval_minutes"
    private const val KEY_STATS_FILE = "stats_file"
    private const val KEY_PROBLEM = "problem"
    private const val KEY_ATTEMPT = "attempt_ts"
    private const val KEY_WATCH = "watch_address"
    private const val KEY_WRITE_TS = "write_ts"
    private const val KEY_WRITE_DETAIL = "write_detail"
    private const val KEY_WRITE_FAILURE_TS = "write_failure_ts"
    private const val KEY_WRITE_FAILURE = "write_failure"
  }
}

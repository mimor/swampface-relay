package be.morraye.swampface.relay

/** Minutes the relay waits between fetching stats. */
object RefreshInterval {
  const val MIN_MINUTES = 5
  const val MAX_MINUTES = 120
  const val DEFAULT_MINUTES = 10

  /** The interval typed in settings, or null when it is not a whole number in range. */
  fun parse(text: String): Int? =
    text.trim().toIntOrNull()?.takeIf { it in MIN_MINUTES..MAX_MINUTES }
}

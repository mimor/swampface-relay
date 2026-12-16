package be.morraye.swampface.relay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RefreshIntervalTest {
  @Test
  fun defaultIsTenMinutes() {
    assertEquals(10, RefreshInterval.DEFAULT_MINUTES)
  }

  @Test
  fun acceptsWholeMinutesFromFiveToOneHundredTwenty() {
    assertEquals(5, RefreshInterval.parse("5"))
    assertEquals(120, RefreshInterval.parse(" 120 "))
  }

  @Test
  fun rejectsAnythingElse() {
    assertNull(RefreshInterval.parse("4"))
    assertNull(RefreshInterval.parse("121"))
    assertNull(RefreshInterval.parse("7.5"))
    assertNull(RefreshInterval.parse(""))
  }
}

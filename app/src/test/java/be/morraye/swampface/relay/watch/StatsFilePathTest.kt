package be.morraye.swampface.relay.watch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatsFilePathTest {
  @Test
  fun theStatsFileSitsInTheFacesAppFolder() {
    assertEquals("/Apps/3D9F503CB56463EE/stats.json", StatsFilePath.inAppFolder("3D9F503CB56463EE"))
  }

  @Test
  fun aSideloadedFolderNameIsFineToo() {
    assertEquals("/Apps/Swampface_dev-1/stats.json", StatsFilePath.inAppFolder(" Swampface_dev-1 "))
  }

  @Test
  fun refusesFoldersThatWouldReachOutsideOneAppFolder() {
    for (folder in listOf("", "..", ".", "a/b", "../Settings", "a b", "x\\y", "Apps/..", "é", "A".repeat(65))) {
      assertFalse("folder \"$folder\"", StatsFilePath.isValidAppFolder(folder))
    }
  }

  @Test
  fun anInvalidFolderGivesNoPath() {
    assertNull(StatsFilePath.inAppFolder("../System"))
    assertNull(StatsFilePath.inAppFolder("  "))
  }

  @Test
  fun onlyTheStatsFileOfOneAppFolderIsAllowed() {
    assertTrue(StatsFilePath.isAllowed("/Apps/3D9F503CB56463EE/stats.json"))
    for (path in listOf(
      "/Apps/3D9F503CB56463EE/other.json",
      "/Apps/3D9F503CB56463EE/stats.json.bak",
      "/Apps/3D9F503CB56463EE/sub/stats.json",
      "/Apps/../stats.json",
      "/Apps/stats.json",
      "/stats.json",
      "Apps/3D9F503CB56463EE/stats.json",
      "/Apps/3D9F503CB56463EE/stats.json\n",
      "/System/3D9F503CB56463EE/stats.json",
    )) {
      assertFalse(path, StatsFilePath.isAllowed(path))
    }
  }
}

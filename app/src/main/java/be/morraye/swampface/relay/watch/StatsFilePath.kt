package be.morraye.swampface.relay.watch

/**
 * The one file on the watch the relay may ever touch: `stats.json` in the face's app folder.
 * Everything that writes to the watch checks its path here first.
 */
object StatsFilePath {
  const val FILE_NAME = "stats.json"

  /**
   * The face's APP_ID, issued by the UNA store, and so its folder under /Apps. The relay always
   * writes there. It is written out in several places; docs/stats-file.md lists them all, and a
   * change touches every one.
   */
  const val FACE_APP_ID = "3D9F503CB56463EE"

  /**
   * One folder name, no separators or dots: the face's APP_ID when the official app installed
   * it, or whatever the folder was called on a USB sideload.
   */
  private const val FOLDER_NAME = "[A-Za-z0-9_-]{1,64}"
  private val FOLDER = Regex(FOLDER_NAME)
  private val PATH = Regex("/Apps/$FOLDER_NAME/${Regex.escape(FILE_NAME)}")

  fun isValidAppFolder(folder: String): Boolean = FOLDER.matches(folder)

  /** The stats file path for [folder] (surrounding blanks ignored), or null for any other folder. */
  fun inAppFolder(folder: String): String? {
    val name = folder.trim()
    return if (isValidAppFolder(name)) "/Apps/$name/$FILE_NAME" else null
  }

  fun isAllowed(path: String): Boolean = PATH.matches(path)
}

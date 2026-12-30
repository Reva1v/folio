package app.folio.update

// What the app's process and the :update process say to each other.

/** To the service: ask GitHub for the latest release; answered with [MSG_CHECKED] to the sender. */
internal const val MSG_CHECK = 1
/** To the service: tell the sender what is being downloaded, now and from now on. */
internal const val MSG_WATCH = 2
/** From the service: [KEY_ANSWER] or [KEY_PROBLEM]; both absent when there is no release yet. */
internal const val MSG_CHECKED = 3
/** From the service: [KEY_STATE], [KEY_VERSION], [KEY_DONE], [KEY_TOTAL], [KEY_PROBLEM]. */
internal const val MSG_STATE = 4

internal const val ACTION_DOWNLOAD = "app.folio.update.DOWNLOAD"
internal const val ACTION_CANCEL = "app.folio.update.CANCEL"

/** The answer of GitHub as it came. */
internal const val KEY_ANSWER = "answer"
internal const val KEY_WATCHER = "watcher"
internal const val KEY_PROBLEM = "problem"
internal const val KEY_STATE = "state"
internal const val KEY_VERSION = "version"
internal const val KEY_DONE = "done"
internal const val KEY_TOTAL = "total"

internal const val STATE_IDLE = 0
internal const val STATE_LOADING = 1
internal const val STATE_DONE = 2
internal const val STATE_FAILED = 3

/** What can go wrong in the :update process. */
internal enum class Problem { NETWORK, RATE_LIMIT, SERVER, ANSWER, ADDRESS, SPACE, BROKEN, INTERRUPTED }

/** Where the APK lies, in the cache; both processes look here. */
internal const val FOLDER = "updates"

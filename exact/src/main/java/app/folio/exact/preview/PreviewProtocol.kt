package app.folio.exact.preview

/** Messages between [Previewer] and [PreviewService]. */
internal object PreviewProtocol {
    // To the process.
    const val DRAW = 1

    // Back to the app: the request has arrived (arg1 is the pid), the engine is being started, it is up, the outcome
    // (arg1 is one of the results below).
    const val ACCEPTED = 10
    const val STARTING = 11
    const val READY = 12
    const val DONE = 13

    const val DRAWN = 1

    /** The file is not to be tried again. */
    const val NEVER = 2

    /** The engine or the storage failed, not the file. */
    const val UNAVAILABLE = 3

    const val INPUT = "input"
    const val OUTPUT = "output"

    /** True when the engine has failed to start: files that need it are answered [UNAVAILABLE] at once. */
    const val NO_ENGINE = "no-engine"

    /** In cacheDir: the copies the engine opens, gone after each file. */
    const val COPIES = "preview"

    /** Width of a painted page, as the pictures of PDF files. */
    const val WIDTH = 480
}

package app.folio.exact

/** Messages between [ExactView] and [ConversionService]. */
internal object Protocol {
    // To the engine process.
    const val CONVERT = 1
    const val CANCEL = 2

    /** Memory is needed for editing: end now, unless a document is being converted. */
    const val FINISH_IF_IDLE = 3

    // Back to the app: the request has arrived (arg1 is the engine's pid), the engine is up and reads the
    // document, the outcome.
    const val ACCEPTED = 10
    const val STARTED = 11
    const val DONE = 12

    const val INPUT = "input"
    const val OUTPUT = "output"

    /** Name of an [ExactViewException.Reason]; absent after a successful conversion. */
    const val REASON = "reason"
    const val DETAIL = "detail"
}
